package com.jmgo.jellylite.player.music

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import kotlin.random.Random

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
class MusicQueue(
    private val random: Random = Random.Default
) {

    var items: List<BaseItemDto> = emptyList()
        private set

    var currentIndex: Int = -1
        private set

    var shuffle: Boolean = false
    var repeatMode: RepeatMode = RepeatMode.ALL

    fun current(): BaseItemDto? = items.getOrNull(currentIndex)

    fun replace(tracks: List<BaseItemDto>, startIndex: Int = 0) {
        items = tracks
        currentIndex = if (tracks.isEmpty()) -1 else startIndex.coerceIn(0, tracks.lastIndex)
    }

    fun next(): BaseItemDto? {
        if (items.isEmpty()) return null
        if (repeatMode == RepeatMode.ONE) {
            return items.getOrNull(currentIndex.coerceIn(0, items.lastIndex))
        }
        if (shuffle) {
            if (items.size == 1) {
                return if (repeatMode == RepeatMode.ALL) items[0] else null
            }
            var candidate: Int
            do {
                candidate = random.nextInt(items.size)
            } while (candidate == currentIndex)
            currentIndex = candidate
            return items[currentIndex]
        }

        val nextIdx = currentIndex + 1
        return if (nextIdx < items.size) {
            currentIndex = nextIdx
            items[currentIndex]
        } else if (repeatMode == RepeatMode.ALL) {
            currentIndex = 0
            items[0]
        } else {
            null
        }
    }

    fun prev(): BaseItemDto? {
        if (items.isEmpty()) return null
        if (repeatMode == RepeatMode.ONE) {
            return items.getOrNull(currentIndex.coerceIn(0, items.lastIndex))
        }
        if (currentIndex > 0) {
            currentIndex--
            return items[currentIndex]
        }
        if (repeatMode == RepeatMode.ALL) {
            currentIndex = items.lastIndex
        } else {
            currentIndex = 0
        }
        return items[currentIndex]
    }

    fun jump(index: Int): BaseItemDto? {
        if (index !in items.indices) return null
        currentIndex = index
        return items[currentIndex]
    }

    fun clear() {
        items = emptyList()
        currentIndex = -1
    }
}
