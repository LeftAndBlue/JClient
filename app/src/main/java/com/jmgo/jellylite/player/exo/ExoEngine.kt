package com.jmgo.jellylite.player.exo

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import com.jmgo.jellylite.core.settings.SubtitleSizeOption
import com.jmgo.jellylite.core.settings.SubtitleStyleConfig
import com.jmgo.jellylite.player.engine.AspectRatioMode
import com.jmgo.jellylite.player.engine.EngineEvent
import com.jmgo.jellylite.player.engine.EngineKind
import com.jmgo.jellylite.player.engine.EngineState
import com.jmgo.jellylite.player.engine.EngineTrack
import com.jmgo.jellylite.player.engine.PlaybackEngine
import com.jmgo.jellylite.player.engine.PlaybackRequest
import com.jmgo.jellylite.player.subtitle.SubtitleCueNormalizer
import com.jmgo.jellylite.player.subtitle.SubtitleRenderer
import com.jmgo.jellylite.player.video.PreloadedStreamHead
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 杜比视界与 TV 原生硬解专用 Media3 ExoPlayer 内核（DESIGN §1.1, §4.3, §4.4）。
 *
 * 字幕解耦说明：
 * - 不再将外挂/服务端提取字幕挂载到 `MediaItem.SubtitleConfiguration`（避免 `MergingMediaSource` 阻塞视频首帧起播）；
 * - 外挂与服务端提取字幕由独立模块 `player.subtitle` 异步拉取、解析并调用 [renderExternalCues] 渲染；
 * - 直放 MKV 内的零延迟内嵌文本轨直接经 `onCues` + [SubtitleRenderer] 归一化呈现。
 */
