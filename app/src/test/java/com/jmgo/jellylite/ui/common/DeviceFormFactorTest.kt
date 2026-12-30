package com.jmgo.jellylite.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceFormFactorTest {

    @Test
    fun phonePortraitUsesTwoColumns() {
        assertEquals(2, DeviceFormFactor.calculatePosterGridSpan(360))
        assertEquals(2, DeviceFormFactor.calculatePosterGridSpan(412))
    }

    @Test
    fun mediumPhoneOrFoldableUsesThreeToFourColumns() {
        assertEquals(3, DeviceFormFactor.calculatePosterGridSpan(480))
        assertEquals(4, DeviceFormFactor.calculatePosterGridSpan(720))
    }

    @Test
    fun tabletAndTvUseFiveToSevenColumns() {
        assertEquals(5, DeviceFormFactor.calculatePosterGridSpan(840))
        assertEquals(6, DeviceFormFactor.calculatePosterGridSpan(960))
        assertEquals(7, DeviceFormFactor.calculatePosterGridSpan(1280))
    }

    @Test
    fun ultraNarrowFallsBackToMinimumTwoColumns() {
        assertEquals(2, DeviceFormFactor.calculatePosterGridSpan(240))
    }

    @Test
    fun landscapeGridSpanUsesSpaciousCardWidthAcrossDevices() {
        assertEquals(2, DeviceFormFactor.calculateLandscapeGridSpan(360))
        assertEquals(2, DeviceFormFactor.calculateLandscapeGridSpan(720))
        assertEquals(3, DeviceFormFactor.calculateLandscapeGridSpan(960))
        assertEquals(4, DeviceFormFactor.calculateLandscapeGridSpan(1280))
        assertEquals(5, DeviceFormFactor.calculateLandscapeGridSpan(1600))
    }
}
