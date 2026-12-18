package com.jmgo.jellylite.ui.common

/**
 * 遥控器方向键长按 60ms 节流器（DESIGN §5）。
 * 防止快速连按积压 RecyclerView 布局与图片解码导致掉帧。
 */
class KeyThrottle(
    private val intervalMs: Long = 60L
) {

    fun shouldAccept(keyCode: Int, nowMs: Long = System.currentTimeMillis()): Boolean {
        TODO("M2: 实现 60ms 方向键长按节流 (DESIGN §5)")
    }

    fun reset() {
        TODO("M2: 重置按键节流时间戳")
    }
}
