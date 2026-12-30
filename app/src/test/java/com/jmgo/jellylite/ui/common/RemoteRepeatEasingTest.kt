package com.jmgo.jellylite.ui.common

import com.jmgo.jellylite.tvremote.RemoteRepeatEasing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteRepeatEasingTest {

    @Test
    fun easingCurvesSatisfyBoundaryAndMonotonicity() {
        assertEquals(0f, RemoteRepeatEasing.cubicEaseOut(0f), 1e-5f)
        assertEquals(1f, RemoteRepeatEasing.cubicEaseOut(1f), 1e-5f)
        assertEquals(0f, RemoteRepeatEasing.cubicEaseInOut(0f), 1e-5f)
        assertEquals(0.5f, RemoteRepeatEasing.cubicEaseInOut(0.5f), 1e-5f)
        assertEquals(1f, RemoteRepeatEasing.cubicEaseInOut(1f), 1e-5f)
        assertEquals(0f, RemoteRepeatEasing.quadEaseIn(0f), 1e-5f)
        assertEquals(1f, RemoteRepeatEasing.quadEaseIn(1f), 1e-5f)

        var prevOut = -1f
        var prevInOut = -1f
        for (i in 0..20) {
            val t = i / 20f
            val curOut = RemoteRepeatEasing.cubicEaseOut(t)
            val curInOut = RemoteRepeatEasing.cubicEaseInOut(t)
            assertTrue("cubicEaseOut should be monotonic at t=$t", curOut >= prevOut)
            assertTrue("cubicEaseInOut should be monotonic at t=$t", curInOut >= prevInOut)
            prevOut = curOut
            prevInOut = curInOut
        }
    }

    @Test
    fun computeRepeatIntervalRampsSmoothlyFromMaxToMin() {
        val start = RemoteRepeatEasing.computeRepeatIntervalMs(
            elapsedHoldMs = 0L,
            maxIntervalMs = 165L,
            minIntervalMs = 52L,
            rampDurationMs = 900L
        )
        val early = RemoteRepeatEasing.computeRepeatIntervalMs(
            elapsedHoldMs = 200L,
            maxIntervalMs = 165L,
            minIntervalMs = 52L,
            rampDurationMs = 900L
        )
        val mid = RemoteRepeatEasing.computeRepeatIntervalMs(
            elapsedHoldMs = 450L,
            maxIntervalMs = 165L,
            minIntervalMs = 52L,
            rampDurationMs = 900L
        )
        val end = RemoteRepeatEasing.computeRepeatIntervalMs(
            elapsedHoldMs = 900L,
            maxIntervalMs = 165L,
            minIntervalMs = 52L,
            rampDurationMs = 900L
        )
        val clamped = RemoteRepeatEasing.computeRepeatIntervalMs(
            elapsedHoldMs = 3000L,
            maxIntervalMs = 165L,
            minIntervalMs = 52L,
            rampDurationMs = 900L
        )

        assertEquals(165L, start)
        assertTrue("early interval should accelerate gently", early in 140L..164L)
        assertTrue("mid interval should be near midpoint", mid in 105L..112L)
        assertEquals(52L, end)
        assertEquals(52L, clamped)
    }

    @Test
    fun focusTransitionDurationTightensDuringRapidRepeats() {
        val base = RemoteRepeatEasing.computeFocusTransitionDurationMs(repeatCount = 0)
        val mid = RemoteRepeatEasing.computeFocusTransitionDurationMs(repeatCount = 3)
        val fast = RemoteRepeatEasing.computeFocusTransitionDurationMs(repeatCount = 10)
        assertEquals(175L, base)
        assertTrue(mid in 81L until base)
        assertEquals(80L, fast)
    }
}
