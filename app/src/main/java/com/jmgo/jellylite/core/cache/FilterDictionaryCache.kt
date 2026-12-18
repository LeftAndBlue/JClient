package com.jmgo.jellylite.core.cache

import com.jmgo.jellylite.core.network.dto.QueryFiltersLegacy

/**
 * 媒体库筛选字典（类型 / 年份）会话级缓存（DESIGN §2 & §3.2-B）。
 */
class FilterDictionaryCache {

    private val map = mutableMapOf<String, QueryFiltersLegacy>()

    @Synchronized
    fun get(libraryId: String): QueryFiltersLegacy? = map[libraryId]

    @Synchronized
    fun put(libraryId: String, filters: QueryFiltersLegacy) {
        map[libraryId] = filters
    }

    @Synchronized
    fun clear() {
        map.clear()
    }
}
