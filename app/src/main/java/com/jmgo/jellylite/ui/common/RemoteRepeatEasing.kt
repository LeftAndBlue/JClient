package com.jmgo.jellylite.ui.common

import kotlin.math.roundToLong

/**
 * 遥控器长按与焦点切换通用缓动函数集（纯 Kotlin，便于单元测试）。
 *
 * 长按方向键时，间隔从较稳健的初始节奏按 S 型缓动曲线平滑加速至高速档，
 * 既避免短按过冲，也让长列表 / 剧集快速浏览拥有自然跟手的物理惯性感。
 */
object RemoteRepeatEasing {

    /** 三次缓出：起手轻快、落点柔和（适合焦点滑移、按钮缩放、滚动减速）。 */
    fun cubicEaseOut(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        val inv = 1f - x
        return 1f - inv * inv * inv
    }

    /** 三次缓入缓出：起步克制、中段顺滑加速、末段平滑封顶（适合长按连发加速与快进退步长递增）。 */
    fun cubicEaseInOut(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return if (x < 0.5f) {
            4f * x * x * x
        } else {
            val f = -2f * x + 2f
            1f - (f * f * f) / 2f
        }
    }

    /** 二次缓入：渐进加速。 */
    fun quadEaseIn(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x
    }

    /**
     * 按长按持续时长计算当前方向键连发的有效节流间隔（ms）。
     *
     * @param elapsedHoldMs 同一方向连续按住的时长（ms）
     * @param maxIntervalMs 起步间隔（较慢，防误滑过头）
     * @param minIntervalMs 满速间隔（高速顺滑浏览）
     * @param rampDurationMs 从起步平滑加速到满速的持续时间（ms）
     */
    fun computeRepeatIntervalMs(
        elapsedHoldMs: Long,
        maxIntervalMs: Long = DEFAULT_EASED_MAX_INTERVAL_MS,
        minIntervalMs: Long = DEFAULT_EASED_MIN_INTERVAL_MS,
        rampDurationMs: Long = DEFAULT_EASED_RAMP_MS
    ): Long {
        val high = maxOf(maxIntervalMs, minIntervalMs).coerceAtLeast(1L)
        val low = minOf(maxIntervalMs, minIntervalMs).coerceAtLeast(1L)
        if (high == low || rampDurationMs <= 0L) return high
        val progress = (elapsedHoldMs.coerceAtLeast(0L).toFloat() / rampDurationMs.toFloat()).coerceIn(0f, 1f)
        val eased = cubicEaseInOut(progress)
        return (high - (high - low) * eased).roundToLong().coerceIn(low, high)
    }

    /**
     * 根据长按连发次数自适应收紧焦点过渡时长，让连续长按切换保持跟手不拖尾。
     */
    fun computeFocusTransitionDurationMs(
        repeatCount: Int,
        baseDurationMs: Long = 175L,
        minDurationMs: Long = 80L,
        rampSteps: Int = 8
    ): Long {
        val high = maxOf(baseDurationMs, minDurationMs).coerceAtLeast(16L)
        val low = minOf(baseDurationMs, minDurationMs).coerceAtLeast(16L)
        if (repeatCount <= 0 || high == low || rampSteps <= 0) return high
        val progress = (repeatCount.toFloat() / rampSteps.toFloat()).coerceIn(0f, 1f)
        val eased = cubicEaseOut(progress)
        return (high - (high - low) * eased).roundToLong().coerceIn(low, high)
    }

    const val DEFAULT_EASED_MAX_INTERVAL_MS = 165L
    const val DEFAULT_EASED_MIN_INTERVAL_MS = 52L
    const val DEFAULT_EASED_RAMP_MS = 900L
}
