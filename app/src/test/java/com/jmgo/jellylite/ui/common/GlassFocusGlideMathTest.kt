package com.jmgo.jellylite.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回归测试：液态玻璃水流滑移解算器的起点收敛、中段表面张力拉长/液桥与终点归位。
 */
class GlassFocusGlideMathTest {

    private val start = GlassFocusGlideView.FloatRect(20f, 40f, 120f, 84f)
    private val target = GlassFocusGlideView.FloatRect(260f, 40f, 420f, 100f)

    @Test
    fun endpointsMatchStartAndTargetWithoutBridge() {
        val atStart = GlassFocusGlideView.computeFluidMorphState(
            progress = 0f,
            start = start,
            target = target,
            startRadius = 22f,
            targetRadius = 16f
        )
        assertEquals(start.left, atStart.lensRect.left, 1e-3f)
        assertEquals(start.right, atStart.lensRect.right, 1e-3f)
        assertEquals(22f, atStart.lensRadius, 1e-3f)
        assertEquals(0f, atStart.bridgeAlpha, 1e-4f)

        val atEnd = GlassFocusGlideView.computeFluidMorphState(
            progress = 1f,
            start = start,
            target = target,
            startRadius = 22f,
            targetRadius = 16f
        )
        assertEquals(target.left, atEnd.lensRect.left, 1e-3f)
        assertEquals(target.right, atEnd.lensRect.right, 1e-3f)
        assertEquals(16f, atEnd.lensRadius, 1e-3f)
        assertEquals(0f, atEnd.bridgeAlpha, 1e-4f)
    }

    @Test
    fun midTransitionCreatesLeadingLensAndTrailingLiquidBridge() {
        val mid = GlassFocusGlideView.computeFluidMorphState(
            progress = 0.4f,
            start = start,
            target = target,
            startRadius = 22f,
            targetRadius = 16f
        )
        // 前沿主透镜中心应明显领先于后沿尾滴中心
        assertTrue(mid.lensRect.centerX > mid.trailRect.centerX + 20f)
        // 明显位移中段应存在液桥透明度与元球平滑并集半径 smoothK
        assertTrue(mid.bridgeAlpha > 0.3f)
        assertTrue(mid.smoothK > 5f)
        assertTrue(mid.motionIntensity > 0.5f)
        // 圆角处于起终点之间平滑过渡
        assertTrue(mid.lensRadius in 16f..22f)
    }

    @Test
    fun negligibleMovementSkipsStretchAndBridge() {
        val sameTarget = GlassFocusGlideView.FloatRect(21f, 40f, 121f, 84f)
        val mid = GlassFocusGlideView.computeFluidMorphState(
            progress = 0.5f,
            start = start,
            target = sameTarget,
            startRadius = 22f,
            targetRadius = 22f
        )
        assertEquals(0f, mid.bridgeAlpha, 1e-4f)
        assertEquals(sameTarget.centerX, mid.lensRect.centerX, 1e-3f)
    }
}
