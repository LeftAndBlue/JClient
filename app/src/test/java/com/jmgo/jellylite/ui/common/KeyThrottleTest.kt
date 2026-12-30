package com.jmgo.jellylite.ui.common

import com.jmgo.jellylite.tvremote.RemoteKeyThrottle as KeyThrottle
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

    @Test
    fun easedThrottleStartsConservativeAndAcceleratesSmoothlyDuringHold() {
        val throttle = KeyThrottle.eased(
            maxIntervalMs = 160L,
            minIntervalMs = 50L,
            rampDurationMs = 800L
        )
        assertTrue(throttle.shouldAccept(keyCode = 22, nowMs = 1000L))
        // 起步阶段需要较长间隔，防止短按过冲
        assertFalse(throttle.shouldAccept(keyCode = 22, nowMs = 1080L))
        assertFalse(throttle.shouldAccept(keyCode = 22, nowMs = 1140L))
        assertTrue(throttle.shouldAccept(keyCode = 22, nowMs = 1170L))

        // 持续按住超过加速期后，节流间隔收紧到 minIntervalMs (50ms)
        assertTrue(throttle.shouldAccept(keyCode = 22, nowMs = 1900L))
        assertFalse(throttle.shouldAccept(keyCode = 22, nowMs = 1940L))
        assertTrue(throttle.shouldAccept(keyCode = 22, nowMs = 1950L))

        // 反向或松手重置后立即恢复起步慢节奏
        throttle.reset()
        assertTrue(throttle.shouldAccept(keyCode = 21, nowMs = 2000L))
        assertFalse(throttle.shouldAccept(keyCode = 21, nowMs = 2080L))
    }
}
