package com.jmgo.jellylite.ui.common

import android.animation.ObjectAnimator
import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.FocusFinder
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.ScrollView

/**
 * 焦点滚动偏移纯计算工具（便于单元测试）。
 */
object TvScrollMath {

    fun computeScrollDelta(
        scrollY: Int,
        viewportHeight: Int,
        targetTop: Int,
        targetBottom: Int,
        marginPx: Int
    ): Int {
        if (viewportHeight <= 0) return 0
        val safeMargin = marginPx.coerceAtLeast(0)
        val screenTop = scrollY
        val screenBottom = scrollY + viewportHeight
        val targetHeight = targetBottom - targetTop
        val fitsWithMargin = targetHeight + safeMargin * 2 <= viewportHeight

        return when {
            targetBottom + safeMargin > screenBottom && targetTop - safeMargin > screenTop -> {
                if (fitsWithMargin) {
                    (targetBottom + safeMargin) - screenBottom
                } else {
                    (targetTop - safeMargin) - screenTop
                }
            }
            targetTop - safeMargin < screenTop && targetBottom + safeMargin < screenBottom -> {
                if (fitsWithMargin) {
                    (targetTop - safeMargin) - screenTop
                } else {
                    (targetBottom + safeMargin) - screenBottom
                }
            }
            else -> 0
        }
    }
}

/**
 * 遥控器友好 ScrollView：
 * - 为获焦卡片保留上下安全留白，避免预览图或标题被底边裁切；
 * - 放宽上下方向键的下一焦点探测距离，按一次下键即可直接聚焦并完整滚入目标卡片；
 * - 焦点滚动使用三次缓出插值器，长按连续切行时无缝衔接目标位移，避免硬跳与断续感。
 */
class TvScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ScrollView(context, attrs, defStyleAttr) {

    private val tempRect = Rect()
    private val focusEdgeMarginPx: Int = (32 * resources.displayMetrics.density).toInt()
    private val smoothScrollInterpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private var scrollAnimator: ObjectAnimator? = null
    private var targetScrollY: Int = 0

    override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int {
        if (childCount == 0) return 0
        val viewportHeight = height - paddingTop - paddingBottom
        if (viewportHeight <= 0) return 0

        val rawDelta = TvScrollMath.computeScrollDelta(
            scrollY = scrollY,
            viewportHeight = viewportHeight,
            targetTop = rect.top,
            targetBottom = rect.bottom,
            marginPx = focusEdgeMarginPx
        )
        val maxScrollY = (getChildAt(0).bottom - viewportHeight).coerceAtLeast(0)
        val clampedTargetY = (scrollY + rawDelta).coerceIn(0, maxScrollY)
        return clampedTargetY - scrollY
    }

    override fun arrowScroll(direction: Int): Boolean {
        if (direction != View.FOCUS_DOWN && direction != View.FOCUS_UP) {
            return super.arrowScroll(direction)
        }
        val currentFocused = findFocus()
        val nextFocused = FocusFinder.getInstance().findNextFocus(this, currentFocused, direction)
        val viewportHeight = (height - paddingTop - paddingBottom).coerceAtLeast(0)
        if (nextFocused != null && nextFocused !== this && viewportHeight > 0) {
            nextFocused.getDrawingRect(tempRect)
            offsetDescendantRectToMyCoords(nextFocused, tempRect)
            val withinRange = if (direction == View.FOCUS_DOWN) {
                tempRect.top <= scrollY + viewportHeight * 2
            } else {
                tempRect.bottom >= scrollY - viewportHeight
            }
            if (withinRange) {
                val delta = computeScrollDeltaToGetChildRectOnScreen(tempRect)
                if (delta != 0) {
                    animateSmoothScrollTo(scrollY + delta)
                }
                nextFocused.requestFocus(direction)
                return true
            }
        }
        return super.arrowScroll(direction)
    }

    private fun animateSmoothScrollTo(destinationY: Int) {
        if (childCount == 0) return
        val viewportHeight = (height - paddingTop - paddingBottom).coerceAtLeast(0)
        val maxScrollY = (getChildAt(0).bottom - viewportHeight).coerceAtLeast(0)
        val clamped = destinationY.coerceIn(0, maxScrollY)
        if (scrollAnimator?.isRunning == true && targetScrollY == clamped) return

        scrollAnimator?.cancel()
        targetScrollY = clamped
        val distance = kotlin.math.abs(clamped - scrollY)
        val duration = (150L + (distance * 0.18f).toLong()).coerceIn(150L, 280L)
        scrollAnimator = ObjectAnimator.ofInt(this, "scrollY", scrollY, clamped).apply {
            this.duration = duration
            interpolator = smoothScrollInterpolator
            start()
        }
    }

    override fun onDetachedFromWindow() {
        scrollAnimator?.cancel()
        scrollAnimator = null
        super.onDetachedFromWindow()
    }
}
