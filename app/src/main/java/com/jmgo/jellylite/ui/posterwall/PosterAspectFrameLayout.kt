package com.jmgo.jellylite.ui.posterwall

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout

/**
 * 自适应等比封面容器：默认 16:9 横版海报（方案 B 全站规范），支持切换为 1:1 音乐专辑方卡或 2:3 竖版。
 */
class PosterAspectFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    var heightRatio: Float = RATIO_LANDSCAPE_16_9
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        if (width > 0) {
            val height = (width * heightRatio).toInt().coerceAtLeast(1)
            super.onMeasure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
            )
        } else {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    companion object {
        const val RATIO_LANDSCAPE_16_9 = 9f / 16f
        const val RATIO_SQUARE = 1f
        const val RATIO_PORTRAIT_2_3 = 1.5f
    }
}
