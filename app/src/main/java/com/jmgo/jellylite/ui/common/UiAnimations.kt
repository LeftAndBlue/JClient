package com.jmgo.jellylite.ui.common

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import androidx.recyclerview.widget.RecyclerView
import com.jmgo.jellylite.R

/**
 * 轻量 GPU 属性动效与微交互引擎：
 * - 仅操作 scale / translation / rotation / alpha / translationZ，避免触发布局重排，适配 MT9669 与移动设备流畅帧率；
 * - 统一管理 聚焦(focused) / 悬停(hovered) / 按下(pressed，含触屏、鼠标与遥控器确认键) 三态过渡；
 * - 提供播放页按钮专属微交互（播停弹跳、切集/切曲方向轻推、锁屏微摆、开关旋动、胶囊回弹、浮层滑入滑出）。
 */
object UiAnimations {

    enum class MotionStyle(
        val focusedScale: Float,
        val hoveredScale: Float,
        val pressedScale: Float,
        val focusedLiftDp: Float,
        val hoveredLiftDp: Float,
        val pressedSinkDp: Float,
        val focusedElevationDp: Float
    ) {
        CARD(
            focusedScale = 1.035f,
            hoveredScale = 1.02f,
            pressedScale = 0.965f,
            focusedLiftDp = -4.0f,
            hoveredLiftDp = -2.0f,
            pressedSinkDp = 1.0f,
            focusedElevationDp = 18f
        ),
        BUTTON(
            focusedScale = 1.045f,
            hoveredScale = 1.025f,
            pressedScale = 0.95f,
            focusedLiftDp = -2.0f,
            hoveredLiftDp = -1.0f,
            pressedSinkDp = 1.0f,
            focusedElevationDp = 14f
        ),
        ICON_BUTTON(
            focusedScale = 1.08f,
            hoveredScale = 1.045f,
            pressedScale = 0.92f,
            focusedLiftDp = -1.5f,
            hoveredLiftDp = -0.8f,
            pressedSinkDp = 0.8f,
            focusedElevationDp = 12f
        ),
        PILL(
            focusedScale = 1.045f,
            hoveredScale = 1.022f,
            pressedScale = 0.955f,
            focusedLiftDp = -2.0f,
            hoveredLiftDp = -1.0f,
            pressedSinkDp = 0.8f,
            focusedElevationDp = 12f
        ),
        SEARCH_BOX(
            focusedScale = 1.012f,
            hoveredScale = 1.006f,
            pressedScale = 0.992f,
            focusedLiftDp = -1.5f,
            hoveredLiftDp = -0.5f,
            pressedSinkDp = 0.5f,
            focusedElevationDp = 12f
        ),
        ROW(
            focusedScale = 1.018f,
            hoveredScale = 1.01f,
            pressedScale = 0.985f,
            focusedLiftDp = -1.0f,
            hoveredLiftDp = -0.5f,
            pressedSinkDp = 0.5f,
            focusedElevationDp = 10f
        )
    }

    private data class InteractiveState(
        val style: MotionStyle,
        val customFocusedScale: Float?,
        val durationMs: Long,
        var onFocusChanged: ((Boolean) -> Unit)? = null,
        var isFocused: Boolean = false,
        var isHovered: Boolean = false,
        var isPressed: Boolean = false
    )

    private val decelerate = DecelerateInterpolator()
    private val smoothOut = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private val pressOut = PathInterpolator(0.2f, 0f, 0f, 1f)
    private val springBack = OvershootInterpolator(1.5f)
    private val crispSpring = OvershootInterpolator(2.0f)

    /**
     * 兼容既有调用：挂载聚焦/悬停/按下全三态平滑交互动效。
     */
    fun attachFocusScale(
        view: View,
        focusedScale: Float = 1.04f,
        durationMs: Long = 150L,
        onFocusChanged: ((Boolean) -> Unit)? = null
    ) {
        attachInteractiveMotion(
            view = view,
            style = MotionStyle.CARD,
            focusedScaleOverride = focusedScale,
            durationMs = durationMs,
            onFocusChanged = onFocusChanged
        )
    }

