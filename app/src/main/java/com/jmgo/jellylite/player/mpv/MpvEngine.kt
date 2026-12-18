package com.jmgo.jellylite.player.mpv

import android.content.Context
import android.view.Surface
import com.jmgo.jellylite.player.engine.EngineEvent
import com.jmgo.jellylite.player.engine.EngineKind
import com.jmgo.jellylite.player.engine.EngineState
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

/**
 * 统一 libmpv 播放内核封装单例（DESIGN §1.1, §2, §4）。
 *
 * 关键设计约束（DESIGN §4.2 坑点 1）：
 * 切集 / 切台 / 切歌期间不得调用 `destroy()` + `create()` 重建 [MPVLib]，
 * 应保持单一实例运行并通过 `loadfile <url> replace` 切换媒体，避免黑屏与切集卡顿。
 */
class MpvEngine : PlaybackEngine {

    private var mpv: MPVLib? = null

    override val kind: EngineKind = EngineKind.MPV

    private val _state = MutableStateFlow(EngineState())
    override val state: StateFlow<EngineState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 16)
    override val events: SharedFlow<EngineEvent> = _events.asSharedFlow()

    override fun ensureInitialized(context: Context) {
        TODO("M1: 调用 MPVLib.create(context) 注入 MpvOptions.defaults 后 init() 并注册观察属性 (DESIGN §4.1)")
    }

    override fun attachSurface(surface: Surface) {
        TODO("M1: 调用 mpv?.attachSurface(surface) (DESIGN §4.2)")
    }

    override fun detachSurface() {
        TODO("M1: 调用 mpv?.detachSurface() (DESIGN §4.2)")
    }

    override fun load(request: PlaybackRequest) {
        TODO("M1: 内部组合 setMode(request.mode) / loadFile(...) / addSubtitle(...) 执行统一加载 (DESIGN §4.2 & §4.3)")
    }

    fun setMode(mode: PlaybackMode) {
        TODO("M1/M3: 切换 vid=auto|no 与 cache-secs (VIDEO=20s, LIVE_TV=5s) (DESIGN §4.2)")
    }

    fun loadFile(
        url: String,
        startSec: Double? = null,
        headers: Map<String, String> = emptyMap()
    ) {
        TODO("M1: 设置 http-header-fields / start 后执行 loadfile <url> replace (DESIGN §3.1 & §4.2)")
    }

    override fun togglePause() {
        TODO("M1: 切换 pause 属性")
    }

    override fun setPaused(paused: Boolean) {
        TODO("M1: 设置 pause 属性")
    }

    override fun seekRelative(seconds: Double) {
        TODO("M1: 执行 mpv command seek <seconds> relative (DESIGN §5)")
    }

    override fun seekAbsolute(seconds: Double) {
        TODO("M1: 执行 mpv command seek <seconds> absolute")
    }

    override fun setAudioTrack(trackId: Int) {
        TODO("M1: 设置 aid 属性切换音轨 (DESIGN §2 Video)")
    }

    override fun setSubtitleTrack(trackId: Int) {
        TODO("M1: 设置 sid 属性切换字幕 (DESIGN §2 Video)")
    }

    fun addSubtitle(url: String, title: String? = null, lang: String? = null) {
        TODO("M1: 通过 sub-add 命令挂载 Jellyfin 外挂字幕 (DESIGN §2 & §3.2-D)")
    }

    override fun setSpeed(speed: Double) {
        TODO("M1: 设置 speed 属性调整播放倍速 (DESIGN §5)")
    }

    override fun stop() {
        TODO("M1: 执行 mpv command stop 但保留 MPVLib 实例")
    }

    override fun release() {
        TODO("M1: 仅在应用退出时销毁 mpv?.destroy() 并清空引用")
    }
}
