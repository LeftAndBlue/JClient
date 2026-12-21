package com.jmgo.jellylite.ui.common

import androidx.recyclerview.widget.RecyclerView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfAndTvScrollTest {

    @Test
    fun shelfBoundaryBlocksStartAndEndOnly() {
        assertTrue(ShelfRecyclerView.isHorizontalBoundaryBlocked(position = 0, itemCount = 5, isMovingEnd = false))
        assertFalse(ShelfRecyclerView.isHorizontalBoundaryBlocked(position = 0, itemCount = 5, isMovingEnd = true))

        assertTrue(ShelfRecyclerView.isHorizontalBoundaryBlocked(position = 4, itemCount = 5, isMovingEnd = true))
        assertFalse(ShelfRecyclerView.isHorizontalBoundaryBlocked(position = 4, itemCount = 5, isMovingEnd = false))

        assertFalse(ShelfRecyclerView.isHorizontalBoundaryBlocked(position = 2, itemCount = 5, isMovingEnd = false))
        assertFalse(ShelfRecyclerView.isHorizontalBoundaryBlocked(position = 2, itemCount = 5, isMovingEnd = true))

        assertFalse(ShelfRecyclerView.isHorizontalBoundaryBlocked(position = RecyclerView.NO_POSITION, itemCount = 5, isMovingEnd = true))
        assertFalse(ShelfRecyclerView.isHorizontalBoundaryBlocked(position = 0, itemCount = 0, isMovingEnd = false))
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
}
