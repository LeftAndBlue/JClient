package com.jmgo.jellylite.player.engine

import com.jmgo.jellylite.core.settings.DolbyVisionEngineMode
import com.jmgo.jellylite.player.capability.DolbyVisionInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineSelectorDecisionTest {

    private fun dv(profile: Int?) = DolbyVisionInfo(
        profile = profile,
        level = 6,
        rpuPresent = true,
        elPresent = profile == 7,
        blPresent = true,
        blCompatibilityId = 1,
        rangeType = "DOVI"
    )

    @Test
    fun selectsExoForP5AndP8WhenDecoderAvailable() {
        val p5 = EngineSelector.decide(dv(5), DolbyVisionEngineMode.AUTO) { true }
        assertTrue(p5.useExo)
        assertNull(p5.warning)

        val p8 = EngineSelector.decide(dv(8), DolbyVisionEngineMode.AUTO) { true }
        assertTrue(p8.useExo)
        assertNull(p8.warning)
    }

    @Test
    fun fallsBackToMpvWithWarningForP5WithoutDecoder() {
        val p5 = EngineSelector.decide(dv(5), DolbyVisionEngineMode.AUTO) { false }
        assertFalse(p5.useExo)
        assertEquals(EngineSelector.WARNING_P5_UNSUPPORTED, p5.warning)
    }

    @Test
    fun selectsMpvForP7NonDvAndForceMpv() {
        val p7 = EngineSelector.decide(dv(7), DolbyVisionEngineMode.AUTO) { true }
        assertFalse(p7.useExo)
        assertNull(p7.warning)

        val nonDv = EngineSelector.decide(null, DolbyVisionEngineMode.AUTO) { true }
        assertFalse(nonDv.useExo)
        assertEquals("非杜比视界片源", nonDv.reason)

        val forced = EngineSelector.decide(dv(8), DolbyVisionEngineMode.FORCE_MPV) { true }
        assertFalse(forced.useExo)
    }
}
