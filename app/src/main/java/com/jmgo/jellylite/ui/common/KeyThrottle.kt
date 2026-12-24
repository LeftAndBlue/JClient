package com.jmgo.jellylite.ui.common

/**
 * 遥控器方向键长按节流器（DESIGN §5）。
 *
 * - 固定间隔模式：`KeyThrottle(intervalMs = 60L)`，恒定防抖节流。
 * - 缓动加速模式：`KeyThrottle.eased(...)`，长按起手稳健防过冲，随按住时间按三次缓动曲线平滑加速至高速浏览。
 */
class KeyThrottle(
    private val intervalMs: Long = 60L,
    private val minIntervalMs: Long = intervalMs,
    private val rampDurationMs: Long = 0L
) {

    private var lastKeyCode: Int = -1
    private var lastAcceptedMs: Long = Long.MIN_VALUE
    private var holdStartMs: Long = Long.MIN_VALUE
    private var acceptedStreak: Int = 0

    fun shouldAccept(keyCode: Int, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (keyCode != lastKeyCode || lastAcceptedMs == Long.MIN_VALUE) {
            lastKeyCode = keyCode
            lastAcceptedMs = nowMs
            holdStartMs = nowMs
            acceptedStreak = 1
            return true
        }
        val elapsedSinceHold = (nowMs - holdStartMs).coerceAtLeast(0L)
        val effectiveInterval = currentIntervalForElapsed(elapsedSinceHold)
        if ((nowMs - lastAcceptedMs) < effectiveInterval) {
            return false
        }
        lastAcceptedMs = nowMs
        acceptedStreak += 1
        return true
    }

    /** 当前连续长按对应的动态节流间隔（ms）。 */
    fun currentIntervalMs(nowMs: Long = System.currentTimeMillis()): Long {
        if (holdStartMs == Long.MIN_VALUE) return intervalMs
        return currentIntervalForElapsed((nowMs - holdStartMs).coerceAtLeast(0L))
    }

    /** 当前连续长按的加速步数（用于自适应焦点过渡动画时长）。 */
    fun currentStreak(): Int = acceptedStreak

    private fun currentIntervalForElapsed(elapsedHoldMs: Long): Long {
        if (rampDurationMs <= 0L || minIntervalMs == intervalMs) {
            return intervalMs
        }
        return RemoteRepeatEasing.computeRepeatIntervalMs(
            elapsedHoldMs = elapsedHoldMs,
            maxIntervalMs = intervalMs,
            minIntervalMs = minIntervalMs,
            rampDurationMs = rampDurationMs
        )
    }

    fun reset() {
        lastKeyCode = -1
        lastAcceptedMs = Long.MIN_VALUE
        holdStartMs = Long.MIN_VALUE
        acceptedStreak = 0
    }

    companion object {
        fun eased(
            maxIntervalMs: Long = RemoteRepeatEasing.DEFAULT_EASED_MAX_INTERVAL_MS,
            minIntervalMs: Long = RemoteRepeatEasing.DEFAULT_EASED_MIN_INTERVAL_MS,
            rampDurationMs: Long = RemoteRepeatEasing.DEFAULT_EASED_RAMP_MS
        ): KeyThrottle = KeyThrottle(
            intervalMs = maxIntervalMs,
            minIntervalMs = minIntervalMs,
            rampDurationMs = rampDurationMs
        )
    }
}
