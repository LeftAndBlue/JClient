package com.jmgo.jellylite.player.video

import android.content.Context
import android.view.Surface
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.cache.SwrCache
import com.jmgo.jellylite.core.cache.SwrCacheKeys
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.JellyfinUrls
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaSourceInfo
import com.jmgo.jellylite.core.settings.PlaybackSettings
import com.jmgo.jellylite.core.settings.SubtitleLanguagePreference
import com.jmgo.jellylite.core.settings.SubtitleStyleConfig
import com.jmgo.jellylite.core.settings.SubtitleTrackPreference
import com.jmgo.jellylite.core.settings.VideoBitrateOption
import com.jmgo.jellylite.core.telemetry.PlaybackTtffTracker
import com.jmgo.jellylite.player.PlaybackCoordinator
import android.media.AudioAttributes
import com.jmgo.jellylite.player.audio.AudioFocusController
import com.jmgo.jellylite.player.audio.AudioOutputPolicy
import com.jmgo.jellylite.player.engine.AspectRatioMode
import com.jmgo.jellylite.player.engine.EngineChoice
import com.jmgo.jellylite.player.engine.EngineEvent
import com.jmgo.jellylite.player.engine.EngineKind
import com.jmgo.jellylite.player.engine.EngineTrack
import com.jmgo.jellylite.player.engine.ExternalSubtitle
import com.jmgo.jellylite.player.engine.PlaybackEngine
import com.jmgo.jellylite.player.engine.PlaybackMode
import com.jmgo.jellylite.player.engine.PlaybackRequest
import com.jmgo.jellylite.player.engine.StreamStrategy
import com.jmgo.jellylite.player.exo.ExoEngine
import com.jmgo.jellylite.player.mpv.MpvEngine
import com.jmgo.jellylite.player.subtitle.SubtitleLoadState
import com.jmgo.jellylite.player.subtitle.SubtitleSessionController
import com.jmgo.jellylite.player.subtitle.SubtitleTrackMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

sealed class PlaybackSafetyEvent {
    data class Notice(val message: String) : PlaybackSafetyEvent()
    data class SafeAbort(val message: String) : PlaybackSafetyEvent()
}

/**
 * 影剧播放控制器（DESIGN §1.2, §2, §4.3, §4.4）：
 * 经 EngineSelector 选择 mpv / Exo 内核，协同 AudioOutputPolicy 完成直放起播、断点续播、音轨/字幕切换与自动连播。
 */
