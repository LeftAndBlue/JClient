package com.jmgo.jellylite.core.telemetry

import android.util.Log
import android.view.Window
import androidx.metrics.performance.JankStats
import androidx.metrics.performance.PerformanceMetricsState
import kotlin.math.ceil

/**
 * 单页面或全局 JankStats 统计快照。
 */
data class ScreenJankSnapshot(
    val screen: String,
    val totalFrames: Long,
    val jankFrames: Long,
    val jankRatePercent: Double,
    val p99FrameDurationMs: Double,
    val meetsTargetJankRate: Boolean
)

/**
 * 纯 JVM 可测的 JankStats 掉帧率与 P99 帧耗时聚合器（验收基线：掉帧率 < 1%）。
 * 采用定长环形数组零分配记录最近 N 帧耗时，避免遥测自身在渲染线程引入 GC 抖动。
 */
class JankStatsAggregator(
    private val windowSize: Int = 512
) {

    private class Bucket(private val capacity: Int) {
        var totalFrames: Long = 0L
        var jankFrames: Long = 0L
        private val durationsNanos = LongArray(capacity)
        private var writeIndex = 0
        private var filled = 0

        fun record(durationNanos: Long, isJank: Boolean) {
            totalFrames++
            if (isJank) jankFrames++
            durationsNanos[writeIndex] = durationNanos.coerceAtLeast(0L)
            writeIndex = (writeIndex + 1) % capacity
            if (filled < capacity) filled++
        }

        fun snapshot(screen: String): ScreenJankSnapshot {
            val rate = if (totalFrames > 0L) (jankFrames.toDouble() * 100.0) / totalFrames.toDouble() else 0.0
            val p99Ms = if (filled > 0) {
                val copy = durationsNanos.copyOf(filled)
                copy.sort()
                val idx = (ceil(filled * 0.99).toInt() - 1).coerceIn(0, filled - 1)
                copy[idx] / 1_000_000.0
            } else {
                0.0
            }
            return ScreenJankSnapshot(
                screen = screen,
                totalFrames = totalFrames,
                jankFrames = jankFrames,
                jankRatePercent = rate,
                p99FrameDurationMs = p99Ms,
                meetsTargetJankRate = rate < TARGET_MAX_JANK_RATE_PERCENT
            )
        }
    }

    private val globalBucket = Bucket(windowSize)
    private val screenBuckets = HashMap<String, Bucket>()

    @Synchronized
    fun recordFrame(screen: String, frameDurationUiNanos: Long, isJank: Boolean) {
        val key = screen.ifBlank { "Unknown" }
        globalBucket.record(frameDurationUiNanos, isJank)
        val bucket = screenBuckets.getOrPut(key) { Bucket(windowSize) }
        bucket.record(frameDurationUiNanos, isJank)
    }

    @Synchronized
    fun snapshotGlobal(): ScreenJankSnapshot = globalBucket.snapshot("Global")

    @Synchronized
    fun snapshotForScreen(screen: String): ScreenJankSnapshot? =
        screenBuckets[screen]?.snapshot(screen)

    companion object {
        const val TARGET_MAX_JANK_RATE_PERCENT: Double = 1.0
    }
}

/**
 * 绑定至 Activity Window 的 AndroidX JankStats 实时掉帧监测器：
 * 按当前栈顶页面标签分组记录帧耗时与掉帧率，并在切页时输出轻量遥测摘要。
 */
class UiJankMonitor(
    window: Window,
    val aggregator: JankStatsAggregator = JankStatsAggregator()
) {

    @Volatile
    private var currentScreen: String = "Main"
    private val metricsStateHolder = PerformanceMetricsState.getHolderForHierarchy(window.decorView)
    private val jankStats: JankStats = JankStats.createAndTrack(window) { frameData ->
        aggregator.recordFrame(
            screen = currentScreen,
            frameDurationUiNanos = frameData.frameDurationUiNanos,
            isJank = frameData.isJank
        )
    }

    fun setCurrentScreen(screenName: String) {
        val prev = currentScreen
        if (prev == screenName) return
        logScreenSummary(prev)
        currentScreen = screenName
        metricsStateHolder.state?.putState("screen", screenName)
    }

    fun setTrackingEnabled(enabled: Boolean) {
        jankStats.isTrackingEnabled = enabled
        if (!enabled) {
            logScreenSummary(currentScreen)
        }
    }

    private fun logScreenSummary(screen: String) {
        val snap = aggregator.snapshotForScreen(screen) ?: return
        if (snap.totalFrames < 10L) return
        Log.i(
            TAG,
            String.format(
                java.util.Locale.US,
                "JankStats screen=%s frames=%d jank=%d (%.2f%%) p99=%.2fms target<1%%",
                snap.screen,
                snap.totalFrames,
                snap.jankFrames,
                snap.jankRatePercent,
                snap.p99FrameDurationMs
            )
        )
    }

    companion object {
        private const val TAG = "PerfTelemetry"
    }
}
