package com.jmgo.jellylite.ui.common

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.View
import android.view.animation.PathInterpolator
import androidx.recyclerview.widget.RecyclerView

/**
 * 横向货架专用 RecyclerView：
 * - 在按键分发与焦点搜索两层拦截左右边界逃逸，防止滑到第一项/最后一项继续按方向键时触发
 *   `LinearLayoutManager.onFocusSearchFailed` 异常闪退或跨行跳焦；
 * - 禁用容器自身获焦，避免 API 26+ 遥控器下按先落到 RecyclerView 容器上；
 * - 遥控器切换焦点时自动带留白缓动横向滚入，避免生硬瞬移。
 */
class ShelfRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : RecyclerView(context, attrs, defStyleAttr) {

    private val focusMarginPx: Int = (24 * resources.displayMetrics.density).toInt()
    private val smoothInterpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    init {
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
    }

    override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
        val ev = event ?: return super.dispatchKeyEvent(null)
        val code = ev.keyCode
        if (ev.action == KeyEvent.ACTION_DOWN &&
            (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) &&
            layoutManager?.canScrollHorizontally() == true
        ) {
            val focused = findFocus()
            val itemView = focused?.let { findContainingItemView(it) }
            if (itemView != null) {
                val count = adapter?.itemCount ?: 0
                val pos = getChildAdapterPosition(itemView)
                if (isComputingLayout || pos == NO_POSITION || count <= 0) {
                    return true
                }
                val isRtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
                val isMovingEnd = (code == KeyEvent.KEYCODE_DPAD_RIGHT && !isRtl) ||
                    (code == KeyEvent.KEYCODE_DPAD_LEFT && isRtl)
                if (isHorizontalBoundaryBlocked(pos, count, isMovingEnd)) {
                    // 已到达横向边界，直接消费按键避免进入 FocusFinder / onFocusSearchFailed 引发异常或焦点逃逸
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(ev)
    }

    override fun requestChildRectangleOnScreen(
        child: View,
        rect: Rect,
        immediate: Boolean
    ): Boolean {
        val canScrollH = layoutManager?.canScrollHorizontally() == true
        if (!canScrollH || immediate) {
            return super.requestChildRectangleOnScreen(child, rect, immediate)
        }
        val parentLeft = paddingLeft
        val parentRight = width - paddingRight
        if (parentRight <= parentLeft) {
            return super.requestChildRectangleOnScreen(child, rect, immediate)
        }
        val childLeft = child.left + rect.left - child.scrollX
        val childRight = childLeft + rect.width()

        val dx = when {
            childRight + focusMarginPx > parentRight && childLeft - focusMarginPx > parentLeft -> {
                (childRight + focusMarginPx) - parentRight
            }
            childLeft - focusMarginPx < parentLeft && childRight + focusMarginPx < parentRight -> {
                (childLeft - focusMarginPx) - parentLeft
            }
            else -> 0
        }
        if (dx != 0) {
            val partiallyOutsideViewport = childLeft < parentLeft || childRight > parentRight
            if (partiallyOutsideViewport || scrollState != SCROLL_STATE_IDLE) {
                // 快速连续按左右键或卡片已部分超出边界时同步滚动到位，保证下一集立即可被布局与聚焦，防止焦点逃逸到关闭按钮
                scrollBy(dx, 0)
            } else {
                smoothScrollBy(dx, 0, smoothInterpolator, 180)
            }
            return true
        }
        return false
    }

    override fun focusSearch(focused: View?, direction: Int): View? {
        val canScrollH = layoutManager?.canScrollHorizontally() == true
        if (canScrollH && (direction == View.FOCUS_LEFT || direction == View.FOCUS_RIGHT)) {
            if (focused == null) return null
            val itemView = findContainingItemView(focused) ?: return focused
            val count = adapter?.itemCount ?: 0
            val pos = getChildAdapterPosition(itemView)
            if (isComputingLayout || pos == NO_POSITION || count <= 0) {
                return focused
            }

            val isRtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
            val isMovingEnd = (direction == View.FOCUS_RIGHT && !isRtl) ||
                (direction == View.FOCUS_LEFT && isRtl)

            if (isHorizontalBoundaryBlocked(pos, count, isMovingEnd)) {
                return focused
            }

            val targetPos = if (isMovingEnd) pos + 1 else pos - 1
            if (targetPos in 0 until count) {
                val targetHolder = findViewHolderForAdapterPosition(targetPos)
                if (targetHolder != null && targetHolder.itemView.isFocusable) {
                    return targetHolder.itemView
                }
                scrollToPosition(targetPos)
                post {
                    if (isAttachedToWindow) {
                        findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
                    }
                }
                return focused
            }

            val next = try {
                super.focusSearch(focused, direction)
            } catch (_: Throwable) {
                null
            }
            return if (next != null && findContainingItemView(next) != null) {
                next
            } else {
                focused
            }
        }
        return try {
            super.focusSearch(focused, direction)
        } catch (_: Throwable) {
            focused
        }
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