class VideoPlaybackController(
    private val context: Context,
    private val engineSelector: com.jmgo.jellylite.player.engine.EngineSelector,
    private val exoEngine: ExoEngine,
    private val safetyGuard: PlaybackSafetyGuard,
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val reporter: PlaybackReporter,
    private val coordinator: PlaybackCoordinator,
    private val audioOutputPolicy: AudioOutputPolicy,
    private val playbackSettings: PlaybackSettings,
    private val subtitleController: SubtitleSessionController,
    private val swrCache: SwrCache<String, Any>,
    private val scope: CoroutineScope,
    private val directPlayPreloader: DirectPlayPreloader? = null,
    private val ttffTracker: PlaybackTtffTracker? = null
) {

    private var currentSurface: Surface? = null
    private var surfaceWidth: Int = 0
    private var surfaceHeight: Int = 0
    private val frameRateMatcher = SurfaceFrameRateMatcher()
    private var currentSourceFrameRate: Float? = null
    private var frameRateSyncJob: Job? = null
    private var firstFrameMetricsJob: Job? = null
    private var episodesJob: Job? = null
    private var watchdogJob: Job? = null
    private var currentFallbackTier: Int = 0
    private var currentStreamStrategy: StreamStrategy = StreamStrategy.DIRECT_PLAY
    private var activeTranscodeSessionId: String? = null
    private var activeDeviceId: String? = null
    private var activeServerUrl: String? = null
    private var activeTranscodeAudioIndex: Int? = null
    private var activeBurnInSubtitleIndex: Int? = null
    private var lastExplicitBitrateOverride: VideoBitrateOption? = null
    @Volatile
    private var fallbackInProgress: Boolean = false

    private val _safetyEvents = MutableSharedFlow<PlaybackSafetyEvent>(extraBufferCapacity = 8)
    val safetyEvents: SharedFlow<PlaybackSafetyEvent> = _safetyEvents.asSharedFlow()

    private val _activeEngine = MutableStateFlow<PlaybackEngine?>(null)
    val activeEngine: StateFlow<PlaybackEngine?> = _activeEngine.asStateFlow()

    private val _currentItem = MutableStateFlow<BaseItemDto?>(null)
    val currentItem: StateFlow<BaseItemDto?> = _currentItem.asStateFlow()

    var currentMediaSourceId: String? = null
        private set

    var currentSourceBitrateBps: Int? = null
        private set

    var currentSourceWidth: Int? = null
        private set

    var currentSourceHeight: Int? = null
        private set

    private val _selectedBitrate = MutableStateFlow(VideoBitrateOption.ORIGINAL)
    val selectedBitrate: StateFlow<VideoBitrateOption> = _selectedBitrate.asStateFlow()

    private val _playbackModeBadge = MutableStateFlow("")
    val playbackModeBadge: StateFlow<String> = _playbackModeBadge.asStateFlow()

    private val _transcodeAudioTracks = MutableStateFlow<List<EngineTrack>>(emptyList())
    val transcodeAudioTracks: StateFlow<List<EngineTrack>> = _transcodeAudioTracks.asStateFlow()

    private val _burnInSubtitleTracks = MutableStateFlow<List<EngineTrack>>(emptyList())
    val burnInSubtitleTracks: StateFlow<List<EngineTrack>> = _burnInSubtitleTracks.asStateFlow()

    private val _activeBurnInTrackId = MutableStateFlow<Int?>(null)
    val activeBurnInTrackId: StateFlow<Int?> = _activeBurnInTrackId.asStateFlow()

    val asyncSubtitleTracks: StateFlow<List<EngineTrack>> = subtitleController.asyncTracks
    val activeAsyncSubtitleTrackId: StateFlow<Int?> = subtitleController.activeAsyncTrackId
    val subtitleLoadState: StateFlow<SubtitleLoadState> = subtitleController.loadState

    private val _episodes = MutableStateFlow<List<BaseItemDto>>(emptyList())
    val episodesFlow: StateFlow<List<BaseItemDto>> = _episodes.asStateFlow()

    val episodes: List<BaseItemDto>
        get() = _episodes.value

    private val audioFocus = AudioFocusController(
        context = context,
        contentType = AudioAttributes.CONTENT_TYPE_MOVIE,
        onPauseRequested = { pause() },
        onResumeRequested = {
            val engine = _activeEngine.value ?: return@AudioFocusController
            if (engine.state.value.paused) {
                engine.setPaused(false)
            }
        }
    )

    fun attachSurface(surface: Surface, width: Int, height: Int) {
        currentSurface = surface
        surfaceWidth = width
        surfaceHeight = height
        currentSourceFrameRate?.let { fps ->
            frameRateMatcher.applyIfReady(surface, fps)
        }
        val engine = _activeEngine.value ?: return
        if (engine is MpvEngine) {
            engine.attachSurface(surface, width, height)
        } else {
            engine.attachSurface(surface)
        }
    }

    fun updateSurfaceSize(width: Int, height: Int) {
        surfaceWidth = width
        surfaceHeight = height
        val engine = _activeEngine.value
        if (engine is MpvEngine) {
            engine.setSurfaceSize(width, height)
        }
    }

    fun detachSurface() {
        val prevSurface = currentSurface
        currentSurface = null
        frameRateMatcher.reset(prevSurface)
        _activeEngine.value?.detachSurface()
    }

    /**
     * 详情页获焦预热：在无视频播放时提前初始化 ExoPlayer 实例，消除起播冷初始化耗时。
     */
    fun prewarmExoEngineIfIdle() {
        if (_activeEngine.value == null) {
            try {
                exoEngine.ensureInitialized(context)
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * 若播放以直传轻元数据（如首页续播/分集列表）秒开，后台补齐完整详情（章节/Trickplay）后静默回填。
     */
    fun enrichCurrentItem(fullItem: BaseItemDto) {
        if (_currentItem.value?.id == fullItem.id) {
            _currentItem.value = fullItem
        }
    }

    suspend fun play(
        item: BaseItemDto,
        mediaSourceId: String? = null,
        resumeTicks: Long? = null,
        bitrateOverride: VideoBitrateOption? = null,
        audioStreamOverride: Int? = null,
        burnInSubtitleOverride: Int? = null
    ): EngineChoice {
        watchdogJob?.cancel()
        watchdogJob = null
        firstFrameMetricsJob?.cancel()
        firstFrameMetricsJob = null
        frameRateSyncJob?.cancel()
        frameRateSyncJob = null
        currentFallbackTier = 0
        fallbackInProgress = false
        stopActiveServerEncodingAsync()
        val session = authStore.currentSession() ?: authStore.load()
            ?: throw IllegalStateException("未登录，无法起播视频")

        val switchingSameItem = _currentItem.value?.id == item.id
        if (!switchingSameItem) {
            lastExplicitBitrateOverride = null
        }
        if (bitrateOverride != null) {
            lastExplicitBitrateOverride = bitrateOverride
        }

        // 若正在播放上一集（如播放页弹窗选集直跳或切换码率），先补报 Stopped 并按 itemId/seriesId 局部失效缓存
        _currentItem.value?.let { prevItem ->
            val prevPosTicks =
                ((_activeEngine.value?.state?.value?.positionSec ?: 0.0) * TICKS_PER_SECOND).toLong()
            reporter.onStopped(prevPosTicks)
            SwrCacheKeys.invalidateForItemPlayback(
                swrCache = swrCache,
                itemId = prevItem.id,
                seriesId = prevItem.seriesId
            )
        }

        val detail = if (item.mediaSources.isNullOrEmpty()) {
            apiClient.getItemDetail(session.userId, item.id)
        } else {
            item
        }
        val sources = detail.mediaSources.orEmpty()
        val selectedSource = (mediaSourceId?.let { id -> sources.firstOrNull { it.id == id } }
            ?: sources.firstOrNull())
            ?: throw IllegalStateException("条目缺少 MediaSource")

        val videoStream = (selectedSource.mediaStreams ?: detail.mediaStreams.orEmpty())
            .firstOrNull { it.type.equals("Video", ignoreCase = true) }
        val srcBitrate = selectedSource.bitrate
        val srcWidth = videoStream?.width ?: detail.width
        val srcHeight = videoStream?.height ?: detail.height

        val storedBitrate = playbackSettings.videoBitrateOption.first()
        val serverTranscodeMode = playbackSettings.serverTranscodeMode.first()
        val audioDecision = audioOutputPolicy.decide()
        val subtitleStyle = playbackSettings.subtitleStyle.first()
        val subtitleLangPref = playbackSettings.subtitleLanguagePreference.first()
        val memoryKey = SubtitleTrackMatcher.memoryKey(detail)
        val savedSubtitlePref = memoryKey?.let { playbackSettings.getSubtitleTrackPreference(it) }

        coordinator.prepareForVideo()

        val directChoice = engineSelector.select(detail, selectedSource)
        val prePlan = TranscodePlanResolver.resolve(
            item = detail,
            source = selectedSource,
            serverTranscodeMode = serverTranscodeMode,
            storedBitrate = storedBitrate,
            bitrateOverride = lastExplicitBitrateOverride,
            engineStrategy = directChoice.streamStrategy,
            engineAutoMaxBitrateBps = directChoice.autoMaxBitrateBps,
            passthroughFormats = audioDecision.passthrough,
            requestedAudioStreamIndex = audioStreamOverride,
            burnInSubtitleStreamIndex = null
        )

        val resolvedBurnInIndex: Int? = when {
            burnInSubtitleOverride != null -> burnInSubtitleOverride.takeIf { it >= 0 }
            prePlan.useTranscode -> TranscodePlanResolver.resolveInitialBurnInSubtitleIndex(
                source = selectedSource,
                savedPreference = savedSubtitlePref,
                languagePreference = subtitleLangPref
            )
            else -> null
        }

        val plan = if (resolvedBurnInIndex != null) {
            TranscodePlanResolver.resolve(
                item = detail,
                source = selectedSource,
                serverTranscodeMode = serverTranscodeMode,
                storedBitrate = storedBitrate,
                bitrateOverride = lastExplicitBitrateOverride,
                engineStrategy = directChoice.streamStrategy,
                engineAutoMaxBitrateBps = directChoice.autoMaxBitrateBps,
                passthroughFormats = audioDecision.passthrough,
                requestedAudioStreamIndex = audioStreamOverride,
                burnInSubtitleStreamIndex = resolvedBurnInIndex
            )
        } else {
            prePlan
        }

        val choice = if (plan.useTranscode && directChoice.streamStrategy != StreamStrategy.TRANSCODE_HLS) {
            engineSelector.selectForTranscode()
        } else {
            directChoice
        }
        val previous = _activeEngine.value
        if (previous != null && previous !== choice.engine) {
            previous.stop()
            previous.detachSurface()
        }

        val engine = choice.engine
        when (engine) {
            is MpvEngine -> {
                engine.ensureInitialized(context)
                engine.setAudioSpdif(audioOutputPolicy.toMpvAudioSpdif(audioDecision))
            }
            is ExoEngine -> {
                engine.setPassthroughEnabled(audioDecision.passthrough.isNotEmpty())
                engine.ensureInitialized(context)
            }
            else -> engine.ensureInitialized(context)
        }
        engine.setSubtitleStyle(subtitleStyle)

        _activeEngine.value = engine
        _currentItem.value = detail
        currentMediaSourceId = selectedSource.id
        currentSourceBitrateBps = srcBitrate
        currentSourceWidth = srcWidth
        currentSourceHeight = srcHeight
        currentSourceFrameRate = SurfaceFrameRateMatcher.resolveSourceFrameRate(detail, selectedSource)
        _selectedBitrate.value = plan.effectiveBitrateOption
        _playbackModeBadge.value = plan.hudBadgeLabel
        activeTranscodeAudioIndex = plan.audioStreamIndex
        activeBurnInSubtitleIndex = plan.burnInSubtitleStreamIndex

        currentSurface?.let { surface ->
            currentSourceFrameRate?.let { fps ->
                frameRateMatcher.applyIfReady(surface, fps)
            }
            if (engine is MpvEngine) {
                engine.attachSurface(surface, surfaceWidth, surfaceHeight)
            } else {
                engine.attachSurface(surface)
            }
        }
        frameRateSyncJob = scope.launch(Dispatchers.Main) {
            engine.state
                .map { it.videoFrameRate }
                .distinctUntilChanged()
                .collect { reportedFps ->
                    val resolved = SurfaceFrameRateMatcher.resolveSourceFrameRate(
                        item = detail,
                        selectedSource = selectedSource,
                        engineReportedFps = reportedFps
                    )
                    if (resolved != null) {
                        currentSourceFrameRate = resolved
                        frameRateMatcher.applyIfReady(currentSurface, resolved)
                    }
                }
        }

        val playSessionId = UUID.randomUUID().toString()
        val useTranscode = plan.useTranscode
        if (useTranscode) {
            activeTranscodeSessionId = playSessionId
            activeDeviceId = session.deviceId
            activeServerUrl = session.serverUrl
            _transcodeAudioTracks.value = TranscodePlanResolver.buildTranscodeAudioTracks(
                source = selectedSource,
                activeAudioStreamIndex = plan.audioStreamIndex
            )
            _burnInSubtitleTracks.value = TranscodePlanResolver.buildGraphicalBurnInTracks(
                source = selectedSource,
                activeBurnInSubtitleIndex = plan.burnInSubtitleStreamIndex
            )
            _activeBurnInTrackId.value = plan.burnInSubtitleStreamIndex?.let {
                TranscodePlanResolver.BURN_IN_SUB_ID_BASE + it
            }
        } else {
            activeTranscodeSessionId = null
            _transcodeAudioTracks.value = emptyList()
            _burnInSubtitleTracks.value = emptyList()
            _activeBurnInTrackId.value = null
        }

        // 字幕通道彻底与视频主拉流解耦：
        // - ExoPlayer 绝不向 MediaItem 挂载 HTTP SubtitleConfiguration，改为由 SubtitleSessionController 后台异步拉取渲染，实现视频秒开；
        // - libmpv 在 MPV_EVENT_FILE_LOADED 后异步执行 sub-add，同样不阻塞首帧。
        val exoAsyncSubs = if (engine is ExoEngine) {
            subtitleController.buildAsyncCatalogForExo(
                serverUrl = session.serverUrl,
                accessToken = session.accessToken,
                detail = detail,
                selectedSource = selectedSource,
                includeEmbeddedTextSubs = useTranscode
            )
        } else {
            emptyList()
        }
        val mpvExternalSubs = if (engine is MpvEngine) {
            subtitleController.buildMpvExternalSubtitles(
                serverUrl = session.serverUrl,
                detail = detail,
                selectedSource = selectedSource,
                includeEmbeddedTextSubs = useTranscode
            )
        } else {
            emptyList()
        }
        val initialExoSubDisabled = useTranscode ||
            plan.burnInSubtitleStreamIndex != null ||
            savedSubtitlePref?.disabled == true ||
            (savedSubtitlePref == null && subtitleLangPref == SubtitleLanguagePreference.OFF)
        subtitleController.stopSession(clearEngineCues = true)
        val streamUrl = if (!useTranscode) {
            apiClient.videoStreamUrl(session.serverUrl, detail.id, selectedSource.id)
        } else {
            val targetBitrateBps = plan.targetBitrateBps
                ?: choice.autoMaxBitrateBps
                ?: 12_000_000
            apiClient.videoTranscodeHlsUrl(
                serverUrl = session.serverUrl,
                itemId = detail.id,
                mediaSourceId = selectedSource.id,
                maxBitrateBps = targetBitrateBps,
                playSessionId = playSessionId,
                deviceId = session.deviceId,
                audioStreamIndex = plan.audioStreamIndex,
                maxWidth = plan.maxWidth,
                maxHeight = plan.maxHeight,
                subtitleStreamIndex = plan.burnInSubtitleStreamIndex,
                subtitleMethod = if (plan.burnInSubtitleStreamIndex != null) "Encode" else null,
                allowVideoStreamCopy = plan.allowVideoStreamCopy
            )
        }
        val playMethod = if (!useTranscode) "DirectPlay" else "Transcode"
        currentStreamStrategy = if (!useTranscode) StreamStrategy.DIRECT_PLAY else StreamStrategy.TRANSCODE_HLS
        val startTicks = (resumeTicks ?: detail.userData?.playbackPositionTicks ?: 0L).coerceAtLeast(0L)
        val startSec = startTicks / TICKS_PER_SECOND
        val headers = if (JellyfinUrls.isSameOrigin(streamUrl, session.serverUrl)) {
            mapOf("X-Emby-Token" to session.accessToken)
        } else {
            emptyMap()
        }

        if (engine is MpvEngine) {
            safetyGuard.markMpvVideoStarting()
        }
        val streamPreloaded = !useTranscode && (directPlayPreloader?.hasCachedHead(streamUrl) == true)
        ttffTracker?.markEngineLoad(
            itemId = detail.id,
            engine = engine.kind,
            strategy = currentStreamStrategy,
            streamPreloaded = streamPreloaded
        )
        firstFrameMetricsJob = scope.launch(Dispatchers.Main.immediate) {
            engine.state.first { it.firstFrameRendered }
            if (_activeEngine.value === engine && _currentItem.value?.id == detail.id) {
                ttffTracker?.markFirstFrameRendered(detail.id)
            }
        }
        audioFocus.requestFocus()
        engine.load(
            PlaybackRequest(
                url = streamUrl,
                startSec = if (startSec > 0.0) startSec else null,
                headers = headers,
                externalSubtitles = mpvExternalSubs,
                mode = PlaybackMode.VIDEO,
                initialSubtitleDisabled = initialExoSubDisabled
            )
        )
        subtitleController.startSession(
            engine = engine,
            detail = detail,
            selectedSource = selectedSource,
            asyncSubtitles = exoAsyncSubs,
            mpvExternalCount = mpvExternalSubs.size,
            savedPreference = savedSubtitlePref,
            languagePreference = subtitleLangPref,
            burnInSubtitleIndex = plan.burnInSubtitleStreamIndex
        )
        startFirstFrameWatchdog(
            detail = detail,
            mediaSourceId = selectedSource.id,
            audioStreamIndex = plan.audioStreamIndex,
            engine = engine,
            tier = currentFallbackTier
        )

        reporter.onStart(
            itemId = detail.id,
            mediaSourceId = selectedSource.id,
            playSessionId = playSessionId,
            playMethod = playMethod,
            positionTicks = startTicks,
            positionProvider = {
                val st = engine.state.value
                (st.positionSec * TICKS_PER_SECOND).toLong() to st.paused
            }
        )

        episodesJob?.cancel()
        if (detail.type.equals("Episode", ignoreCase = true) && !detail.seriesId.isNullOrBlank()) {
            // 若切换至不同剧集，先清空旧季剧集列表，同季连播则保留避免闪烁
            if (episodes.firstOrNull()?.seriesId != detail.seriesId ||
                episodes.firstOrNull()?.seasonId != detail.seasonId
            ) {
                _episodes.value = emptyList()
            }
            val targetItemId = detail.id
            episodesJob = scope.launch {
                try {
                    var items = apiClient.getEpisodes(
                        seriesId = detail.seriesId,
                        userId = session.userId,
                        seasonId = detail.seasonId
                    ).items.orEmpty()
                    if (!detail.seasonId.isNullOrBlank() &&
                        (items.isEmpty() || items.none { it.id == targetItemId })
                    ) {
                        items = apiClient.getEpisodes(
                            seriesId = detail.seriesId,
                            userId = session.userId,
                            seasonId = null
                        ).items.orEmpty()
                    }
                    if (_currentItem.value?.id == targetItemId) {
                        _episodes.value = items
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // 连播剧集列表预拉失败不阻断当前播放
                }
            }
        } else {
            _episodes.value = emptyList()
        }

        return choice
    }

    suspend fun playPrevious(): Boolean {
        val current = _currentItem.value ?: return false
        val currentIdx = episodes.indexOfFirst { it.id == current.id }
        if (currentIdx <= 0) return false

        val prevEp = episodes[currentIdx - 1]
        play(prevEp, resumeTicks = 0L)
        return true
    }

    suspend fun playNext(): Boolean {
        val current = _currentItem.value ?: return false
        val currentIdx = episodes.indexOfFirst { it.id == current.id }
        if (currentIdx < 0 || currentIdx + 1 >= episodes.size) return false

        val nextEp = episodes[currentIdx + 1]
        play(nextEp, resumeTicks = 0L)
        return true
    }

    suspend fun switchBitrate(option: VideoBitrateOption): EngineChoice? {
        playbackSettings.setVideoBitrateOption(option)
        val current = _currentItem.value
        if (current == null) {
            _selectedBitrate.value = option
            return null
        }
        val curPosTicks =
            ((_activeEngine.value?.state?.value?.positionSec ?: 0.0) * TICKS_PER_SECOND).toLong()
                .coerceAtLeast(0L)
        return play(
            item = current,
            mediaSourceId = currentMediaSourceId,
            resumeTicks = curPosTicks,
            bitrateOverride = option,
            audioStreamOverride = activeTranscodeAudioIndex,
            burnInSubtitleOverride = activeBurnInSubtitleIndex ?: if (option.isDirectPlay) -1 else null
        )
    }

    fun togglePause() {
        val engine = _activeEngine.value ?: return
        val nextPaused = !engine.state.value.paused
        if (!nextPaused) {
            audioFocus.requestFocus()
        }
        engine.setPaused(nextPaused)
        val ticks = (engine.state.value.positionSec * TICKS_PER_SECOND).toLong().coerceAtLeast(0L)
        reporter.onProgress(ticks, isPaused = nextPaused)
    }

    fun pause() {
        val engine = _activeEngine.value ?: return
        if (!engine.state.value.paused) {
            engine.setPaused(true)
            val ticks = (engine.state.value.positionSec * TICKS_PER_SECOND).toLong().coerceAtLeast(0L)
            reporter.onProgress(ticks, isPaused = true)
        }
    }

    fun setFastSeekMode(enabled: Boolean) {
        _activeEngine.value?.setFastSeekMode(enabled)
    }

    fun seekTo(positionSec: Double, keyframeOnly: Boolean = false) {
        val engine = _activeEngine.value ?: return
        val safeSec = positionSec.coerceAtLeast(0.0)
        engine.seekAbsolute(safeSec, keyframeOnly = keyframeOnly)
        val ticks = (safeSec * TICKS_PER_SECOND).toLong()
        reporter.onProgress(ticks, isPaused = engine.state.value.paused)
    }

    fun switchAudio(trackId: Int) {
        if (currentStreamStrategy == StreamStrategy.TRANSCODE_HLS &&
            TranscodePlanResolver.isTranscodeAudioTrackId(trackId)
        ) {
            val targetAudioIdx = TranscodePlanResolver.toJellyfinStreamIndexFromAudioTrackId(trackId)
            if (targetAudioIdx == activeTranscodeAudioIndex) return
            val current = _currentItem.value ?: return
            val curPosTicks =
                ((_activeEngine.value?.state?.value?.positionSec ?: 0.0) * TICKS_PER_SECOND).toLong()
                    .coerceAtLeast(0L)
            scope.launch(Dispatchers.Main) {
                try {
                    play(
                        item = current,
                        mediaSourceId = currentMediaSourceId,
                        resumeTicks = curPosTicks,
                        bitrateOverride = lastExplicitBitrateOverride,
                        audioStreamOverride = targetAudioIdx,
                        burnInSubtitleOverride = activeBurnInSubtitleIndex ?: -1
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                }
            }
            return
        }
        _activeEngine.value?.setAudioTrack(trackId)
    }

    fun switchSubtitle(trackId: Int) {
        val engine = _activeEngine.value ?: return
        val combinedTracks = engine.state.value.subtitleTracks +
            subtitleController.asyncTracks.value +
            _burnInSubtitleTracks.value
        val memoryKey = SubtitleTrackMatcher.memoryKey(_currentItem.value)

        if (TranscodePlanResolver.isBurnInSubtitleTrackId(trackId)) {
            val targetBurnIdx = TranscodePlanResolver.toJellyfinStreamIndexFromBurnInTrackId(trackId)
            val prefToSave = if (memoryKey != null && combinedTracks.any { it.id == trackId }) {
                SubtitleTrackMatcher.buildPreferenceFromSelection(trackId, combinedTracks)
            } else {
                null
            }
            subtitleController.stopSession(clearEngineCues = true)
            engine.setSubtitleTrack(-1)
            if (activeBurnInSubtitleIndex == targetBurnIdx) {
                if (memoryKey != null && prefToSave != null) {
                    scope.launch { playbackSettings.saveSubtitleTrackPreference(memoryKey, prefToSave) }
                }
                return
            }
            val current = _currentItem.value ?: return
            val curPosTicks = (engine.state.value.positionSec * TICKS_PER_SECOND).toLong().coerceAtLeast(0L)
            scope.launch(Dispatchers.Main) {
                if (memoryKey != null && prefToSave != null) {
                    playbackSettings.saveSubtitleTrackPreference(memoryKey, prefToSave)
                }
                try {
                    play(
                        item = current,
                        mediaSourceId = currentMediaSourceId,
                        resumeTicks = curPosTicks,
                        bitrateOverride = lastExplicitBitrateOverride,
                        audioStreamOverride = activeTranscodeAudioIndex,
                        burnInSubtitleOverride = targetBurnIdx
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                }
            }
            return
        }

        if (activeBurnInSubtitleIndex != null) {
            val current = _currentItem.value
            val curPosTicks = (engine.state.value.positionSec * TICKS_PER_SECOND).toLong().coerceAtLeast(0L)
            val prefToSave = if (memoryKey != null && (trackId < 0 || combinedTracks.any { it.id == trackId })) {
                SubtitleTrackMatcher.buildPreferenceFromSelection(trackId, combinedTracks)
            } else {
                null
            }
            activeBurnInSubtitleIndex = null
            _activeBurnInTrackId.value = null
            if (current != null) {
                scope.launch(Dispatchers.Main) {
                    if (memoryKey != null && prefToSave != null) {
                        playbackSettings.saveSubtitleTrackPreference(memoryKey, prefToSave)
                    }
                    try {
                        play(
                            item = current,
                            mediaSourceId = currentMediaSourceId,
                            resumeTicks = curPosTicks,
                            bitrateOverride = lastExplicitBitrateOverride,
                            audioStreamOverride = activeTranscodeAudioIndex,
                            burnInSubtitleOverride = -1
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                    }
                }
                return
            }
        }

        val source = _currentItem.value?.mediaSources?.firstOrNull { it.id == currentMediaSourceId }
            ?: _currentItem.value?.mediaSources?.firstOrNull()
        subtitleController.selectTrack(
            trackId = trackId,
            combinedAvailableTracks = combinedTracks,
            syntheticFallbackTracks = buildSyntheticSubtitleTracks(source)
        )
    }

    fun setSpeed(speed: Double) {
        _activeEngine.value?.setSpeed(speed)
    }

    fun setAspectRatioMode(mode: AspectRatioMode) {
        _activeEngine.value?.setAspectRatioMode(mode)
    }

    fun setSubtitleStyle(style: SubtitleStyleConfig) {
        _activeEngine.value?.setSubtitleStyle(style)
    }

    fun setSubtitleScale(scale: Double) {
        _activeEngine.value?.setSubtitleScale(scale)
    }

    fun setSubtitleDelay(delaySec: Double) {
        subtitleController.setDelaySeconds(delaySec)
    }

    fun setSubtitlePos(pos: Int) {
        _activeEngine.value?.setSubtitlePos(pos)
    }

    fun tryFallbackOnError(): Boolean {
        if (fallbackInProgress) return true
        val engine = _activeEngine.value ?: return false
        val detail = _currentItem.value ?: return false
        val sourceId = currentMediaSourceId ?: return false
        val step = PlaybackSafetyGuard.nextFallback(
            currentEngine = engine.kind,
            currentStrategy = currentStreamStrategy,
            currentTier = currentFallbackTier
        )
        if (step == null) {
            scope.launch(Dispatchers.Main) {
                stop()
                _safetyEvents.tryEmit(PlaybackSafetyEvent.SafeAbort(PlaybackSafetyGuard.SAFE_ABORT_MESSAGE))
            }
            return true
        }
        val selectedSource = detail.mediaSources?.firstOrNull { it.id == sourceId }
        val audioIdx = selectedSource?.defaultAudioStreamIndex
        scope.launch(Dispatchers.Main) {
            executeFallbackStep(
                detail = detail,
                mediaSourceId = sourceId,
                audioStreamIndex = audioIdx,
                failingEngine = engine,
                step = step
            )
        }
        return true
    }

    private fun startFirstFrameWatchdog(
        detail: BaseItemDto,
        mediaSourceId: String,
        audioStreamIndex: Int?,
        engine: PlaybackEngine,
        tier: Int
    ) {
        watchdogJob?.cancel()
        watchdogJob = scope.launch(Dispatchers.Main) {
            var activeElapsedMs = 0L
            val tickMs = 250L
            while (isActive) {
                val st = engine.state.value
                if (st.firstFrameRendered) {
                    if (engine is MpvEngine) {
                        safetyGuard.markMpvVideoHealthy()
                    }
                    return@launch
                }
                if (_activeEngine.value !== engine || _currentItem.value?.id != detail.id) {
                    return@launch
                }
                if (!st.paused) {
                    activeElapsedMs += tickMs
                    // 有声音（进度已推进）却无首帧，3.5 秒立即判定黑屏并触发降级；
                    // 直放 6 秒超时，服务端 HLS 转码放宽至 15 秒防止 NAS 冷启动转码被误杀重启
                    val audioOnlyBlackScreen = st.positionSec > 1.5 &&
                        activeElapsedMs >= PlaybackSafetyGuard.AUDIO_ONLY_BLACK_SCREEN_TIMEOUT_MS
                    val firstFrameTimeoutMs = if (currentStreamStrategy == StreamStrategy.TRANSCODE_HLS) {
                        PlaybackSafetyGuard.TRANSCODE_FIRST_FRAME_TIMEOUT_MS
                    } else {
                        PlaybackSafetyGuard.FIRST_FRAME_TIMEOUT_MS
                    }
                    val timedOut = activeElapsedMs >= firstFrameTimeoutMs
                    if (audioOnlyBlackScreen || timedOut) {
                        val step = PlaybackSafetyGuard.nextFallback(
                            currentEngine = engine.kind,
                            currentStrategy = currentStreamStrategy,
                            currentTier = tier
                        )
                        if (step == null) {
                            if (engine is MpvEngine) {
                                safetyGuard.tripMpvCircuitBreaker()
                            }
                            stop()
                            _safetyEvents.tryEmit(
                                PlaybackSafetyEvent.SafeAbort(PlaybackSafetyGuard.SAFE_ABORT_MESSAGE)
                            )
                        } else {
                            executeFallbackStep(
                                detail = detail,
                                mediaSourceId = mediaSourceId,
                                audioStreamIndex = audioStreamIndex,
                                failingEngine = engine,
                                step = step
                            )
                        }
                        return@launch
                    }
                }
                delay(tickMs)
            }
        }
    }

    private suspend fun executeFallbackStep(
        detail: BaseItemDto,
        mediaSourceId: String,
        audioStreamIndex: Int?,
        failingEngine: PlaybackEngine,
        step: PlaybackFallbackStep
    ) {
        if (fallbackInProgress) return
        fallbackInProgress = true
        try {
            watchdogJob?.cancel()
            watchdogJob = null

            val session = authStore.currentSession() ?: authStore.load() ?: return
            stopActiveServerEncodingAsync()
            val resumePosTicks = ((failingEngine.state.value.positionSec * TICKS_PER_SECOND).toLong())
                .coerceAtLeast(detail.userData?.playbackPositionTicks ?: 0L)

            if (failingEngine is MpvEngine) {
                safetyGuard.tripMpvCircuitBreaker()
                // 若 libmpv VO 线程已挂死，必须带超时在后台线程停止/解绑，防止阻塞主线程导致整机 ANR 卡死
                withTimeoutOrNull(1_500L) {
                    withContext(Dispatchers.IO) {
                        try { failingEngine.stop() } catch (_: Throwable) {}
                        try { failingEngine.detachSurface() } catch (_: Throwable) {}
                    }
                }
            } else {
                failingEngine.stop()
                failingEngine.detachSurface()
            }

            val targetEngine: PlaybackEngine = exoEngine
            val audioDecision = audioOutputPolicy.decide()
            val subtitleStyle = playbackSettings.subtitleStyle.first()
            val subtitleLangPref = playbackSettings.subtitleLanguagePreference.first()
            val savedSubtitlePref = SubtitleTrackMatcher.memoryKey(detail)
                ?.let { playbackSettings.getSubtitleTrackPreference(it) }
            exoEngine.setPassthroughEnabled(audioDecision.passthrough.isNotEmpty())
            exoEngine.ensureInitialized(context)
            exoEngine.setSubtitleStyle(subtitleStyle)

            currentFallbackTier = step.nextTier
            currentStreamStrategy = step.streamStrategy
            _activeEngine.value = targetEngine
            currentSurface?.let { surface ->
                targetEngine.attachSurface(surface)
            }
            val fallbackSource = detail.mediaSources?.firstOrNull { it.id == mediaSourceId }
            val burnInSubIdx = fallbackSource?.let { src ->
                TranscodePlanResolver.resolveInitialBurnInSubtitleIndex(
                    source = src,
                    savedPreference = savedSubtitlePref,
                    languagePreference = subtitleLangPref
                )
            }
            val asyncSubs = if (fallbackSource != null) {
                subtitleController.buildAsyncCatalogForExo(
                    serverUrl = session.serverUrl,
                    accessToken = session.accessToken,
                    detail = detail,
                    selectedSource = fallbackSource,
                    includeEmbeddedTextSubs = true
                )
            } else {
                emptyList()
            }
            subtitleController.stopSession(clearEngineCues = true)

            val playSessionId = UUID.randomUUID().toString()
            activeTranscodeSessionId = playSessionId
            activeDeviceId = session.deviceId
            activeServerUrl = session.serverUrl
            activeBurnInSubtitleIndex = burnInSubIdx
            _activeBurnInTrackId.value = burnInSubIdx?.let { TranscodePlanResolver.BURN_IN_SUB_ID_BASE + it }
            _playbackModeBadge.value = if ((step.maxHeight ?: 1080) <= 720) {
                "服务端编码 · 720P"
            } else {
                "服务端编码 · 1080P"
            }
            _transcodeAudioTracks.value = TranscodePlanResolver.buildTranscodeAudioTracks(
                source = fallbackSource,
                activeAudioStreamIndex = audioStreamIndex
            )
            _burnInSubtitleTracks.value = TranscodePlanResolver.buildGraphicalBurnInTracks(
                source = fallbackSource,
                activeBurnInSubtitleIndex = burnInSubIdx
            )
            val streamUrl = apiClient.videoTranscodeHlsUrl(
                serverUrl = session.serverUrl,
                itemId = detail.id,
                mediaSourceId = mediaSourceId,
                maxBitrateBps = step.maxBitrateBps,
                playSessionId = playSessionId,
                deviceId = session.deviceId,
                audioStreamIndex = audioStreamIndex,
                maxWidth = step.maxWidth,
                maxHeight = step.maxHeight,
                subtitleStreamIndex = burnInSubIdx,
                subtitleMethod = if (burnInSubIdx != null) "Encode" else null
            )
            val headers = if (JellyfinUrls.isSameOrigin(streamUrl, session.serverUrl)) {
                mapOf("X-Emby-Token" to session.accessToken)
            } else {
                emptyMap()
            }
            val startSec = resumePosTicks / TICKS_PER_SECOND

            _safetyEvents.tryEmit(PlaybackSafetyEvent.Notice(step.notice))
            audioFocus.requestFocus()
            withContext(Dispatchers.Main) {
                targetEngine.load(
                    PlaybackRequest(
                        url = streamUrl,
                        startSec = if (startSec > 0.0) startSec else null,
                        headers = headers,
                        externalSubtitles = emptyList(),
                        mode = PlaybackMode.VIDEO,
                        initialSubtitleDisabled = true
                    )
                )
                if (fallbackSource != null) {
                    subtitleController.startSession(
                        engine = targetEngine,
                        detail = detail,
                        selectedSource = fallbackSource,
                        asyncSubtitles = asyncSubs,
                        mpvExternalCount = 0,
                        savedPreference = savedSubtitlePref,
                        languagePreference = subtitleLangPref,
                        burnInSubtitleIndex = burnInSubIdx
                    )
                }
            }
            reporter.onStart(
                itemId = detail.id,
                mediaSourceId = mediaSourceId,
                playSessionId = playSessionId,
                playMethod = "Transcode",
                positionTicks = resumePosTicks,
                positionProvider = {
                    val st = targetEngine.state.value
                    (st.positionSec * TICKS_PER_SECOND).toLong() to st.paused
                }
            )
            startFirstFrameWatchdog(
                detail = detail,
                mediaSourceId = mediaSourceId,
                audioStreamIndex = audioStreamIndex,
                engine = targetEngine,
                tier = step.nextTier
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            stop()
            _safetyEvents.tryEmit(PlaybackSafetyEvent.SafeAbort(PlaybackSafetyGuard.SAFE_ABORT_MESSAGE))
        } finally {
            fallbackInProgress = false
        }
    }

    fun markCurrentPlaybackCompleted() {
        val current = _currentItem.value ?: return
        val st = _activeEngine.value?.state?.value
        val currentPosTicks = ((st?.positionSec ?: 0.0) * TICKS_PER_SECOND).toLong()
        val engineDurTicks = ((st?.durationSec ?: 0.0) * TICKS_PER_SECOND).toLong()
        val itemDurTicks = current.runTimeTicks ?: 0L
        val finalTicks = maxOf(currentPosTicks, engineDurTicks, itemDurTicks).coerceAtLeast(0L)
        reporter.onStopped(finalTicks)
        SwrCacheKeys.invalidateForItemPlayback(
            swrCache = swrCache,
            itemId = current.id,
            seriesId = current.seriesId
        )
    }

    fun stop() {
        watchdogJob?.cancel()
        watchdogJob = null
        firstFrameMetricsJob?.cancel()
        firstFrameMetricsJob = null
        frameRateSyncJob?.cancel()
        frameRateSyncJob = null
        ttffTracker?.cancel()
        frameRateMatcher.reset(currentSurface)
        currentSourceFrameRate = null
        subtitleController.stopSession(clearEngineCues = true)
        fallbackInProgress = false
        currentFallbackTier = 0
        safetyGuard.markMpvVideoHealthy()
        stopActiveServerEncodingAsync()
        audioFocus.abandonFocus()
        episodesJob?.cancel()
        episodesJob = null
        val engine = _activeEngine.value
        val activeItem = _currentItem.value
        val posTicks = ((engine?.state?.value?.positionSec ?: 0.0) * TICKS_PER_SECOND).toLong()
        reporter.onStopped(posTicks)
        if (activeItem != null) {
            // 退出播放后按 itemId/seriesId 精确失效详情并标脏首页/列表，避免全局 clear 误伤无关缓存
            SwrCacheKeys.invalidateForItemPlayback(
                swrCache = swrCache,
                itemId = activeItem.id,
                seriesId = activeItem.seriesId
            )
        }
        engine?.stop()
        engine?.detachSurface()
        _activeEngine.value = null
        _currentItem.value = null
        currentMediaSourceId = null
        currentSourceBitrateBps = null
        currentSourceWidth = null
        currentSourceHeight = null
        activeTranscodeAudioIndex = null
        activeBurnInSubtitleIndex = null
        lastExplicitBitrateOverride = null
        _playbackModeBadge.value = ""
        _transcodeAudioTracks.value = emptyList()
        _burnInSubtitleTracks.value = emptyList()
        _activeBurnInTrackId.value = null
        _episodes.value = emptyList()
    }

    private fun stopActiveServerEncodingAsync() {
        val sessionId = activeTranscodeSessionId ?: return
        val devId = activeDeviceId ?: return
        val srvUrl = activeServerUrl
        activeTranscodeSessionId = null
        scope.launch {
            try {
                apiClient.stopActiveEncodings(
                    deviceId = devId,
                    playSessionId = sessionId,
                    serverUrlOverride = srvUrl
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
            }
        }
    }

    companion object {
        const val TICKS_PER_SECOND = 10_000_000.0

        private val DELIVERABLE_TEXT_SUBTITLE_CODECS = setOf(
            "srt", "subrip", "ass", "ssa", "vtt", "webvtt",
            "mov_text", "tx3g", "ttml", "dfxp", "sami", "smi", "sub"
        )

        private val BITMAP_SUBTITLE_CODECS = setOf(
            "pgssub", "hdmv_pgs_subtitle", "pgs",
            "dvdsub", "vobsub", "dvbsub", "dvb_subtitle", "xsub"
        )

        internal fun isDeliverableTextSubtitleCodec(codec: String?): Boolean {
            return codec?.lowercase()?.trim() in DELIVERABLE_TEXT_SUBTITLE_CODECS
        }

        internal fun isBitmapSubtitleCodec(codec: String?): Boolean {
            return codec?.lowercase()?.trim() in BITMAP_SUBTITLE_CODECS
        }

        internal fun mapSubtitleExt(codec: String?): String = when (codec?.lowercase()?.trim()) {
            "subrip", "srt" -> "srt"
            "ass" -> "ass"
            "ssa" -> "ssa"
            "webvtt", "vtt" -> "vtt"
            "mov_text", "tx3g", "ttml", "dfxp", "sami", "smi", "sub" -> "vtt"
            null, "" -> "srt"
            else -> "vtt"
        }

        internal fun buildSyntheticSubtitleTracks(source: MediaSourceInfo?): List<EngineTrack> {
            val streams = source?.mediaStreams.orEmpty()
            val defaultIdx = source?.defaultSubtitleStreamIndex
            return streams
                .filter { it.type.equals("Subtitle", ignoreCase = true) }
                .mapNotNull { stream ->
                    val index = stream.index ?: return@mapNotNull null
                    EngineTrack(
                        id = index,
                        type = "sub",
                        title = stream.displayTitle?.takeIf { it.isNotBlank() } ?: stream.title ?: stream.codec,
                        lang = stream.language,
                        external = stream.isExternal == true,
                        selected = (defaultIdx != null && index == defaultIdx) || stream.isDefault == true
                    )
                }
        }

        /**
         * 服务端 HLS 转码场景下：若用户偏好或默认应启用的字幕是图形字幕（PGS/VobSub/DVBSub），
         * 无法作为外挂文本轨下发，因此返回其 streamIndex 交由服务端硬烧录，防止转码后完全无字幕。
         */
        internal fun selectBitmapBurnInSubtitleIndex(
            selectedSource: MediaSourceInfo,
            savedPreference: SubtitleTrackPreference?,
            languagePreference: SubtitleLanguagePreference
        ): Int? {
            if (savedPreference?.disabled == true) return null
            if (savedPreference == null && languagePreference == SubtitleLanguagePreference.OFF) return null

            val subtitleStreams = selectedSource.mediaStreams.orEmpty()
                .filter { it.type.equals("Subtitle", ignoreCase = true) && it.index != null }
            if (subtitleStreams.none { isBitmapSubtitleCodec(it.codec) }) return null

            val syntheticTracks = buildSyntheticSubtitleTracks(selectedSource)
            val bestIdx = SubtitleTrackMatcher.selectBestTrack(
                tracks = syntheticTracks,
                savedPreference = savedPreference,
                languagePreference = languagePreference,
                mediaStreams = selectedSource.mediaStreams.orEmpty(),
                mediaDefaultStreamIndex = selectedSource.defaultSubtitleStreamIndex,
                awaitingExternalSubtitles = false
            ) ?: return null
            if (bestIdx < 0) return null

            val chosen = subtitleStreams.firstOrNull { it.index == bestIdx } ?: return null
            return if (isBitmapSubtitleCodec(chosen.codec)) chosen.index else null
        }
    }
}
