package com.jmgo.jellylite.player

import com.jmgo.jellylite.player.engine.PlaybackMode
import com.jmgo.jellylite.player.exo.ExoEngine
import com.jmgo.jellylite.player.mpv.MpvEngine

/**
 * 视频 / 音乐 / 直播互斥及双内核 Surface 互斥协调器（DESIGN §4.2-3 & §4.3）。
 * 通过回调钩子通知 MusicPlayer 与 LiveTvSession 清理，避免与底层播放器产生循环依赖。
 */
class PlaybackCoordinator(
    private val mpvEngine: MpvEngine,
    private val exoEngine: ExoEngine
) {

    var onStopMusic: (() -> Unit)? = null
    var onCloseLiveTv: (suspend () -> Unit)? = null

    suspend fun prepareForVideo() {
        onStopMusic?.invoke()
        onCloseLiveTv?.invoke()
    }

    suspend fun prepareForMusic() {
        onCloseLiveTv?.invoke()
        exoEngine.stop()
        exoEngine.detachSurface()
        mpvEngine.detachSurface()
        mpvEngine.setMode(PlaybackMode.MUSIC)
    }

    suspend fun prepareForLiveTv() {
        onStopMusic?.invoke()
        exoEngine.stop()
        exoEngine.detachSurface()
        mpvEngine.setMode(PlaybackMode.LIVE_TV)
    }

    suspend fun stopAll() {
        onStopMusic?.invoke()
        onCloseLiveTv?.invoke()
        mpvEngine.stop()
        exoEngine.stop()
    }
}
