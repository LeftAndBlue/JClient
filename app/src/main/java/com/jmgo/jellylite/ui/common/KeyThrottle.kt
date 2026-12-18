package com.jmgo.jellylite.ui.common

/**
 * 遥控器方向键长按 60ms 节流器（DESIGN §5）。
 * 防止快速连按积压 RecyclerView 布局与图片解码导致掉帧。
 */
class KeyThrottle(
    private val intervalMs: Long = 60L
) {

    private var lastKeyCode: Int = -1
    private var lastAcceptedMs: Long = Long.MIN_VALUE

    fun shouldAccept(keyCode: Int, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (keyCode == lastKeyCode && (nowMs - lastAcceptedMs) < intervalMs) {
            return false
        }
        lastKeyCode = keyCode
        lastAcceptedMs = nowMs
        return true
    }

    fun reset() {
        lastKeyCode = -1
        lastAcceptedMs = Long.MIN_VALUE
    }
}
