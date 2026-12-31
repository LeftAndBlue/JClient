package com.jmgo.jellylite.tvremote

import android.content.Context
import android.util.AttributeSet
import com.rubensousa.dpadrecyclerview.ChildAlignment
import com.rubensousa.dpadrecyclerview.DpadRecyclerView
import com.rubensousa.dpadrecyclerview.FocusableDirection
import com.rubensousa.dpadrecyclerview.OnViewHolderSelectedListener
import com.rubensousa.dpadrecyclerview.ParentAlignment
import com.rubensousa.dpadrecyclerview.spacing.DpadGridSpacingDecoration

/**
 * 基于开源行业标准 `DpadRecyclerView`（rubensousa/DpadRecyclerView）封装的 TV 垂直海报网格视图：
 * - `PivotLayoutManager` + `ParentAlignment(Edge.MIN_MAX)` 平滑聚焦对齐，消除快速按上/下键白框漂移；
 * - `FocusableDirection.CONTINUOUS` + `setFocusOutSideAllowed(false, false)` 杜绝行尾按右键跳回顶栏；
 * - `setFocusOutAllowed(throughFront = true, throughBack = false)` 仅允许首行按上键回到顶栏，末行按不下越界；
 * - `setSmoothScrollMaxPendingAlignments` / `setSmoothScrollMaxPendingMoves` 原生防快按脱节；
 * - 提供统一的 [configureGrid] / [updateSpanCount] 分页预加载入口，兼顾遥控器与触屏滚动。
 */
class TvDpadGridView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : DpadRecyclerView(context, attrs) {

    private var prefetchThreshold: Int = DEFAULT_PREFETCH_THRESHOLD
    private var onNearEndCallback: (() -> Unit)? = null
    private var prefetchWired: Boolean = false

    init {
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        setOrientation(VERTICAL)
        setFocusableDirection(FocusableDirection.CONTINUOUS)
        setFocusOutAllowed(throughFront = true, throughBack = false)
        setFocusOutSideAllowed(throughFront = false, throughBack = false)
        setSmoothFocusChangesEnabled(true)
        setSmoothScrollMaxPendingAlignments(2)
        setSmoothScrollMaxPendingMoves(4)
        setParentAlignment(
            ParentAlignment(
                edge = ParentAlignment.Edge.MIN_MAX,
                fraction = 0.45f
            )
        )
        setChildAlignment(
            ChildAlignment(
                fraction = 0.5f
            )
        )
        val density = resources.displayMetrics.density
        val gapPx = (10f * density).toInt()
        val edgePx = (4f * density).toInt()
        addItemDecoration(
            DpadGridSpacingDecoration.create(
                itemSpacing = gapPx,
                minEdgeSpacing = edgePx,
                maxEdgeSpacing = edgePx,
                perpendicularItemSpacing = gapPx
            )
        )
    }

    fun configureGrid(
        spanCount: Int,
        prefetchThreshold: Int = DEFAULT_PREFETCH_THRESHOLD,
        onNearEnd: (() -> Unit)? = null
    ) {
        setSpanCount(spanCount.coerceAtLeast(1))
        this.prefetchThreshold = prefetchThreshold.coerceAtLeast(1)
        this.onNearEndCallback = onNearEnd
        ensurePrefetchListeners()
    }

    fun updateSpanCount(spanCount: Int) {
        setSpanCount(spanCount.coerceAtLeast(1))
    }

    private fun ensurePrefetchListeners() {
        if (prefetchWired) return
        prefetchWired = true

        addOnViewHolderSelectedListener(object : OnViewHolderSelectedListener {
            override fun onViewHolderSelected(
                parent: DpadRecyclerView,
                child: ViewHolder?,
                position: Int,
                subPosition: Int
            ) {
                val total = adapter?.itemCount ?: 0
                if (total > 0 && position >= total - prefetchThreshold) {
                    onNearEndCallback?.invoke()
                }
            }
        })

        addOnScrollListener(object : OnScrollListener() {
            override fun onScrolled(recyclerView: androidx.recyclerview.widget.RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0) return
                val total = adapter?.itemCount ?: 0
                if (total <= 0) return
                var maxPos = getSelectedPosition()
                for (i in 0 until childCount) {
                    val pos = getChildAdapterPosition(getChildAt(i))
                    if (pos > maxPos) maxPos = pos
                }
                if (maxPos >= total - prefetchThreshold) {
                    onNearEndCallback?.invoke()
                }
            }
        })
    }

    companion object {
        private const val DEFAULT_PREFETCH_THRESHOLD = 12
    }
}
