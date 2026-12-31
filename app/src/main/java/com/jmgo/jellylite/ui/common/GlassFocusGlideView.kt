package com.jmgo.jellylite.ui.common

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.SurfaceView
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.PathInterpolator
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.ScrollView
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * 遥控器焦点平滑滑移的 macOS 通知栏液态玻璃水流透镜（零实时高斯模糊，纯 GPU 友好 2D Canvas）。
 *
 * 切换焦点时模拟水滴表面张力与液态折射光学：
 * - 非对称前沿涌进 / 后沿粘连，拉出顺滑的三次贝塞尔液桥与尾滴；
 * - 体积守恒的轻微拉伸与落点阻尼回弹，告别僵硬矩形平移；
 * - 定向弯月面折光边（左上清透银白 → 右下柔和冰蓝二次反射）与掠过镜面的流动高光波；
 * - 中心近乎全透，落位后无缝淡出交由目标控件自身液态玻璃聚焦态接管，绝不遮挡文字与海报。
 */
class GlassFocusGlideView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    internal data class FloatRect(
        var left: Float = 0f,
        var top: Float = 0f,
        var right: Float = 0f,
        var bottom: Float = 0f
    ) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
        val centerX: Float get() = (left + right) * 0.5f
        val centerY: Float get() = (top + bottom) * 0.5f
        val isEmpty: Boolean get() = right <= left || bottom <= top

        fun set(l: Float, t: Float, r: Float, b: Float) {
            left = l
            top = t
            right = r
            bottom = b
        }

        fun set(other: FloatRect) {
            left = other.left
            top = other.top
            right = other.right
            bottom = other.bottom
        }
    }

    internal data class FluidMorphState(
        val lensRect: FloatRect = FloatRect(),
        val trailRect: FloatRect = FloatRect(),
        var lensRadius: Float = 0f,
        var trailRadius: Float = 0f,
        var bridgeAlpha: Float = 0f,
        var sheenProgress: Float = 0f
    )

    private val density = resources.displayMetrics.density
    private val fadeInterpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    private val bridgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x26E2EEFF
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x1EFFFFFF
    }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val glowRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.2f * density
        color = 0x34CFE2FF
    }
    private val meniscusRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }

    private val startRect = FloatRect()
    private val targetRect = FloatRect()
    private val morphState = FluidMorphState()

    private val drawLensRect = RectF()
    private val drawTrailRect = RectF()
    private val insetRect = RectF()
    private val clipRect = RectF()
    private val bridgePath = Path()
    private val clipPath = Path()
    private var hasClipRect: Boolean = false
    private val locOverlay = IntArray(2)
    private val locView = IntArray(2)

    private var startRadius = 12f * density
    private var targetRadius = 12f * density
    private var currentProgress = 1f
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

        val hasLiveStart = glideAnimator?.isRunning == true && !morphState.lensRect.isEmpty
        val hasOldRect = if (hasLiveStart) {
            startRect.set(morphState.lensRect)
            startRadius = morphState.lensRadius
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

        // 在 RecyclerView 快速连续滚动或目标卡片尚未完全滚入视口时隐藏浮层，
        // 交由目标卡片自身液态玻璃聚焦态呈现，避免浮层框超前漂移。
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
            morphState.lensRect.set(targetRect)
            morphState.trailRect.set(targetRect)
            morphState.lensRadius = targetRadius
            morphState.trailRadius = targetRadius
            morphState.bridgeAlpha = 0f
            morphState.sheenProgress = 0.5f
            playArrivalPulse()
            return
        }

        val dx = targetRect.centerX - startRect.centerX
        val dy = targetRect.centerY - startRect.centerY
        if (abs(dx) < 2f && abs(dy) < 2f &&
            abs(targetRect.width - startRect.width) < 2f &&
            abs(targetRect.height - startRect.height) < 2f
        ) {
            return
        }

        fadeOutAnimator?.cancel()
        glideAnimator?.cancel()
        overlayAlpha = 1f
        currentProgress = 0f

        val durationMs = com.jmgo.jellylite.tvremote.RemoteRepeatEasing.computeFocusTransitionDurationMs(
            repeatCount = rapidSwitchStreak,
            baseDurationMs = 240L,
            minDurationMs = 95L,
            rampSteps = 7
        )

        glideAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                currentProgress = t
                val startView = activeStartView
                if (startView != null && startView.isAttachedToWindow && startView.isShown) {
                    computeViewRect(startView, startRect)
                    startRadius = estimateCornerRadius(startView, startRect)
                }
                val target = activeTargetView
                if (target != null && target.isAttachedToWindow && target.isShown) {
                    computeViewRect(target, targetRect)
                    targetRadius = estimateCornerRadius(target, targetRect)
                }
                updateClipRect()
                computeFluidMorphState(
                    progress = t,
                    start = startRect,
                    target = targetRect,
                    startRadius = startRadius,
                    targetRadius = targetRadius,
                    out = morphState
                )
                overlayAlpha = if (t < 0.72f) {
                    1f
                } else {
                    1f - ((t - 0.72f) / 0.28f) * 0.50f
                }
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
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
        fadeOutAnimator = ValueAnimator.ofFloat(0.60f, 0f).apply {
            duration = 180L
            interpolator = fadeInterpolator
            addUpdateListener { anim ->
                syncCurrentRectToActiveTarget()
                overlayAlpha = anim.animatedValue as Float
                morphState.bridgeAlpha = 0f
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
            morphState.bridgeAlpha = 0f
            invalidate()
            return
        }
        val from = overlayAlpha
        fadeOutAnimator = ValueAnimator.ofFloat(from, 0f).apply {
            duration = 100L
            interpolator = fadeInterpolator
            addUpdateListener { anim ->
                syncCurrentRectToActiveTarget()
                overlayAlpha = anim.animatedValue as Float
                morphState.bridgeAlpha = 0f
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
        morphState.bridgeAlpha = 0f
        invalidate()
    }

    private fun syncCurrentRectToActiveTarget() {
        val target = activeTargetView
        if (target != null && target.isAttachedToWindow && target.isShown) {
            if (computeViewRect(target, morphState.lensRect)) {
                morphState.lensRadius = estimateCornerRadius(target, morphState.lensRect)
                morphState.trailRect.set(morphState.lensRect)
                morphState.trailRadius = morphState.lensRadius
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
            getLocationInWindow(locOverlay)
            container.getLocationInWindow(locView)
            val l = (locView[0] - locOverlay[0]).toFloat()
            val t = (locView[1] - locOverlay[1]).toFloat()
            val r = l + container.width * container.scaleX
            val b = t + container.height * container.scaleY
            clipRect.set(l, t, r, b)
            hasClipRect = r > l && b > t
        } else {
            hasClipRect = false
        }
    }

    private fun isPartiallyOutsideClip(rect: FloatRect, containerRect: RectF): Boolean {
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
        if (v.width >= width * 0.96f && v.height >= height * 0.85f) return false
        return true
    }

    private fun computeViewRect(view: View, outRect: FloatRect): Boolean {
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

    private fun estimateCornerRadius(view: View, rect: FloatRect): Float {
        val minDim = min(rect.width, rect.height)
        if (abs(rect.width - rect.height) <= 6f * density && minDim <= 56f * density) {
            return minDim / 2f
        }
        if (view is ImageView && abs(rect.width - rect.height) <= 6f * density && minDim <= 64f * density) {
            return minDim / 2f
        }
        // 胶囊 Tab / 按钮（圆角为半高）
        if (minDim <= 46f * density) {
            return minDim / 2f
        }
        // 16:9 卡片与设置列表行
        return if (minDim <= 68f * density) 14f * density else 16f * density
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (overlayAlpha <= 0.01f || morphState.lensRect.isEmpty) return

        val saveCount = if (hasClipRect) {
            canvas.save().also { canvas.clipRect(clipRect) }
        } else {
            -1
        }

        drawLensRect.set(
            morphState.lensRect.left,
            morphState.lensRect.top,
            morphState.lensRect.right,
            morphState.lensRect.bottom
        )
        drawTrailRect.set(
            morphState.trailRect.left,
            morphState.trailRect.top,
            morphState.trailRect.right,
            morphState.trailRect.bottom
        )
        val lensR = morphState.lensRadius.coerceAtMost(min(drawLensRect.width(), drawLensRect.height()) * 0.5f)
        val trailR = morphState.trailRadius.coerceAtMost(min(drawTrailRect.width(), drawTrailRect.height()) * 0.5f)

        // 1. 表面张力液桥与尾滴（纯提亮冷白水光，移动中段出现，绝不遮暗内容）
        val bridgeAlpha = morphState.bridgeAlpha * overlayAlpha
        if (bridgeAlpha > 0.02f) {
            drawLiquidBridge(canvas, drawTrailRect, trailR, drawLensRect, lensR, bridgeAlpha)
        }

        // 2. 主透镜外缘柔和冰白光晕
        glowRimPaint.alpha = (54f * overlayAlpha).toInt().coerceIn(0, 255)
        insetRect.set(
            drawLensRect.left - 1.2f * density,
            drawLensRect.top - 1.2f * density,
            drawLensRect.right + 1.2f * density,
            drawLensRect.bottom + 1.2f * density
        )
        canvas.drawRoundRect(insetRect, lensR + 1.2f * density, lensR + 1.2f * density, glowRimPaint)

        // 3. 极清透液态玻璃内底微光（低 alpha 保持文字与海报 100% 锐利可读）
        fillPaint.shader = LinearGradient(
            drawLensRect.left,
            drawLensRect.top,
            drawLensRect.right,
            drawLensRect.bottom,
            intArrayOf(
                scaleAlpha(0x30FFFFFF, overlayAlpha),
                scaleAlpha(0x14D6E6FF, overlayAlpha),
                scaleAlpha(0x0A9AB4DC, overlayAlpha)
            ),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(drawLensRect, lensR, lensR, fillPaint)

        // 4. 流动镜面光波（仅在滑移过程掠过透镜表面）
        val waveStrength = sin((morphState.sheenProgress.coerceIn(0f, 1f)) * PI).toFloat() * overlayAlpha
        if (waveStrength > 0.04f && drawLensRect.width() > 8f) {
            clipPath.reset()
            clipPath.addRoundRect(drawLensRect, lensR, lensR, Path.Direction.CW)
            val waveSave = canvas.save()
            canvas.clipPath(clipPath)
            val bandW = drawLensRect.width() * 0.42f
            val cx = lerp(drawLensRect.left - bandW * 0.4f, drawLensRect.right + bandW * 0.4f, morphState.sheenProgress)
            sheenPaint.shader = LinearGradient(
                cx - bandW,
                drawLensRect.top,
                cx + bandW,
                drawLensRect.bottom,
                intArrayOf(
                    0x00FFFFFF,
                    scaleAlpha(0x42FFFFFF, waveStrength),
                    0x00FFFFFF
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(drawLensRect, sheenPaint)
            canvas.restoreToCount(waveSave)
        }

        // 5. macOS 通知栏定向弯月面折光边（左上强银白高光 → 中段清透冰蓝 → 右下柔和二次反射）
        insetRect.set(
            drawLensRect.left + 0.75f * density,
            drawLensRect.top + 0.75f * density,
            drawLensRect.right - 0.75f * density,
            drawLensRect.bottom - 0.75f * density
        )
        meniscusRimPaint.shader = LinearGradient(
            insetRect.left,
            insetRect.top,
            insetRect.right,
            insetRect.bottom,
            intArrayOf(
                scaleAlpha(0xF2FFFFFF.toInt(), overlayAlpha),
                scaleAlpha(0x78D8E8FF, overlayAlpha),
                scaleAlpha(0x28FFFFFF, overlayAlpha),
                scaleAlpha(0x78E0ECFF, overlayAlpha)
            ),
            floatArrayOf(0f, 0.36f, 0.70f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(insetRect, lensR, lensR, meniscusRimPaint)

        if (saveCount >= 0) {
            canvas.restoreToCount(saveCount)
        }
    }

    private fun drawLiquidBridge(
        canvas: Canvas,
        trail: RectF,
        trailRadius: Float,
        lens: RectF,
        lensRadius: Float,
        alpha: Float
    ) {
        val dx = lens.centerX() - trail.centerX()
        val dy = lens.centerY() - trail.centerY()
        val dist = hypot(dx, dy)
        if (dist < 4f * density) return

        val nx = -dy / dist
        val ny = dx / dist
        val rTrail = min(trail.width(), trail.height()) * 0.42f
        val rLens = min(lens.width(), lens.height()) * 0.46f
        val waistFactor = (1f - (dist / (220f * density)).coerceIn(0f, 0.55f)) * 0.52f

        val t1x = trail.centerX() + nx * rTrail
        val t1y = trail.centerY() + ny * rTrail
        val t2x = trail.centerX() - nx * rTrail
        val t2y = trail.centerY() - ny * rTrail

        val l1x = lens.centerX() + nx * rLens
        val l1y = lens.centerY() + ny * rLens
        val l2x = lens.centerX() - nx * rLens
        val l2y = lens.centerY() - ny * rLens

        val midX = (trail.centerX() + lens.centerX()) * 0.5f
        val midY = (trail.centerY() + lens.centerY()) * 0.5f
        val waist = min(rTrail, rLens) * waistFactor

        bridgePath.reset()
        bridgePath.moveTo(t1x, t1y)
        bridgePath.quadTo(midX + nx * waist, midY + ny * waist, l1x, l1y)
        bridgePath.lineTo(l2x, l2y)
        bridgePath.quadTo(midX - nx * waist, midY - ny * waist, t2x, t2y)
        bridgePath.close()

        bridgePaint.shader = LinearGradient(
            trail.centerX(),
            trail.centerY(),
            lens.centerX(),
            lens.centerY(),
            intArrayOf(
                scaleAlpha(0x0AFFFFFF, alpha),
                scaleAlpha(0x28D6E8FF, alpha),
                scaleAlpha(0x38FFFFFF, alpha)
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(trail, trailRadius, trailRadius, bridgePaint)
        canvas.drawPath(bridgePath, bridgePaint)
    }

    private fun scaleAlpha(color: Int, factor: Float): Int {
        val baseA = (color ushr 24) and 0xFF
        val a = (baseA * factor.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
        return (a shl 24) or (color and 0x00FFFFFF)
    }

    override fun onDetachedFromWindow() {
        detach()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val RAPID_SWITCH_WINDOW_MS = 260L

        internal fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

        /**
         * 纯数学液态玻璃水流形变解算器：
         * - 前沿快速涌出（leadProgress），后沿因表面张力延迟粘连（lagProgress）；
         * - 中段产生轻微体积守恒拉伸与液桥拖尾，落点带有阻尼微震归位。
         */
        internal fun computeFluidMorphState(
            progress: Float,
            start: FloatRect,
            target: FloatRect,
            startRadius: Float,
            targetRadius: Float,
            out: FluidMorphState = FluidMorphState()
        ): FluidMorphState {
            val t = progress.coerceIn(0f, 1f)
            val dx = target.centerX - start.centerX
            val dy = target.centerY - start.centerY
            val distance = hypot(dx, dy)

            if (distance < 2f &&
                abs(target.width - start.width) < 2f &&
                abs(target.height - start.height) < 2f
            ) {
                out.lensRect.set(target)
                out.trailRect.set(target)
                out.lensRadius = targetRadius
                out.trailRadius = targetRadius
                out.bridgeAlpha = 0f
                out.sheenProgress = t
                return out
            }

            if (t <= 0f) {
                out.lensRect.set(start)
                out.trailRect.set(start)
                out.lensRadius = startRadius
                out.trailRadius = startRadius
                out.bridgeAlpha = 0f
                out.sheenProgress = 0f
                return out
            }

            if (t >= 1f) {
                out.lensRect.set(target)
                out.trailRect.set(target)
                out.lensRadius = targetRadius
                out.trailRadius = targetRadius
                out.bridgeAlpha = 0f
                out.sheenProgress = 1f
                return out
            }

            val inv = 1f - t
            val lead = 1f - inv.pow(3.2f)
            val lag = (t * t) * (3f - 2f * t) * (0.35f + 0.65f * t)

            // 落点阻尼水滴微震（体积守恒，仅在末段产生细腻回弹）
            val settleOsc = if (t > 0.72f) {
                val u = (t - 0.72f) / 0.28f
                sin(u * PI).toFloat() * (1f - u) * 0.045f
            } else {
                0f
            }
            val moveEnvelope = sin(t * PI).toFloat()
            val horizontalDominant = abs(dx) >= abs(dy)

            val cx = lerp(start.centerX, target.centerX, lead)
            val cy = lerp(start.centerY, target.centerY, lead)
            val baseW = lerp(start.width, target.width, lead)
            val baseH = lerp(start.height, target.height, lead)

            val stretchAmt = (distance / 420f).coerceIn(0f, 0.16f) * moveEnvelope
            val scaleX = if (horizontalDominant) {
                1f + stretchAmt - settleOsc
            } else {
                1f - stretchAmt * 0.45f + settleOsc
            }
            val scaleY = if (horizontalDominant) {
                1f - stretchAmt * 0.45f + settleOsc
            } else {
                1f + stretchAmt - settleOsc
            }

            val lensW = (baseW * scaleX).coerceAtLeast(8f)
            val lensH = (baseH * scaleY).coerceAtLeast(8f)
            out.lensRect.set(cx - lensW * 0.5f, cy - lensH * 0.5f, cx + lensW * 0.5f, cy + lensH * 0.5f)
            out.lensRadius = lerp(startRadius, targetRadius, lead)

            val tx = lerp(start.centerX, target.centerX, lag)
            val ty = lerp(start.centerY, target.centerY, lag)
            val trailScale = lerp(0.84f, 0.62f, moveEnvelope)
            val trailW = (lerp(start.width, target.width, lag) * trailScale).coerceAtLeast(6f)
            val trailH = (lerp(start.height, target.height, lag) * trailScale).coerceAtLeast(6f)
            out.trailRect.set(tx - trailW * 0.5f, ty - trailH * 0.5f, tx + trailW * 0.5f, ty + trailH * 0.5f)
            out.trailRadius = lerp(startRadius, targetRadius, lag) * trailScale

            val separation = hypot(cx - tx, cy - ty)
            out.bridgeAlpha = (moveEnvelope * (separation / 48f).coerceIn(0f, 1f)).coerceIn(0f, 1f)
            out.sheenProgress = t
            return out
        }
    }
}
