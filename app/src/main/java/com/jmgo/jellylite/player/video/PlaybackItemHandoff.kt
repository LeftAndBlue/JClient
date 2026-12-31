package com.jmgo.jellylite.player.video

import com.jmgo.jellylite.core.network.dto.BaseItemDto

/**
 * 播放页元数据直传缓冲（避免大尺寸 BaseItemDto 通过 Android Bundle IPC 触发 TransactionTooLargeException）：
 * 详情页 / 首页 / 搜索页进入 PlayerFragment 前写入已缓存 DTO，PlayerViewModel 直接零请求命中起播。
 */
object PlaybackItemHandoff {

    private const val MAX_SLOTS = 8

    private val entries = object : LinkedHashMap<String, BaseItemDto>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, BaseItemDto>?): Boolean {
            return size > MAX_SLOTS
        }
    }

    @Synchronized
    fun put(item: BaseItemDto) {
        entries[item.id] = item
    }

    @Synchronized
    fun peek(itemId: String): BaseItemDto? = entries[itemId]

    @Synchronized
    fun take(itemId: String): BaseItemDto? = entries.remove(itemId)

    @Synchronized
    fun clear() {
        entries.clear()
    }
}
