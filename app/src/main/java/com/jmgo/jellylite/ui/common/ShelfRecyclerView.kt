package com.jmgo.jellylite.ui.common

import android.content.Context
import android.util.AttributeSet
import android.view.View
import androidx.recyclerview.widget.RecyclerView

/**
 * 横向货架专用 RecyclerView：
 * - 拦截左右方向的边界焦点逃逸，防止滑到最后一项继续按右键时焦点跨行跳到其他货架；
 * - 禁用容器自身获焦，避免 API 26+ 遥控器下按先落到 RecyclerView 容器上。
 */
class ShelfRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : RecyclerView(context, attrs, defStyleAttr) {

    init {
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
    }

    override fun focusSearch(focused: View?, direction: Int): View? {
        val canScrollH = layoutManager?.canScrollHorizontally() == true
        if (canScrollH && (direction == View.FOCUS_LEFT || direction == View.FOCUS_RIGHT)) {
            val isRtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
            val isMovingEnd = (direction == View.FOCUS_RIGHT && !isRtl) ||
                (direction == View.FOCUS_LEFT && isRtl)
            val itemView = focused?.let { findContainingItemView(it) }
            val pos = itemView?.let { getChildAdapterPosition(it) } ?: NO_POSITION
            val count = adapter?.itemCount ?: 0

            if (isHorizontalBoundaryBlocked(pos, count, isMovingEnd)) {
                return focused
            }
            val next = super.focusSearch(focused, direction)
            return if (next != null && findContainingItemView(next) != null) {
                next
            } else {
                focused
            }
        }
        return super.focusSearch(focused, direction)
    }

    companion object {
        fun isHorizontalBoundaryBlocked(
            position: Int,
            itemCount: Int,
            isMovingEnd: Boolean
        ): Boolean {
            if (itemCount <= 0 || position == NO_POSITION) return false
            return if (isMovingEnd) position >= itemCount - 1 else position <= 0
        }
    }
}
