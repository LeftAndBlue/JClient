package com.jmgo.jellylite.core.cache

import android.util.LruCache

/**
 * 内存级 SWR（Stale-While-Revalidate）缓存（DESIGN §1.2 & §2）。
 * 切库先出缓存再静默刷新。
 */
class SwrCache<K : Any, V : Any>(
    maxEntries: Int = 64
) {

    data class Entry<V>(
        val value: V,
        val cachedAtMs: Long,
        val ttlMs: Long
    )

    private val lru = LruCache<K, Entry<V>>(maxEntries)

    fun get(key: K): Entry<V>? {
        TODO("M1: 读取缓存条目并标记是否过期")
    }

    fun put(key: K, value: V, ttlMs: Long) {
        TODO("M1: 写入缓存条目")
    }

    fun invalidate(key: K) {
        TODO("M1: 移除指定缓存键")
    }

    fun clear() {
        TODO("M1: 清空全部缓存")
    }

    suspend fun getOrFetch(
        key: K,
        ttlMs: Long,
        fetch: suspend () -> V,
        onRefreshed: ((V) -> Unit)? = null
    ): V {
        TODO("M1: 命中缓存先返回旧值，过期则静默拉新并回调 onRefreshed")
    }
}
