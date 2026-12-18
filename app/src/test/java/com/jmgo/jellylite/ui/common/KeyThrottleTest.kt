package com.jmgo.jellylite.ui.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyThrottleTest {

    @Test
    fun dropsRepeatedSameKeyWithinIntervalAndAllowsAfterInterval() {
        val throttle = KeyThrottle(intervalMs = 60L)
        assertTrue(throttle.shouldAccept(keyCode = 21, nowMs = 1000L))
        assertFalse(throttle.shouldAccept(keyCode = 21, nowMs = 1030L))
        assertFalse(throttle.shouldAccept(keyCode = 21, nowMs = 1059L))
        assertTrue(throttle.shouldAccept(keyCode = 21, nowMs = 1060L))
    }

    @Test
    fun allowsImmediateDirectionChangeAndReset() {
        val throttle = KeyThrottle(intervalMs = 60L)
        assertTrue(throttle.shouldAccept(keyCode = 21, nowMs = 1000L))
        assertTrue(throttle.shouldAccept(keyCode = 22, nowMs = 1010L))

        throttle.reset()
        assertTrue(throttle.shouldAccept(keyCode = 22, nowMs = 1020L))
    }
}
