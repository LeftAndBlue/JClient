package com.jmgo.jellylite.core.telemetry

import com.jmgo.jellylite.player.engine.EngineKind
import com.jmgo.jellylite.player.engine.StreamStrategy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PerfTelemetryTest {

    @Test
    fun ttffTrackerMeasuresSegmentedDurationsAndComputesP95Acceptance() {
        var now = 1_000L
        val logs = mutableListOf<String>()
        val tracker = PlaybackTtffTracker(
            nowMs = { now },
            logger = { logs += it }
        )

        // 模拟 19 次快速直放起播（总耗时 180ms）+ 1 次 260ms，P95 < 300ms 达标
        repeat(19) { idx ->
            now = 10_000L + idx * 1000L
            tracker.begin("item-$idx")
            now += 5L
            tracker.markMetadataReady("item-$idx", cacheHit = true)
            now += 15L
            tracker.markSurfaceReady("item-$idx")
            now += 20L
            tracker.markEngineLoad("item-$idx", EngineKind.EXO, StreamStrategy.DIRECT_PLAY, streamPreloaded = true)
            now += 140L
            val sample = tracker.markFirstFrameRendered("item-$idx")
            assertNotNull(sample)
            assertEquals(5L, sample!!.metadataMs)
            assertEquals(20L, sample.surfaceWaitMs)
            assertEquals(20L, sample.prepareAndSelectMs)
            assertEquals(140L, sample.decodeToFirstFrameMs)
            assertEquals(180L, sample.totalTtffMs)
        }

        now = 50_000L
        tracker.begin("item-slow")
        tracker.markMetadataReady("item-slow", cacheHit = true)
        tracker.markSurfaceReady("item-slow")
        now += 40L
        tracker.markEngineLoad("item-slow", EngineKind.EXO, StreamStrategy.DIRECT_PLAY, streamPreloaded = true)
        now += 220L
        tracker.markFirstFrameRendered("item-slow")

        val summary = tracker.summary.value
        assertNotNull(summary)
        assertEquals(20, summary!!.sampleCount)
        assertEquals(180L, summary.p50Ms)
        assertEquals(180L, summary.p95Ms)
        assertTrue(summary.meetsTargetP95)
        assertEquals(20, logs.size)
    }

    @Test
    fun jankStatsAggregatorComputesPerScreenAndGlobalJankRateAndP99() {
        val agg = JankStatsAggregator(windowSize = 256)
        // Home 200 帧仅 1 帧掉帧 -> 0.5% < 1% 达标
        repeat(199) {
            agg.recordFrame("HomeFragment", frameDurationUiNanos = 7_500_000L, isJank = false)
        }
        agg.recordFrame("HomeFragment", frameDurationUiNanos = 22_000_000L, isJank = true)

        val homeSnap = agg.snapshotForScreen("HomeFragment")
        assertNotNull(homeSnap)
        assertEquals(200L, homeSnap!!.totalFrames)
        assertEquals(1L, homeSnap.jankFrames)
        assertEquals(0.5, homeSnap.jankRatePercent, 1e-6)
        assertTrue(homeSnap.meetsTargetJankRate)
        assertTrue(homeSnap.p99FrameDurationMs <= 22.0)

        // Detail 100 帧有 3 帧掉帧 -> 3.0% >= 1% 未达标
        repeat(97) {
            agg.recordFrame("DetailFragment", frameDurationUiNanos = 8_000_000L, isJank = false)
        }
        repeat(3) {
            agg.recordFrame("DetailFragment", frameDurationUiNanos = 35_000_000L, isJank = true)
        }
        val detailSnap = agg.snapshotForScreen("DetailFragment")
        assertNotNull(detailSnap)
        assertFalse(detailSnap!!.meetsTargetJankRate)
        assertEquals(35.0, detailSnap.p99FrameDurationMs, 0.1)

        // Global: 4/300 = 1.33% >= 1%
        val globalSnap = agg.snapshotGlobal()
        assertEquals(300L, globalSnap.totalFrames)
        assertEquals(4L, globalSnap.jankFrames)
        assertFalse(globalSnap.meetsTargetJankRate)
    }
}
