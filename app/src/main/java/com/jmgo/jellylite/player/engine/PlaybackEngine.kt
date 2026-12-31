package com.jmgo.jellylite.player.engine

import android.content.Context
import android.view.Surface
import com.jmgo.jellylite.core.settings.SubtitleStyleConfig
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 统一播放内核接口（DESIGN §1.2 & §4.3）。
 * 分别由 MpvEngine（主内核）与 ExoEngine（DV 专用内核）实现。
 */
interface PlaybackEngine {
    val kind: EngineKind
    val state: StateFlow<EngineState>
    val events: SharedFlow<EngineEvent>

    fun ensureInitialized(context: Context)
    fun attachSurface(surface: Surface)
    fun detachSurface()
    fun load(request: PlaybackRequest)
    fun togglePause()
    fun setPaused(paused: Boolean)
    fun seekRelative(seconds: Double)
    fun seekAbsolute(seconds: Double)
    fun seekAbsolute(seconds: Double, keyframeOnly: Boolean) {
        seekAbsolute(seconds)
    }
    fun setFastSeekMode(enabled: Boolean) {}
    fun setAudioTrack(trackId: Int)
    fun setSubtitleTrack(trackId: Int)
    fun setSpeed(speed: Double)
    fun setAspectRatioMode(mode: AspectRatioMode) {}
    fun setSubtitleStyle(style: SubtitleStyleConfig) {}
    fun setSubtitleScale(scale: Double) {}
    fun setSubtitleDelay(delaySec: Double) {}
    fun setSubtitlePos(pos: Int) {}
    fun stop()
    fun release()
}
