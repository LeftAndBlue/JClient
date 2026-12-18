package com.jmgo.jellylite.player.video

import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.player.PlaybackCoordinator
import com.jmgo.jellylite.player.audio.AudioOutputPolicy
import com.jmgo.jellylite.player.engine.EngineSelector

/**
 * 影剧播放控制器（DESIGN §1.2, §2, §4.3, §4.4）：
 * 经 EngineSelector 选择 mpv / Exo 内核，协同 AudioOutputPolicy 完成直放起播、断点续播、音轨/字幕切换与自动连播。
 */
class VideoPlaybackController(
    private val engineSelector: EngineSelector,
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val reporter: PlaybackReporter,
    private val coordinator: PlaybackCoordinator,
    private val audioOutputPolicy: AudioOutputPolicy
) {

    suspend fun play(
        item: BaseItemDto,
        mediaSourceId: String? = null,
        resumeTicks: Long? = null
    ) {
        TODO("M1: 协同停掉音乐/直播，经 EngineSelector 选内核并结合 AudioOutputPolicy 起播 (DESIGN §3.2-D, §4.3, §4.4)")
    }

    suspend fun playNext() {
        TODO("M1: 自动连播下一集并复用当前已选内核 (DESIGN §2 & §4.2)")
    }

    fun switchAudio(trackId: Int) {
        TODO("M1: 切换音轨 (DESIGN §2 Video)")
    }

    fun switchSubtitle(trackId: Int) {
        TODO("M1: 切换内嵌/外挂字幕 (DESIGN §2 Video)")
    }

    suspend fun stop() {
        TODO("M1: 上报最终进度并停止播放 (DESIGN §3.2-D)")
    }
}
