package com.jmgo.jellylite.core.cache

import com.jmgo.jellylite.core.network.dto.QueryFiltersLegacy

/**
 * 媒体库筛选字典（类型 / 年份）会话级缓存（DESIGN §2 & §3.2-B）。
 */
class FilterDictionaryCache {

    fun get(libraryId: String): QueryFiltersLegacy? {
        TODO("M2: 读取指定媒体库已缓存的类型/年份字典")
    }

    fun put(libraryId: String, filters: QueryFiltersLegacy) {
        TODO("M2: 缓存指定媒体库的类型/年份字典")
    }

    fun clear() {
        TODO("M2: 清空全部筛选字典缓存")
    }
}
