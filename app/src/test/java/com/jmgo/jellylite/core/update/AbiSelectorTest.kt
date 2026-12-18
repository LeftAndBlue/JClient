package com.jmgo.jellylite.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AbiSelectorTest {

    @Test
    fun selectsArmeabiV7aFor32BitDevice() {
        val supported = arrayOf("armeabi-v7a", "armeabi")
        val available = setOf("arm64-v8a", "armeabi-v7a")
        assertEquals("armeabi-v7a", AbiSelector.select(supported, available))
    }

    @Test
    fun prefersArm64On64BitDevice() {
        val supported = arrayOf("arm64-v8a", "armeabi-v7a")
        val available = setOf("arm64-v8a", "armeabi-v7a")
        assertEquals("arm64-v8a", AbiSelector.select(supported, available))
    }

    @Test
    fun returnsNullWhenNoMatch() {
        val supported = arrayOf("x86_64", "x86")
        val available = setOf("arm64-v8a", "armeabi-v7a")
        assertNull(AbiSelector.select(supported, available))
    }
}
