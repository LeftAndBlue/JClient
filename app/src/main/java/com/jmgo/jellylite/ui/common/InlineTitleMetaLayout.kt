package com.jmgo.jellylite.ui.common

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import kotlin.math.max

/**
 * 单行「标题 + 行内元信息（年份 / 评分）」容器：
 * - 优先保留右侧元信息（child 1）完整可见；
 * - 左侧标题（child 0）紧贴元信息左侧，短标题时元信息紧跟标题后，长标题时自动省略号截断且绝不换行。
 */
class InlineTitleMetaLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ViewGroup(context, attrs, defStyleAttr) {

    private val gapPx: Int = (7 * resources.displayMetrics.density).toInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val totalWidth = MeasureSpec.getSize(widthMeasureSpec)
        val availWidth = (totalWidth - paddingLeft - paddingRight).coerceAtLeast(0)
        val childHeightSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)

        val titleView = getChildAt(0)?.takeIf { it.visibility != View.GONE }
        val metaView = getChildAt(1)?.takeIf { it.visibility != View.GONE }

        var metaWidth = 0
        var metaHeight = 0
        if (metaView != null) {
            val maxMetaWidth = (availWidth * 0.48f).toInt().coerceAtLeast(0)
            metaView.measure(
                MeasureSpec.makeMeasureSpec(maxMetaWidth, MeasureSpec.AT_MOST),
                childHeightSpec
            )
            metaWidth = metaView.measuredWidth
            metaHeight = metaView.measuredHeight
        }

        var titleWidth = 0
        var titleHeight = 0
        if (titleView != null) {
            val usedByMeta = if (metaView != null && metaWidth > 0) metaWidth + gapPx else 0
            val maxTitleWidth = (availWidth - usedByMeta).coerceAtLeast(0)
            titleView.measure(
                MeasureSpec.makeMeasureSpec(maxTitleWidth, MeasureSpec.AT_MOST),
                childHeightSpec
            )
            titleWidth = titleView.measuredWidth
            titleHeight = titleView.measuredHeight
        }

        val contentHeight = max(titleHeight, metaHeight)
        val measuredH = resolveSize(contentHeight + paddingTop + paddingBottom, heightMeasureSpec)
        val measuredW = resolveSize(
            if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) {
                totalWidth
            } else {
                paddingLeft + paddingRight + titleWidth +
                    (if (metaView != null && metaWidth > 0 && titleWidth > 0) gapPx else 0) +
                    metaWidth
            },
            widthMeasureSpec
        )
        setMeasuredDimension(measuredW, measuredH)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val titleView = getChildAt(0)?.takeIf { it.visibility != View.GONE }
        val metaView = getChildAt(1)?.takeIf { it.visibility != View.GONE }
        val contentHeight = (b - t - paddingTop - paddingBottom).coerceAtLeast(0)
        var x = paddingLeft

        if (titleView != null) {
            val tw = titleView.measuredWidth
            val th = titleView.measuredHeight
            val ty = paddingTop + (contentHeight - th) / 2
            titleView.layout(x, ty, x + tw, ty + th)
            x += tw
        }

        if (metaView != null && metaView.measuredWidth > 0) {
            if (titleView != null && titleView.measuredWidth > 0) {
                x += gapPx
            }
            val mw = metaView.measuredWidth
            val mh = metaView.measuredHeight
            val titleBase = titleView?.baseline ?: -1
            val metaBase = metaView.baseline
            val my = if (titleView != null && titleBase > 0 && metaBase > 0) {
                val titleTop = paddingTop + (contentHeight - titleView.measuredHeight) / 2
                (titleTop + titleBase - metaBase).coerceIn(paddingTop, (b - t - paddingBottom - mh).coerceAtLeast(paddingTop))
            } else {
                paddingTop + (contentHeight - mh) / 2
            }
            metaView.layout(x, my, x + mw, my + mh)
        }
    }
}
