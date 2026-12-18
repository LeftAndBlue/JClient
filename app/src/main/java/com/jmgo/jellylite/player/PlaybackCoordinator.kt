package com.jmgo.jellylite.player

import com.jmgo.jellylite.player.exo.ExoEngine
import com.jmgo.jellylite.player.mpv.MpvEngine

/**
 * 视频 / 音乐 / 直播互斥及双内核 Surface 互斥协调器（DESIGN §4.2-3 & §4.3）。
 *
 * M1 阶段仅涉及点播视频，音乐与直播互斥待 M3 落地后接通（M1 内绝不触发 M3 TODO）。
 */
class PlaybackCoordinator(
    private val mpvEngine: MpvEngine,
    private val exoEngine: ExoEngine
) {

    suspend fun prepareForVideo() {
        // M1: 双内核间的停止与 Surface 解绑由 VideoPlaybackController 在选核后按需执行；
        // M3 落地后在此补充停止音乐队列与关闭活跃 LiveStreamId。
    }

    suspend fun prepareForMusic() {
        TODO("M3: 关闭活跃直播流与 ExoEngine，切换 MpvEngine 为 MUSIC(vid=no) 模式 (DESIGN §4.2-3)")
    }

    suspend fun prepareForLiveTv() {
        TODO("M3: 停止音乐队列与 ExoEngine，切换 MpvEngine 为 LIVE_TV 模式 (DESIGN §4.2-3)")
    }

    suspend fun stopAll() {
        mpvEngine.stop()
        exoEngine.stop()
    }
}
