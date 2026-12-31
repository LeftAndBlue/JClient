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
import android.os.Build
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
 * 全局统一液态玻璃焦点透镜（支持遥控器方向键聚焦 + 手机触屏点击水流切换）：
 * - Android 13+（API 33+）：驱动原生 AGSL RuntimeShader + RenderEffect，实时折射底层像素、
 *   边缘 RGB 色散与 smin 元球液桥融合；
 * - Android 8–12（API 26–32）：无缝降级为零实时模糊的定向弯月面 Canvas 液态透镜，保证 MT9669 流畅帧率；
 * - 透镜落位后常驻包裹当前焦点/激活控件（不遮挡中心文字与海报），切页/播放视频时自动清除释放 GPU。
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
        var smoothK: Float = 0f,
        var bridgeAlpha: Float = 0f,
        var motionIntensity: Float = 0f,
        var sheenProgress: Float = 0f
    )

    private val density = resources.displayMetrics.density
    private val fadeInterpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    // Canvas 降级画笔（API < 33 或未绑定 backdropTarget 时使用）
    private val bridgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val glowRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        color = 0x38CFE2FF
    }
    private val meniscusRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
    }

    private val startRect = FloatRect()
    private val targetRect = FloatRect()
    private val morphState = FluidMorphState()
    private val lastRenderedLens = FloatRect()

    private val drawLensRect = RectF()
    private val drawTrailRect = RectF()
    private val insetRect = RectF()
    private val clipRect = RectF()
    private val bridgePath = Path()
    private val clipPath = Path()
    private var hasClipRect: Boolean = false
    private val locBackdrop = IntArray(2)
    private val locOverlay = IntArray(2)
    private val locView = IntArray(2)

    private var startRadius = 12f * density
    private var targetRadius = 12f * density
    private var overlayAlpha = 0f
    private var persistCurrentLens = false
    private var backdropRefractionEnabled = true
    private var shaderActive = false

    private var trackedHost: View? = null
    private var backdropTarget: View? = null
    private var activeStartView: View? = null
    private var activeTargetView: View? = null
    private var activeClipContainer: View? = null
    private var glideAnimator: ValueAnimator? = null
    private var fadeOutAnimator: ValueAnimator? = null
    private var lastFocusChangeMs: Long = 0L
    private var rapidSwitchStreak: Int = 0
    private var uniformsFrozen: Boolean = false
    private var targetGeometryDirty: Boolean = true
    private var frozenScrollX: Int = 0
    private var frozenScrollY: Int = 0
    private var frozenTargetLeft: Int = 0
    private var frozenTargetTop: Int = 0
    private var frozenTargetWidth: Int = 0
    private var frozenTargetHeight: Int = 0
    private var frozenTargetScaleX: Float = 1f
    private var frozenTargetScaleY: Float = 1f
    private var frozenTargetTx: Float = 0f
    private var frozenTargetTy: Float = 0f
    private var observedScrollRv: RecyclerView? = null
    private val rvScrollDirtyListener = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            if (dx != 0 || dy != 0) {
                targetGeometryDirty = true
                uniformsFrozen = false
            }
        }
    }
    private val cachedFillRect = RectF()
    private var cachedFillAlpha: Float = -1f
    private var cachedFillShader: LinearGradient? = null
    private val cachedRimRect = RectF()
    private var cachedRimAlpha: Float = -1f
    private var cachedRimShader: LinearGradient? = null

    private val focusListener = ViewTreeObserver.OnGlobalFocusChangeListener { oldFocus, newFocus ->
        onGlobalFocusChanged(oldFocus, newFocus)
    }

    private val preDrawListener = ViewTreeObserver.OnPreDrawListener {
        syncPersistentLensInPreDraw()
        true
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
    }

    fun attachTo(hostRoot: View) {
        attachTo(hostRoot, null)
    }

    fun attachTo(hostRoot: View, backdropTarget: View?) {
        if (trackedHost === hostRoot && this.backdropTarget === backdropTarget) return
        detach()
        trackedHost = hostRoot
        this.backdropTarget = backdropTarget
        hostRoot.viewTreeObserver.addOnGlobalFocusChangeListener(focusListener)
        hostRoot.viewTreeObserver.addOnPreDrawListener(preDrawListener)
    }

    fun detach() {
        detachObservedScrollListener()
        trackedHost?.let { host ->
            if (host.viewTreeObserver.isAlive) {
                host.viewTreeObserver.removeOnGlobalFocusChangeListener(focusListener)
                host.viewTreeObserver.removeOnPreDrawListener(preDrawListener)
            }
        }
        clearShaderEffect()
        trackedHost = null
        backdropTarget = null
        cancelAnimations()
    }

    fun setBackdropRefractionEnabled(enabled: Boolean) {
        if (backdropRefractionEnabled == enabled) return
        backdropRefractionEnabled = enabled
        if (!enabled) {
            clearShaderEffect()
            cancelAnimations()
        } else {
            refreshVisualOutput()
        }
    }

    /**
     * 主动驱动液态玻璃水流透镜滑移至指定目标（触屏点击 Tab / 筛选胶囊 / 设置分组 / 任意交互按钮等场景）。
     */
    fun glideTo(target: View, persist: Boolean = true, animate: Boolean = true) {
        val resolved = resolveLensTarget(target) ?: return
        if (!isAttachedToWindow || !resolved.isAttachedToWindow || !resolved.isShown) return
        if (!isEligibleTarget(resolved)) return
        if (activeTargetView === resolved &&
            (glideAnimator?.isRunning == true || (overlayAlpha > 0.9f && !morphState.lensRect.isEmpty))
        ) {
            persistCurrentLens = persist
            if (glideAnimator?.isRunning != true) {
                syncCurrentRectToActiveTarget()
                refreshVisualOutput()
            }
            return
        }
        val prevView = activeTargetView
        val hasLive = overlayAlpha > 0.08f && !morphState.lensRect.isEmpty
        if (animate && hasLive) {
            startTransition(
                fromView = prevView?.takeIf { it !== resolved && it.isAttachedToWindow && it.isShown },
                toView = resolved,
                useLiveStart = glideAnimator?.isRunning == true || prevView != null,
                persist = persist
            )
        } else {
            snapToTarget(resolved, persist = persist)
        }
    }

    private fun resolveLensTarget(view: View?): View? {
        val delegate = view?.getTag(com.jmgo.jellylite.R.id.tag_liquid_glass_delegate) as? View
        return delegate ?: view
    }

    fun clearPersistentLens() {
        persistCurrentLens = false
        fadeOutQuickly()
    }

    private fun onGlobalFocusChanged(oldFocus: View?, newFocus: View?) {
        val resolvedNew = resolveLensTarget(newFocus)
        if (!isAttachedToWindow || width <= 0 || height <= 0) {
            if (resolvedNew != null) {
                post {
                    if (isAttachedToWindow && width > 0 && height > 0 && activeTargetView == null && resolvedNew.isShown) {
                        glideTo(resolvedNew, persist = true, animate = false)
                    }
                }
            }
            return
        }
        val resolvedOld = resolveLensTarget(oldFocus)
        if (resolvedNew == null || !isEligibleTarget(resolvedNew)) {
            if (!persistCurrentLens) {
                fadeOutQuickly()
            }
            return
        }

        val now = System.currentTimeMillis()
        rapidSwitchStreak = if (now - lastFocusChangeMs <= RAPID_SWITCH_WINDOW_MS) {
            (rapidSwitchStreak + 1).coerceAtMost(12)
        } else {
            0
        }
        lastFocusChangeMs = now

        val useLive = glideAnimator?.isRunning == true && !morphState.lensRect.isEmpty
        val validOld = resolvedOld?.takeIf { it !== resolvedNew && isEligibleTarget(it) }
            ?: activeTargetView?.takeIf { it !== resolvedNew && isEligibleTarget(it) }

        startTransition(
            fromView = if (useLive) null else validOld,
            toView = resolvedNew,
            useLiveStart = useLive,
            persist = true
        )
    }

    private fun startTransition(
        fromView: View?,
        toView: View,
        useLiveStart: Boolean,
        persist: Boolean
    ) {
        val hasOldRect = if (useLiveStart && !morphState.lensRect.isEmpty) {
            startRect.set(morphState.lensRect)
            startRadius = morphState.lensRadius
            true
        } else if (fromView != null && computeViewRect(fromView, startRect)) {
            startRadius = estimateCornerRadius(fromView, startRect)
            true
        } else {
            false
        }

        if (!computeViewRect(toView, targetRect)) {
            if (!persist) fadeOutQuickly()
            return
        }
        targetRadius = estimateCornerRadius(toView, targetRect)
        activeStartView = if (!useLiveStart) fromView else null
        activeTargetView = toView
        updateActiveClipContainer(findScrollableAncestor(toView))
        persistCurrentLens = persist
        uniformsFrozen = false
        targetGeometryDirty = true
        updateClipRect()

        // RecyclerView 快速连按或卡片越出裁剪区时临时隐去，避免浮层框错位飘出列表
        val targetRv = activeClipContainer as? RecyclerView
        if (targetRv != null) {
            val rvScrolling = targetRv.scrollState != RecyclerView.SCROLL_STATE_IDLE
            val outsideClip = hasClipRect && isPartiallyOutsideClip(targetRect, clipRect)
            if (rvScrolling || outsideClip || rapidSwitchStreak >= 3) {
                cancelAnimations()
                return
            }
        }

        if (!hasOldRect) {
            snapToTarget(toView, persist = persist)
            return
        }

        val dx = targetRect.centerX - startRect.centerX
        val dy = targetRect.centerY - startRect.centerY
        if (abs(dx) < 2f && abs(dy) < 2f &&
            abs(targetRect.width - startRect.width) < 2f &&
            abs(targetRect.height - startRect.height) < 2f
        ) {
            morphState.lensRect.set(targetRect)
            morphState.trailRect.set(targetRect)
            morphState.lensRadius = targetRadius
            morphState.trailRadius = targetRadius
            morphState.smoothK = 0f
            morphState.bridgeAlpha = 0f
            morphState.motionIntensity = 0f
            overlayAlpha = 1f
            refreshVisualOutput()
            freezeUniformsIfSettled()
            return
        }

        fadeOutAnimator?.cancel()
        glideAnimator?.cancel()
        overlayAlpha = 1f

        val durationMs = com.jmgo.jellylite.tvremote.RemoteRepeatEasing.computeFocusTransitionDurationMs(
            repeatCount = rapidSwitchStreak,
            baseDurationMs = 280L,
            minDurationMs = 110L,
            rampSteps = 7
        )

        glideAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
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
                    density = density,
                    out = morphState
                )
                overlayAlpha = 1f
                refreshVisualOutput()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) {
                        morphState.smoothK = 0f
                        morphState.bridgeAlpha = 0f
                        morphState.motionIntensity = 0f
                        if (persistCurrentLens) {
                            syncCurrentRectToActiveTarget()
                            overlayAlpha = 1f
                            refreshVisualOutput()
                            freezeUniformsIfSettled()
                        } else {
                            fadeOutQuickly()
                        }
                    }
                }
            })
            start()
        }
    }

    private fun snapToTarget(target: View, persist: Boolean) {
        if (!computeViewRect(target, morphState.lensRect)) return
        morphState.lensRadius = estimateCornerRadius(target, morphState.lensRect)
        morphState.trailRect.set(morphState.lensRect)
        morphState.trailRadius = morphState.lensRadius
        morphState.smoothK = 0f
        morphState.bridgeAlpha = 0f
        morphState.motionIntensity = 0f
        morphState.sheenProgress = 0.5f
        activeStartView = null
        activeTargetView = target
        updateActiveClipContainer(findScrollableAncestor(target))
        persistCurrentLens = persist
        uniformsFrozen = false
        targetGeometryDirty = true
        updateClipRect()
        glideAnimator?.cancel()
        fadeOutAnimator?.cancel()
        overlayAlpha = 1f
        refreshVisualOutput()
        freezeUniformsIfSettled()
    }

    private fun updateActiveClipContainer(container: View?) {
        if (activeClipContainer === container) return
        detachObservedScrollListener()
        activeClipContainer = container
        if (container is RecyclerView) {
            observedScrollRv = container
            container.addOnScrollListener(rvScrollDirtyListener)
        }
    }

    private fun detachObservedScrollListener() {
        observedScrollRv?.removeOnScrollListener(rvScrollDirtyListener)
        observedScrollRv = null
    }

    private fun freezeUniformsIfSettled() {
        val target = activeTargetView ?: return
        val rv = activeClipContainer as? RecyclerView
        if (rv != null && rv.scrollState != RecyclerView.SCROLL_STATE_IDLE) {
            uniformsFrozen = false
            return
        }
        val scroller = activeClipContainer
        frozenScrollX = scroller?.scrollX ?: 0
        frozenScrollY = scroller?.scrollY ?: 0
        frozenTargetLeft = target.left
        frozenTargetTop = target.top
        frozenTargetWidth = target.width
        frozenTargetHeight = target.height
        frozenTargetScaleX = target.scaleX
        frozenTargetScaleY = target.scaleY
        frozenTargetTx = target.translationX
        frozenTargetTy = target.translationY
        targetGeometryDirty = false
        uniformsFrozen = true
    }

    private fun hasTargetOrScrollDisplaced(target: View): Boolean {
        val scroller = activeClipContainer
        if (scroller != null) {
            if (scroller.scrollX != frozenScrollX || scroller.scrollY != frozenScrollY) {
                return true
            }
            if (scroller is RecyclerView && scroller.scrollState != RecyclerView.SCROLL_STATE_IDLE) {
                return true
            }
        }
        return target.left != frozenTargetLeft ||
            target.top != frozenTargetTop ||
            target.width != frozenTargetWidth ||
            target.height != frozenTargetHeight ||
            abs(target.scaleX - frozenTargetScaleX) > 0.001f ||
            abs(target.scaleY - frozenTargetScaleY) > 0.001f ||
            abs(target.translationX - frozenTargetTx) > 0.25f ||
            abs(target.translationY - frozenTargetTy) > 0.25f
    }

    private fun syncPersistentLensInPreDraw() {
        if (glideAnimator?.isRunning == true || fadeOutAnimator?.isRunning == true) return
        if (!persistCurrentLens || overlayAlpha <= 0.01f) return
        val target = activeTargetView ?: return
        if (!target.isAttachedToWindow || !target.isShown) {
            clearPersistentLens()
            return
        }
        // 静止冻结短路：动画结束且未发生滚动/布局/缩放位移时，跳过窗口坐标计算与 Uniform 刷新
        if (uniformsFrozen && !targetGeometryDirty && !hasTargetOrScrollDisplaced(target)) {
            return
        }
        val prevL = lastRenderedLens.left
        val prevT = lastRenderedLens.top
        val prevR = lastRenderedLens.right
        val prevB = lastRenderedLens.bottom
        if (!computeViewRect(target, morphState.lensRect)) return
        morphState.lensRadius = estimateCornerRadius(target, morphState.lensRect)
        morphState.trailRect.set(morphState.lensRect)
        morphState.trailRadius = morphState.lensRadius
        updateClipRect()
        if (abs(prevL - morphState.lensRect.left) > 0.5f ||
            abs(prevT - morphState.lensRect.top) > 0.5f ||
            abs(prevR - morphState.lensRect.right) > 0.5f ||
            abs(prevB - morphState.lensRect.bottom) > 0.5f
        ) {
            refreshVisualOutput()
        }
        freezeUniformsIfSettled()
    }

    private fun fadeOutQuickly() {
        glideAnimator?.cancel()
        fadeOutAnimator?.cancel()
        if (overlayAlpha <= 0.01f) {
            overlayAlpha = 0f
            morphState.bridgeAlpha = 0f
            morphState.smoothK = 0f
            morphState.motionIntensity = 0f
            clearShaderEffect()
            invalidate()
            return
        }
        val from = overlayAlpha
        fadeOutAnimator = ValueAnimator.ofFloat(from, 0f).apply {
            duration = 120L
            interpolator = fadeInterpolator
            addUpdateListener { anim ->
                syncCurrentRectToActiveTarget()
                overlayAlpha = anim.animatedValue as Float
                morphState.bridgeAlpha = 0f
                morphState.smoothK = 0f
                morphState.motionIntensity = 0f
                refreshVisualOutput()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (overlayAlpha <= 0.01f) {
                        clearShaderEffect()
                        activeTargetView = null
                    }
                }
            })
            start()
        }
    }

    private fun cancelAnimations() {
        glideAnimator?.cancel()
        glideAnimator = null
        fadeOutAnimator?.cancel()
        fadeOutAnimator = null
        detachObservedScrollListener()
        activeStartView = null
        activeTargetView = null
        activeClipContainer = null
        hasClipRect = false
        persistCurrentLens = false
        uniformsFrozen = false
        targetGeometryDirty = true
        overlayAlpha = 0f
        morphState.bridgeAlpha = 0f
        morphState.smoothK = 0f
        morphState.motionIntensity = 0f
        clearShaderEffect()
        invalidate()
    }

    private fun refreshVisualOutput() {
        lastRenderedLens.set(morphState.lensRect)
        val target = backdropTarget
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            backdropRefractionEnabled &&
            target != null &&
            target.isAttachedToWindow &&
            LiquidGlassShaderEffect.isAvailable
        ) {
            val pad = 2.5f * density
            val ok = LiquidGlassShaderEffect.applyTo(
                targetView = target,
                density = density,
                lensLeft = morphState.lensRect.left - pad,
                lensTop = morphState.lensRect.top - pad,
                lensRight = morphState.lensRect.right + pad,
                lensBottom = morphState.lensRect.bottom + pad,
                lensRadius = morphState.lensRadius + pad * 0.55f,
                trailLeft = morphState.trailRect.left - pad * 0.5f,
                trailTop = morphState.trailRect.top - pad * 0.5f,
                trailRight = morphState.trailRect.right + pad * 0.5f,
                trailBottom = morphState.trailRect.bottom + pad * 0.5f,
                trailRadius = morphState.trailRadius + pad * 0.35f,
                smoothK = morphState.smoothK,
                alpha = overlayAlpha,
                motion = morphState.motionIntensity,
                sheenProgress = morphState.sheenProgress,
                hasClip = hasClipRect,
                clipLeft = clipRect.left,
                clipTop = clipRect.top,
                clipRight = clipRect.right,
                clipBottom = clipRect.bottom
            )
            if (ok) {
                if (!shaderActive) {
                    shaderActive = true
                    invalidate()
                }
                return
            }
        }
        clearShaderEffect()
        invalidate()
    }

    private fun clearShaderEffect() {
        if (!shaderActive) return
        val target = backdropTarget
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && target != null) {
            LiquidGlassShaderEffect.clear(target)
        }
        shaderActive = false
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

    private fun referenceOriginView(): View = backdropTarget?.takeIf {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backdropRefractionEnabled && it.isAttachedToWindow
    } ?: this

    private fun updateClipRect() {
        val container = activeClipContainer
        if (container != null && container.isAttachedToWindow && container.isShown) {
            val origin = referenceOriginView()
            origin.getLocationInWindow(locBackdrop)
            container.getLocationInWindow(locView)
            val l = (locView[0] - locBackdrop[0]).toFloat()
            val t = (locView[1] - locBackdrop[1]).toFloat()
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
        val origin = referenceOriginView()
        origin.getLocationInWindow(locOverlay)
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
        if (minDim <= 46f * density) {
            return minDim / 2f
        }
        return if (minDim <= 68f * density) 14f * density else 16f * density
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (shaderActive) return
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

        val bridgeAlpha = morphState.bridgeAlpha * overlayAlpha
        if (bridgeAlpha > 0.02f) {
            drawLiquidBridge(canvas, drawTrailRect, trailR, drawLensRect, lensR, bridgeAlpha)
        }

        glowRimPaint.alpha = (60f * overlayAlpha).toInt().coerceIn(0, 255)
        insetRect.set(
            drawLensRect.left - 1.4f * density,
            drawLensRect.top - 1.4f * density,
            drawLensRect.right + 1.4f * density,
            drawLensRect.bottom + 1.4f * density
        )
        canvas.drawRoundRect(insetRect, lensR + 1.4f * density, lensR + 1.4f * density, glowRimPaint)

        if (cachedFillShader == null ||
            abs(cachedFillAlpha - overlayAlpha) > 0.005f ||
            abs(cachedFillRect.left - drawLensRect.left) > 0.25f ||
            abs(cachedFillRect.top - drawLensRect.top) > 0.25f ||
            abs(cachedFillRect.right - drawLensRect.right) > 0.25f ||
            abs(cachedFillRect.bottom - drawLensRect.bottom) > 0.25f
        ) {
            cachedFillRect.set(drawLensRect)
            cachedFillAlpha = overlayAlpha
            cachedFillShader = LinearGradient(
                drawLensRect.left,
                drawLensRect.top,
                drawLensRect.right,
                drawLensRect.bottom,
                intArrayOf(
                    scaleAlpha(0x34FFFFFF, overlayAlpha),
                    scaleAlpha(0x16D6E6FF, overlayAlpha),
                    scaleAlpha(0x0A9AB4DC, overlayAlpha)
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        fillPaint.shader = cachedFillShader
        canvas.drawRoundRect(drawLensRect, lensR, lensR, fillPaint)

        val waveStrength = sin((morphState.sheenProgress.coerceIn(0f, 1f)) * PI).toFloat() *
            morphState.motionIntensity * overlayAlpha
        if (waveStrength > 0.04f && drawLensRect.width() > 8f) {
            clipPath.reset()
            clipPath.addRoundRect(drawLensRect, lensR, lensR, Path.Direction.CW)
            val waveSave = canvas.save()
            canvas.clipPath(clipPath)
            val bandW = drawLensRect.width() * 0.44f
            val cx = lerp(drawLensRect.left - bandW * 0.4f, drawLensRect.right + bandW * 0.4f, morphState.sheenProgress)
            sheenPaint.shader = LinearGradient(
                cx - bandW,
                drawLensRect.top,
                cx + bandW,
                drawLensRect.bottom,
                intArrayOf(0x00FFFFFF, scaleAlpha(0x4CFFFFFF, waveStrength), 0x00FFFFFF),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(drawLensRect, sheenPaint)
            canvas.restoreToCount(waveSave)
        }

        // 方向性弯月面高光边（左上亮银白 → 两侧透明 → 右下二次冰蓝反射）
        insetRect.set(
            drawLensRect.left + 0.8f * density,
            drawLensRect.top + 0.8f * density,
            drawLensRect.right - 0.8f * density,
            drawLensRect.bottom - 0.8f * density
        )
        if (cachedRimShader == null ||
            abs(cachedRimAlpha - overlayAlpha) > 0.005f ||
            abs(cachedRimRect.left - insetRect.left) > 0.25f ||
            abs(cachedRimRect.top - insetRect.top) > 0.25f ||
            abs(cachedRimRect.right - insetRect.right) > 0.25f ||
            abs(cachedRimRect.bottom - insetRect.bottom) > 0.25f
        ) {
            cachedRimRect.set(insetRect)
            cachedRimAlpha = overlayAlpha
            cachedRimShader = LinearGradient(
                insetRect.left,
                insetRect.top,
                insetRect.right,
                insetRect.bottom,
                intArrayOf(
                    scaleAlpha(0xF5FFFFFF.toInt(), overlayAlpha),
                    scaleAlpha(0x4AD8E8FF, overlayAlpha),
                    scaleAlpha(0x18FFFFFF, overlayAlpha),
                    scaleAlpha(0x88E0ECFF.toInt(), overlayAlpha)
                ),
                floatArrayOf(0f, 0.34f, 0.68f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        meniscusRimPaint.shader = cachedRimShader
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
                scaleAlpha(0x0EFFFFFF, alpha),
                scaleAlpha(0x2CD6E8FF, alpha),
                scaleAlpha(0x42FFFFFF, alpha)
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
         * - 前沿快速涌出（lead），后沿因表面张力延迟粘连（lag）；
         * - 输出 smoothK（元球 smin 融合半径）与 motionIntensity（波纹/色散强度），
         *   供 AGSL 着色器与 Canvas 降级路径共享一致的水流物理。
         */
        internal fun computeFluidMorphState(
            progress: Float,
            start: FloatRect,
            target: FloatRect,
            startRadius: Float,
            targetRadius: Float,
            density: Float = 1f,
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
                out.smoothK = 0f
                out.bridgeAlpha = 0f
                out.motionIntensity = 0f
                out.sheenProgress = t
                return out
            }

            if (t <= 0f) {
                out.lensRect.set(start)
                out.trailRect.set(start)
                out.lensRadius = startRadius
                out.trailRadius = startRadius
                out.smoothK = 0f
                out.bridgeAlpha = 0f
                out.motionIntensity = 0f
                out.sheenProgress = 0f
                return out
            }

            if (t >= 1f) {
                out.lensRect.set(target)
                out.trailRect.set(target)
                out.lensRadius = targetRadius
                out.trailRadius = targetRadius
                out.smoothK = 0f
                out.bridgeAlpha = 0f
                out.motionIntensity = 0f
                out.sheenProgress = 1f
                return out
            }

            val inv = 1f - t
            val lead = 1f - inv.pow(3.1f)
            val lag = (t * t) * (3f - 2f * t) * (0.28f + 0.72f * t)

            val settleOsc = if (t > 0.70f) {
                val u = (t - 0.70f) / 0.30f
                sin(u * PI).toFloat() * (1f - u) * 0.055f
            } else {
                0f
            }
            val moveEnvelope = sin(t * PI).toFloat()
            val horizontalDominant = abs(dx) >= abs(dy)

            val cx = lerp(start.centerX, target.centerX, lead)
            val cy = lerp(start.centerY, target.centerY, lead)
            val baseW = lerp(start.width, target.width, lead)
            val baseH = lerp(start.height, target.height, lead)

            val stretchAmt = (distance / (380f * density)).coerceIn(0f, 0.20f) * moveEnvelope
            val scaleX = if (horizontalDominant) 1f + stretchAmt - settleOsc else 1f - stretchAmt * 0.45f + settleOsc
            val scaleY = if (horizontalDominant) 1f - stretchAmt * 0.45f + settleOsc else 1f + stretchAmt - settleOsc

            val lensW = (baseW * scaleX).coerceAtLeast(8f)
            val lensH = (baseH * scaleY).coerceAtLeast(8f)
            out.lensRect.set(cx - lensW * 0.5f, cy - lensH * 0.5f, cx + lensW * 0.5f, cy + lensH * 0.5f)
            out.lensRadius = lerp(startRadius, targetRadius, lead)

            val tx = lerp(start.centerX, target.centerX, lag)
            val ty = lerp(start.centerY, target.centerY, lag)
            val trailScale = lerp(0.86f, 0.58f, moveEnvelope)
            val trailW = (lerp(start.width, target.width, lag) * trailScale).coerceAtLeast(6f)
            val trailH = (lerp(start.height, target.height, lag) * trailScale).coerceAtLeast(6f)
            out.trailRect.set(tx - trailW * 0.5f, ty - trailH * 0.5f, tx + trailW * 0.5f, ty + trailH * 0.5f)
            out.trailRadius = lerp(startRadius, targetRadius, lag) * trailScale

            val separation = hypot(cx - tx, cy - ty)
            out.bridgeAlpha = (moveEnvelope * (separation / (40f * density)).coerceIn(0f, 1f)).coerceIn(0f, 1f)
            out.smoothK = (34f * density * moveEnvelope * (separation / (52f * density)).coerceIn(0f, 1f)).coerceAtLeast(0f)
            out.motionIntensity = moveEnvelope
            out.sheenProgress = t
            return out
        }
    }
}
