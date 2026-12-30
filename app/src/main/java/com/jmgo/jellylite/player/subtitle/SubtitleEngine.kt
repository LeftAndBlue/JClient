package com.jmgo.jellylite.player.subtitle

import android.util.Log
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.JellyfinUrls
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaSourceInfo
import com.jmgo.jellylite.core.settings.PlaybackSettings
import com.jmgo.jellylite.core.settings.SubtitleLanguagePreference
import com.jmgo.jellylite.core.settings.SubtitleTrackPreference
import com.jmgo.jellylite.player.engine.EngineEvent
import com.jmgo.jellylite.player.engine.EngineKind
import com.jmgo.jellylite.player.engine.EngineTrack
import com.jmgo.jellylite.player.engine.ExternalSubtitle
import com.jmgo.jellylite.player.engine.PlaybackEngine
import com.jmgo.jellylite.player.exo.ExoEngine
import com.jmgo.jellylite.player.mpv.MpvEngine
import com.jmgo.jellylite.player.video.TranscodePlanResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 独立字幕总控器（主流解耦架构）：
 * - 对 ExoPlayer 彻底剥离 `MediaItem.SubtitleConfiguration` / `MergingMediaSource`，
 *   所有外挂侧车与服务端提取文本字幕均在后台协程异步下载解析、本地二分时间轴驱动渲染，实现**零阻塞视频秒开**；
 * - 统一管理内嵌轨、异步 HTTP 轨、图形烧录轨与 libmpv 轨道的自动选轨、剧集记忆与样式/延迟实时同步；
 * - 为 ExoPlayer 异步字幕补齐时间偏移（`sub-delay`）调节能力。
 */
