package com.jmgo.jellylite.core.telemetry

import android.os.SystemClock
import android.util.Log
import com.jmgo.jellylite.player.engine.EngineKind
import com.jmgo.jellylite.player.engine.StreamStrategy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.ceil

/**
 * 单次播放首帧（TTFF）分段耗时遥测记录。
 */
data class TtffSample(
    val itemId: String,
    val engine: EngineKind,
    val strategy: StreamStrategy,
    val metadataCacheHit: Boolean,
    val streamPreloaded: Boolean,
    val metadataMs: Long,
    val surfaceWaitMs: Long,
    val prepareAndSelectMs: Long,
    val decodeToFirstFrameMs: Long,
    val totalTtffMs: Long
)

data class TtffSummary(
    val latest: TtffSample,
    val sampleCount: Int,
    val p50Ms: Long,
    val p95Ms: Long,
    val meetsTargetP95: Boolean
)

/**
 * 播放页首帧时间（TTFF）分段耗时遥测追踪器：
 * 精确拆分 `metadata -> surface -> engineSelect/prepare -> decode/firstFrame` 四段耗时，
 * 维护滑动窗口计算 P50 / P95（验收基线：P95 TTFF < 300ms）。
 */
class PlaybackTtffTracker(
    private val nowMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val maxHistory: Int = 64,
    private val logger: ((String) -> Unit)? = { msg -> Log.i(TAG, msg) }
) {

    private data class ActiveTrace(
        val itemId: String,
        val startMs: Long,
        var metadataReadyMs: Long? = null,
        var metadataCacheHit: Boolean = false,
        var surfaceReadyMs: Long? = null,
        var engineLoadMs: Long? = null,
        var engine: EngineKind = EngineKind.EXO,
        var strategy: StreamStrategy = StreamStrategy.DIRECT_PLAY,
        var streamPreloaded: Boolean = false,
        var completed: Boolean = false
    )

    private var active: ActiveTrace? = null
    private val history = ArrayDeque<TtffSample>(maxHistory)

    private val _summary = MutableStateFlow<TtffSummary?>(null)
    val summary: StateFlow<TtffSummary?> = _summary.asStateFlow()

    @Synchronized
    fun begin(itemId: String) {
        active = ActiveTrace(itemId = itemId, startMs = nowMs())
    }

    @Synchronized
    fun markMetadataReady(itemId: String, cacheHit: Boolean) {
        val trace = active?.takeIf { it.itemId == itemId && !it.completed } ?: return
        if (trace.metadataReadyMs == null) {
            trace.metadataReadyMs = nowMs()
            trace.metadataCacheHit = cacheHit
        }
    }

    @Synchronized
    fun markSurfaceReady(itemId: String? = null) {
        val trace = active?.takeIf { !it.completed && (itemId == null || it.itemId == itemId) } ?: return
        if (trace.surfaceReadyMs == null) {
            trace.surfaceReadyMs = nowMs()
        }
    }

    @Synchronized
    fun markEngineLoad(
        itemId: String,
        engine: EngineKind,
        strategy: StreamStrategy,
        streamPreloaded: Boolean
    ) {
        val trace = active?.takeIf { it.itemId == itemId && !it.completed } ?: run {
            val now = nowMs()
            ActiveTrace(
                itemId = itemId,
                startMs = now,
                metadataReadyMs = now,
                metadataCacheHit = true,
                surfaceReadyMs = now
            ).also { active = it }
        }
        trace.engineLoadMs = nowMs()
        trace.engine = engine
        trace.strategy = strategy
        trace.streamPreloaded = streamPreloaded
    }

    @Synchronized
    fun markFirstFrameRendered(itemId: String? = null): TtffSample? {
        val trace = active?.takeIf { !it.completed && (itemId == null || it.itemId == itemId) } ?: return null
        val t4 = nowMs()
        trace.completed = true

        val t0 = trace.startMs
        val t1 = (trace.metadataReadyMs ?: t0).coerceAtLeast(t0)
        val t2 = (trace.surfaceReadyMs ?: t0).coerceAtLeast(t0)
        val readyGate = maxOf(t1, t2)
        val t3 = (trace.engineLoadMs ?: readyGate).coerceAtLeast(readyGate)

        val sample = TtffSample(
            itemId = trace.itemId,
            engine = trace.engine,
            strategy = trace.strategy,
            metadataCacheHit = trace.metadataCacheHit,
            streamPreloaded = trace.streamPreloaded,
            metadataMs = (t1 - t0).coerceAtLeast(0L),
            surfaceWaitMs = (t2 - t0).coerceAtLeast(0L),
            prepareAndSelectMs = (t3 - readyGate).coerceAtLeast(0L),
            decodeToFirstFrameMs = (t4 - t3).coerceAtLeast(0L),
            totalTtffMs = (t4 - t0).coerceAtLeast(0L)
        )
        if (history.size >= maxHistory) {
            history.removeFirst()
        }
        history.addLast(sample)

        val totals = history.map { it.totalTtffMs }.sorted()
        val p50 = percentile(totals, 0.50)
        val p95 = percentile(totals, 0.95)
        val sum = TtffSummary(
            latest = sample,
            sampleCount = totals.size,
            p50Ms = p50,
            p95Ms = p95,
            meetsTargetP95 = p95 < TARGET_P95_TTFF_MS
        )
        _summary.value = sum
        logger?.invoke(
            "TTFF item=${sample.itemId} engine=${sample.engine} strategy=${sample.strategy} " +
                "metaHit=${sample.metadataCacheHit} preloaded=${sample.streamPreloaded} " +
                "total=${sample.totalTtffMs}ms [meta=${sample.metadataMs}ms, surface=${sample.surfaceWaitMs}ms, " +
                "prep=${sample.prepareAndSelectMs}ms, decode=${sample.decodeToFirstFrameMs}ms] " +
                "p50=${p50}ms p95=${p95}ms target<${TARGET_P95_TTFF_MS}ms"
        )
        return sample
    }

    @Synchronized
    fun cancel() {
        active = null
    }

    companion object {
        private const val TAG = "PerfTelemetry"
        const val TARGET_P95_TTFF_MS: Long = 300L

        internal fun percentile(sortedValues: List<Long>, ratio: Double): Long {
            if (sortedValues.isEmpty()) return 0L
            val idx = (ceil(sortedValues.size * ratio).toInt() - 1)
                .coerceIn(0, sortedValues.lastIndex)
            return sortedValues[idx]
        }
    }
}
