package com.jmgo.jellylite.core.cache

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 纯 JVM 内存级 SWR（Stale-While-Revalidate）缓存（DESIGN §1.2 & §2）。
 * 基于 LinkedHashMap 访问序实现 LRU 淘汰；命中过期条目先返回旧值再后台静默刷新，
 * 支持按谓词局部失效、局部标脏（保留秒开缓存并触发下次访问静默刷新）及投机预取。
 */
class SwrCache<K : Any, V : Any>(
    private val maxEntries: Int = 128,
    private val nowMs: () -> Long = System::currentTimeMillis
) {

    data class Entry<V>(
        val value: V,
        val cachedAtMs: Long,
        val ttlMs: Long
    ) {
        fun isStale(now: Long): Boolean = (now - cachedAtMs) >= ttlMs
    }

    private val map = object : LinkedHashMap<K, Entry<V>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, Entry<V>>?): Boolean {
            return size > maxEntries
        }
    }
    private val refreshingKeys = HashSet<K>()

    @Synchronized
    fun get(key: K): Entry<V>? = map[key]

    @Synchronized
    fun isFresh(key: K): Boolean {
        val entry = map[key] ?: return false
        return !entry.isStale(nowMs())
    }

    @Synchronized
    fun isStaleOrMissing(key: K): Boolean {
        val entry = map[key] ?: return true
        return entry.isStale(nowMs())
    }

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
        refreshingKeys.remove(key)
    }

    @Synchronized
    fun invalidateWhere(predicate: (K) -> Boolean): Int {
        var removed = 0
        val it = map.entries.iterator()
        while (it.hasNext()) {
            val k = it.next().key
            if (predicate(k)) {
                it.remove()
                refreshingKeys.remove(k)
                removed++
            }
        }
        return removed
    }

    /**
     * 将匹配条目标记为过期（stale），但不直接删除：下次返回页面时仍可 0ms 渲染旧数据，
     * 同时自动触发后台 SWR 静默拉新更新进度条/角标。
     */
    @Synchronized
    fun markStaleWhere(predicate: (K) -> Boolean): Int {
        var marked = 0
        val now = nowMs()
        val keysToMark = map.keys.filter(predicate)
        for (k in keysToMark) {
            val existing = map[k] ?: continue
            val staleAt = (now - existing.ttlMs - 1L).coerceAtMost(0L)
            map[k] = existing.copy(cachedAtMs = staleAt)
            marked++
        }
        return marked
    }

    @Synchronized
    fun clear() {
        map.clear()
        refreshingKeys.clear()
    }

    /**
     * 后台投机预取：若缓存已存在新鲜值或正在拉取则直接跳过，绝不阻塞调用方。
     */
    fun prefetch(
        key: K,
        ttlMs: Long,
        scope: CoroutineScope,
        fetch: suspend () -> V
    ) {
        val shouldFetch = synchronized(this) {
            val existing = map[key]
            if (existing != null && !existing.isStale(nowMs())) {
                false
            } else {
                refreshingKeys.add(key)
            }
        }
        if (!shouldFetch) return
        scope.launch {
            try {
                val fresh = fetch()
                put(key, fresh, ttlMs)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // 投机预取失败静默忽略，绝不干扰前台 UI
            } finally {
                synchronized(this@SwrCache) {
                    refreshingKeys.remove(key)
                }
            }
        }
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
                        } catch (ce: CancellationException) {
                            throw ce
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