    /**
     * 为任意可交互控件绑定「聚焦 + 悬停 + 按下」三态平滑属性动效（安全串联已有 OnFocusChangeListener）。
     */
    fun attachInteractiveMotion(
        view: View,
        style: MotionStyle = MotionStyle.BUTTON,
        focusedScaleOverride: Float? = null,
        durationMs: Long = 150L,
        onFocusChanged: ((Boolean) -> Unit)? = null
    ) {
        val state = InteractiveState(
            style = style,
            customFocusedScale = focusedScaleOverride,
            durationMs = durationMs,
            onFocusChanged = onFocusChanged,
            isFocused = view.isFocused,
            isHovered = view.isHovered
        )
        val alreadyAttached = view.getTag(R.id.tag_interactive_motion_state) != null
        view.setTag(R.id.tag_interactive_motion_state, state)
        ensureUnclippedAncestors(view)
        if (alreadyAttached) {
            applyInteractiveTransform(view, state, animate = false, fromPressRelease = false)
            return
        }

        val previousFocusListener = view.onFocusChangeListener
        view.setOnFocusChangeListener { v, hasFocus ->
            previousFocusListener?.onFocusChange(v, hasFocus)
            val st = v.getTag(R.id.tag_interactive_motion_state) as? InteractiveState ?: return@setOnFocusChangeListener
            st.isFocused = hasFocus
            if (hasFocus) {
                ensureUnclippedAncestors(v)
            } else {
                st.isPressed = false
            }
            applyInteractiveTransform(v, st, animate = true, fromPressRelease = false)
            st.onFocusChanged?.invoke(hasFocus)
        }

        view.setOnHoverListener { v, event ->
            val st = v.getTag(R.id.tag_interactive_motion_state) as? InteractiveState ?: return@setOnHoverListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER -> {
                    if (!st.isHovered) {
                        st.isHovered = true
                        applyInteractiveTransform(v, st, animate = true, fromPressRelease = false)
                    }
                }
                MotionEvent.ACTION_HOVER_EXIT -> {
                    if (st.isHovered) {
                        st.isHovered = false
                        applyInteractiveTransform(v, st, animate = true, fromPressRelease = false)
                    }
                }
            }
            false
        }

