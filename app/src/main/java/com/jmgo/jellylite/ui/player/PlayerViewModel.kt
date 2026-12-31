package com.jmgo.jellylite.ui.player

import android.graphics.Bitmap
import android.util.LruCache
import android.view.Surface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.cache.DetailPrefetcher
import com.jmgo.jellylite.core.cache.SwrCache
import com.jmgo.jellylite.core.cache.SwrCacheKeys
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.ChapterInfoDto
import com.jmgo.jellylite.core.network.dto.MediaSegmentDto
import com.jmgo.jellylite.core.settings.PlaybackSettings
import com.jmgo.jellylite.core.settings.SeekStepOption
import com.jmgo.jellylite.core.settings.SubtitleBackgroundStyle
import com.jmgo.jellylite.core.settings.SubtitleSizeOption
import com.jmgo.jellylite.core.settings.SubtitleStyleConfig
import com.jmgo.jellylite.core.settings.VideoBitrateOption
import com.jmgo.jellylite.core.telemetry.PlaybackTtffTracker
import com.jmgo.jellylite.player.engine.AspectRatioMode
import com.jmgo.jellylite.player.engine.EngineEvent
import com.jmgo.jellylite.player.engine.EngineState
import com.jmgo.jellylite.player.engine.EngineTrack
import com.jmgo.jellylite.player.engine.PlaybackEngine
import com.jmgo.jellylite.player.mpv.MpvEngine
import com.jmgo.jellylite.player.subtitle.SubtitleLoadState
import com.jmgo.jellylite.player.trickplay.TrickplayFrame
import com.jmgo.jellylite.player.trickplay.TrickplayFrameLocator
import com.jmgo.jellylite.player.trickplay.TrickplayRepository
import com.jmgo.jellylite.player.video.DirectPlayPreloader
import com.jmgo.jellylite.player.video.PlaybackItemHandoff
import com.jmgo.jellylite.player.video.PlaybackSafetyEvent
import com.jmgo.jellylite.player.video.TranscodePlanResolver
import com.jmgo.jellylite.player.video.VideoPlaybackController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TrickplayPreviewUi(
    val bitmap: Bitmap,
    val frame: TrickplayFrame
)

sealed class PlayerUiEvent {
    data class ShowToast(val message: String) : PlayerUiEvent()
    data class PromptNextEpisode(val nextEpisode: BaseItemDto) : PlayerUiEvent()
    data object ExitPlayer : PlayerUiEvent()
}

