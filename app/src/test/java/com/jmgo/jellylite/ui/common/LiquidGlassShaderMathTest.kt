package com.jmgo.jellylite.ui.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidGlassShaderMathTest {

    @Test
    fun damageBoundingBoxEnclosesLensHaloAndShortCircuitsDistantPixels() {
        val box = LiquidGlassShaderMath.computeDamageBoundingBox(
            viewWidth = 1920f,
            viewHeight = 1080f,
            density = 2f,
            lensLeft = 400f,
            lensTop = 300f,
            lensRight = 600f,
            lensBottom = 420f,
            trailLeft = 100f,
            trailTop = 300f,
            trailRight = 240f,
            trailBottom = 420f,
            smoothK = 0f,
            hasClip = false,
            clipLeft = 0f,
            clipTop = 0f,
            clipRight = 0f,
            clipBottom = 0f
        )

        // 静止时 smoothK=0 不应把远端 trail 并入脏区，且包含透镜本体及 14dp 光晕外扩
        assertTrue(box.contains(500f, 360f))
        assertTrue(box.contains(380f, 300f))
        assertFalse(box.contains(150f, 360f))
        assertFalse(box.contains(1800f, 900f))
    }

    @Test
    fun damageBoundingBoxUnionsTrailDuringMetaballGlideAndClampsToClipRect() {
        val box = LiquidGlassShaderMath.computeDamageBoundingBox(
            viewWidth = 1920f,
            viewHeight = 1080f,
            density = 2f,
            lensLeft = 400f,
            lensTop = 300f,
            lensRight = 600f,
            lensBottom = 420f,
            trailLeft = 180f,
            trailTop = 300f,
            trailRight = 320f,
            trailBottom = 420f,
            smoothK = 28f,
            hasClip = true,
            clipLeft = 220f,
            clipTop = 260f,
            clipRight = 580f,
            clipBottom = 460f
        )

        assertTrue(box.left >= 220f)
        assertTrue(box.right <= 580f)
        assertTrue(box.contains(250f, 360f))
        assertFalse(box.contains(200f, 360f))
    }

    @Test
    fun uniformSnapshotFreezesOnlyWhenAnimationSettledAndUnmoved() {
        val settledA = LiquidGlassShaderMath.UniformSnapshot(
            width = 1920,
            height = 1080,
            density = 2f,
            lensLeft = 100f,
            lensTop = 100f,
            lensRight = 300f,
            lensBottom = 200f,
            lensRadius = 16f,
            trailLeft = 100f,
            trailTop = 100f,
            trailRight = 300f,
            trailBottom = 200f,
            trailRadius = 16f,
            smoothK = 0f,
            alpha = 1f,
            motion = 0f,
            sheenProgress = 1f,
            hasClip = true,
            clipLeft = 0f,
            clipTop = 80f,
            clipRight = 1920f,
            clipBottom = 1080f
        )

        // 静止且亚像素误差内：命中冻结
        assertTrue(settledA.isStaticEquivalentTo(settledA.copy(lensLeft = 100.1f)))
        // 发生滚动位移：必须解除冻结刷新 Uniform
        assertFalse(settledA.isStaticEquivalentTo(settledA.copy(lensTop = 112f, lensBottom = 212f)))
        // 动画仍在进行中（motion > 0）：绝不冻结
        assertFalse(settledA.copy(motion = 0.5f).isStaticEquivalentTo(settledA.copy(motion = 0.5f)))
    }

    @Test
    fun agslShaderContainsEntryDamageBoxShortCircuitBeforeSdf() {
        val src = LiquidGlassShaderEffect.SHADER_SRC
        val mainIdx = src.indexOf("half4 main(")
        val damageIdx = src.indexOf("u_damageBox", startIndex = mainIdx)
        val sdfIdx = src.indexOf("sceneSdf(", startIndex = mainIdx)
        assertTrue(mainIdx >= 0)
        assertTrue("u_damageBox short-circuit must precede sceneSdf", damageIdx in (mainIdx + 1) until sdfIdx)
    }
}