        view.setOnTouchListener { v, event ->
            val st = v.getTag(R.id.tag_interactive_motion_state) as? InteractiveState ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (!st.isPressed) {
                        st.isPressed = true
                        applyInteractiveTransform(v, st, animate = true, fromPressRelease = false)
                    }
                    glideNearestLiquidGlass(v)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (st.isPressed) {
                        st.isPressed = false
                        applyInteractiveTransform(v, st, animate = true, fromPressRelease = true)
                    }
                }
            }
            false
        }
    }

    /** 触控点击任意交互控件时，联动当前窗口的液态玻璃透镜平滑流向目标。 */
    fun glideNearestLiquidGlass(view: View, persist: Boolean = true, animate: Boolean = true) {
        val glideView = view.rootView?.findViewById<GlassFocusGlideView>(R.id.glass_focus_glide) ?: return
        glideView.glideTo(view, persist = persist, animate = animate)
    }

    /** 遥控器确认键（OK / ENTER）按下时触发物理压感反馈。 */
    fun onRemoteConfirmKeyDown(view: View?) {
        val target = view ?: return
        val st = target.getTag(R.id.tag_interactive_motion_state) as? InteractiveState
        if (st != null) {
            if (!st.isPressed) {
                st.isPressed = true
                applyInteractiveTransform(target, st, animate = true, fromPressRelease = false)
            }
        } else {
            val density = target.resources.displayMetrics.density
            target.animate().cancel()
            target.animate()
                .scaleX(0.95f)
                .scaleY(0.95f)
                .translationY(0.8f * density)
                .setDuration(75L)
                .setInterpolator(pressOut)
                .start()
        }
    }

    /** 遥控器确认键（OK / ENTER）抬起时触发弹性回弹反馈。 */
    fun onRemoteConfirmKeyUp(view: View?) {
        val target = view ?: return
        val st = target.getTag(R.id.tag_interactive_motion_state) as? InteractiveState
        if (st != null) {
            if (st.isPressed) {
                st.isPressed = false
                applyInteractiveTransform(target, st, animate = true, fromPressRelease = true)
            }
        } else {
            target.animate().cancel()
            target.animate()
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(170L)
                .setInterpolator(springBack)
                .start()
        }
    }

    private fun restingScale(st: InteractiveState): Float {
        val focusedScale = st.customFocusedScale ?: st.style.focusedScale
        return when {
            st.isPressed -> st.style.pressedScale
            st.isFocused -> focusedScale
            st.isHovered -> st.style.hoveredScale
            else -> 1.0f
        }
    }

    private fun restingTranslationY(view: View, st: InteractiveState): Float {
        val density = view.resources.displayMetrics.density
        return when {
            st.isPressed -> st.style.pressedSinkDp * density
            st.isFocused -> st.style.focusedLiftDp * density
            st.isHovered -> st.style.hoveredLiftDp * density
            else -> 0f
        }
    }

    private fun restingTranslationZ(view: View, st: InteractiveState): Float {
        val density = view.resources.displayMetrics.density
        return when {
            st.isPressed -> 1f * density
            st.isFocused -> st.style.focusedElevationDp * density
            st.isHovered -> (st.style.focusedElevationDp * 0.5f) * density
            else -> 0f
        }
    }

    /**
     * 防止聚焦放大（scaleX/scaleY）与向上微抬（translationY < 0）时，按钮的上边框或左边框被父容器默认裁剪。
     * 仅对直接包裹按钮的非滚动容器关闭 clipChildren / clipToPadding，遇滚动容器或圆角裁切卡片即止步，避免滚动内容溢出。
     */
    private fun ensureUnclippedAncestors(view: View) {
        var current = view.parent
        var depth = 0
        while (current is ViewGroup && depth < 3) {
            if (current.id == android.R.id.content) break
            if (current.clipToOutline) break
            if (current is ScrollView || current is HorizontalScrollView || current is RecyclerView) {
                current.clipToPadding = false
                break
            }
            if (current.clipChildren) {
                current.clipChildren = false
            }
            if (current.clipToPadding) {
                current.clipToPadding = false
            }
            current = current.parent
            depth++
        }
    }

    private fun applyInteractiveTransform(
        view: View,
        st: InteractiveState,
        animate: Boolean,
        fromPressRelease: Boolean
    ) {
        val targetScale = restingScale(st)
        val targetTy = restingTranslationY(view, st)
        val targetTz = restingTranslationZ(view, st)
        val targetAlpha = if (st.isPressed) 0.90f else 1.0f

        view.animate().cancel()
        if (!animate) {
            view.scaleX = targetScale
            view.scaleY = targetScale
            view.translationY = targetTy
            view.translationZ = targetTz
            view.alpha = targetAlpha
            return
        }

        val dur = when {
            st.isPressed -> 75L
            fromPressRelease -> 195L
            else -> st.durationMs
        }
        val interp = when {
            st.isPressed -> pressOut
            fromPressRelease -> springBack
            else -> smoothOut
        }
        view.animate()
            .scaleX(targetScale)
            .scaleY(targetScale)
            .translationY(targetTy)
            .translationZ(targetTz)
            .alpha(targetAlpha)
            .setDuration(dur)
            .setInterpolator(interp)
            .start()
    }

    // region 播放页专属按钮微交互

    /** 播放/暂停按钮切换时的微弹性脉冲效果。 */
    fun playTogglePulse(view: View) {
        val st = view.getTag(R.id.tag_interactive_motion_state) as? InteractiveState
        val rest = st?.let { restingScale(it) } ?: 1.0f
        view.animate().cancel()
        val downX = ObjectAnimator.ofFloat(view, View.SCALE_X, view.scaleX, rest * 0.84f).setDuration(65L)
        val downY = ObjectAnimator.ofFloat(view, View.SCALE_Y, view.scaleY, rest * 0.84f).setDuration(65L)
        val down = AnimatorSet().apply {
            playTogether(downX, downY)
            interpolator = pressOut
        }
        val upX = ObjectAnimator.ofFloat(view, View.SCALE_X, rest * 0.84f, rest).setDuration(230L)
        val upY = ObjectAnimator.ofFloat(view, View.SCALE_Y, rest * 0.84f, rest).setDuration(230L)
        val up = AnimatorSet().apply {
            playTogether(upX, upY)
            interpolator = crispSpring
        }
        AnimatorSet().apply {
            playSequentially(down, up)
            start()
        }
    }

    /** 下一集 / 切曲 / 返回按钮的方向轻推微交互（direction: +1 向右轻推, -1 向左轻推）。 */
    fun playDirectionalNudge(view: View, direction: Int) {
        val density = view.resources.displayMetrics.density
        val nudgePx = 5.5f * density * if (direction >= 0) 1f else -1f
        val st = view.getTag(R.id.tag_interactive_motion_state) as? InteractiveState
        val rest = st?.let { restingScale(it) } ?: 1.0f
        view.animate().cancel()

        val push = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(view, View.TRANSLATION_X, 0f, nudgePx),
                ObjectAnimator.ofFloat(view, View.SCALE_X, view.scaleX, rest * 0.93f),
                ObjectAnimator.ofFloat(view, View.SCALE_Y, view.scaleY, rest * 0.93f)
            )
            duration = 80L
            interpolator = pressOut
        }
        val settle = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(view, View.TRANSLATION_X, nudgePx, 0f),
                ObjectAnimator.ofFloat(view, View.SCALE_X, rest * 0.93f, rest),
                ObjectAnimator.ofFloat(view, View.SCALE_Y, rest * 0.93f, rest)
            )
            duration = 210L
            interpolator = springBack
        }
        AnimatorSet().apply {
            playSequentially(push, settle)
            start()
        }
    }

    /** 锁屏/解锁按钮的微摇摆锁扣动效。 */
    fun playLockWiggle(view: View, locked: Boolean) {
        val st = view.getTag(R.id.tag_interactive_motion_state) as? InteractiveState
        val rest = st?.let { restingScale(it) } ?: 1.0f
        view.animate().cancel()
        val firstAngle = if (locked) -16f else 14f
        val rot = ObjectAnimator.ofFloat(
            view,
            View.ROTATION,
            0f,
            firstAngle,
            -firstAngle * 0.55f,
            firstAngle * 0.2f,
            0f
        ).setDuration(300L)
        val sx = ObjectAnimator.ofFloat(view, View.SCALE_X, rest * 0.88f, rest * 1.12f, rest).setDuration(260L)
        val sy = ObjectAnimator.ofFloat(view, View.SCALE_Y, rest * 0.88f, rest * 1.12f, rest).setDuration(260L)
        AnimatorSet().apply {
            playTogether(rot, sx, sy)
            interpolator = smoothOut
            start()
        }
    }

    /** 循环模式 / 关闭 / 随机等图标的轻旋微反馈。 */
    fun playSpinTick(view: View, degrees: Float = 24f) {
        val st = view.getTag(R.id.tag_interactive_motion_state) as? InteractiveState
        val rest = st?.let { restingScale(it) } ?: 1.0f
        view.animate().cancel()
        val rot = ObjectAnimator.ofFloat(view, View.ROTATION, 0f, degrees, 0f).setDuration(230L)
        val sx = ObjectAnimator.ofFloat(view, View.SCALE_X, rest * 0.9f, rest * 1.08f, rest).setDuration(220L)
        val sy = ObjectAnimator.ofFloat(view, View.SCALE_Y, rest * 0.9f, rest * 1.08f, rest).setDuration(220L)
        AnimatorSet().apply {
            playTogether(rot, sx, sy)
            interpolator = smoothOut
            start()
        }
    }

    /** 胶囊/文字/收藏按钮的轻盈回弹微交互。 */
    fun playPillBounce(view: View) {
        val st = view.getTag(R.id.tag_interactive_motion_state) as? InteractiveState
        val rest = st?.let { restingScale(it) } ?: 1.0f
        val restTy = st?.let { restingTranslationY(view, it) } ?: 0f
        val density = view.resources.displayMetrics.density
        view.animate().cancel()

        val down = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(view, View.SCALE_X, view.scaleX, rest * 0.92f),
                ObjectAnimator.ofFloat(view, View.SCALE_Y, view.scaleY, rest * 0.92f),
                ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, view.translationY, restTy + 1.5f * density)
            )
            duration = 70L
            interpolator = pressOut
        }
        val up = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(view, View.SCALE_X, rest * 0.92f, rest),
                ObjectAnimator.ofFloat(view, View.SCALE_Y, rest * 0.92f, rest),
                ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, restTy + 1.5f * density, restTy)
            )
            duration = 210L
            interpolator = springBack
        }
        AnimatorSet().apply {
            playSequentially(down, up)
            start()
        }
    }

    // endregion

    // region 容器入场与退场平滑过渡

    fun fadeIn(view: View, durationMs: Long = 160L) {
        view.animate().cancel()
        if (view.visibility == View.VISIBLE && view.alpha >= 0.99f) return
        if (view.visibility != View.VISIBLE) {
            view.alpha = 0f
            view.visibility = View.VISIBLE
        }
        view.animate()
            .alpha(1f)
            .setDuration(durationMs)
            .setInterpolator(smoothOut)
            .withEndAction(null)
            .start()
    }

    fun fadeOut(view: View, durationMs: Long = 140L) {
        view.animate().cancel()
        if (view.visibility != View.VISIBLE) return
        view.animate()
            .alpha(0f)
            .setDuration(durationMs)
            .setInterpolator(decelerate)
            .withEndAction {
                view.visibility = View.GONE
                view.alpha = 1f
            }
            .start()
    }

    /** 浮层 / 控制栏滑入 + 淡入 + 轻缩放，营造悬浮玻璃浮现感。 */
    fun slideFadeIn(
        view: View,
        fromTranslationYDp: Float = 12f,
        durationMs: Long = 200L,
        subtleScale: Boolean = true
    ) {
        val density = view.resources.displayMetrics.density
        view.animate().cancel()
        if (view.visibility == View.VISIBLE && view.alpha >= 0.99f && view.translationY == 0f) return
        if (view.visibility != View.VISIBLE) {
            view.alpha = 0f
            view.translationY = fromTranslationYDp * density
            if (subtleScale) {
                view.scaleX = 0.975f
                view.scaleY = 0.975f
            }
            view.visibility = View.VISIBLE
        }
        val anim = view.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(durationMs)
            .setInterpolator(smoothOut)
            .withEndAction(null)
        if (subtleScale) {
            anim.scaleX(1f).scaleY(1f)
        }
        anim.start()
    }

    /** 浮层 / 控制栏轻滑退场并复位属性。 */
    fun slideFadeOut(
        view: View,
        toTranslationYDp: Float = 10f,
        durationMs: Long = 150L
    ) {
        val density = view.resources.displayMetrics.density
        view.animate().cancel()
        if (view.visibility != View.VISIBLE) return
        view.animate()
            .alpha(0f)
            .translationY(toTranslationYDp * density)
            .setDuration(durationMs)
            .setInterpolator(decelerate)
            .withEndAction {
                view.visibility = View.GONE
                view.alpha = 1f
                view.translationY = 0f
                view.scaleX = 1f
                view.scaleY = 1f
            }
            .start()
    }

    // endregion
}
