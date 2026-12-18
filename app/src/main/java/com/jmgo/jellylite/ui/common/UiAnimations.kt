package com.jmgo.jellylite.ui.common

import android.view.View
import android.view.animation.DecelerateInterpolator

/**
 * 轻量 GPU 属性动效工具：仅操作 scale / alpha，避免触发布局重排，适配 MT9669 与移动设备流畅帧率。
 */
object UiAnimations {

    private val decelerate = DecelerateInterpolator()

    fun attachFocusScale(
        view: View,
        focusedScale: Float = 1.04f,
        durationMs: Long = 120L
    ) {
        view.setOnFocusChangeListener { v, hasFocus ->
            val target = if (hasFocus) focusedScale else 1.0f
            v.animate().cancel()
            v.animate()
                .scaleX(target)
                .scaleY(target)
                .setDuration(durationMs)
                .setInterpolator(decelerate)
                .start()
        }
    }

    fun fadeIn(view: View, durationMs: Long = 150L) {
        view.animate().cancel()
        if (view.visibility == View.VISIBLE && view.alpha >= 0.99f) return
        if (view.visibility != View.VISIBLE) {
            view.alpha = 0f
            view.visibility = View.VISIBLE
        }
        view.animate()
            .alpha(1f)
            .setDuration(durationMs)
            .setInterpolator(decelerate)
            .withEndAction(null)
            .start()
    }

    fun fadeOut(view: View, durationMs: Long = 130L) {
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
}
