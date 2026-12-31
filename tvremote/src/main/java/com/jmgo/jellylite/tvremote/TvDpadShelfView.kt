package com.jmgo.jellylite.tvremote

import android.content.Context
import android.util.AttributeSet
import com.rubensousa.dpadrecyclerview.ChildAlignment
import com.rubensousa.dpadrecyclerview.DpadRecyclerView
import com.rubensousa.dpadrecyclerview.ParentAlignment

/**
 * 基于开源行业标准 `DpadRecyclerView`（rubensousa/DpadRecyclerView）封装的 TV 横向货架视图：
 * - 使用水平 `PivotLayoutManager` + `ParentAlignment(Edge.MIN_MAX)` 实现平滑焦点对齐滚动；
 * - `setFocusOutAllowed(throughFront = false, throughBack = false)` 彻底阻止首/末项按左右键逃逸到关闭按钮或越界闪退；
 * - `setFocusOutSideAllowed(throughStart = true, throughEnd = true)` 保留上下行间自由切焦；
 * - 提供 [scrollToAndFocus] 一步定位并聚焦指定索引。
 */
class TvDpadShelfView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : DpadRecyclerView(context, attrs) {

    init {
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        setOrientation(HORIZONTAL)
        setFocusOutAllowed(throughFront = false, throughBack = false)
        setFocusOutSideAllowed(throughFront = true, throughBack = true)
        setSmoothFocusChangesEnabled(true)
        setSmoothScrollMaxPendingAlignments(2)
        setSmoothScrollMaxPendingMoves(4)
        setParentAlignment(
            ParentAlignment(
                edge = ParentAlignment.Edge.MIN_MAX,
                fraction = 0.0f
            )
        )
        setChildAlignment(
            ChildAlignment(
                fraction = 0.0f
            )
        )
        setItemPrefetchEnabled(true)
        setItemSpacing((14f * resources.displayMetrics.density).toInt())
    }

    fun attachSharedPool(
        pool: RecycledViewPool,
        initialPrefetchCount: Int = DEFAULT_INITIAL_PREFETCH_COUNT
    ) {
        setRecycledViewPool(pool)
        setRecycleChildrenOnDetach(true)
        setItemPrefetchEnabled(true)
        setInitialPrefetchItemCount(initialPrefetchCount.coerceAtLeast(1))
    }

    fun setShelfSpacingDp(dp: Int) {
        setItemSpacing((dp * resources.displayMetrics.density).toInt())
    }

    fun scrollToAndFocus(position: Int, requestFocus: Boolean = true) {
        val count = adapter?.itemCount ?: 0
        if (count <= 0) return
        val safePos = position.coerceIn(0, count - 1)
        setSelectedPosition(safePos)
        if (requestFocus) {
            post {
                if (isAttachedToWindow) {
                    findViewHolderForAdapterPosition(safePos)?.itemView?.requestFocus()
                }
            }
        }
    }

    companion object {
        const val DEFAULT_INITIAL_PREFETCH_COUNT: Int = 6
    }
}
