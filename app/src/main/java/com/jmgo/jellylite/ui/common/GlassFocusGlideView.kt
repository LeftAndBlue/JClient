package com.jmgo.jellylite.ui.common

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.SurfaceView
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.PathInterpolator
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.ScrollView
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import kotlin.math.min

/**
 * 遥控器焦点平滑滑移的轻透玻璃光晕层（零实时高斯模糊，纯 2D Canvas 圆角渐变 + 细描边）。
 *
 * 焦点在按钮、剧集卡片、搜索框之间切换时，自动从上一焦点位置按三次缓出曲线平滑滑移至新焦点：
 * - 逐帧追踪目标 View 的实时窗口坐标，在 RecyclerView / TvScrollView 同步滚动时依然严丝合缝；
 * - 滑移过程中允许被下一次按键无缝打断并原地重定向；
 * - 到达后轻柔淡出并交由目标控件自身的玻璃拟态聚焦背景接管，避免滚动后残留错位框。
 */
class GlassFocusGlideView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val glideInterpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x22FFFFFF
    }
    private val specularPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = 0xCCFFFFFF.toInt()
    }
    private val glowRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        color = 0x3DF0B026
    }

    private val startRect = RectF()
    private val currentRect = RectF()
    private val targetRect = RectF()
    private val insetRect = RectF()
    private val clipRect = RectF()
    private var hasClipRect: Boolean = false
    private val locOverlay = IntArray(2)
    private val locView = IntArray(2)

    private var startRadius = 10f * density
    private var currentRadius = 10f * density
    private var targetRadius = 10f * density
    private var overlayAlpha = 0f

    private var trackedHost: View? = null
    private var activeStartView: View? = null
    private var activeTargetView: View? = null
    private var activeClipContainer: View? = null
    private var glideAnimator: ValueAnimator? = null
    private var fadeOutAnimator: ValueAnimator? = null
    private var lastFocusChangeMs: Long = 0L
    private var rapidSwitchStreak: Int = 0

    private val focusListener = ViewTreeObserver.OnGlobalFocusChangeListener { oldFocus, newFocus ->
        onGlobalFocusChanged(oldFocus, newFocus)
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
    }

    fun attachTo(hostRoot: View) {
        if (trackedHost === hostRoot) return
        detach()
        trackedHost = hostRoot
        hostRoot.viewTreeObserver.addOnGlobalFocusChangeListener(focusListener)
    }

    fun detach() {
        trackedHost?.let { host ->
            if (host.viewTreeObserver.isAlive) {
                host.viewTreeObserver.removeOnGlobalFocusChangeListener(focusListener)
            }
        }
        trackedHost = null
        cancelAnimations()
    }

    private fun onGlobalFocusChanged(oldFocus: View?, newFocus: View?) {
        if (!isAttachedToWindow || width <= 0 || height <= 0) return
        if (newFocus == null || !isEligibleTarget(newFocus)) {
            fadeOutQuickly()
            return
        }

        val now = System.currentTimeMillis()
        rapidSwitchStreak = if (now - lastFocusChangeMs <= RAPID_SWITCH_WINDOW_MS) {
            (rapidSwitchStreak + 1).coerceAtMost(12)
        } else {
            0
        }
        lastFocusChangeMs = now

        val hasLiveStart = glideAnimator?.isRunning == true && !currentRect.isEmpty
        val hasOldRect = if (hasLiveStart) {
            startRect.set(currentRect)
            startRadius = currentRadius
            true
        } else if (oldFocus != null && oldFocus !== newFocus && isEligibleTarget(oldFocus)) {
            computeViewRect(oldFocus, startRect).also { ok ->
                if (ok) startRadius = estimateCornerRadius(oldFocus, startRect)
            }
        } else {
            false
        }

        if (!computeViewRect(newFocus, targetRect)) {
            fadeOutQuickly()
            return
        }
        targetRadius = estimateCornerRadius(newFocus, targetRect)
        activeStartView = if (!hasLiveStart && oldFocus != null && oldFocus !== newFocus && isEligibleTarget(oldFocus)) {
            oldFocus
        } else {
            null
        }
        activeTargetView = newFocus
        activeClipContainer = findScrollableAncestor(newFocus)
        updateClipRect()

        // 在 RecyclerView 快速连续滚动或目标卡片尚未完全滚入视口时，隐藏跨屏浮层滑移，
        // 交由目标卡片自身随列表同步移动的聚焦外框呈现，彻底避免白框超前顶到屏幕最上方。
        val targetRv = activeClipContainer as? RecyclerView
        if (targetRv != null) {
            val rvScrolling = targetRv.scrollState != RecyclerView.SCROLL_STATE_IDLE
            val outsideClip = hasClipRect && isPartiallyOutsideClip(targetRect, clipRect)
            if (rvScrolling || outsideClip || rapidSwitchStreak >= 2) {
                cancelAnimations()
                return
            }
        }

        if (!hasOldRect) {
            // 首次获焦时执行轻柔玻璃微光淡入淡出，不做跨屏长距离飞入
            currentRect.set(targetRect)
            currentRadius = targetRadius
            playArrivalPulse()
            return
        }

        val dx = targetRect.centerX() - startRect.centerX()
        val dy = targetRect.centerY() - startRect.centerY()
        if (abs(dx) < 2f && abs(dy) < 2f &&
            abs(targetRect.width() - startRect.width()) < 2f &&
            abs(targetRect.height() - startRect.height()) < 2f
        ) {
            return
        }

        fadeOutAnimator?.cancel()
        glideAnimator?.cancel()
        overlayAlpha = 1f

        val durationMs = com.jmgo.jellylite.tvremote.RemoteRepeatEasing.computeFocusTransitionDurationMs(
            repeatCount = rapidSwitchStreak,
            baseDurationMs = 185L,
            minDurationMs = 82L,
            rampSteps = 7
        )

        glideAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = glideInterpolator
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                val startView = activeStartView
                if (startView != null && startView.isAttachedToWindow && startView.isShown) {
                    computeViewRect(startView, startRect)
                }
                val target = activeTargetView
                if (target != null && target.isAttachedToWindow && target.isShown) {
                    computeViewRect(target, targetRect)
                    targetRadius = estimateCornerRadius(target, targetRect)
                }
                updateClipRect()
                currentRect.set(
                    lerp(startRect.left, targetRect.left, f),
                    lerp(startRect.top, targetRect.top, f),
                    lerp(startRect.right, targetRect.right, f),
                    lerp(startRect.bottom, targetRect.bottom, f)
                )
                currentRadius = lerp(startRadius, targetRadius, f)
                // 尾段柔和衰减，无缝衔接到目标控件自身的玻璃拟态背景
                overlayAlpha = if (f < 0.72f) {
                    1f
                } else {
                    1f - ((f - 0.72f) / 0.28f) * 0.45f
                }
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: android.animation.Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (!cancelled) {
                        fadeOutQuickly()
                    }
                }
            })
            start()
        }
    }

    private fun playArrivalPulse() {
        glideAnimator?.cancel()
        fadeOutAnimator?.cancel()
        fadeOutAnimator = ValueAnimator.ofFloat(0.65f, 0f).apply {
            duration = 160L
            interpolator = glideInterpolator
            addUpdateListener { anim ->
                syncCurrentRectToActiveTarget()
                overlayAlpha = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun fadeOutQuickly() {
        glideAnimator?.cancel()
        fadeOutAnimator?.cancel()
        if (overlayAlpha <= 0.01f) {
            overlayAlpha = 0f
            invalidate()
            return
        }
        val from = overlayAlpha
        fadeOutAnimator = ValueAnimator.ofFloat(from, 0f).apply {
            duration = 80L
            interpolator = glideInterpolator
            addUpdateListener { anim ->
                syncCurrentRectToActiveTarget()
                overlayAlpha = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun cancelAnimations() {
        glideAnimator?.cancel()
        glideAnimator = null
        fadeOutAnimator?.cancel()
        fadeOutAnimator = null
        activeStartView = null
        activeTargetView = null
        activeClipContainer = null
        hasClipRect = false
        overlayAlpha = 0f
        invalidate()
    }

    private fun syncCurrentRectToActiveTarget() {
        val target = activeTargetView
        if (target != null && target.isAttachedToWindow && target.isShown) {
            if (computeViewRect(target, currentRect)) {
                currentRadius = estimateCornerRadius(target, currentRect)
            }
            updateClipRect()
        }
    }

    private fun findScrollableAncestor(view: View): View? {
        var cur = view.parent
        while (cur is View) {
            if (cur is RecyclerView || cur is ScrollView || cur is HorizontalScrollView) {
                return cur
            }
            cur = cur.parent
        }
        return null
    }

    private fun updateClipRect() {
        val container = activeClipContainer
        if (container != null && container.isAttachedToWindow && container.isShown) {
            hasClipRect = computeViewRect(container, clipRect)
        } else {
            hasClipRect = false
        }
    }

    private fun isPartiallyOutsideClip(rect: RectF, containerRect: RectF): Boolean {
        val tolerance = 6f * density
        return rect.top < containerRect.top - tolerance ||
            rect.bottom > containerRect.bottom + tolerance ||
            rect.left < containerRect.left - tolerance ||
            rect.right > containerRect.right + tolerance
    }

    private fun isEligibleTarget(v: View): Boolean {
        if (!v.isAttachedToWindow || !v.isShown) return false
        if (v is SurfaceView) return false
        if (v.width <= 0 || v.height <= 0) return false
        // 排除近乎全屏的容器
        if (v.width >= width * 0.96f && v.height >= height * 0.85f) return false
        return true
    }

    private fun computeViewRect(view: View, outRect: RectF): Boolean {
        if (!view.isAttachedToWindow || !view.isShown) return false
        getLocationInWindow(locOverlay)
        view.getLocationInWindow(locView)
        val w = view.width * view.scaleX
        val h = view.height * view.scaleY
        if (w <= 0f || h <= 0f) return false
        val left = (locView[0] - locOverlay[0]).toFloat()
        val top = (locView[1] - locOverlay[1]).toFloat()
        outRect.set(left, top, left + w, top + h)
        return true
    }

    private fun estimateCornerRadius(view: View, rect: RectF): Float {
        val minDim = min(rect.width(), rect.height())
        if (abs(rect.width() - rect.height()) <= 6f * density && minDim <= 56f * density) {
            return minDim / 2f
        }
        if (view is ImageView && abs(rect.width() - rect.height()) <= 6f * density && minDim <= 64f * density) {
            return minDim / 2f
        }
        return when {
            minDim <= 42f * density -> min(12f * density, minDim / 2f)
            minDim <= 64f * density -> 10f * density
            else -> 9f * density
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (overlayAlpha <= 0.01f || currentRect.isEmpty) return

        val saveCount = if (hasClipRect) {
            canvas.save().also { canvas.clipRect(clipRect) }
        } else {
            -1
        }
        fillPaint.alpha = (34 * overlayAlpha).toInt().coerceIn(0, 255)
        glowRimPaint.alpha = (64 * overlayAlpha).toInt().coerceIn(0, 255)
        specularPaint.alpha = (190 * overlayAlpha).toInt().coerceIn(0, 255)

        canvas.drawRoundRect(currentRect, currentRadius, currentRadius, fillPaint)
        insetRect.set(
            currentRect.left - 1f * density,
            currentRect.top - 1f * density,
            currentRect.right + 1f * density,
            currentRect.bottom + 1f * density
        )
        canvas.drawRoundRect(insetRect, currentRadius + 1f * density, currentRadius + 1f * density, glowRimPaint)
        insetRect.set(
            currentRect.left + 0.75f * density,
            currentRect.top + 0.75f * density,
            currentRect.right - 0.75f * density,
            currentRect.bottom - 0.75f * density
        )
        canvas.drawRoundRect(insetRect, currentRadius, currentRadius, specularPaint)
        if (saveCount >= 0) {
            canvas.restoreToCount(saveCount)
        }
    }

    override fun onDetachedFromWindow() {
        detach()
        super.onDetachedFromWindow()
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    companion object {
        private const val RAPID_SWITCH_WINDOW_MS = 260L
    }
}
