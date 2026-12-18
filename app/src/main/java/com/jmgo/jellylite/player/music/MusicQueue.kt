package com.jmgo.jellylite.player.music

import com.jmgo.jellylite.core.network.dto.BaseItemDto

/**
 * 音乐播放循环模式（DESIGN §2 Music 模块）。
 */
enum class RepeatMode {
    OFF,
    ONE,
    ALL
}

/**
 * 音乐播放队列模型（DESIGN §2 Music 模块）。
 */
class MusicQueue {

    var items: List<BaseItemDto> = emptyList()
        private set

    var currentIndex: Int = -1
        private set

    var shuffle: Boolean = false
    var repeatMode: RepeatMode = RepeatMode.ALL

    fun replace(tracks: List<BaseItemDto>, startIndex: Int = 0) {
        TODO("M3: 替换播放队列并设置当前索引")
    }

    fun next(): BaseItemDto? {
        TODO("M3: 依据 shuffle 与 repeatMode 计算并移动到下一首")
    }

    fun prev(): BaseItemDto? {
        TODO("M3: 计算并移动到上一首")
    }

    fun jump(index: Int): BaseItemDto? {
        TODO("M3: 跳转到指定曲目")
    }

    fun clear() {
        TODO("M3: 清空音乐队列")
    }
}