@OptIn(markerClass = [UnstableApi::class])
class ExoEngine(
    private val okHttpClient: OkHttpClient,
    private val preloadedHeadProvider: (String) -> PreloadedStreamHead? = { null }
) : PlaybackEngine {

    private var player: ExoPlayer? = null
    private val subtitleRenderer = SubtitleRenderer()
    private var currentSurface: Surface? = null
    private var passthroughEnabled: Boolean = true
    private var pendingFileLoaded: Boolean = false
    private var latestTrackGroups: List<Tracks.Group> = emptyList()
    private var externalSubtitleOverrideActive: Boolean = false
    private var fastSeekMode: Boolean = false

    private val mediaOkHttpClient: OkHttpClient = okHttpClient.newBuilder()
        .readTimeout(MEDIA_READ_TIMEOUT_SEC, TimeUnit.SECONDS)
        .build()

    private val okHttpDataSourceFactory: OkHttpDataSource.Factory = OkHttpDataSource.Factory(mediaOkHttpClient)
    private val dataSourceFactory = PreloadedHeadDataSource.Factory(
        upstreamFactory = okHttpDataSourceFactory,
        headProvider = preloadedHeadProvider
    )
    private val mainHandler = Handler(Looper.getMainLooper())

    override val kind: EngineKind = EngineKind.EXO

    private val _state = MutableStateFlow(EngineState())
    override val state: StateFlow<EngineState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 32)
    override val events: SharedFlow<EngineEvent> = _events.asSharedFlow()

    private val progressPoller = object : Runnable {
        override fun run() {
            val p = player ?: return
            val posSec = (p.currentPosition.coerceAtLeast(0L)) / 1000.0
            val durMs = p.duration
            val durSec = if (durMs != C.TIME_UNSET && durMs > 0L) durMs / 1000.0 else 0.0
            _state.update { it.copy(positionSec = posSec, durationSec = durSec) }
            mainHandler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val p = player ?: return
            _state.update { it.copy(paused = !p.playWhenReady) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val p = player ?: return
            val isIdle = playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED
            _state.update { it.copy(idle = isIdle, paused = !p.playWhenReady) }
            when (playbackState) {
                Player.STATE_READY -> {
                    if (pendingFileLoaded) {
                        pendingFileLoaded = false
                        _events.tryEmit(EngineEvent.FileLoaded)
                    }
                }
                Player.STATE_ENDED -> {
                    val durMs = p.duration
                    val durSec = if (durMs != C.TIME_UNSET && durMs > 0L) {
                        durMs / 1000.0
                    } else {
                        _state.value.durationSec
                    }
                    if (durSec > 0.0) {
                        _state.update { it.copy(positionSec = durSec, durationSec = durSec) }
                    }
                    _events.tryEmit(EngineEvent.EndFile(reason = 0, error = 0))
                }
                else -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            _events.tryEmit(
                EngineEvent.Error(
                    code = error.errorCode,
                    message = error.message ?: "ExoPlayer 播放失败"
                )
            )
        }

        override fun onTracksChanged(tracks: Tracks) {
            latestTrackGroups = tracks.groups
            val audios = mutableListOf<EngineTrack>()
            val subs = mutableListOf<EngineTrack>()
            var detectedVideoFps = 0f
            tracks.groups.forEachIndexed { groupIdx, group ->
                val trackType = group.type
                if (trackType == C.TRACK_TYPE_VIDEO) {
                    for (trackIdx in 0 until group.length) {
                        if (group.isTrackSelected(trackIdx)) {
                            val fps = group.getTrackFormat(trackIdx).frameRate
                            if (fps > 0f) detectedVideoFps = fps
                        }
                    }
                    return@forEachIndexed
                }
                if (trackType != C.TRACK_TYPE_AUDIO && trackType != C.TRACK_TYPE_TEXT) return@forEachIndexed
                for (trackIdx in 0 until group.length) {
                    val format = group.getTrackFormat(trackIdx)
                    val id = groupIdx * TRACK_GROUP_STRIDE + trackIdx
                    val typeLabel = if (trackType == C.TRACK_TYPE_AUDIO) "audio" else "sub"
                    val track = EngineTrack(
                        id = id,
                        type = typeLabel,
                        title = format.label,
                        lang = format.language,
                        external = false,
                        selected = group.isTrackSelected(trackIdx)
                    )
                    if (trackType == C.TRACK_TYPE_AUDIO) audios += track else subs += track
                }
            }
            val liveFps = player?.videoFormat?.frameRate?.takeIf { it > 0f } ?: detectedVideoFps
            _state.update {
                it.copy(
                    audioTracks = audios,
                    subtitleTracks = subs,
                    videoFrameRate = if (liveFps > 0f) liveFps else it.videoFrameRate
                )
            }
        }

        override fun onCues(cueGroup: CueGroup) {
            if (externalSubtitleOverrideActive) return
            subtitleRenderer.renderRawCues(cueGroup.cues)
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            val ratio = if (videoSize.width > 0 && videoSize.height > 0) {
                (videoSize.width * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
            } else {
                0f
            }
            val liveFps = player?.videoFormat?.frameRate?.takeIf { it > 0f } ?: 0f
            _state.update {
                it.copy(
                    videoAspectRatio = ratio,
                    videoFrameRate = if (liveFps > 0f) liveFps else it.videoFrameRate
                )
            }
        }

        override fun onRenderedFirstFrame() {
            _state.update { it.copy(firstFrameRendered = true) }
        }
    }

    fun setPassthroughEnabled(enabled: Boolean) {
        if (passthroughEnabled == enabled) return
        passthroughEnabled = enabled
        if (player != null) {
            release()
        }
    }

    override fun ensureInitialized(context: Context) {
        if (player != null) return
        val appCtx = context.applicationContext
        val forcePcm = !passthroughEnabled

        val renderersFactory = object : DefaultRenderersFactory(appCtx) {
            @Suppress("DEPRECATION")
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink? {
                return if (forcePcm) {
                    DefaultAudioSink.Builder(context)
                        .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .build()
                } else {
                    super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)
                }
            }
        }.setEnableDecoderFallback(true)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                EXO_MIN_BUFFER_MS,
                EXO_MAX_BUFFER_MS,
                EXO_BUFFER_FOR_PLAYBACK_MS,
                EXO_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
            )
            .setBackBuffer(EXO_BACK_BUFFER_MS, false)
            .setTargetBufferBytes(EXO_TARGET_BUFFER_BYTES)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        // 字幕轨加载异常绝不阻断或拖垮视频主拉流
        val loadErrorHandlingPolicy = object : DefaultLoadErrorHandlingPolicy() {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                if (loadErrorInfo.mediaLoadData.trackType == C.TRACK_TYPE_TEXT) {
                    return C.TIME_UNSET
                }
                return super.getRetryDelayMsFor(loadErrorInfo)
            }
        }

        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
            .setLoadOnlySelectedTracks(true)
            .setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)

        val exo = ExoPlayer.Builder(appCtx, renderersFactory)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
        exo.videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
        exo.setSeekParameters(if (fastSeekMode) SeekParameters.CLOSEST_SYNC else SeekParameters.DEFAULT)
        exo.addListener(playerListener)
        currentSurface?.let { exo.setVideoSurface(it) }
        player = exo
    }

    override fun attachSurface(surface: Surface) {
        currentSurface = surface
        player?.setVideoSurface(surface)
    }

    override fun detachSurface() {
        currentSurface = null
        player?.clearVideoSurface()
    }

    fun attachSubtitleView(view: SubtitleView?) {
        if (view == null) {
            subtitleRenderer.detach()
            return
        }
        subtitleRenderer.attach(view)
        if (!externalSubtitleOverrideActive) {
            val currentCues = player?.currentCues?.cues.orEmpty()
            if (currentCues.isNotEmpty()) {
                subtitleRenderer.renderRawCues(currentCues)
            }
        }
    }

    fun setExternalSubtitleOverrideActive(active: Boolean) {
        externalSubtitleOverrideActive = active
        if (active) {
            subtitleRenderer.clear()
        }
    }

    fun renderExternalCues(cues: List<Cue>) {
        subtitleRenderer.renderNormalizedCues(cues)
    }

    fun currentPositionMs(): Long = player?.currentPosition?.coerceAtLeast(0L) ?: 0L

    override fun setSubtitleStyle(style: SubtitleStyleConfig) {
        subtitleRenderer.setStyle(style)
    }

    override fun setSubtitleScale(scale: Double) {
        setSubtitleStyle(subtitleRenderer.currentStyle().copy(size = SubtitleSizeOption.fromScale(scale)))
    }

    override fun setSubtitlePos(pos: Int) {
        setSubtitleStyle(subtitleRenderer.currentStyle().copy(bottomPosition = SubtitleStyleConfig.clampPosition(pos)))
    }

    override fun load(request: PlaybackRequest) {
        val exo = player ?: return
        okHttpDataSourceFactory.setDefaultRequestProperties(request.headers)

        // 重置上一部影片残留状态；所有 HTTP 外挂/服务端提取字幕均交由独立 SubtitleSessionController 异步加载
        externalSubtitleOverrideActive = false
        fastSeekMode = false
        exo.setSeekParameters(SeekParameters.DEFAULT)
        subtitleRenderer.clear()
        exo.playbackParameters = PlaybackParameters.DEFAULT
        _state.update { it.copy(speed = 1.0, videoFrameRate = 0f) }
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, request.initialSubtitleDisabled)
            .build()

        val mediaItemBuilder = MediaItem.Builder()
            .setUri(request.url)
        if (request.url.contains(".m3u8", ignoreCase = true)) {
            mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        val mediaItem = mediaItemBuilder.build()

        val startSec = (request.startSec ?: 0.0).coerceAtLeast(0.0)
        pendingFileLoaded = true
        _state.update {
            it.copy(
                mode = request.mode,
                positionSec = startSec,
                durationSec = 0.0,
                paused = false,
                idle = false,
                firstFrameRendered = false,
                audioTracks = emptyList(),
                subtitleTracks = emptyList()
            )
        }
        val startMs = (startSec * 1000.0).toLong().coerceAtLeast(0L)
        if (startMs > 0L) {
            exo.setMediaItem(mediaItem, startMs)
        } else {
            exo.setMediaItem(mediaItem)
        }
        exo.prepare()
        exo.playWhenReady = true
        startPolling()
    }

    override fun togglePause() {
        val exo = player ?: return
        exo.playWhenReady = !exo.playWhenReady
        _state.update { it.copy(paused = !exo.playWhenReady) }
    }

    override fun setPaused(paused: Boolean) {
        val exo = player ?: return
        exo.playWhenReady = !paused
        _state.update { it.copy(paused = paused) }
    }

    override fun seekRelative(seconds: Double) {
        val exo = player ?: return
        val targetMs = (exo.currentPosition + (seconds * 1000.0).toLong()).coerceAtLeast(0L)
        exo.seekTo(targetMs)
    }

    override fun seekAbsolute(seconds: Double) {
        seekAbsolute(seconds, keyframeOnly = fastSeekMode)
    }

    override fun seekAbsolute(seconds: Double, keyframeOnly: Boolean) {
        val exo = player ?: return
        val targetMs = (seconds * 1000.0).toLong().coerceAtLeast(0L)
        val useClosestSync = keyframeOnly || fastSeekMode
        exo.setSeekParameters(if (useClosestSync) SeekParameters.CLOSEST_SYNC else SeekParameters.DEFAULT)
        exo.seekTo(targetMs)
    }

    override fun setFastSeekMode(enabled: Boolean) {
        fastSeekMode = enabled
        player?.setSeekParameters(
            if (enabled) SeekParameters.CLOSEST_SYNC else SeekParameters.DEFAULT
        )
    }

    override fun setAudioTrack(trackId: Int) {
        val exo = player ?: return
        val groupIdx = trackId / TRACK_GROUP_STRIDE
        val trackIdx = trackId % TRACK_GROUP_STRIDE
        val group = latestTrackGroups.getOrNull(groupIdx) ?: return
        if (group.type != C.TRACK_TYPE_AUDIO || trackIdx !in 0 until group.length) return

        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIdx))
            .build()
    }

    override fun setSubtitleTrack(trackId: Int) {
        val exo = player ?: return
        subtitleRenderer.clear()
        if (trackId < 0) {
            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            _state.update { st ->
                st.copy(subtitleTracks = st.subtitleTracks.map { it.copy(selected = false) })
            }
            return
        }
        val groupIdx = trackId / TRACK_GROUP_STRIDE
        val trackIdx = trackId % TRACK_GROUP_STRIDE
        val group = latestTrackGroups.getOrNull(groupIdx) ?: return
        if (group.type != C.TRACK_TYPE_TEXT || trackIdx !in 0 until group.length) return

        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIdx))
            .build()
    }

    override fun setSpeed(speed: Double) {
        val clamped = speed.coerceIn(0.25, 4.0)
        player?.playbackParameters = PlaybackParameters(clamped.toFloat())
        _state.update { it.copy(speed = clamped) }
    }

    override fun setAspectRatioMode(mode: AspectRatioMode) {
        val scalingMode = if (mode == AspectRatioMode.FILL) {
            C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
        } else {
            C.VIDEO_SCALING_MODE_SCALE_TO_FIT
        }
        player?.videoScalingMode = scalingMode
        _state.update { it.copy(aspectRatioMode = mode) }
    }

    override fun stop() {
        mainHandler.removeCallbacks(progressPoller)
        pendingFileLoaded = false
        externalSubtitleOverrideActive = false
        player?.stop()
        subtitleRenderer.clear()
        _state.update { it.copy(idle = true) }
    }

    override fun release() {
        mainHandler.removeCallbacksAndMessages(null)
        pendingFileLoaded = false
        latestTrackGroups = emptyList()
        externalSubtitleOverrideActive = false
        subtitleRenderer.clear()
        val exo = player ?: return
        player = null
        exo.removeListener(playerListener)
        exo.release()
    }

    private fun startPolling() {
        mainHandler.removeCallbacks(progressPoller)
        mainHandler.post(progressPoller)
    }

    companion object {
        private const val POLL_INTERVAL_MS = 500L
        private const val TRACK_GROUP_STRIDE = 10_000
        private const val MEDIA_READ_TIMEOUT_SEC = 90L
        internal const val EXO_MIN_BUFFER_MS = 12_000
        internal const val EXO_MAX_BUFFER_MS = 40_000
        // 双水位起播策略：局域网直放 250ms 低起播水位秒出首帧，重缓冲阶段 1500ms 高水位防二次卡顿
        internal const val EXO_BUFFER_FOR_PLAYBACK_MS = 250
        internal const val EXO_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 1_500
        internal const val EXO_BACK_BUFFER_MS = 8_000
        internal const val EXO_TARGET_BUFFER_BYTES = 64 * 1024 * 1024

        internal val NO_BACKGROUND_CAPTION_STYLE: CaptionStyleCompat =
            SubtitleRenderer.NO_BACKGROUND_CAPTION_STYLE

        internal fun normalizeCues(cues: List<Cue>): List<Cue> =
            SubtitleCueNormalizer.normalizeCues(cues)

        internal fun stripCueBackgrounds(cues: List<Cue>): List<Cue> =
            SubtitleCueNormalizer.stripCueBackgrounds(cues)

        internal fun stripCueBackground(cue: Cue): Cue =
            SubtitleCueNormalizer.stripCueBackground(cue)
    }
}
