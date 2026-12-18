package com.jmgo.jellylite.player

import com.jmgo.jellylite.player.exo.ExoEngine
import com.jmgo.jellylite.player.mpv.MpvEngine

/**
 * 视频 / 音乐 / 直播互斥及双内核 Surface 互斥协调器（DESIGN §4.2-3 & §4.3）。
 *
 * - 点播视频或直播前：自动停止音乐队列并清空迷你栏；切换内核前停掉另一内核并解绑 Surface；
 * - 进入音乐播放前：自动关闭活跃的 LiveStreamId 与 ExoEngine。
 */
class PlaybackCoordinator(
    private val mpvEngine: MpvEngine,
    private val exoEngine: ExoEngine
) {

    suspend fun prepareForVideo() {
        TODO("M1/M3: 停止音乐队列与活跃直播流，协调双内核 Surface 切换 (DESIGN §4.2-3 & §4.3)")
    }

    suspend fun prepareForMusic() {
        TODO("M3: 关闭活跃直播流与 ExoEngine，切换 MpvEngine 为 MUSIC(vid=no) 模式 (DESIGN §4.2-3)")
    }

    suspend fun prepareForLiveTv() {
        TODO("M3: 停止音乐队列与 ExoEngine，切换 MpvEngine 为 LIVE_TV 模式 (DESIGN §4.2-3)")
    }

    suspend fun stopAll() {
        TODO("M1/M3: 停止所有活跃会话与双内核播放")
    }
}
