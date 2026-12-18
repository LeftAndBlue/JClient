package com.jmgo.jellylite.player.video

import com.jmgo.jellylite.core.network.JellyfinApiClient

/**
 * 影剧播放进度同步器（DESIGN §3.2-D）：
 * 开始上报、每 15 秒及暂停/快进定时上报、停止时最终上报 PositionTicks。
 */
class PlaybackReporter(
    private val apiClient: JellyfinApiClient
) {

    fun onStart(
        itemId: String,
        mediaSourceId: String?,
        playSessionId: String? = null,
        positionTicks: Long = 0L
    ) {
        TODO("M1: 上报 POST /Sessions/Playing 并启动 15 秒周期进度上报协程 (DESIGN §3.2-D)")
    }

    fun onProgress(positionTicks: Long, isPaused: Boolean) {
        TODO("M1: 立即上报 POST /Sessions/Playing/Progress (DESIGN §3.2-D)")
    }

    fun onStopped(positionTicks: Long) {
        TODO("M1: 取消周期任务并上报 POST /Sessions/Playing/Stopped (DESIGN §3.2-D)")
    }
}
