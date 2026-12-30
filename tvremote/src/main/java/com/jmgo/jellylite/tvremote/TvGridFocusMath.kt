package com.jmgo.jellylite.tvremote

import androidx.recyclerview.widget.RecyclerView

/**
 * 垂直网格与横向货架的遥控器焦点边界纯计算工具（零 Android 视图依赖，便于单元测试）。
 */
object TvGridFocusMath {

    /** 保持当前焦点不动，阻止越界逃逸。 */
    const val ACTION_STAY: Int = -1

    /** 允许向网格外逃逸（仅首行按上键回到顶栏 / 筛选栏时允许）。 */
    const val ACTION_ESCAPE: Int = -2

    fun resolveHorizontalTarget(
        position: Int,
        itemCount: Int,
        spanCount: Int,
        isMovingEnd: Boolean
    ): Int {
        if (itemCount <= 0 || spanCount <= 0 || position < 0 || position >= itemCount) {
            return ACTION_STAY
        }
        return if (isMovingEnd) {
            if (position >= itemCount - 1) ACTION_STAY else position + 1
        } else {
            if (position <= 0) ACTION_STAY else position - 1
        }
    }

    fun resolveVerticalTarget(
        position: Int,
        itemCount: Int,
        spanCount: Int,
        isMovingDown: Boolean
    ): Int {
        if (itemCount <= 0 || spanCount <= 0 || position < 0 || position >= itemCount) {
            return ACTION_STAY
        }
        return if (!isMovingDown) {
            if (position < spanCount) ACTION_ESCAPE else position - spanCount
        } else {
            val lastRowStart = ((itemCount - 1) / spanCount) * spanCount
            if (position >= lastRowStart) {
                ACTION_STAY
            } else {
                minOf(position + spanCount, itemCount - 1)
            }
        }
    }

    fun isHorizontalBoundaryBlocked(
        position: Int,
        itemCount: Int,
        isMovingEnd: Boolean
    ): Boolean {
        if (itemCount <= 0 || position == RecyclerView.NO_POSITION) return false
        return if (isMovingEnd) position >= itemCount - 1 else position <= 0
    }
}