class SubtitleSessionController(
    private val apiClient: JellyfinApiClient,
    private val subtitleRepository: SubtitleRepository,
    private val playbackSettings: PlaybackSettings,
    private val scope: CoroutineScope
) {

    private var activeEngine: PlaybackEngine? = null
    private var activeItem: BaseItemDto? = null
    private var activeSource: MediaSourceInfo? = null
    private var activeBurnInSubtitleIndex: Int? = null
    private var asyncCatalog: List<AsyncSubtitleTrack> = emptyList()
    private var activeDocument: ParsedSubtitleDocument? = null
    private var lastRenderedParsedCues: List<ParsedSubtitleCue> = emptyList()
    private var delayMs: Long = 0L

    private var styleSyncJob: Job? = null
    private var trackSyncJob: Job? = null
    private var asyncDownloadJob: Job? = null
    private var timelineTickJob: Job? = null

    @Volatile
    private var userOverrodeForCurrentLoad: Boolean = false
    @Volatile
    private var activeSavedPref: SubtitleTrackPreference? = null
    @Volatile
    private var lastAutoAppliedTrackId: Int = Int.MIN_VALUE
    @Volatile
    private var autoApplyAttempts: Int = 0

    private val _asyncTracks = MutableStateFlow<List<EngineTrack>>(emptyList())
    val asyncTracks: StateFlow<List<EngineTrack>> = _asyncTracks.asStateFlow()

    private val _activeAsyncTrackId = MutableStateFlow<Int?>(null)
    val activeAsyncTrackId: StateFlow<Int?> = _activeAsyncTrackId.asStateFlow()

    private val _loadState = MutableStateFlow<SubtitleLoadState>(SubtitleLoadState.Idle)
    val loadState: StateFlow<SubtitleLoadState> = _loadState.asStateFlow()

    /**
     * 为单次播放构建异步 HTTP 字幕目录（仅 ExoPlayer 使用，不传入 MediaItem，彻底消除起播阻塞）。
     */
    fun buildAsyncCatalogForExo(
        serverUrl: String,
        accessToken: String,
        detail: BaseItemDto,
        selectedSource: MediaSourceInfo,
        includeEmbeddedTextSubs: Boolean
    ): List<AsyncSubtitleTrack> {
        val candidateStreams = selectedSource.mediaStreams.orEmpty()
            .filter { stream ->
                if (!stream.type.equals("Subtitle", ignoreCase = true)) return@filter false
                if (stream.isExternal == true) {
                    return@filter TranscodePlanResolver.isDeliverableTextSubtitle(stream.codec) ||
                        stream.codec.isNullOrBlank()
                }
                includeEmbeddedTextSubs && TranscodePlanResolver.isDeliverableTextSubtitle(stream.codec)
            }
            .filter { it.index != null }

        return candidateStreams.mapNotNull { stream ->
            val idx = stream.index ?: return@mapNotNull null
            val targetExt = TranscodePlanResolver.preferredSubtitleExtension(stream.codec, EngineKind.EXO)
            val subUrl = apiClient.subtitleUrl(serverUrl, detail.id, selectedSource.id, idx, targetExt)
            val headers = if (JellyfinUrls.isSameOrigin(subUrl, serverUrl)) {
                mapOf("X-Emby-Token" to accessToken)
            } else {
                emptyMap()
            }
            AsyncSubtitleTrack(
                trackId = SubtitleTrackIdRanges.toAsyncTrackId(idx),
                streamIndex = idx,
                url = subUrl,
                title = stream.displayTitle?.takeIf { it.isNotBlank() } ?: stream.title,
                lang = stream.language,
                codec = targetExt,
                isExternalFile = stream.isExternal == true,
                headers = headers
            )
        }
    }

    /**
     * 为 libmpv 构造外挂字幕列表（mpv 本身在 MPV_EVENT_FILE_LOADED 后通过 sub-add 异步挂载，不阻塞起播）。
     */
    fun buildMpvExternalSubtitles(
        serverUrl: String,
        detail: BaseItemDto,
        selectedSource: MediaSourceInfo,
        includeEmbeddedTextSubs: Boolean
    ): List<ExternalSubtitle> {
        return selectedSource.mediaStreams.orEmpty()
            .filter { stream ->
                if (!stream.type.equals("Subtitle", ignoreCase = true)) return@filter false
                if (stream.isExternal == true) {
                    return@filter TranscodePlanResolver.isDeliverableTextSubtitle(stream.codec) ||
                        stream.codec.isNullOrBlank()
                }
                includeEmbeddedTextSubs && TranscodePlanResolver.isDeliverableTextSubtitle(stream.codec)
            }
            .mapNotNull { stream ->
                val idx = stream.index ?: return@mapNotNull null
                val delivery = stream.deliveryUrl?.takeIf { it.isNotBlank() }
                val targetExt = TranscodePlanResolver.preferredSubtitleExtension(stream.codec, EngineKind.MPV)
                val subUrl = if (delivery != null) {
                    JellyfinUrls.resolveServerRelativeUrl(serverUrl, delivery)
                } else {
                    apiClient.subtitleUrl(serverUrl, detail.id, selectedSource.id, idx, targetExt)
                }
                val effectiveCodec = if (delivery != null) stream.codec else targetExt
                ExternalSubtitle(
                    url = subUrl,
                    title = stream.displayTitle?.takeIf { it.isNotBlank() } ?: stream.title,
                    lang = stream.language,
                    codec = effectiveCodec
                )
            }
    }

    /**
     * 启动本次播放的字幕同步会话：样式实时同步 + 轨道自动匹配 + 异步字幕非阻塞加载。
     */
    fun startSession(
        engine: PlaybackEngine,
        detail: BaseItemDto,
        selectedSource: MediaSourceInfo,
        asyncSubtitles: List<AsyncSubtitleTrack>,
        mpvExternalCount: Int,
        savedPreference: SubtitleTrackPreference?,
        languagePreference: SubtitleLanguagePreference,
        burnInSubtitleIndex: Int?
    ) {
        stopSession(clearEngineCues = false)
        activeEngine = engine
        activeItem = detail
        activeSource = selectedSource
        activeBurnInSubtitleIndex = burnInSubtitleIndex
        asyncCatalog = asyncSubtitles
        activeSavedPref = savedPreference
        userOverrodeForCurrentLoad = false
        lastAutoAppliedTrackId = Int.MIN_VALUE
        autoApplyAttempts = 0
        publishAsyncTrackList(selectedTrackId = null)

        styleSyncJob = scope.launch(Dispatchers.Main) {
            playbackSettings.subtitleStyle.distinctUntilChanged().collect { style ->
                if (activeEngine === engine) {
                    engine.setSubtitleStyle(style)
                }
            }
        }

        // 若 ExoPlayer 处于服务端转码且已有异步字幕目录，无需等引擎上报空轨道，立即在后台匹配并拉取最佳字幕
        if (engine is ExoEngine && asyncCatalog.isNotEmpty()) {
            applyAutoSelection(
                engine = engine,
                engineTracks = engine.state.value.subtitleTracks,
                languagePreference = languagePreference,
                awaitingExternal = false
            )
        }

        val expectAsyncExternalOnMpv = engine is MpvEngine && mpvExternalCount > 0
        var mpvFileLoaded = !expectAsyncExternalOnMpv

        trackSyncJob = scope.launch(Dispatchers.Main) {
            if (expectAsyncExternalOnMpv) {
                launch {
                    engine.events.collect { evt ->
                        if (evt is EngineEvent.FileLoaded) {
                            mpvFileLoaded = true
                            applyAutoSelection(
                                engine = engine,
                                engineTracks = engine.state.value.subtitleTracks,
                                languagePreference = languagePreference,
                                awaitingExternal = false
                            )
                        }
                    }
                }
            }

            engine.state
                .map { it.subtitleTracks }
                .distinctUntilChanged()
                .collect { tracks ->
                    val awaitingExternal = expectAsyncExternalOnMpv &&
                        !mpvFileLoaded &&
                        tracks.count { it.external } < mpvExternalCount
                    applyAutoSelection(
                        engine = engine,
                        engineTracks = tracks,
                        languagePreference = languagePreference,
                        awaitingExternal = awaitingExternal
                    )
                }
        }
    }

    /**
     * 切换普通字幕轨（关闭 / 异步 HTTP 轨 / 内嵌轨），并持久化剧集偏好。
     * 返回 true 表示已处理；图形烧录轨由调用方触发转码重载。
     */
    fun selectTrack(
        trackId: Int,
        combinedAvailableTracks: List<EngineTrack>,
        syntheticFallbackTracks: List<EngineTrack>
    ): Boolean {
        val engine = activeEngine ?: return false
        val memoryKey = SubtitleTrackMatcher.memoryKey(activeItem)

        if (trackId >= 0 && combinedAvailableTracks.none { it.id == trackId }) {
            // 引擎字幕轨尚未就绪前点击了占位轨：同步更新内存偏好与持久化记录，待就绪即生效
            if (syntheticFallbackTracks.any { it.id == trackId }) {
                val pref = SubtitleTrackMatcher.buildPreferenceFromSelection(trackId, syntheticFallbackTracks)
                activeSavedPref = pref
                lastAutoAppliedTrackId = Int.MIN_VALUE
                autoApplyAttempts = 0
                if (memoryKey != null) {
                    scope.launch { playbackSettings.saveSubtitleTrackPreference(memoryKey, pref) }
                }
            }
            return true
        }

        userOverrodeForCurrentLoad = true
        if (memoryKey != null && (trackId < 0 || combinedAvailableTracks.any { it.id == trackId })) {
            val pref = SubtitleTrackMatcher.buildPreferenceFromSelection(trackId, combinedAvailableTracks)
            activeSavedPref = pref
            scope.launch { playbackSettings.saveSubtitleTrackPreference(memoryKey, pref) }
        }

        applyTrackInternal(engine, trackId)
        return true
    }

    fun setDelaySeconds(delaySec: Double) {
        val clamped = delaySec.coerceIn(-30.0, 30.0)
        delayMs = (clamped * 1000.0).toLong()
        val engine = activeEngine
        if (engine is MpvEngine) {
            engine.setSubtitleDelay(clamped)
        } else if (engine is ExoEngine && _activeAsyncTrackId.value != null) {
            refreshAsyncCueFrameNow(engine)
        }
    }

    fun hasActiveAsyncSubtitle(): Boolean = _activeAsyncTrackId.value != null

    fun stopSession(clearEngineCues: Boolean = true) {
        styleSyncJob?.cancel()
        styleSyncJob = null
        trackSyncJob?.cancel()
        trackSyncJob = null
        cancelAsyncRendering(clearEngineCues)
        activeEngine = null
        activeItem = null
        activeSource = null
        activeBurnInSubtitleIndex = null
        asyncCatalog = emptyList()
        userOverrodeForCurrentLoad = false
        activeSavedPref = null
        lastAutoAppliedTrackId = Int.MIN_VALUE
        autoApplyAttempts = 0
        _asyncTracks.value = emptyList()
        _activeAsyncTrackId.value = null
        _loadState.value = SubtitleLoadState.Idle
    }

    private fun applyAutoSelection(
        engine: PlaybackEngine,
        engineTracks: List<EngineTrack>,
        languagePreference: SubtitleLanguagePreference,
        awaitingExternal: Boolean
    ) {
        if (userOverrodeForCurrentLoad || activeEngine !== engine) return
        if (activeBurnInSubtitleIndex != null) {
            cancelAsyncRendering(clearEngineCues = true)
            if (engineTracks.any { it.selected }) {
                engine.setSubtitleTrack(-1)
            }
            return
        }

        val candidateTracks = buildCombinedCandidateTracks(engineTracks)
        if (candidateTracks.isEmpty()) return

        val source = activeSource
        val targetId = SubtitleTrackMatcher.selectBestTrack(
            tracks = candidateTracks,
            savedPreference = activeSavedPref,
            languagePreference = languagePreference,
            mediaStreams = source?.mediaStreams.orEmpty(),
            mediaDefaultStreamIndex = source?.defaultSubtitleStreamIndex,
            awaitingExternalSubtitles = awaitingExternal
        ) ?: return

        val currentSelectedId = _activeAsyncTrackId.value
            ?: engineTracks.firstOrNull { it.selected }?.id
            ?: -1

        if (targetId != currentSelectedId) {
            if (targetId == lastAutoAppliedTrackId) {
                if (autoApplyAttempts >= 2) return
                autoApplyAttempts++
            } else {
                lastAutoAppliedTrackId = targetId
                autoApplyAttempts = 1
            }
            applyTrackInternal(engine, targetId)
        }
    }

    private fun buildCombinedCandidateTracks(engineTracks: List<EngineTrack>): List<EngineTrack> {
        if (asyncCatalog.isEmpty()) return engineTracks
        val selectedAsync = _activeAsyncTrackId.value
        val asyncAsEngine = asyncCatalog.map { it.toEngineTrack(selected = it.trackId == selectedAsync) }
        return engineTracks + asyncAsEngine
    }

    private fun applyTrackInternal(engine: PlaybackEngine, trackId: Int) {
        if (trackId < 0) {
            cancelAsyncRendering(clearEngineCues = true)
            (engine as? ExoEngine)?.setExternalSubtitleOverrideActive(false)
            engine.setSubtitleTrack(-1)
            publishAsyncTrackList(selectedTrackId = null)
            return
        }

        val asyncTrack = asyncCatalog.firstOrNull { it.trackId == trackId }
        if (asyncTrack != null && engine is ExoEngine) {
            activateAsyncTrack(engine, asyncTrack)
            return
        }

        // 切换到引擎原生内嵌字幕轨（Direct Play MKV 零延迟内嵌或 libmpv 轨道）
        cancelAsyncRendering(clearEngineCues = false)
        (engine as? ExoEngine)?.setExternalSubtitleOverrideActive(false)
        publishAsyncTrackList(selectedTrackId = null)
        engine.setSubtitleTrack(trackId)
    }

    private fun activateAsyncTrack(engine: ExoEngine, track: AsyncSubtitleTrack) {
        asyncDownloadJob?.cancel()
        timelineTickJob?.cancel()
        activeDocument = null
        lastRenderedParsedCues = emptyList()

        // 关闭 ExoPlayer 原生文本轨并接管 SubtitleView，避免双轨重叠
        engine.setSubtitleTrack(-1)
        engine.setExternalSubtitleOverrideActive(true)
        engine.renderExternalCues(emptyList())
        _activeAsyncTrackId.value = track.trackId
        publishAsyncTrackList(selectedTrackId = track.trackId)

        val cached = subtitleRepository.getCached(track.url)
        if (cached != null) {
            activeDocument = cached
            _loadState.value = SubtitleLoadState.Ready(track.trackId, cached.cues.size)
            startTimelineLoop(engine)
            return
        }

        _loadState.value = SubtitleLoadState.Loading(track.trackId)
        asyncDownloadJob = scope.launch(Dispatchers.Main) {
            try {
                val doc = subtitleRepository.load(
                    url = track.url,
                    formatHint = track.codec,
                    headers = track.headers
                )
                if (activeEngine !== engine || _activeAsyncTrackId.value != track.trackId) return@launch
                activeDocument = doc
                _loadState.value = SubtitleLoadState.Ready(track.trackId, doc.cues.size)
                startTimelineLoop(engine)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "异步字幕加载失败 (${track.title ?: track.streamIndex}): ${t.message}")
                if (activeEngine === engine && _activeAsyncTrackId.value == track.trackId) {
                    _loadState.value = SubtitleLoadState.Error(track.trackId, t.message ?: "字幕加载失败")
                }
            }
        }
    }

    private fun startTimelineLoop(engine: ExoEngine) {
        timelineTickJob?.cancel()
        refreshAsyncCueFrameNow(engine)
        timelineTickJob = scope.launch(Dispatchers.Main) {
            while (isActive && activeEngine === engine && _activeAsyncTrackId.value != null) {
                refreshAsyncCueFrameNow(engine)
                delay(TIMELINE_POLL_MS)
            }
        }
    }

    private fun refreshAsyncCueFrameNow(engine: ExoEngine) {
        val doc = activeDocument ?: return
        val rawPosMs = engine.currentPositionMs()
        val effectivePosMs = (rawPosMs - delayMs).coerceAtLeast(0L)
        val active = doc.activeCuesAt(effectivePosMs)
        if (active != lastRenderedParsedCues) {
            lastRenderedParsedCues = active
            engine.renderExternalCues(SubtitleCueNormalizer.fromParsedCues(active))
        }
    }

    private fun cancelAsyncRendering(clearEngineCues: Boolean) {
        asyncDownloadJob?.cancel()
        asyncDownloadJob = null
        timelineTickJob?.cancel()
        timelineTickJob = null
        activeDocument = null
        lastRenderedParsedCues = emptyList()
        _activeAsyncTrackId.value = null
        _loadState.value = SubtitleLoadState.Idle
        if (clearEngineCues) {
            (activeEngine as? ExoEngine)?.renderExternalCues(emptyList())
        }
    }

    private fun publishAsyncTrackList(selectedTrackId: Int?) {
        _asyncTracks.value = asyncCatalog.map { track ->
            track.toEngineTrack(selected = track.trackId == selectedTrackId)
        }
    }

    companion object {
        private const val TAG = "SubtitleSessionCtrl"
        private const val TIMELINE_POLL_MS = 100L
    }
}
