package com.jmgo.jellylite.core.cache

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 纯 JVM 内存级 SWR（Stale-While-Revalidate）缓存（DESIGN §1.2 & §2）。
 * 基于 LinkedHashMap 访问序实现 LRU 淘汰；命中过期条目先返回旧值再后台静默刷新。
 */
class SwrCache<K : Any, V : Any>(
    private val maxEntries: Int = 64,
    private val nowMs: () -> Long = System::currentTimeMillis
) {

    data class Entry<V>(
        val value: V,
        val cachedAtMs: Long,
        val ttlMs: Long
    ) {
        fun isStale(now: Long): Boolean = (now - cachedAtMs) >= ttlMs
    }

    private val map = object : LinkedHashMap<K, Entry<V>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, Entry<V>>?): Boolean {
            return size > maxEntries
        }
    }
    private val refreshingKeys = HashSet<K>()

    @Synchronized
    fun get(key: K): Entry<V>? = map[key]

    @Synchronized
    fun put(key: K, value: V, ttlMs: Long) {
        map[key] = Entry(
            value = value,
            cachedAtMs = nowMs(),
            ttlMs = ttlMs
        )
    }

    @Synchronized
    fun invalidate(key: K) {
        map.remove(key)
    }

    @Synchronized
    fun clear() {
        map.clear()
        refreshingKeys.clear()
    }

    suspend fun getOrFetch(
        key: K,
        ttlMs: Long,
        scope: CoroutineScope,
        fetch: suspend () -> V,
        onRefreshed: ((V) -> Unit)? = null
    ): V {
        val cached = get(key)
        if (cached != null) {
            if (cached.isStale(nowMs())) {
                val shouldLaunch = synchronized(this) { refreshingKeys.add(key) }
                if (shouldLaunch) {
                    scope.launch {
                        try {
                            val fresh = fetch()
                            put(key, fresh, ttlMs)
                            onRefreshed?.invoke(fresh)
                        } catch (_: Throwable) {
                            // 后台静默刷新失败不打断界面展示旧值
                        } finally {
                            synchronized(this@SwrCache) {
                                refreshingKeys.remove(key)
                            }
                        }
                    }
                }
            }
            return cached.value
        }

        val fresh = fetch()
        put(key, fresh, ttlMs)
        return fresh
    }
}
