package com.jmgo.jellylite.player.video

import android.content.Context
import android.view.Surface
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.cache.SwrCache
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.JellyfinUrls
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.settings.PlaybackSettings
import com.jmgo.jellylite.core.settings.VideoBitrateOption
import com.jmgo.jellylite.player.PlaybackCoordinator
import android.media.AudioAttributes
import com.jmgo.jellylite.player.audio.AudioFocusController
import com.jmgo.jellylite.player.audio.AudioOutputPolicy
import com.jmgo.jellylite.player.engine.AspectRatioMode
import com.jmgo.jellylite.player.engine.EngineChoice
import com.jmgo.jellylite.player.engine.EngineKind
import com.jmgo.jellylite.player.engine.ExternalSubtitle
import com.jmgo.jellylite.player.engine.PlaybackEngine
import com.jmgo.jellylite.player.engine.PlaybackMode
import com.jmgo.jellylite.player.engine.PlaybackRequest
import com.jmgo.jellylite.player.engine.StreamStrategy
import com.jmgo.jellylite.player.exo.ExoEngine
import com.jmgo.jellylite.player.mpv.MpvEngine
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    private val swrCache: SwrCache<String, Any>,
    private val scope: CoroutineScope
) {

    private var currentSurface: Surface? = null
    private var surfaceWidth: Int = 0
    private var surfaceHeight: Int = 0
    private var episodesJob: Job? = null
    private var watchdogJob: Job? = null
    private var currentFallbackTier: Int = 0
    private var currentStreamStrategy: StreamStrategy = StreamStrategy.DIRECT_PLAY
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

    private val _selectedBitrate = MutableStateFlow(VideoBitrateOption.ORIGINAL)
    val selectedBitrate: StateFlow<VideoBitrateOption> = _selectedBitrate.asStateFlow()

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
        currentSurface = null
        _activeEngine.value?.detachSurface()
    }

    suspend fun play(
        item: BaseItemDto,
        mediaSourceId: String? = null,
        resumeTicks: Long? = null,
        bitrateOverride: VideoBitrateOption? = null
    ): EngineChoice {
        watchdogJob?.cancel()
        watchdogJob = null
        currentFallbackTier = 0
        fallbackInProgress = false
        val session = authStore.currentSession() ?: authStore.load()
            ?: throw IllegalStateException("未登录，无法起播视频")

        // 若正在播放上一集（如播放页弹窗选集直跳或切换码率），先补报 Stopped 并刷新缓存
        if (_currentItem.value != null) {
            val prevPosTicks =
                ((_activeEngine.value?.state?.value?.positionSec ?: 0.0) * TICKS_PER_SECOND).toLong()
            reporter.onStopped(prevPosTicks)
            swrCache.clear()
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

        val requestedBitrate = bitrateOverride ?: playbackSettings.videoBitrateOption.first()
        val srcBitrate = selectedSource.bitrate
        val effectiveBitrate = if (
            requestedBitrate.maxBitrateBps != null &&
            srcBitrate != null &&
            srcBitrate > 0 &&
            requestedBitrate.maxBitrateBps >= srcBitrate
        ) {
            VideoBitrateOption.ORIGINAL
        } else {
            requestedBitrate
        }

        coordinator.prepareForVideo()

        val choice = if (effectiveBitrate.isDirectPlay) {
            engineSelector.select(detail, selectedSource)
        } else {
            engineSelector.selectForTranscode()
        }
        val previous = _activeEngine.value
        if (previous != null && previous !== choice.engine) {
            previous.stop()
            previous.detachSurface()
        }

        val audioDecision = audioOutputPolicy.decide()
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

        _activeEngine.value = engine
        _currentItem.value = detail
        currentMediaSourceId = selectedSource.id
        currentSourceBitrateBps = srcBitrate
        _selectedBitrate.value = effectiveBitrate

        currentSurface?.let { surface ->
            if (engine is MpvEngine) {
                engine.attachSurface(surface, surfaceWidth, surfaceHeight)
            } else {
                engine.attachSurface(surface)
            }
        }

        val externalSubs = selectedSource.mediaStreams.orEmpty()
            .filter { it.type.equals("Subtitle", ignoreCase = true) && it.isExternal == true }
            .mapNotNull { stream ->
                val idx = stream.index ?: return@mapNotNull null
                val delivery = stream.deliveryUrl?.takeIf { it.isNotBlank() }
                val subUrl = if (delivery != null) {
                    JellyfinUrls.resolveServerRelativeUrl(session.serverUrl, delivery)
                } else {
                    val ext = mapSubtitleExt(stream.codec)
                    apiClient.subtitleUrl(session.serverUrl, detail.id, selectedSource.id, idx, ext)
                }
                ExternalSubtitle(
                    url = subUrl,
                    title = stream.displayTitle,
                    lang = stream.language,
                    codec = stream.codec
                )
            }

        val playSessionId = UUID.randomUUID().toString()
        val useTranscode = !effectiveBitrate.isDirectPlay ||
            choice.streamStrategy == StreamStrategy.TRANSCODE_HLS
        val streamUrl = if (!useTranscode) {
            apiClient.videoStreamUrl(session.serverUrl, detail.id, selectedSource.id)
        } else {
            val targetBitrateBps = effectiveBitrate.maxBitrateBps
                ?: choice.autoMaxBitrateBps
                ?: 16_000_000
            apiClient.videoTranscodeHlsUrl(
                serverUrl = session.serverUrl,
                itemId = detail.id,
                mediaSourceId = selectedSource.id,
                maxBitrateBps = targetBitrateBps,
                playSessionId = playSessionId,
                deviceId = session.deviceId,
                audioStreamIndex = selectedSource.defaultAudioStreamIndex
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
        audioFocus.requestFocus()
        engine.load(
            PlaybackRequest(
                url = streamUrl,
                startSec = if (startSec > 0.0) startSec else null,
                headers = headers,
                externalSubtitles = externalSubs,
                mode = PlaybackMode.VIDEO
            )
        )
        startFirstFrameWatchdog(
            detail = detail,
            mediaSourceId = selectedSource.id,
            audioStreamIndex = selectedSource.defaultAudioStreamIndex,
            externalSubs = externalSubs,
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
            bitrateOverride = option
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

    fun seekTo(positionSec: Double) {
        val engine = _activeEngine.value ?: return
        val safeSec = positionSec.coerceAtLeast(0.0)
        engine.seekAbsolute(safeSec)
        val ticks = (safeSec * TICKS_PER_SECOND).toLong()
        reporter.onProgress(ticks, isPaused = engine.state.value.paused)
    }

    fun switchAudio(trackId: Int) {
        _activeEngine.value?.setAudioTrack(trackId)
    }

    fun switchSubtitle(trackId: Int) {
        _activeEngine.value?.setSubtitleTrack(trackId)
    }

    fun setSpeed(speed: Double) {
        _activeEngine.value?.setSpeed(speed)
    }

    fun setAspectRatioMode(mode: AspectRatioMode) {
        _activeEngine.value?.setAspectRatioMode(mode)
    }

    fun setSubtitleScale(scale: Double) {
        _activeEngine.value?.setSubtitleScale(scale)
    }

    fun setSubtitleDelay(delaySec: Double) {
        _activeEngine.value?.setSubtitleDelay(delaySec)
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
                externalSubs = emptyList(),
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
        externalSubs: List<ExternalSubtitle>,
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
                    // 有声音（进度已推进）却无首帧，3.5 秒立即判定黑屏并触发降级；否则 6 秒超时触发降级
                    val audioOnlyBlackScreen = st.positionSec > 1.5 &&
                        activeElapsedMs >= PlaybackSafetyGuard.AUDIO_ONLY_BLACK_SCREEN_TIMEOUT_MS
                    val timedOut = activeElapsedMs >= PlaybackSafetyGuard.FIRST_FRAME_TIMEOUT_MS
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
                                externalSubs = externalSubs,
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
        externalSubs: List<ExternalSubtitle>,
        failingEngine: PlaybackEngine,
        step: PlaybackFallbackStep
    ) {
        if (fallbackInProgress) return
        fallbackInProgress = true
        try {
            watchdogJob?.cancel()
            watchdogJob = null

            val session = authStore.currentSession() ?: authStore.load() ?: return
            val resumePosTicks = ((failingEngine.state.value.positionSec * TICKS_PER_SECOND).toLong())
                .coerceAtLeast(detail.userData?.playbackPositionTicks ?: 0L)

            if (failingEngine is MpvEngine) {
                safetyGuard.tripMpvCircuitBreaker()
            }
            failingEngine.stop()
            failingEngine.detachSurface()

            val targetEngine: PlaybackEngine = exoEngine
            val audioDecision = audioOutputPolicy.decide()
            exoEngine.setPassthroughEnabled(audioDecision.passthrough.isNotEmpty())
            exoEngine.ensureInitialized(context)

            currentFallbackTier = step.nextTier
            currentStreamStrategy = step.streamStrategy
            _activeEngine.value = targetEngine
            currentSurface?.let { surface ->
                targetEngine.attachSurface(surface)
            }

            val playSessionId = UUID.randomUUID().toString()
            val streamUrl = apiClient.videoTranscodeHlsUrl(
                serverUrl = session.serverUrl,
                itemId = detail.id,
                mediaSourceId = mediaSourceId,
                maxBitrateBps = step.maxBitrateBps,
                playSessionId = playSessionId,
                deviceId = session.deviceId,
                audioStreamIndex = audioStreamIndex,
                maxWidth = step.maxWidth,
                maxHeight = step.maxHeight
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
                        externalSubtitles = externalSubs,
                        mode = PlaybackMode.VIDEO
                    )
                )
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
                externalSubs = externalSubs,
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
        swrCache.clear()
    }

    fun stop() {
        watchdogJob?.cancel()
        watchdogJob = null
        fallbackInProgress = false
        currentFallbackTier = 0
        safetyGuard.markMpvVideoHealthy()
        audioFocus.abandonFocus()
        episodesJob?.cancel()
        episodesJob = null
        val engine = _activeEngine.value
        val hadActiveItem = _currentItem.value != null
        val posTicks = ((engine?.state?.value?.positionSec ?: 0.0) * TICKS_PER_SECOND).toLong()
        reporter.onStopped(posTicks)
        if (hadActiveItem) {
            // 退出播放后失效首页与媒体库缓存，使「继续观看」「下一集」与已看角标立即刷新
            swrCache.clear()
        }
        engine?.stop()
        engine?.detachSurface()
        _activeEngine.value = null
        _currentItem.value = null
        currentMediaSourceId = null
        currentSourceBitrateBps = null
        _episodes.value = emptyList()
    }

    private fun mapSubtitleExt(codec: String?): String = when (codec?.lowercase()) {
        "subrip" -> "srt"
        "webvtt" -> "vtt"
        null, "" -> "srt"
        else -> codec.lowercase()
    }

    companion object {
        const val TICKS_PER_SECOND = 10_000_000.0
    }
}
