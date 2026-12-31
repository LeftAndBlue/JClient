package com.jmgo.jellylite.player.mpv

import android.content.Context
import android.view.Surface
import com.jmgo.jellylite.core.settings.SubtitleBackgroundStyle
import com.jmgo.jellylite.core.settings.SubtitleSizeOption
import com.jmgo.jellylite.core.settings.SubtitleStyleConfig
import com.jmgo.jellylite.player.engine.AspectRatioMode
import com.jmgo.jellylite.player.engine.EngineEvent
import com.jmgo.jellylite.player.engine.EngineKind
import com.jmgo.jellylite.player.engine.EngineState
import com.jmgo.jellylite.player.engine.EngineTrack
import com.jmgo.jellylite.player.engine.ExternalSubtitle
import com.jmgo.jellylite.player.engine.PlaybackEngine
import com.jmgo.jellylite.player.engine.PlaybackMode
import com.jmgo.jellylite.player.engine.PlaybackRequest
import dev.jdtech.mpv.MPVLib
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

/**
 * 统一 libmpv 播放内核封装单例（DESIGN §1.1, §2, §4）。
 *
 * 关键设计约束（DESIGN §4.2 坑点 1）：
 * 切集 / 切台 / 切歌期间不得调用 `destroy()` + `create()` 重建 [MPVLib]，
 * 应保持单一实例运行并通过 `loadfile <url> replace` 切换媒体，避免黑屏与切集卡顿。
 */
class MpvEngine : PlaybackEngine {

    private var mpv: MPVLib? = null
    private var attachedSurface: Surface? = null

    @Volatile
    private var pendingSubtitles: List<ExternalSubtitle> = emptyList()

    @Volatile
    private var lastPosEmitAtMs: Long = 0L

    @Volatile
    private var lastEmittedPosSec: Double = -1.0

    @Volatile
    private var voConfigured: Boolean = false

    @Volatile
    private var voOutWidth: Long = 0L

    @Volatile
    private var currentSubtitleStyle: SubtitleStyleConfig = SubtitleStyleConfig.DEFAULT

    @Volatile
    private var fastSeekMode: Boolean = false

    override val kind: EngineKind = EngineKind.MPV

