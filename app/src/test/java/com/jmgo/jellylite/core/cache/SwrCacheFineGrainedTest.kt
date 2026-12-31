package com.jmgo.jellylite.core.cache

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SwrCacheFineGrainedTest {

    @Test
    fun invalidateForItemPlaybackRemovesOnlyAffectedDetailsAndMarksListsStaleWithoutDeleting() {
        var now = 10_000L
        val cache = SwrCache<String, Any>(maxEntries = 32, nowMs = { now })

        val homeKey = SwrCacheKeys.home("u1")
        val wallKey = SwrCacheKeys.posterWall("u1", "ALL")
        val libKey = SwrCacheKeys.library("lib1", listOf("Movie"))
        val epDetailKey = SwrCacheKeys.itemDetail("u1", "ep-1")
        val epBundleKey = SwrCacheKeys.detailBundle("u1", "ep-1")
        val seriesDetailKey = SwrCacheKeys.itemDetail("u1", "series-1")
        val seriesBundleKey = SwrCacheKeys.detailBundle("u1", "series-1")
        val unrelatedMovieKey = SwrCacheKeys.itemDetail("u1", "movie-other")
        val unrelatedBundleKey = SwrCacheKeys.detailBundle("u1", "movie-other")

        val ttl = 60_000L
        listOf(
            homeKey, wallKey, libKey,
            epDetailKey, epBundleKey,
            seriesDetailKey, seriesBundleKey,
            unrelatedMovieKey, unrelatedBundleKey
        ).forEach { cache.put(it, "val:$it", ttl) }

        SwrCacheKeys.invalidateForItemPlayback(
            swrCache = cache,
            itemId = "ep-1",
            seriesId = "series-1"
        )

        // 受影响的剧集条目与所属剧集容器的详情缓存必须精确移除
        assertNull(cache.get(epDetailKey))
        assertNull(cache.get(epBundleKey))
        assertNull(cache.get(seriesDetailKey))
        assertNull(cache.get(seriesBundleKey))

        // 无关影片详情缓存必须完好且保持新鲜，绝不被全局 clear 误伤
        assertNotNull(cache.get(unrelatedMovieKey))
        assertTrue(cache.isFresh(unrelatedMovieKey))
        assertNotNull(cache.get(unrelatedBundleKey))
        assertTrue(cache.isFresh(unrelatedBundleKey))

        // 首页、海报墙与媒体库保留旧值（供返回 0ms 秒出图）但被标脏触发后台静默刷新
        assertNotNull(cache.get(homeKey))
        assertTrue(cache.isStaleOrMissing(homeKey))
        assertNotNull(cache.get(wallKey))
        assertTrue(cache.isStaleOrMissing(wallKey))
        assertNotNull(cache.get(libKey))
        assertTrue(cache.isStaleOrMissing(libKey))
    }

    @Test
    fun prefetchSkipsFreshEntriesAndPopulatesMissingEntries() = runTest {
        var now = 1_000L
        var calls = 0
        val cache = SwrCache<String, String>(maxEntries = 16, nowMs = { now })
        val scope = TestScope(StandardTestDispatcher(testScheduler))

        cache.prefetch("detail_item:u1:m1", ttlMs = 5_000L, scope = scope) {
            calls++
            "dto-v1"
        }
        scope.advanceUntilIdle()
        assertEquals(1, calls)
        assertEquals("dto-v1", cache.get("detail_item:u1:m1")?.value)

        // 仍在 TTL 期内再次投机预取，应零网络跳过
        now = 2_000L
        cache.prefetch("detail_item:u1:m1", ttlMs = 5_000L, scope = scope) {
            calls++
            "dto-v2"
        }
        scope.advanceUntilIdle()
        assertEquals(1, calls)
        assertFalse(cache.isStaleOrMissing("detail_item:u1:m1"))

        // 过期后再次投机预取，刷新为新值
        now = 8_000L
        cache.prefetch("detail_item:u1:m1", ttlMs = 5_000L, scope = scope) {
            calls++
            "dto-v2"
        }
        scope.advanceUntilIdle()
        assertEquals(2, calls)
        assertEquals("dto-v2", cache.get("detail_item:u1:m1")?.value)
    }
}
