package com.jmgo.jellylite.core.cache

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SwrCacheTest {

    @Test
    fun returnsCachedFreshValueWithoutRefetching() = runTest {
        var now = 1000L
        var fetchCalls = 0
        val cache = SwrCache<String, String>(maxEntries = 4, nowMs = { now })
        val scope = TestScope(StandardTestDispatcher(testScheduler))

        val first = cache.getOrFetch("k1", ttlMs = 5000L, scope = scope, fetch = {
            fetchCalls++
            "v1"
        })
        now = 2000L
        val second = cache.getOrFetch("k1", ttlMs = 5000L, scope = scope, fetch = {
            fetchCalls++
            "v2"
        })
        scope.advanceUntilIdle()

        assertEquals("v1", first)
        assertEquals("v1", second)
        assertEquals(1, fetchCalls)
    }

    @Test
    fun staleEntryReturnsOldValueImmediatelyAndRefreshesInBackground() = runTest {
        var now = 1000L
        var fetchCalls = 0
        var refreshedValue: String? = null
        val cache = SwrCache<String, String>(maxEntries = 4, nowMs = { now })
        val scope = TestScope(StandardTestDispatcher(testScheduler))

        cache.put("k1", "stale", ttlMs = 1000L)
        now = 3000L

        val returned = cache.getOrFetch(
            key = "k1",
            ttlMs = 1000L,
            scope = scope,
            fetch = {
                fetchCalls++
                "fresh"
            },
            onRefreshed = { refreshedValue = it }
        )
        assertEquals("stale", returned)
        scope.advanceUntilIdle()

        assertEquals(1, fetchCalls)
        assertEquals("fresh", refreshedValue)
        assertEquals("fresh", cache.get("k1")?.value)
    }

    @Test
    fun evictsLeastRecentlyUsedWhenExceedingMaxEntries() {
        val cache = SwrCache<String, Int>(maxEntries = 2, nowMs = { 1000L })
        cache.put("a", 1, 1000L)
        cache.put("b", 2, 1000L)
        // 访问 "a" 使其成为最近使用，接下来插入 "c" 时应淘汰 "b"
        cache.get("a")
        cache.put("c", 3, 1000L)

        assertEquals(1, cache.get("a")?.value)
        assertEquals(null, cache.get("b"))
        assertEquals(3, cache.get("c")?.value)
    }
}
