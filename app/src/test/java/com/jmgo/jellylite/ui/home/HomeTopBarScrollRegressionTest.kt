package com.jmgo.jellylite.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回归测试：推荐页顶部菜单栏随内容滚动渐隐收起，以及返回顶栏/焦点回归时即时恢复。
 */
class HomeTopBarScrollRegressionTest {

    @Test
    fun topBarStaysVisibleAtTopAndCollapsesCompletelyWhenScrolledPastHeight() {
        val barHeight = 120

        val atTop = HomeFragment.computeTopBarScrollState(
            scrollY = 0,
            barHeight = barHeight,
            isTopMenuFocused = false
        )
        assertEquals(0f, atTop.translationY, 1e-4f)
        assertEquals(1f, atTop.alpha, 1e-4f)
        assertTrue(atTop.visible)

        val mid = HomeFragment.computeTopBarScrollState(
            scrollY = 48,
            barHeight = barHeight,
            isTopMenuFocused = false
        )
        assertEquals(-48f, mid.translationY, 1e-4f)
        assertTrue(mid.alpha in 0.01f..0.99f)
        assertTrue(mid.visible)

        val scrolledFar = HomeFragment.computeTopBarScrollState(
            scrollY = 360,
            barHeight = barHeight,
            isTopMenuFocused = false
        )
        assertEquals(-120f, scrolledFar.translationY, 1e-4f)
        assertEquals(0f, scrolledFar.alpha, 1e-4f)
        assertFalse(scrolledFar.visible)
    }

    @Test
    fun topBarRestoresImmediatelyWhenFocusMovesToTopMenuEvenWhileScrolledDown() {
        val restored = HomeFragment.computeTopBarScrollState(
            scrollY = 500,
            barHeight = 120,
            isTopMenuFocused = true
        )
        assertEquals(0f, restored.translationY, 1e-4f)
        assertEquals(1f, restored.alpha, 1e-4f)
        assertTrue(restored.visible)
    }

    @Test
    fun compactWidthAlwaysAlignsTabsToStart() {
        assertEquals(
            HomeFragment.TopBarTabsAlignment.START,
            HomeFragment.resolveTabsAlignment(
                compact = true,
                tabsContentWidth = 180,
                viewportWidth = 220
            )
        )
        assertEquals(
            HomeFragment.TopBarTabsAlignment.START,
            HomeFragment.resolveTabsAlignment(
                compact = true,
                tabsContentWidth = 260,
                viewportWidth = 200
            )
        )
    }

    @Test
    fun wideWidthCentersTabsOnlyWhenContentFitsViewport() {
        assertEquals(
            HomeFragment.TopBarTabsAlignment.CENTER,
            HomeFragment.resolveTabsAlignment(
                compact = false,
                tabsContentWidth = 320,
                viewportWidth = 600
            )
        )
        assertEquals(
            HomeFragment.TopBarTabsAlignment.CENTER,
            HomeFragment.resolveTabsAlignment(
                compact = false,
                tabsContentWidth = 320,
                viewportWidth = 0
            )
        )
        assertEquals(
            HomeFragment.TopBarTabsAlignment.START,
            HomeFragment.resolveTabsAlignment(
                compact = false,
                tabsContentWidth = 620,
                viewportWidth = 500
            )
        )
    }
}
