package com.jmgo.jellylite.ui.common

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.View
import android.view.animation.PathInterpolator
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * 垂直海报网格（GridLayoutManager）遥控器焦点导航纯计算逻辑（便于单元测试）。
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
}

/**
 * 遥控器友好垂直海报网格 RecyclerView：
 * - 拦截左右边界逃逸：在行尾按右键顺延至下一行首项、末项停驻，绝不跨区跳回顶栏（如首页「推荐」按钮）；
 * - 拦截非首行上键逃逸：仅首行按上键可回到顶栏/筛选栏，其余行按上键严格逐行上移；
 * - 禁用容器自身获焦，避免方向键落空在 RecyclerView 容器上；
 * - 获焦卡片滚动时保留上下留白，且在卡片已滚出视口边缘或快速连按时同步跟进，防止焦点框与海报脱节。
 */
class TvGridRecyclerView @JvmOverloads constructor(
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
        val glm = layoutManager as? GridLayoutManager
        val code = ev.keyCode
        if (ev.action == KeyEvent.ACTION_DOWN &&
            glm != null &&
            glm.orientation == VERTICAL &&
            (code == KeyEvent.KEYCODE_DPAD_LEFT ||
                code == KeyEvent.KEYCODE_DPAD_RIGHT ||
                code == KeyEvent.KEYCODE_DPAD_DOWN)
        ) {
            val focused = findFocus()
            val itemView = focused?.let { findContainingItemView(it) }
            if (itemView != null) {
                val count = adapter?.itemCount ?: 0
                val pos = getChildAdapterPosition(itemView)
                if (isComputingLayout || pos == NO_POSITION || count <= 0) {
                    return true
                }
                val span = glm.spanCount.coerceAtLeast(1)
                val targetPos = when (code) {
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        val isRtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
                        val isMovingEnd = (code == KeyEvent.KEYCODE_DPAD_RIGHT && !isRtl) ||
                            (code == KeyEvent.KEYCODE_DPAD_LEFT && isRtl)
                        TvGridFocusMath.resolveHorizontalTarget(pos, count, span, isMovingEnd)
                    }
                    else -> TvGridFocusMath.resolveVerticalTarget(pos, count, span, isMovingDown = true)
                }
                if (targetPos == TvGridFocusMath.ACTION_STAY) {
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
        val canScrollV = layoutManager?.canScrollVertically() == true
        if (!canScrollV) {
            return super.requestChildRectangleOnScreen(child, rect, immediate)
        }
        val parentTop = paddingTop
        val parentBottom = height - paddingBottom
        if (parentBottom <= parentTop) {
            return super.requestChildRectangleOnScreen(child, rect, immediate)
        }

        val childTop = child.top + rect.top - child.scrollY
        val childBottom = childTop + rect.height()
        val dy = when {
            childBottom + focusMarginPx > parentBottom && childTop - focusMarginPx > parentTop -> {
                (childBottom + focusMarginPx) - parentBottom
            }
            childTop - focusMarginPx < parentTop && childBottom + focusMarginPx < parentBottom -> {
                (childTop - focusMarginPx) - parentTop
            }
            else -> 0
        }
        if (dy == 0) return false

        val partiallyOutsideViewport = childTop < parentTop || childBottom > parentBottom
        if (immediate || partiallyOutsideViewport || scrollState != SCROLL_STATE_IDLE) {
            // 快速连按或目标行已部分裁出视口时同步滚动到位，避免选中的海报滞后于焦点框
            scrollBy(0, dy)
        } else {
            smoothScrollBy(0, dy, smoothInterpolator, 160)
        }
        return true
    }

    override fun focusSearch(focused: View?, direction: Int): View? {
        val glm = layoutManager as? GridLayoutManager
        if (glm == null || glm.orientation != VERTICAL || focused == null) {
            return super.focusSearch(focused, direction)
        }

        val itemView = findContainingItemView(focused) ?: return super.focusSearch(focused, direction)
        val pos = getChildAdapterPosition(itemView)
        val count = adapter?.itemCount ?: 0
        if (isComputingLayout || pos == NO_POSITION || count <= 0) {
            return focused
        }
        val span = glm.spanCount.coerceAtLeast(1)

        val targetPos = when (direction) {
            View.FOCUS_LEFT, View.FOCUS_RIGHT -> {
                val isRtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
                val isMovingEnd = (direction == View.FOCUS_RIGHT && !isRtl) ||
                    (direction == View.FOCUS_LEFT && isRtl)
                TvGridFocusMath.resolveHorizontalTarget(pos, count, span, isMovingEnd)
            }
            View.FOCUS_UP -> TvGridFocusMath.resolveVerticalTarget(pos, count, span, isMovingDown = false)
            View.FOCUS_DOWN -> TvGridFocusMath.resolveVerticalTarget(pos, count, span, isMovingDown = true)
            else -> return try {
                super.focusSearch(focused, direction)
            } catch (_: Throwable) {
                focused
            }
        }

        return when (targetPos) {
            TvGridFocusMath.ACTION_ESCAPE -> try {
                super.focusSearch(focused, direction)
            } catch (_: Throwable) {
                focused
            }
            TvGridFocusMath.ACTION_STAY -> focused
            else -> {
                val targetHolder = findViewHolderForAdapterPosition(targetPos)
                if (targetHolder != null && targetHolder.itemView.isFocusable) {
                    targetHolder.itemView
                } else {
                    scrollToPosition(targetPos)
                    post {
                        if (isAttachedToWindow) {
                            findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
                        }
                    }
                    focused
                }
            }
        }
    }
}
