package com.jmgo.jellylite.player.exo

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.RelativeSizeSpan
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
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import com.jmgo.jellylite.core.settings.SubtitleBackgroundStyle
import com.jmgo.jellylite.core.settings.SubtitleSizeOption
import com.jmgo.jellylite.core.settings.SubtitleStyleConfig
import com.jmgo.jellylite.player.engine.AspectRatioMode
import com.jmgo.jellylite.player.engine.EngineEvent
import com.jmgo.jellylite.player.engine.EngineKind
import com.jmgo.jellylite.player.engine.EngineState
import com.jmgo.jellylite.player.engine.EngineTrack
import com.jmgo.jellylite.player.engine.PlaybackEngine
import com.jmgo.jellylite.player.engine.PlaybackRequest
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
 * 杜比视界专用 Media3 ExoPlayer 内核（DESIGN §1.1, §4.3, §4.4）。
 *
 * 所有对外方法均应在主线程调用（与 ExoPlayer 线程约束一致）。
 */
@OptIn(markerClass = [UnstableApi::class])
class ExoEngine(
    private val okHttpClient: OkHttpClient
) : PlaybackEngine {

    private var player: ExoPlayer? = null
    private var subtitleView: SubtitleView? = null
    private var currentSurface: Surface? = null
    private var passthroughEnabled: Boolean = true
    private var pendingFileLoaded: Boolean = false
    private var latestTrackGroups: List<Tracks.Group> = emptyList()
    private var latestRawCues: List<Cue> = emptyList()
    private var externalSubTitles: Set<String> = emptySet()
    private var currentSubtitleStyle: SubtitleStyleConfig = SubtitleStyleConfig.DEFAULT

    // 流媒体与字幕提取专用客户端：放宽 readTimeout 至 90 秒，防止 Jellyfin 从 4K MKV 提取内嵌字幕时在 20 秒超时失败
    private val mediaOkHttpClient: OkHttpClient = okHttpClient.newBuilder()
        .readTimeout(MEDIA_READ_TIMEOUT_SEC, TimeUnit.SECONDS)
        .build()

    private val dataSourceFactory: OkHttpDataSource.Factory = OkHttpDataSource.Factory(mediaOkHttpClient)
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
            tracks.groups.forEachIndexed { groupIdx, group ->
                val trackType = group.type
                if (trackType != C.TRACK_TYPE_AUDIO && trackType != C.TRACK_TYPE_TEXT) return@forEachIndexed
                for (trackIdx in 0 until group.length) {
                    val format = group.getTrackFormat(trackIdx)
                    val id = groupIdx * TRACK_GROUP_STRIDE + trackIdx
                    val typeLabel = if (trackType == C.TRACK_TYPE_AUDIO) "audio" else "sub"
                    val isExternalSub = trackType == C.TRACK_TYPE_TEXT &&
                        format.label != null &&
                        format.label in externalSubTitles
                    val track = EngineTrack(
                        id = id,
                        type = typeLabel,
                        title = format.label,
                        lang = format.language,
                        external = isExternalSub,
                        selected = group.isTrackSelected(trackIdx)
                    )
                    if (trackType == C.TRACK_TYPE_AUDIO) audios += track else subs += track
                }
            }
            _state.update { it.copy(audioTracks = audios, subtitleTracks = subs) }
        }

        override fun onCues(cueGroup: CueGroup) {
            latestRawCues = cueGroup.cues
            subtitleView?.setCues(normalizeCues(cueGroup.cues))
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            val ratio = if (videoSize.width > 0 && videoSize.height > 0) {
                (videoSize.width * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
            } else {
                0f
            }
            _state.update { it.copy(videoAspectRatio = ratio) }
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

        // 适配服务端实时 4K->1080P 转码流：放大前瞻缓冲窗口并限制 64MB 内存上限，吸收服务端编码速率波动防卡顿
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

        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
            .setLoadOnlySelectedTracks(true)

        val exo = ExoPlayer.Builder(appCtx, renderersFactory)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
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
        subtitleView = view
        if (view != null) {
            val currentCues = player?.currentCues?.cues.orEmpty()
            if (currentCues.isNotEmpty()) {
                latestRawCues = currentCues
            }
            applySubtitleStyleToView(view)
        }
    }

    override fun setSubtitleStyle(style: SubtitleStyleConfig) {
        currentSubtitleStyle = style
        subtitleView?.let { applySubtitleStyleToView(it) }
    }

    override fun setSubtitleScale(scale: Double) {
        setSubtitleStyle(currentSubtitleStyle.copy(size = SubtitleSizeOption.fromScale(scale)))
    }

    override fun setSubtitlePos(pos: Int) {
        setSubtitleStyle(currentSubtitleStyle.copy(bottomPosition = SubtitleStyleConfig.clampPosition(pos)))
    }

    private fun applySubtitleStyleToView(view: SubtitleView) {
        val style = currentSubtitleStyle
        view.setFractionalTextSize(BASE_SUBTITLE_TEXT_FRACTION * style.scale.toFloat())
        view.setBottomPaddingFraction(SubtitleStyleConfig.exoBottomPaddingFraction(style.bottomPosition))
        view.setApplyEmbeddedFontSizes(false)
        // 统一禁用内嵌 ASS/VTT 覆盖样式，确保播放页切换字号、描边/阴影/底框与垂直位置即时生效
        view.setApplyEmbeddedStyles(false)

        val (bgColor, edgeType, edgeColor) = when (style.backgroundStyle) {
            SubtitleBackgroundStyle.OUTLINE -> Triple(
                Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                0xF2000000.toInt()
            )
            SubtitleBackgroundStyle.SHADOW -> Triple(
                Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                0xD9000000.toInt()
            )
            SubtitleBackgroundStyle.TRANSLUCENT_BOX -> Triple(
                0x9E080A0E.toInt(),
                CaptionStyleCompat.EDGE_TYPE_NONE,
                Color.TRANSPARENT
            )
        }
        val typeface = Typeface.create(
            "sans-serif-medium",
            if (style.bold) Typeface.BOLD else Typeface.NORMAL
        )
        view.setStyle(
            CaptionStyleCompat(
                style.textColor.argb,
                bgColor,
                Color.TRANSPARENT,
                edgeType,
                edgeColor,
                typeface
            )
        )
        // 即使处于暂停状态也立即重新下发归一化字幕并重绘，保证设置调节所见即所得
        val activeCues = latestRawCues.ifEmpty { player?.currentCues?.cues.orEmpty() }
        if (activeCues.isNotEmpty()) {
            view.setCues(normalizeCues(activeCues))
        }
        view.requestLayout()
        view.invalidate()
    }

    override fun load(request: PlaybackRequest) {
        val exo = player ?: return
        // setDefaultRequestProperties 内部调用 clearAndSet，传入 emptyMap() 会自动清空旧请求头
        dataSourceFactory.setDefaultRequestProperties(request.headers)

        // 重置上一部影片残留的倍速与轨道选择覆盖/字幕关闭状态
        latestRawCues = emptyList()
        subtitleView?.setCues(emptyList())
        exo.playbackParameters = PlaybackParameters.DEFAULT
        _state.update { it.copy(speed = 1.0) }
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, request.initialSubtitleDisabled)
            .build()

        val extLabels = mutableSetOf<String>()
        val subConfigs = request.externalSubtitles.mapIndexedNotNull { idx, sub ->
            val mimeType = resolveSubtitleMimeType(sub.codec, sub.url) ?: return@mapIndexedNotNull null

            val label = sub.title?.takeIf { it.isNotBlank() } ?: "外挂字幕 #${idx + 1}"
            extLabels += label
            val builder = MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setMimeType(mimeType)
                .setLanguage(sub.lang)
                .setLabel(label)
            if (sub.isDefault) {
                builder.setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            }
            builder.build()
        }
        externalSubTitles = extLabels

        val mediaItemBuilder = MediaItem.Builder()
            .setUri(request.url)
            .setSubtitleConfigurations(subConfigs)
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
        val exo = player ?: return
        val targetMs = (seconds * 1000.0).toLong().coerceAtLeast(0L)
        exo.seekTo(targetMs)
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
        latestRawCues = emptyList()
        subtitleView?.setCues(emptyList())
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
        latestRawCues = emptyList()
        externalSubTitles = emptySet()
        player?.stop()
        subtitleView?.setCues(emptyList())
        _state.update { it.copy(idle = true) }
    }

    override fun release() {
        mainHandler.removeCallbacksAndMessages(null)
        pendingFileLoaded = false
        latestTrackGroups = emptyList()
        latestRawCues = emptyList()
        externalSubTitles = emptySet()
        subtitleView?.setCues(emptyList())
        val exo = player ?: return
        player = null
        exo.removeListener(playerListener)
        exo.release()
    }

    private fun resolveSubtitleMimeType(codec: String?, url: String): String? {
        return when (codec?.lowercase()?.trim()) {
            "srt", "subrip" -> MimeTypes.APPLICATION_SUBRIP
            "ass", "ssa" -> MimeTypes.TEXT_SSA
            "vtt", "webvtt" -> MimeTypes.TEXT_VTT
            "ttml", "dfxp" -> MimeTypes.APPLICATION_TTML
            null, "" -> {
                val lowerUrl = url.substringBefore('?').lowercase()
                when {
                    lowerUrl.endsWith(".ass") || lowerUrl.endsWith(".ssa") -> MimeTypes.TEXT_SSA
                    lowerUrl.endsWith(".vtt") -> MimeTypes.TEXT_VTT
                    lowerUrl.endsWith(".ttml") || lowerUrl.endsWith(".dfxp") -> MimeTypes.APPLICATION_TTML
                    else -> MimeTypes.APPLICATION_SUBRIP
                }
            }
            else -> {
                val lowerUrl = url.substringBefore('?').lowercase()
                when {
                    lowerUrl.endsWith(".vtt") -> MimeTypes.TEXT_VTT
                    lowerUrl.endsWith(".ass") || lowerUrl.endsWith(".ssa") -> MimeTypes.TEXT_SSA
                    lowerUrl.endsWith(".srt") -> MimeTypes.APPLICATION_SUBRIP
                    lowerUrl.endsWith(".ttml") || lowerUrl.endsWith(".dfxp") -> MimeTypes.APPLICATION_TTML
                    else -> null
                }
            }
        }
    }

    private fun startPolling() {
        mainHandler.removeCallbacks(progressPoller)
        mainHandler.post(progressPoller)
    }

    companion object {
        private const val POLL_INTERVAL_MS = 500L
        private const val TRACK_GROUP_STRIDE = 10_000
        private const val MEDIA_READ_TIMEOUT_SEC = 90L
        private const val BASE_SUBTITLE_TEXT_FRACTION = 0.050f
        private const val EXO_MIN_BUFFER_MS = 12_000
        private const val EXO_MAX_BUFFER_MS = 40_000
        private const val EXO_BUFFER_FOR_PLAYBACK_MS = 500
        private const val EXO_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 1_500
        private const val EXO_BACK_BUFFER_MS = 8_000
        private const val EXO_TARGET_BUFFER_BYTES = 64 * 1024 * 1024

        internal val NO_BACKGROUND_CAPTION_STYLE = CaptionStyleCompat(
            Color.WHITE,
            Color.TRANSPARENT,
            Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_OUTLINE,
            Color.BLACK,
            null
        )

        /**
         * 归一化 ExoPlayer 字幕 Cue 列表：
         * 1. 合并同一时间戳共处底部（或顶部）的多条双语文本 Cue 为单个多行 Cue，彻底消除 Media3 CanvasSubtitleOutput 重叠绘制；
         * 2. 清除底部 Cue 写死的 `line`，使播放页「字幕垂直位置（上移/下移）」的 bottomPaddingFraction 对 ASS/VTT/SRT 全部生效；
         * 3. 剥离背景色与绝对/相对字号 Span，确保字号、描边/阴影/底框样式调节即时生效。
         */
        internal fun normalizeCues(cues: List<Cue>): List<Cue> {
            if (cues.isEmpty()) return cues

            val passthrough = mutableListOf<Cue>()
            val bottomGroup = mutableListOf<Cue>()
            val topGroup = mutableListOf<Cue>()

            for (raw in cues) {
                if (raw.bitmap != null) {
                    passthrough += raw
                    continue
                }
                val cleaned = stripCueBackgroundAndSizes(raw)
                val text = cleaned.text
                if (text.isNullOrBlank()) continue

                val centered = cleaned.verticalType == Cue.TYPE_UNSET &&
                    (cleaned.position == Cue.DIMEN_UNSET || cleaned.position in 0.30f..0.70f)
                if (!centered) {
                    passthrough += cleaned
                    continue
                }

                val isTop = (cleaned.lineType == Cue.LINE_TYPE_FRACTION &&
                    cleaned.line != Cue.DIMEN_UNSET &&
                    cleaned.line <= 0.45f) ||
                    (cleaned.lineType == Cue.LINE_TYPE_NUMBER &&
                        cleaned.line != Cue.DIMEN_UNSET &&
                        cleaned.line >= 0f)
                if (isTop) {
                    topGroup += cleaned
                } else {
                    bottomGroup += cleaned
                }
            }

            val result = ArrayList<Cue>(passthrough.size + 2)
            result.addAll(passthrough)

            if (topGroup.isNotEmpty()) {
                val mergedTop = mergeCueTextsTopToBottom(topGroup)
                if (mergedTop.isNotEmpty()) {
                    val anchorLine = if (topGroup.size == 1 && topGroup[0].line != Cue.DIMEN_UNSET) {
                        topGroup[0].line
                    } else {
                        0.06f
                    }
                    val anchorLineType = if (topGroup.size == 1 && topGroup[0].line != Cue.DIMEN_UNSET) {
                        topGroup[0].lineType
                    } else {
                        Cue.LINE_TYPE_FRACTION
                    }
                    result += Cue.Builder()
                        .setText(mergedTop)
                        .setTextAlignment(Layout.Alignment.ALIGN_CENTER)
                        .setLine(anchorLine, anchorLineType)
                        .setLineAnchor(Cue.ANCHOR_TYPE_START)
                        .setPosition(Cue.DIMEN_UNSET)
                        .setPositionAnchor(Cue.TYPE_UNSET)
                        .setSize(Cue.DIMEN_UNSET)
                        .clearWindowColor()
                        .build()
                }
            }

            if (bottomGroup.isNotEmpty()) {
                val mergedBottom = mergeCueTextsTopToBottom(bottomGroup)
                if (mergedBottom.isNotEmpty()) {
                    result += Cue.Builder()
                        .setText(mergedBottom)
                        .setTextAlignment(Layout.Alignment.ALIGN_CENTER)
                        .setLine(Cue.DIMEN_UNSET, Cue.TYPE_UNSET)
                        .setLineAnchor(Cue.TYPE_UNSET)
                        .setPosition(Cue.DIMEN_UNSET)
                        .setPositionAnchor(Cue.TYPE_UNSET)
                        .setSize(Cue.DIMEN_UNSET)
                        .clearWindowColor()
                        .build()
                }
            }

            return result
        }

        private fun mergeCueTextsTopToBottom(group: List<Cue>): CharSequence {
            val ordered = group.sortedBy { cue ->
                when {
                    cue.line == Cue.DIMEN_UNSET -> 100f
                    cue.lineType == Cue.LINE_TYPE_FRACTION -> cue.line
                    cue.lineType == Cue.LINE_TYPE_NUMBER -> 10f + cue.line
                    else -> 100f
                }
            }
            val lines = ArrayList<CharSequence>(ordered.size)
            val seenLines = LinkedHashSet<String>()
            var hasSpanned = false
            for (cue in ordered) {
                val cs = cue.text ?: continue
                val trimmedStr = cs.toString().trim()
                if (trimmedStr.isEmpty() || !seenLines.add(trimmedStr)) continue
                if (cs is Spanned) {
                    hasSpanned = true
                    lines += cs.trim()
                } else {
                    lines += trimmedStr
                }
            }
            if (lines.isEmpty()) return ""
            if (lines.size == 1) return lines[0]
            if (!hasSpanned) {
                return lines.joinToString("\n")
            }
            val sb = SpannableStringBuilder()
            lines.forEachIndexed { idx, line ->
                if (idx > 0) sb.append('\n')
                sb.append(line)
            }
            return sb
        }

        private fun stripCueBackgroundAndSizes(cue: Cue): Cue {
            val base = stripCueBackground(cue)
            val text = base.text
            val cleanedText: CharSequence? = if (text is Spanned) {
                val sizeSpans = text.getSpans(0, text.length, AbsoluteSizeSpan::class.java).toList() +
                    text.getSpans(0, text.length, RelativeSizeSpan::class.java).toList()
                if (sizeSpans.isNotEmpty()) {
                    SpannableStringBuilder(text).apply {
                        sizeSpans.forEach { removeSpan(it) }
                    }
                } else {
                    text
                }
            } else {
                text
            }
            if (cleanedText === text && base.textSize == Cue.DIMEN_UNSET) {
                return base
            }
            val builder = base.buildUpon().setTextSize(Cue.DIMEN_UNSET, Cue.TYPE_UNSET)
            if (cleanedText != null && cleanedText !== text) {
                builder.setText(cleanedText)
            }
            return builder.build()
        }

        internal fun stripCueBackgrounds(cues: List<Cue>): List<Cue> {
            if (cues.isEmpty()) return cues
            return cues.map(::stripCueBackground)
        }

        internal fun stripCueBackground(cue: Cue): Cue {
            val text = cue.text
            val cleanedText: CharSequence? = if (text is Spanned) {
                val bgSpans = text.getSpans(0, text.length, BackgroundColorSpan::class.java)
                if (bgSpans.isNotEmpty()) {
                    SpannableStringBuilder(text).apply {
                        bgSpans.forEach { removeSpan(it) }
                    }
                } else {
                    text
                }
            } else {
                text
            }
            if (!cue.windowColorSet && cleanedText === text) {
                return cue
            }
            val builder = cue.buildUpon().clearWindowColor()
            if (cleanedText != null && cleanedText !== text) {
                builder.setText(cleanedText)
            }
            return builder.build()
        }
    }
}