/**
 * 全屏视频播放页状态管理（DESIGN §1.2, §3.2-H, §4.2, §5）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModel(
    private val controller: VideoPlaybackController,
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val trickplayRepository: TrickplayRepository,
    private val playbackSettings: PlaybackSettings,
    private val swrCache: SwrCache<String, Any>? = null,
    private val directPlayPreloader: DirectPlayPreloader? = null,
    private val ttffTracker: PlaybackTtffTracker? = null
) : ViewModel() {

    val activeEngine: StateFlow<PlaybackEngine?> = controller.activeEngine

    val currentItem: StateFlow<BaseItemDto?> = controller.currentItem

    val episodesFlow: StateFlow<List<BaseItemDto>> = controller.episodesFlow

    val selectedBitrate: StateFlow<VideoBitrateOption> = controller.selectedBitrate

    val playbackModeBadge: StateFlow<String> = controller.playbackModeBadge

    val seekStepSeconds: StateFlow<Int> = playbackSettings.seekStepOption
        .map { it.seconds }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SeekStepOption.DEFAULT.seconds)

    val hasPreviousEpisode: StateFlow<Boolean> =
        combine(currentItem, episodesFlow) { item, eps ->
            hasPreviousEpisode(item, eps)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val hasNextEpisode: StateFlow<Boolean> =
        combine(currentItem, episodesFlow) { item, eps ->
            hasNextEpisode(item, eps)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    // 使用 Eagerly 确保即便无前台 UI 订阅者时，遥控器同步读取 engineState.value 也能拿到最新进度与轨道列表
    val engineState: StateFlow<EngineState> = controller.activeEngine
        .flatMapLatest { engine -> engine?.state ?: emptyFlow() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, EngineState())

    private val _selectedSpeed = MutableStateFlow(1.0)
    val selectedSpeed: StateFlow<Double> = _selectedSpeed.asStateFlow()

    private val _aspectRatioMode = MutableStateFlow(AspectRatioMode.FIT)
    val aspectRatioMode: StateFlow<AspectRatioMode> = _aspectRatioMode.asStateFlow()

    private val _subtitleStyle = MutableStateFlow(SubtitleStyleConfig.DEFAULT)
    val subtitleStyle: StateFlow<SubtitleStyleConfig> = _subtitleStyle.asStateFlow()

    val isBurnInSubtitleActive: StateFlow<Boolean> = controller.activeBurnInTrackId
        .map { it != null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val subtitleLoadState: StateFlow<SubtitleLoadState> = controller.subtitleLoadState

    val asyncSubtitleTracks: StateFlow<List<EngineTrack>> = controller.asyncSubtitleTracks

    fun supportsSubtitleDelay(): Boolean =
        activeEngine.value is MpvEngine || controller.activeAsyncSubtitleTrackId.value != null

    val subtitleScale: StateFlow<Double> = subtitleStyle
        .map { it.scale }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SubtitleStyleConfig.DEFAULT.scale)

    private val _subtitleDelaySec = MutableStateFlow(0.0)
    val subtitleDelaySec: StateFlow<Double> = _subtitleDelaySec.asStateFlow()

    val subtitlePos: StateFlow<Int> = subtitleStyle
        .map { it.bottomPosition }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SubtitleStyleConfig.DEFAULT_POSITION)

    private var lastSeriesId: String? = null

    private val _selectedAudioTrackId = MutableStateFlow<Int?>(null)
    val selectedAudioTrackId: StateFlow<Int?> = _selectedAudioTrackId.asStateFlow()

    private val _selectedSubtitleTrackId = MutableStateFlow(-1)
    val selectedSubtitleTrackId: StateFlow<Int> = _selectedSubtitleTrackId.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _previewState = MutableStateFlow<TrickplayPreviewUi?>(null)
    val previewState: StateFlow<TrickplayPreviewUi?> = _previewState.asStateFlow()

    private val _segments = MutableStateFlow<List<MediaSegmentDto>>(emptyList())
    val segments: StateFlow<List<MediaSegmentDto>> = _segments.asStateFlow()

    val activeSkipSegment: StateFlow<MediaSegmentDto?> =
        combine(engineState, _segments) { engine, segs ->
            val posTicks = (engine.positionSec * TICKS_PER_SECOND).toLong().coerceAtLeast(0L)
            findActiveSkipSegment(segs, posTicks)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _uiEvents = MutableSharedFlow<PlayerUiEvent>(extraBufferCapacity = 16)
    val uiEvents: SharedFlow<PlayerUiEvent> = _uiEvents.asSharedFlow()

    private var pendingItem: BaseItemDto? = null
    private var pendingResumeTicks: Long? = null
    private var surfaceReady = false
    private var playbackStarted = false
    private var currentServerUrl: String = ""
    private var previewJob: Job? = null
    private var enrichJob: Job? = null
    private var preloadedNextEpisodeId: String? = null
    private val chapterFrameCache = LruCache<String, Bitmap>(24)

    init {
        bindPlayback()
    }

    fun bindPlayback() {
        viewModelScope.launch {
            playbackSettings.subtitleStyle.distinctUntilChanged().collect { stored ->
                _subtitleStyle.value = stored
            }
        }
        // 剧集进入片尾 Outro 段落或临近结尾 30 秒时，提前对下一集直放流执行投机预热（严禁对 HLS 转码预拉流）
        viewModelScope.launch {
            combine(engineState, activeSkipSegment, episodesFlow) { engine, seg, _ ->
                val isOutro = seg?.type.equals("Outro", ignoreCase = true)
                val remainingSec = if (engine.durationSec > 10.0) {
                    engine.durationSec - engine.positionSec
                } else {
                    Double.MAX_VALUE
                }
                isOutro || remainingSec <= NEXT_EPISODE_PRELOAD_LEAD_SEC
            }.distinctUntilChanged().collect { shouldPreload ->
                if (shouldPreload) {
                    nextEpisodeOrNull()?.let { preloadNextEpisode(it) }
                }
            }
        }
        viewModelScope.launch {
            controller.currentItem.collectLatest { item ->
                _segments.value = emptyList()
                val sameSeries = !item?.seriesId.isNullOrBlank() && item.seriesId == lastSeriesId
                if (!sameSeries) {
                    _selectedSpeed.value = 1.0
                    _subtitleDelaySec.value = 0.0
                }
                lastSeriesId = item?.seriesId
                val fallbackAudios = buildFallbackTracks(item, "Audio")
                val fallbackSubs = buildFallbackTracks(item, "Subtitle")
                _selectedAudioTrackId.value = fallbackAudios.firstOrNull { it.selected }?.id
                    ?: fallbackAudios.firstOrNull()?.id
                _selectedSubtitleTrackId.value = fallbackSubs.firstOrNull { it.selected }?.id ?: -1
                if (item != null) {
                    _segments.value = try {
                        apiClient.getMediaSegments(item.id).items.orEmpty()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        emptyList()
                    }
                }
            }
        }
        viewModelScope.launch {
            combine(
                engineState.map { it.audioTracks }.distinctUntilChanged(),
                controller.transcodeAudioTracks
            ) { liveTracks, transTracks ->
                if (transTracks.isNotEmpty()) transTracks else liveTracks
            }.collect { tracks ->
                if (tracks.isNotEmpty()) {
                    _selectedAudioTrackId.value = tracks.firstOrNull { it.selected }?.id ?: tracks.first().id
                }
            }
        }
        viewModelScope.launch {
            combine(
                engineState.map { it.subtitleTracks }.distinctUntilChanged(),
                controller.asyncSubtitleTracks,
                controller.activeAsyncSubtitleTrackId,
                controller.burnInSubtitleTracks,
                controller.activeBurnInTrackId
            ) { liveTracks, asyncTracks, activeAsyncId, burnInTracks, activeBurnId ->
                when {
                    activeBurnId != null -> activeBurnId
                    activeAsyncId != null -> activeAsyncId
                    liveTracks.isNotEmpty() -> liveTracks.firstOrNull { it.selected }?.id ?: -1
                    asyncTracks.isNotEmpty() || burnInTracks.isNotEmpty() -> -1
                    else -> null
                }
            }.collect { resolvedId ->
                if (resolvedId != null) {
                    _selectedSubtitleTrackId.value = resolvedId
                }
            }
        }
        viewModelScope.launch {
            controller.safetyEvents.collect { evt ->
                when (evt) {
                    is PlaybackSafetyEvent.Notice -> {
                        _isLoading.value = true
                        _uiEvents.tryEmit(PlayerUiEvent.ShowToast(evt.message))
                    }
                    is PlaybackSafetyEvent.SafeAbort -> {
                        _isLoading.value = false
                        _uiEvents.tryEmit(PlayerUiEvent.ShowToast(evt.message))
                        _uiEvents.tryEmit(PlayerUiEvent.ExitPlayer)
                    }
                }
            }
        }
        viewModelScope.launch {
            controller.activeEngine
                .flatMapLatest { engine -> engine?.events ?: emptyFlow() }
                .collect { event ->
                    when (event) {
                        is EngineEvent.FileLoaded -> {
                            _isLoading.value = false
                            // 切集 / 重载后自动恢复同剧倍速、画面比例与延迟偏好（字幕样式由 controller 统一持久化同步）
                            val sp = _selectedSpeed.value
                            if (kotlin.math.abs(sp - 1.0) > 1e-6) {
                                controller.setSpeed(sp)
                            }
                            if (_aspectRatioMode.value != AspectRatioMode.FIT) {
                                controller.setAspectRatioMode(_aspectRatioMode.value)
                            }
                            if (kotlin.math.abs(_subtitleDelaySec.value) > 1e-6) {
                                controller.setSubtitleDelay(_subtitleDelaySec.value)
                            }
                        }
                        is EngineEvent.EndFile -> {
                            if (event.reason == 0) {
                                controller.markCurrentPlaybackCompleted()
                                val nextEp = nextEpisodeOrNull()
                                if (nextEp != null) {
                                    _uiEvents.tryEmit(PlayerUiEvent.PromptNextEpisode(nextEp))
                                } else {
                                    _uiEvents.tryEmit(PlayerUiEvent.ExitPlayer)
                                }
                            }
                        }
                        is EngineEvent.Error -> {
                            if (!controller.tryFallbackOnError()) {
                                _isLoading.value = false
                                _uiEvents.tryEmit(
                                    PlayerUiEvent.ShowToast(event.message ?: "播放失败")
                                )
                            }
                        }
                        is EngineEvent.PlaybackRestart -> Unit
                    }
                }
        }
    }

    fun prepare(itemId: String, resumeTicks: Long?, preloadedItem: BaseItemDto? = null) {
        if (pendingItem?.id == itemId) return
        pendingResumeTicks = resumeTicks
        preloadedNextEpisodeId = null
        _isLoading.value = true
        ttffTracker?.begin(itemId)

        viewModelScope.launch {
            try {
                val session = authStore.currentSession() ?: authStore.load()
                    ?: throw IllegalStateException("会话已失效")
                currentServerUrl = session.serverUrl

                // 元数据零请求直传：优先消费详情页/首页直传 DTO，其次命中 SWR 预取缓存，彻底消除重复 getItemDetail 瀑布请求
                val handoffCandidate = preloadedItem?.takeIf { it.id == itemId }
                    ?: PlaybackItemHandoff.take(itemId)
                val swrCandidate = swrCache?.get(SwrCacheKeys.itemDetail(session.userId, itemId))?.value as? BaseItemDto
                val cachedPlayable = listOfNotNull(handoffCandidate, swrCandidate)
                    .firstOrNull { !it.mediaSources.isNullOrEmpty() }

                if (cachedPlayable != null) {
                    pendingItem = cachedPlayable
                    ttffTracker?.markMetadataReady(itemId, cacheHit = true)
                    tryStartIfReady()
                    // 若直传条目缺少章节或 Trickplay 信息，起播后在后台静默补全，不阻塞首帧 TTFF
                    if (cachedPlayable.trickplay == null && cachedPlayable.chapters == null) {
                        enrichItemInBackground(session.userId, itemId)
                    }
                } else {
                    val fetched = apiClient.getItemDetail(session.userId, itemId)
                    swrCache?.put(
                        SwrCacheKeys.itemDetail(session.userId, itemId),
                        fetched,
                        DetailPrefetcher.DETAIL_ITEM_TTL_MS
                    )
                    pendingItem = fetched
                    ttffTracker?.markMetadataReady(itemId, cacheHit = false)
                    tryStartIfReady()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _isLoading.value = false
                _uiEvents.tryEmit(PlayerUiEvent.ShowToast(t.message ?: "加载媒体信息失败"))
            }
        }
    }

    private fun enrichItemInBackground(userId: String, itemId: String) {
        enrichJob?.cancel()
        enrichJob = viewModelScope.launch {
            try {
                val full = apiClient.getItemDetail(userId, itemId)
                swrCache?.put(
                    SwrCacheKeys.itemDetail(userId, itemId),
                    full,
                    DetailPrefetcher.DETAIL_ITEM_TTL_MS
                )
                if (pendingItem?.id == itemId) {
                    pendingItem = full
                }
                controller.enrichCurrentItem(full)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // 静默补齐失败不影响播放
            }
        }
    }

    fun preloadNextEpisode(nextEpisode: BaseItemDto) {
        if (nextEpisode.id == preloadedNextEpisodeId) return
        preloadedNextEpisodeId = nextEpisode.id
        directPlayPreloader?.preloadImmediate(nextEpisode)
    }

    fun onSurfaceReady(surface: Surface, width: Int, height: Int) {
        surfaceReady = true
        ttffTracker?.markSurfaceReady(pendingItem?.id)
        controller.attachSurface(surface, width, height)
        tryStartIfReady()
    }

    fun onSurfaceSizeChanged(width: Int, height: Int) {
        controller.updateSurfaceSize(width, height)
    }

    fun onSurfaceDestroyed() {
        surfaceReady = false
        controller.detachSurface()
    }

    private fun tryStartIfReady() {
        val item = pendingItem ?: return
        if (!surfaceReady || playbackStarted) return
        playbackStarted = true

        viewModelScope.launch {
            try {
                val choice = controller.play(item, resumeTicks = pendingResumeTicks)
                choice.warning?.let { warn ->
                    _uiEvents.tryEmit(PlayerUiEvent.ShowToast(warn))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                playbackStarted = false
                _isLoading.value = false
                _uiEvents.tryEmit(PlayerUiEvent.ShowToast(t.message ?: "起播失败"))
            }
        }
    }

    fun onSeekPreview(positionMs: Long) {
        val item = controller.currentItem.value ?: pendingItem ?: return
        if (currentServerUrl.isBlank()) return
        val mediaSourceId = controller.currentMediaSourceId ?: item.mediaSources?.firstOrNull()?.id
        val info = trickplayRepository.selectInfo(item, mediaSourceId) ?: run {
            clearPreview()
            return
        }
        val frame = TrickplayFrameLocator.locate(info, positionMs) ?: run {
            clearPreview()
            return
        }
        val width = info.width ?: return

        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            val bitmap = trickplayRepository.loadTile(
                serverUrl = currentServerUrl,
                itemId = item.id,
                width = width,
                tileIndex = frame.tileIndex,
                mediaSourceId = mediaSourceId
            )
            if (bitmap != null) {
                _previewState.value = TrickplayPreviewUi(bitmap = bitmap, frame = frame)
                trickplayRepository.prefetchAround(
                    serverUrl = currentServerUrl,
                    itemId = item.id,
                    info = info,
                    centerTileIndex = frame.tileIndex,
                    mediaSourceId = mediaSourceId
                )
            }
        }
    }

    fun setFastSeekMode(enabled: Boolean) {
        controller.setFastSeekMode(enabled)
    }

    fun commitSeek(positionSec: Double, keyframeOnly: Boolean = false) {
        clearPreview()
        controller.seekTo(positionSec, keyframeOnly = keyframeOnly)
    }

    fun clearPreview() {
        previewJob?.cancel()
        previewJob = null
        _previewState.value = null
    }

    fun togglePause() {
        controller.togglePause()
    }

    fun pauseOnBackground() {
        controller.pause()
    }

    fun switchAudio(trackId: Int) {
        val prevId = _selectedAudioTrackId.value
        _selectedAudioTrackId.value = trackId
        if (prevId != trackId && TranscodePlanResolver.isTranscodeAudioTrackId(trackId)) {
            _isLoading.value = true
        }
        controller.switchAudio(trackId)
    }

    fun switchSubtitle(trackId: Int) {
        val wasBurnIn = controller.activeBurnInTrackId.value != null
        val nextBurnIn = TranscodePlanResolver.isBurnInSubtitleTrackId(trackId)
        val prevId = _selectedSubtitleTrackId.value
        _selectedSubtitleTrackId.value = trackId
        if (prevId != trackId && (wasBurnIn || nextBurnIn)) {
            _isLoading.value = true
        }
        controller.switchSubtitle(trackId)
    }

    fun setSpeed(speed: Double) {
        _selectedSpeed.value = speed
        controller.setSpeed(speed)
    }

    fun setAspectRatioMode(mode: AspectRatioMode) {
        _aspectRatioMode.value = mode
        controller.setAspectRatioMode(mode)
    }

    fun setSubtitleSize(size: SubtitleSizeOption) {
        val next = _subtitleStyle.value.copy(size = size)
        _subtitleStyle.value = next
        controller.setSubtitleStyle(next)
        viewModelScope.launch {
            playbackSettings.setSubtitleSize(size)
        }
    }

    fun setSubtitleBackgroundStyle(style: SubtitleBackgroundStyle) {
        val next = _subtitleStyle.value.copy(backgroundStyle = style)
        _subtitleStyle.value = next
        controller.setSubtitleStyle(next)
        viewModelScope.launch {
            playbackSettings.setSubtitleBackgroundStyle(style)
        }
    }

    fun setSubtitleScale(scale: Double) {
        setSubtitleSize(SubtitleSizeOption.fromScale(scale))
    }

    fun adjustSubtitleDelay(deltaSec: Double) {
        val next = ((_subtitleDelaySec.value + deltaSec) * 10.0).toInt() / 10.0
        val clamped = next.coerceIn(-15.0, 15.0)
        _subtitleDelaySec.value = clamped
        controller.setSubtitleDelay(clamped)
    }

    fun resetSubtitleDelay() {
        _subtitleDelaySec.value = 0.0
        controller.setSubtitleDelay(0.0)
    }

    fun adjustSubtitlePos(delta: Int) {
        val clamped = SubtitleStyleConfig.clampPosition(_subtitleStyle.value.bottomPosition + delta)
        val next = _subtitleStyle.value.copy(bottomPosition = clamped)
        _subtitleStyle.value = next
        controller.setSubtitleStyle(next)
        viewModelScope.launch {
            playbackSettings.setSubtitleBottomPosition(clamped)
        }
    }

    fun resetSubtitlePos() {
        val defPos = SubtitleStyleConfig.DEFAULT_POSITION
        val next = _subtitleStyle.value.copy(bottomPosition = defPos)
        _subtitleStyle.value = next
        controller.setSubtitleStyle(next)
        viewModelScope.launch {
            playbackSettings.setSubtitleBottomPosition(defPos)
        }
    }

    fun displayAudioTracks(): List<EngineTrack> {
        val transTracks = controller.transcodeAudioTracks.value
        if (transTracks.isNotEmpty()) return transTracks
        val live = engineState.value.audioTracks
        if (live.isNotEmpty()) return live
        return buildFallbackTracks(currentItem.value, "Audio")
    }

    fun displaySubtitleTracks(): List<EngineTrack> {
        val burnIn = controller.burnInSubtitleTracks.value
        val asyncTracks = controller.asyncSubtitleTracks.value
        val live = engineState.value.subtitleTracks
        val combined = buildList {
            val activeBurnId = controller.activeBurnInTrackId.value
            val activeAsyncId = controller.activeAsyncSubtitleTrackId.value
            if (live.isNotEmpty()) {
                val normalizedLive = if (activeBurnId != null || activeAsyncId != null) {
                    live.map { it.copy(selected = false) }
                } else {
                    live
                }
                addAll(normalizedLive)
            }
            if (asyncTracks.isNotEmpty()) {
                val normalizedAsync = if (activeBurnId != null) {
                    asyncTracks.map { it.copy(selected = false) }
                } else {
                    asyncTracks
                }
                addAll(normalizedAsync)
            }
            if (burnIn.isNotEmpty()) {
                addAll(burnIn)
            }
        }
        if (combined.isNotEmpty()) return combined
        return buildFallbackTracks(currentItem.value, "Subtitle")
    }

    fun episodes(): List<BaseItemDto> = controller.episodes

    fun nextEpisodeOrNull(): BaseItemDto? {
        val curId = currentItem.value?.id ?: return null
        val eps = controller.episodes
        val curIdx = eps.indexOfFirst { it.id == curId }
        return if (curIdx >= 0 && curIdx + 1 < eps.size) eps[curIdx + 1] else null
    }

    fun serverUrl(): String = currentServerUrl

    suspend fun loadTrickplayFrameBitmap(positionMs: Long): Bitmap? {
        val item = controller.currentItem.value ?: pendingItem ?: return null
        if (currentServerUrl.isBlank()) return null
        val cacheKey = "${item.id}:${positionMs / 1000L}"
        synchronized(chapterFrameCache) {
            chapterFrameCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }
        }
        val mediaSourceId = controller.currentMediaSourceId ?: item.mediaSources?.firstOrNull()?.id
        val info = trickplayRepository.selectInfo(item, mediaSourceId) ?: return null
        val frame = TrickplayFrameLocator.locate(info, positionMs) ?: return null
        val width = info.width ?: return null
        val tile = trickplayRepository.loadTile(
            serverUrl = currentServerUrl,
            itemId = item.id,
            width = width,
            tileIndex = frame.tileIndex,
            mediaSourceId = mediaSourceId
        ) ?: return null
        return withContext(Dispatchers.Default) {
            runCatching {
                val safeX = frame.cropX.coerceIn(0, (tile.width - 1).coerceAtLeast(0))
                val safeY = frame.cropY.coerceIn(0, (tile.height - 1).coerceAtLeast(0))
                val safeW = frame.width.coerceAtMost(tile.width - safeX)
                val safeH = frame.height.coerceAtMost(tile.height - safeY)
                if (safeW <= 0 || safeH <= 0) return@runCatching null
                val cropped = Bitmap.createBitmap(tile, safeX, safeY, safeW, safeH)
                synchronized(chapterFrameCache) {
                    chapterFrameCache.put(cacheKey, cropped)
                }
                cropped
            }.getOrNull()
        }
    }

    fun currentSourceBitrateBps(): Int? = controller.currentSourceBitrateBps

    fun availableBitrates(): List<VideoBitrateOption> =
        VideoBitrateOption.availableOptions(
            sourceBitrateBps = controller.currentSourceBitrateBps,
            sourceWidth = controller.currentSourceWidth,
            sourceHeight = controller.currentSourceHeight
        )

    fun setBitrate(option: VideoBitrateOption) {
        if (option == selectedBitrate.value) return
        val preserveSpeed = _selectedSpeed.value
        val preserveAspect = _aspectRatioMode.value
        _isLoading.value = true
        viewModelScope.launch {
            runCatching {
                val choice = controller.switchBitrate(option)
                if (kotlin.math.abs(preserveSpeed - 1.0) > 1e-6) {
                    _selectedSpeed.value = preserveSpeed
                    controller.setSpeed(preserveSpeed)
                }
                if (preserveAspect != AspectRatioMode.FIT) {
                    _aspectRatioMode.value = preserveAspect
                    controller.setAspectRatioMode(preserveAspect)
                }
                choice?.warning?.let { warn ->
                    _uiEvents.tryEmit(PlayerUiEvent.ShowToast(warn))
                }
            }.onFailure { t ->
                _isLoading.value = false
                _uiEvents.tryEmit(PlayerUiEvent.ShowToast(t.message ?: "切换码率失败"))
            }
        }
    }

    fun playPreviousEpisode() {
        if (!hasPreviousEpisode.value) {
            _uiEvents.tryEmit(PlayerUiEvent.ShowToast("暂无上一集"))
            return
        }
        _isLoading.value = true
        viewModelScope.launch {
            val jumped = runCatching { controller.playPrevious() }.getOrElse { t ->
                _isLoading.value = false
                _uiEvents.tryEmit(PlayerUiEvent.ShowToast(t.message ?: "切换上一集失败"))
                return@launch
            }
            if (!jumped) {
                _isLoading.value = false
                _uiEvents.tryEmit(PlayerUiEvent.ShowToast("暂无上一集"))
            }
        }
    }

    fun playNextEpisode() {
        if (!hasNextEpisode.value) {
            _uiEvents.tryEmit(PlayerUiEvent.ShowToast("暂无下一集"))
            return
        }
        _isLoading.value = true
        viewModelScope.launch {
            val jumped = runCatching { controller.playNext() }.getOrElse { t ->
                _isLoading.value = false
                _uiEvents.tryEmit(PlayerUiEvent.ShowToast(t.message ?: "切换下一集失败"))
                return@launch
            }
            if (!jumped) {
                _isLoading.value = false
                _uiEvents.tryEmit(PlayerUiEvent.ShowToast("暂无下一集"))
            }
        }
    }

    fun chapters(): List<ChapterInfoDto> = currentItem.value?.chapters.orEmpty()

    fun skipSegment(segment: MediaSegmentDto) {
        val endTicks = segment.endTicks ?: return
        val isOutro = segment.type.equals("Outro", ignoreCase = true)
        val eps = episodes()
        val curId = currentItem.value?.id
        val curIdx = if (curId != null) eps.indexOfFirst { it.id == curId } else -1
        val hasNextEpisode = curIdx >= 0 && curIdx + 1 < eps.size
        val durTicks = (engineState.value.durationSec * TICKS_PER_SECOND).toLong()
        val nearEnd = durTicks <= 0L || endTicks >= durTicks - OUTRO_NEXT_THRESHOLD_TICKS

        if (isOutro && hasNextEpisode && nearEnd) {
            _isLoading.value = true
            controller.markCurrentPlaybackCompleted()
            viewModelScope.launch {
                val jumped = runCatching { controller.playNext() }.getOrDefault(false)
                if (!jumped) {
                    _isLoading.value = false
                    commitSeek(endTicks / TICKS_PER_SECOND)
                }
            }
            return
        }
        commitSeek(endTicks / TICKS_PER_SECOND)
    }

    fun playEpisode(episode: BaseItemDto) {
        _isLoading.value = true
        preloadedNextEpisodeId = null
        ttffTracker?.begin(episode.id)
        ttffTracker?.markMetadataReady(episode.id, cacheHit = !episode.mediaSources.isNullOrEmpty())
        ttffTracker?.markSurfaceReady(episode.id)
        viewModelScope.launch {
            runCatching {
                val choice = controller.play(episode, resumeTicks = 0L)
                choice.warning?.let { _uiEvents.tryEmit(PlayerUiEvent.ShowToast(it)) }
            }.onFailure { t ->
                _isLoading.value = false
                _uiEvents.tryEmit(PlayerUiEvent.ShowToast(t.message ?: "切换剧集失败"))
            }
        }
    }

    fun stopPlayback() {
        clearPreview()
        enrichJob?.cancel()
        enrichJob = null
        preloadedNextEpisodeId = null
        directPlayPreloader?.cancelPending()
        synchronized(chapterFrameCache) { chapterFrameCache.evictAll() }
        _segments.value = emptyList()
        playbackStarted = false
        controller.stop()
        trickplayRepository.clear()
    }

    override fun onCleared() {
        synchronized(chapterFrameCache) { chapterFrameCache.evictAll() }
        super.onCleared()
    }

    companion object {
        private const val TICKS_PER_SECOND = 10_000_000.0
        private const val OUTRO_NEXT_THRESHOLD_TICKS = 150_000_000L
        private const val NEXT_EPISODE_PRELOAD_LEAD_SEC = 30.0
        private val SKIPPABLE_TYPES = setOf("intro", "outro", "recap", "preview", "commercial")

        fun hasPreviousEpisode(current: BaseItemDto?, episodes: List<BaseItemDto>): Boolean {
            val curId = current?.id ?: return false
            val curIdx = episodes.indexOfFirst { it.id == curId }
            return curIdx > 0
        }

        fun hasNextEpisode(current: BaseItemDto?, episodes: List<BaseItemDto>): Boolean {
            val curId = current?.id ?: return false
            val curIdx = episodes.indexOfFirst { it.id == curId }
            return curIdx >= 0 && curIdx + 1 < episodes.size
        }

        fun computeKeySeekStepMs(baseStepSec: Int, repeatCount: Int): Long {
            val baseMs = baseStepSec.coerceAtLeast(1) * 1000L
            val midMs = maxOf(baseMs * 2L, 30_000L)
            val maxMs = maxOf(baseMs * 4L, 60_000L)
            if (repeatCount <= 0) return baseMs
            if (repeatCount >= 16) return maxMs
            val interpolated = if (repeatCount <= 6) {
                val t = repeatCount.toFloat() / 6f
                val eased = com.jmgo.jellylite.tvremote.RemoteRepeatEasing.cubicEaseInOut(t)
                baseMs + (midMs - baseMs) * eased
            } else {
                val t = (repeatCount - 6).toFloat() / 10f
                val eased = com.jmgo.jellylite.tvremote.RemoteRepeatEasing.cubicEaseInOut(t)
                midMs + (maxMs - midMs) * eased
            }
            val roundedSec = (interpolated / 1000.0).let { kotlin.math.round(it).toLong() }
            return (roundedSec * 1000L).coerceIn(baseMs, maxMs)
        }

        fun buildFallbackTracks(item: BaseItemDto?, streamType: String): List<EngineTrack> {
            if (item == null) return emptyList()
            val source = item.mediaSources?.firstOrNull()
            val streams = source?.mediaStreams ?: item.mediaStreams.orEmpty()
            val defaultIdx = when {
                streamType.equals("Audio", ignoreCase = true) -> source?.defaultAudioStreamIndex
                streamType.equals("Subtitle", ignoreCase = true) -> source?.defaultSubtitleStreamIndex
                else -> null
            }
            return streams
                .filter { it.type.equals(streamType, ignoreCase = true) }
                .mapNotNull { stream ->
                    val index = stream.index ?: return@mapNotNull null
                    EngineTrack(
                        id = index,
                        type = if (streamType.equals("Audio", ignoreCase = true)) "audio" else "sub",
                        title = stream.displayTitle?.takeIf { it.isNotBlank() } ?: stream.codec,
                        lang = stream.language,
                        external = stream.isExternal == true,
                        selected = (defaultIdx != null && index == defaultIdx) || stream.isDefault == true
                    )
                }
        }

        fun formatSpeedLabel(speed: Double): String {
            val asInt = speed.toInt()
            return if (kotlin.math.abs(speed - asInt.toDouble()) < 1e-6) {
                "${asInt}x"
            } else {
                val formatted = String.format(java.util.Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.')
                "${formatted}x"
            }
        }

        fun findActiveSkipSegment(
            segments: List<MediaSegmentDto>,
            positionTicks: Long
        ): MediaSegmentDto? {
            for (seg in segments) {
                val type = seg.type?.lowercase() ?: continue
                if (type !in SKIPPABLE_TYPES) continue
                val start = seg.startTicks ?: continue
                val end = seg.endTicks ?: continue
                if (end > start && positionTicks in start until end) {
                    return seg
                }
            }
            return null
        }

        fun findActiveChapterIndex(
            chapters: List<ChapterInfoDto>,
            positionTicks: Long
        ): Int {
            var active = -1
            for (i in chapters.indices) {
                val start = chapters[i].startPositionTicks ?: continue
                if (start <= positionTicks) {
                    active = i
                }
            }
            return active
        }

        fun formatEpisodeIndexBadge(indexNumber: Int?, fallbackIndex: Int): String {
            val number = indexNumber?.takeIf { it > 0 } ?: (fallbackIndex + 1)
            return "第${number}集"
        }

        fun formatChapterIndexBadge(chapterIndex: Int): String {
            return "第${chapterIndex + 1}章"
        }

        fun formatDurationBadge(ms: Long): String {
            val totalSec = (ms / 1000L).coerceAtLeast(0L)
            val h = totalSec / 3600L
            val m = (totalSec % 3600L) / 60L
            val s = totalSec % 60L
            return if (h > 0L) {
                String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
            } else {
                String.format(java.util.Locale.US, "%02d:%02d", m, s)
            }
        }

        fun formatChapterTimeRange(startMs: Long, endMs: Long?): String {
            val startText = formatDurationBadge(startMs)
            return if (endMs != null && endMs > startMs) {
                "$startText - ${formatDurationBadge(endMs)}"
            } else {
                startText
            }
        }
    }
}