    private val _state = MutableStateFlow(EngineState())
    override val state: StateFlow<EngineState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 32)
    override val events: SharedFlow<EngineEvent> = _events.asSharedFlow()

    private val bridge = MpvEventBridge(
        onEventId = ::handleMpvEvent,
        onEndFile = ::handleEndFile,
        onPropertyLong = ::handlePropertyLong,
        onPropertyDouble = ::handlePropertyDouble,
        onPropertyBoolean = ::handlePropertyBoolean,
        onPropertyString = ::handlePropertyString
    )

    @Synchronized
    override fun ensureInitialized(context: Context) {
        if (mpv != null) return

        val instance = MPVLib.create(context.applicationContext)
            ?: throw IllegalStateException("MPVLib.create 返回 null")
        for ((key, value) in MpvOptions.defaults) {
            instance.setOptionString(key, value)
        }
        instance.setOptionString("force-window", "no")
        instance.setOptionString("idle", "yes")
        instance.setOptionString("keep-open", "no")
        // 兜底中文字体路径（上机微调：DESIGN §4.2 坑点 2）
        instance.setOptionString("sub-fonts-dir", "/system/fonts")
        instance.setOptionString("osd-fonts-dir", "/system/fonts")
        instance.setOptionString("sub-font", "Noto Sans CJK SC")

        instance.init()
        instance.addObserver(bridge)
        instance.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        instance.observeProperty("duration", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        instance.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        instance.observeProperty("idle-active", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        instance.observeProperty("vo-configured", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        instance.observeProperty("video-out-params/w", MPVLib.MpvFormat.MPV_FORMAT_INT64)
        instance.observeProperty("track-list", MPVLib.MpvFormat.MPV_FORMAT_NONE)
        instance.observeProperty("track-list/count", MPVLib.MpvFormat.MPV_FORMAT_INT64)

        applySubtitleStyleToMpv(instance, currentSubtitleStyle)
        mpv = instance
    }

    override fun attachSurface(surface: Surface) {
        attachSurface(surface, 0, 0)
    }

    fun attachSurface(surface: Surface, width: Int, height: Int) {
        val instance = mpv ?: return
        if (attachedSurface === surface) {
            if (width > 0 && height > 0) {
                instance.setPropertyString("android-surface-size", "${width}x${height}")
            }
            return
        }
        attachedSurface = surface
        instance.attachSurface(surface)
        if (width > 0 && height > 0) {
            instance.setPropertyString("android-surface-size", "${width}x${height}")
        }
        instance.setPropertyString("force-window", "yes")
        instance.setPropertyString("vo", "gpu")
    }

    fun setSurfaceSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        mpv?.setPropertyString("android-surface-size", "${width}x${height}")
    }

    override fun detachSurface() {
        val instance = mpv ?: return
        if (attachedSurface == null) return
        attachedSurface = null
        instance.setPropertyString("vo", "null")
        instance.setPropertyString("force-window", "no")
        instance.detachSurface()
    }

    override fun load(request: PlaybackRequest) {
        setMode(request.mode)
        pendingSubtitles = request.externalSubtitles
        loadFile(
            url = request.url,
            startSec = request.startSec,
            headers = request.headers
        )
    }

    fun setMode(mode: PlaybackMode) {
        _state.update { it.copy(mode = mode) }
        val instance = mpv ?: return
        when (mode) {
            PlaybackMode.VIDEO -> {
                instance.setPropertyString("vid", "auto")
                instance.setPropertyString("cache-secs", MpvOptions.DEFAULT_CACHE_SECS)
            }
            PlaybackMode.MUSIC -> {
                instance.setPropertyString("vid", "no")
                instance.setPropertyString(MpvOptions.AUDIO_SPDIF, "")
            }
            PlaybackMode.LIVE_TV -> {
                instance.setPropertyString("vid", "auto")
                instance.setPropertyString("cache-secs", MpvOptions.LIVE_TV_CACHE_SECS)
                instance.setPropertyString(MpvOptions.AUDIO_SPDIF, "")
            }
        }
    }

    fun setAudioSpdif(value: String) {
        mpv?.setPropertyString(MpvOptions.AUDIO_SPDIF, value)
    }

    fun loadFile(
        url: String,
        startSec: Double? = null,
        headers: Map<String, String> = emptyMap()
    ) {
        val safeStart = (startSec ?: 0.0).coerceAtLeast(0.0)
        lastPosEmitAtMs = 0L
        lastEmittedPosSec = safeStart
        voConfigured = false
        voOutWidth = 0L
        _state.update {
            it.copy(
                positionSec = safeStart,
                durationSec = 0.0,
                paused = false,
                firstFrameRendered = false,
                audioTracks = emptyList(),
                subtitleTracks = emptyList(),
                speed = 1.0
            )
        }

        val instance = mpv ?: return
        // 重置上一部媒体残留的倍速、暂停与手动轨道覆盖，防止跨场景污染
        instance.setPropertyDouble("speed", 1.0)
        instance.setPropertyBoolean("pause", false)
        instance.setPropertyString("aid", "auto")
        val targetSid = if (_state.value.mode == PlaybackMode.MUSIC) "no" else "auto"
        instance.setPropertyString("sid", targetSid)

        // mpv http-header-fields 以逗号分隔多个 header；空 headers 时务必清空，防止旧 Token 泄露至外部流
        val formatted = if (headers.isNotEmpty()) {
            headers.entries.joinToString(",") { "${it.key}: ${it.value}" }
        } else {
            ""
        }
        instance.setPropertyString("http-header-fields", formatted)

        if (startSec != null && startSec > 0.0) {
            instance.setPropertyString("start", String.format(Locale.US, "%.3f", startSec))
        } else {
            instance.setPropertyString("start", "none")
        }
        instance.command(arrayOf("loadfile", url, "replace"))
    }

    override fun togglePause() {
        mpv?.command(arrayOf("cycle", "pause"))
    }

    override fun setPaused(paused: Boolean) {
        mpv?.setPropertyBoolean("pause", paused)
    }

    override fun seekRelative(seconds: Double) {
        mpv?.command(arrayOf("seek", String.format(Locale.US, "%.3f", seconds), "relative"))
    }

    override fun seekAbsolute(seconds: Double) {
        seekAbsolute(seconds, keyframeOnly = fastSeekMode)
    }

    override fun seekAbsolute(seconds: Double, keyframeOnly: Boolean) {
        val mode = if (keyframeOnly || fastSeekMode) "absolute+keyframes" else "absolute"
        mpv?.command(arrayOf("seek", String.format(Locale.US, "%.3f", seconds.coerceAtLeast(0.0)), mode))
    }

    override fun setFastSeekMode(enabled: Boolean) {
        fastSeekMode = enabled
    }

    override fun setAudioTrack(trackId: Int) {
        mpv?.setPropertyInt("aid", trackId)
        _state.update { st ->
            st.copy(audioTracks = st.audioTracks.map { it.copy(selected = it.id == trackId) })
        }
    }

    override fun setSubtitleTrack(trackId: Int) {
        val instance = mpv ?: return
        if (trackId < 0) {
            instance.setPropertyString("sid", "no")
        } else {
            instance.setPropertyInt("sid", trackId)
        }
        _state.update { st ->
            st.copy(subtitleTracks = st.subtitleTracks.map { it.copy(selected = it.id == trackId) })
        }
    }

    fun addSubtitle(url: String, title: String? = null, lang: String? = null) {
        mpv?.command(arrayOf("sub-add", url, "auto", title.orEmpty(), lang.orEmpty()))
    }

    override fun setSpeed(speed: Double) {
        val clamped = speed.coerceIn(0.25, 4.0)
        mpv?.setPropertyDouble("speed", clamped)
        _state.update { it.copy(speed = clamped) }
    }

    override fun setAspectRatioMode(mode: AspectRatioMode) {
        val instance = mpv
        when (mode) {
            AspectRatioMode.FIT -> {
                instance?.setPropertyString("video-aspect-override", "-1")
                instance?.setPropertyDouble("panscan", 0.0)
                instance?.setPropertyString("keepaspect", "yes")
            }
            AspectRatioMode.RATIO_16_9 -> {
                instance?.setPropertyString("video-aspect-override", "16:9")
                instance?.setPropertyDouble("panscan", 0.0)
                instance?.setPropertyString("keepaspect", "yes")
            }
            AspectRatioMode.FILL -> {
                instance?.setPropertyString("video-aspect-override", "-1")
                instance?.setPropertyDouble("panscan", 1.0)
                instance?.setPropertyString("keepaspect", "yes")
            }
        }
        _state.update { it.copy(aspectRatioMode = mode) }
    }

    override fun setSubtitleStyle(style: SubtitleStyleConfig) {
        currentSubtitleStyle = style
        mpv?.let { applySubtitleStyleToMpv(it, style) }
    }

    override fun setSubtitleScale(scale: Double) {
        val clamped = scale.coerceIn(0.5, 2.5)
        currentSubtitleStyle = currentSubtitleStyle.copy(size = SubtitleSizeOption.fromScale(clamped))
        mpv?.setPropertyDouble("sub-scale", clamped)
    }

    override fun setSubtitleDelay(delaySec: Double) {
        val clamped = delaySec.coerceIn(-30.0, 30.0)
        mpv?.setPropertyDouble("sub-delay", clamped)
    }

    override fun setSubtitlePos(pos: Int) {
        val clamped = SubtitleStyleConfig.clampPosition(pos)
        currentSubtitleStyle = currentSubtitleStyle.copy(bottomPosition = clamped)
        mpv?.setPropertyInt("sub-pos", clamped)
    }

    private fun applySubtitleStyleToMpv(instance: MPVLib, style: SubtitleStyleConfig) {
        instance.setPropertyDouble("sub-scale", style.scale.coerceIn(0.5, 2.5))
        instance.setPropertyInt("sub-pos", SubtitleStyleConfig.clampPosition(style.bottomPosition))
        instance.setPropertyString("sub-color", style.textColor.mpvColor)
        instance.setPropertyString("sub-bold", if (style.bold) "yes" else "no")
        when (style.backgroundStyle) {
            SubtitleBackgroundStyle.OUTLINE -> {
                instance.setPropertyString("sub-border-style", "outline-and-shadow")
                instance.setPropertyString("sub-border-color", "0.0/0.0/0.0/1.0")
                instance.setPropertyDouble("sub-border-size", 2.4)
                instance.setPropertyDouble("sub-shadow-offset", 1.0)
                instance.setPropertyString("sub-back-color", "#00000000")
            }
            SubtitleBackgroundStyle.SHADOW -> {
                instance.setPropertyString("sub-border-style", "outline-and-shadow")
                instance.setPropertyString("sub-border-color", "0.0/0.0/0.0/0.85")
                instance.setPropertyDouble("sub-border-size", 0.8)
                instance.setPropertyDouble("sub-shadow-offset", 2.4)
                instance.setPropertyString("sub-back-color", "#00000000")
            }
            SubtitleBackgroundStyle.TRANSLUCENT_BOX -> {
                instance.setPropertyString("sub-border-style", "opaque-box")
                instance.setPropertyString("sub-border-color", "0.0/0.0/0.0/0.0")
                instance.setPropertyDouble("sub-border-size", 2.0)
                instance.setPropertyDouble("sub-shadow-offset", 0.0)
                instance.setPropertyString("sub-back-color", "0.0/0.0/0.0/0.55")
            }
        }
        val needsAssOverride = !style.isDefaultAppearance ||
            style.bottomPosition != SubtitleStyleConfig.DEFAULT_POSITION
        val assOverrideMode = when {
            needsAssOverride -> "force"
            style.size != SubtitleSizeOption.DEFAULT -> "scale"
            else -> "no"
        }
        instance.setPropertyString("sub-ass-override", assOverrideMode)
        instance.setPropertyString(
            "sub-ass-force-margins",
            if (style.bottomPosition != SubtitleStyleConfig.DEFAULT_POSITION) "yes" else "no"
        )
    }

    override fun stop() {
        pendingSubtitles = emptyList()
        mpv?.command(arrayOf("stop"))
    }

    @Synchronized
    override fun release() {
        pendingSubtitles = emptyList()
        attachedSurface = null
        val instance = mpv ?: return
        mpv = null
        instance.removeObserver(bridge)
        instance.destroy()
    }

    private fun handleMpvEvent(eventId: Int) {
        when (eventId) {
            MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> {
                val subs = pendingSubtitles
                pendingSubtitles = emptyList()
                subs.forEach { sub ->
                    addSubtitle(sub.url, sub.title, sub.lang)
                }
                mpv?.setPropertyString("start", "none")
                refreshTracks()
                _events.tryEmit(EngineEvent.FileLoaded)
            }
            MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
                _events.tryEmit(EngineEvent.PlaybackRestart)
            }
        }
    }

    private fun handleEndFile(reason: Int, error: Int) {
        if (reason == 0) {
            val durSec = _state.value.durationSec
            if (durSec > 0.0) {
                _state.update { it.copy(positionSec = durSec) }
            }
        }
        _events.tryEmit(EngineEvent.EndFile(reason = reason, error = error))
        if (reason == MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_ERROR) {
            _events.tryEmit(EngineEvent.Error(code = error, message = "mpv 播放失败 ($error)"))
        }
    }

    private fun handlePropertyDouble(property: String, value: Double) {
        when (property) {
            "time-pos" -> {
                val clamped = value.coerceAtLeast(0.0)
                val now = System.currentTimeMillis()
                // libmpv 每帧（24-60fps）都会回调 time-pos，做 200ms 节流大幅减少主线程收集器唤醒
                if (now - lastPosEmitAtMs >= POS_THROTTLE_MS ||
                    kotlin.math.abs(clamped - lastEmittedPosSec) >= 0.25
                ) {
                    lastPosEmitAtMs = now
                    lastEmittedPosSec = clamped
                    _state.update { it.copy(positionSec = clamped) }
                }
            }
            "duration" -> _state.update { it.copy(durationSec = value.coerceAtLeast(0.0)) }
        }
    }

    private fun handlePropertyLong(property: String, value: Long) {
        when (property) {
            "video-out-params/w" -> {
                voOutWidth = value
                if (voConfigured && voOutWidth > 0L) {
                    _state.update { it.copy(firstFrameRendered = true) }
                }
            }
            "track-list/count" -> {
                refreshTracks()
            }
        }
    }

    private fun handlePropertyBoolean(property: String, value: Boolean) {
        when (property) {
            "pause" -> _state.update { it.copy(paused = value) }
            "idle-active" -> _state.update { it.copy(idle = value) }
            "vo-configured" -> {
                voConfigured = value
                if (voConfigured && voOutWidth > 0L) {
                    _state.update { it.copy(firstFrameRendered = true) }
                }
            }
        }
    }

    private fun handlePropertyString(property: String, @Suppress("UNUSED_PARAMETER") value: String) {
        if (property == "track-list") {
            refreshTracks()
        }
    }

    private fun refreshTracks() {
        val instance = mpv ?: return
        val count = instance.getPropertyInt("track-list/count") ?: return
        val audios = mutableListOf<EngineTrack>()
        val subs = mutableListOf<EngineTrack>()
        for (i in 0 until count) {
            val type = instance.getPropertyString("track-list/$i/type") ?: continue
            val id = instance.getPropertyInt("track-list/$i/id") ?: continue
            val title = instance.getPropertyString("track-list/$i/title")
            val lang = instance.getPropertyString("track-list/$i/lang")
            val external = instance.getPropertyBoolean("track-list/$i/external") ?: false
            val selected = instance.getPropertyBoolean("track-list/$i/selected") ?: false
            val track = EngineTrack(
                id = id,
                type = type,
                title = title,
                lang = lang,
                external = external,
                selected = selected
            )
            when (type) {
                "audio" -> audios += track
                "sub" -> subs += track
            }
        }
        _state.update { it.copy(audioTracks = audios, subtitleTracks = subs) }
    }

    companion object {
        private const val POS_THROTTLE_MS = 200L
    }
}
