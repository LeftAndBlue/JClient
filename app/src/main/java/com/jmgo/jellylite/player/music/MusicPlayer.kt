package com.jmgo.jellylite.player.music

import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.player.PlaybackCoordinator
import com.jmgo.jellylite.player.mpv.MpvEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 音乐播放器（DESIGN §1.2, §2, §4.2）。
 * 复用 MpvEngine(vid=no) 无损直放，退回浏览页保持运行并由底部迷你栏控制。
 */
class MusicPlayer(
    private val mpvEngine: MpvEngine,
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val coordinator: PlaybackCoordinator
) {

    val queue: MusicQueue = MusicQueue()

    private val _nowPlaying = MutableStateFlow<BaseItemDto?>(null)
    val nowPlaying: StateFlow<BaseItemDto?> = _nowPlaying.asStateFlow()

    suspend fun playQueue(tracks: List<BaseItemDto>, startIndex: Int = 0) {
        TODO("M3: 协同关闭活跃直播/视频后以 vid=no 起播队列曲目 (DESIGN §4.2)")
    }

    fun togglePause() {
        TODO("M3: 暂停/恢复当前曲目")
    }

    suspend fun next() {
        TODO("M3: 切下一首 (loadfile replace)")
    }

    suspend fun prev() {
        TODO("M3: 切上一首 (loadfile replace)")
    }

    fun stop() {
        TODO("M3: 停止音乐并清空迷你栏状态")
    }
}
