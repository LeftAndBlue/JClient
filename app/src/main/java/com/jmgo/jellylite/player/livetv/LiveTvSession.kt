package com.jmgo.jellylite.player.livetv

import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.player.PlaybackCoordinator
import com.jmgo.jellylite.player.mpv.MpvEngine

/**
 * 直播电视会话管理（DESIGN §1.2, §2, §3.2-F, §4.2）。
 *
 * 关键约束（DESIGN §3.2-F）：
 * 切台或退出直播播放页时，必须调用 `POST /LiveTv/LiveStreams/Close?liveStreamId={lsId}`
 * 释放服务端 Tuner 连接数，避免后续黑屏。
 */
class LiveTvSession(
    private val mpvEngine: MpvEngine,
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val coordinator: PlaybackCoordinator
) {

    var currentChannel: BaseItemDto? = null
        private set

    var activeLiveStreamId: String? = null
        private set

    suspend fun openChannel(channel: BaseItemDto) {
        TODO("M3: 异步关闭旧 LiveStreamId 后请求 PlaybackInfo 并以 cache-secs=5 起播 (DESIGN §3.2-F & §4.2)")
    }

    suspend fun zap(channels: List<BaseItemDto>, delta: Int) {
        TODO("M3: 上下键切台 (DESIGN §5 直播播放页)")
    }

    suspend fun closeCurrent() {
        TODO("M3: 关闭当前 LiveStreamId 释放服务端 Tuner 并停止播放 (DESIGN §3.2-F)")
    }
}
