package com.jmgo.jellylite.ui.common

import androidx.recyclerview.widget.RecyclerView
import com.jmgo.jellylite.tvremote.TvGridFocusMath
import com.jmgo.jellylite.tvremote.TvScrollMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfAndTvScrollTest {

    @Test
    fun shelfBoundaryBlocksStartAndEndOnly() {
        assertTrue(TvGridFocusMath.isHorizontalBoundaryBlocked(position = 0, itemCount = 5, isMovingEnd = false))
        assertFalse(TvGridFocusMath.isHorizontalBoundaryBlocked(position = 0, itemCount = 5, isMovingEnd = true))

        assertTrue(TvGridFocusMath.isHorizontalBoundaryBlocked(position = 4, itemCount = 5, isMovingEnd = true))
        assertFalse(TvGridFocusMath.isHorizontalBoundaryBlocked(position = 4, itemCount = 5, isMovingEnd = false))

        assertFalse(TvGridFocusMath.isHorizontalBoundaryBlocked(position = 2, itemCount = 5, isMovingEnd = false))
        assertFalse(TvGridFocusMath.isHorizontalBoundaryBlocked(position = 2, itemCount = 5, isMovingEnd = true))

        assertFalse(TvGridFocusMath.isHorizontalBoundaryBlocked(position = RecyclerView.NO_POSITION, itemCount = 5, isMovingEnd = true))
        assertFalse(TvGridFocusMath.isHorizontalBoundaryBlocked(position = 0, itemCount = 0, isMovingEnd = false))
    }

    @Test
    fun tvScrollMathScrollsFullTargetAndMarginIntoViewport() {
        // 视口 [0, 500]，目标卡片 [420, 620]，留白 30 → 目标底+留白=650，应向下滚 150
        assertEquals(
            150,
            TvScrollMath.computeScrollDelta(
                scrollY = 0,
                viewportHeight = 500,
                targetTop = 420,
                targetBottom = 620,
                marginPx = 30
            )
        )

        // 目标完全在视口及留白内 → 不滚动
        assertEquals(
            0,
            TvScrollMath.computeScrollDelta(
                scrollY = 100,
                viewportHeight = 500,
                targetTop = 180,
                targetBottom = 420,
                marginPx = 30
            )
        )

        // 向上返回，目标顶部超出视口 [300, 800] → 目标 [200, 400]，留白 30，应向上滚 -130
        assertEquals(
            -130,
            TvScrollMath.computeScrollDelta(
                scrollY = 300,
                viewportHeight = 500,
                targetTop = 200,
                targetBottom = 400,
                marginPx = 30
            )
        )

        // 目标高度超过视口 → 向下滚动时优先对齐顶部+留白
        assertEquals(
            170,
            TvScrollMath.computeScrollDelta(
                scrollY = 0,
                viewportHeight = 300,
                targetTop = 200,
                targetBottom = 600,
                marginPx = 30
            )
        )
    }

    @Test
    fun tvGridFocusMathPreventsHorizontalEscapeAndControlsVerticalRows() {
        // 6 列共 14 项：行尾按右键顺延下一行首项，末项停驻绝不跳回顶栏
        assertEquals(6, TvGridFocusMath.resolveHorizontalTarget(position = 5, itemCount = 14, spanCount = 6, isMovingEnd = true))
        assertEquals(TvGridFocusMath.ACTION_STAY, TvGridFocusMath.resolveHorizontalTarget(position = 13, itemCount = 14, spanCount = 6, isMovingEnd = true))
        assertEquals(5, TvGridFocusMath.resolveHorizontalTarget(position = 6, itemCount = 14, spanCount = 6, isMovingEnd = false))
        assertEquals(TvGridFocusMath.ACTION_STAY, TvGridFocusMath.resolveHorizontalTarget(position = 0, itemCount = 14, spanCount = 6, isMovingEnd = false))

        // 仅首行按上键允许逃逸到顶栏，非首行严格上移一行
        assertEquals(TvGridFocusMath.ACTION_ESCAPE, TvGridFocusMath.resolveVerticalTarget(position = 0, itemCount = 14, spanCount = 6, isMovingDown = false))
        assertEquals(TvGridFocusMath.ACTION_ESCAPE, TvGridFocusMath.resolveVerticalTarget(position = 5, itemCount = 14, spanCount = 6, isMovingDown = false))
        assertEquals(0, TvGridFocusMath.resolveVerticalTarget(position = 6, itemCount = 14, spanCount = 6, isMovingDown = false))
        assertEquals(7, TvGridFocusMath.resolveVerticalTarget(position = 13, itemCount = 14, spanCount = 6, isMovingDown = false))

        // 向下移动时末行不满自动吸附到最后一项，已在末行则停驻
        assertEquals(13, TvGridFocusMath.resolveVerticalTarget(position = 10, itemCount = 14, spanCount = 6, isMovingDown = true))
        assertEquals(TvGridFocusMath.ACTION_STAY, TvGridFocusMath.resolveVerticalTarget(position = 12, itemCount = 14, spanCount = 6, isMovingDown = true))
        assertEquals(TvGridFocusMath.ACTION_STAY, TvGridFocusMath.resolveVerticalTarget(position = 13, itemCount = 14, spanCount = 6, isMovingDown = true))
    }
}
