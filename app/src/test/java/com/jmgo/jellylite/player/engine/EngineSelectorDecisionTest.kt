package com.jmgo.jellylite.player.engine

import com.jmgo.jellylite.core.settings.DolbyVisionEngineMode
import com.jmgo.jellylite.player.capability.DeviceHardwareProfile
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

    @Test
    fun preferExoSelectsExoForRegularVideosAndKeepsP7OnMpv() {
        val regular = EngineSelector.decide(null, DolbyVisionEngineMode.PREFER_EXO) { false }
        assertTrue(regular.useExo)
        assertNull(regular.warning)

        val p7 = EngineSelector.decide(dv(7), DolbyVisionEngineMode.PREFER_EXO) { true }
        assertFalse(p7.useExo)
    }

    @Test
    fun autoModeUsesNativeExoOnMt9669ProjectorAndAutoTranscodesUnsupportedCodecs() {
        val mt9669 = DeviceHardwareProfile(
            isTvDevice = true,
            socVendor = "MediaTek",
            preferNativeSurfaceEngine = true,
            hwAvcMaxWidth = 3840,
            hwHevcMaxWidth = 3840,
            hwHevc10Bit = true,
            hwVp9MaxWidth = 3840,
            hwAv1MaxWidth = 0,
            maxRecommendedTranscodeBitrateBps = 20_000_000
        )

        // 4K HEVC 10-bit MKV -> 原生 ExoPlayer 硬解直放（避免 MT9669 libmpv GPU 卡死）
        val hevc4k = EngineSelector.decide(
            dv = null,
            mode = DolbyVisionEngineMode.AUTO,
            hardwareProfile = mt9669,
            videoCodec = "hevc",
            width = 3840,
            height = 2160,
            bitDepth = 10,
            container = "mkv",
            hasAssSubtitle = true
        ) { false }
        assertTrue(hevc4k.useExo)
        assertEquals(StreamStrategy.DIRECT_PLAY, hevc4k.streamStrategy)
        assertNull(hevc4k.warning)

        // 4K AV1（MT9669 无 AV1 硬解器）-> 自动切换服务端 HLS 转码 + ExoPlayer 硬解
        val av14k = EngineSelector.decide(
            dv = null,
            mode = DolbyVisionEngineMode.AUTO,
            hardwareProfile = mt9669,
            videoCodec = "av1",
            width = 3840,
            height = 2160,
            bitDepth = 10,
            container = "mkv"
        ) { false }
        assertTrue(av14k.useExo)
        assertEquals(StreamStrategy.TRANSCODE_HLS, av14k.streamStrategy)
        assertEquals(20_000_000, av14k.autoMaxBitrateBps)
        assertEquals(EngineSelector.WARNING_AUTO_TRANSCODE, av14k.warning)
    }

    @Test
    fun autoModeOnPhoneKeepsAssOnMpvAndUsesExoForStandardHwVideo() {
        val phone = DeviceHardwareProfile(
            isTvDevice = false,
            socVendor = "Qualcomm",
            preferNativeSurfaceEngine = false,
            hwAvcMaxWidth = 3840,
            hwHevcMaxWidth = 3840,
            hwHevc10Bit = true,
            hwVp9MaxWidth = 3840,
            hwAv1MaxWidth = 3840,
            maxRecommendedTranscodeBitrateBps = 20_000_000
        )

        val animeAss = EngineSelector.decide(
            dv = null,
            mode = DolbyVisionEngineMode.AUTO,
            hardwareProfile = phone,
            videoCodec = "hevc",
            width = 1920,
            height = 1080,
            bitDepth = 10,
            container = "mkv",
            hasAssSubtitle = true
        ) { false }
        assertFalse(animeAss.useExo)
        assertEquals(StreamStrategy.DIRECT_PLAY, animeAss.streamStrategy)

        val normalMovie = EngineSelector.decide(
            dv = null,
            mode = DolbyVisionEngineMode.AUTO,
            hardwareProfile = phone,
            videoCodec = "hevc",
            width = 3840,
            height = 2160,
            bitDepth = 10,
            container = "mkv",
            hasAssSubtitle = false
        ) { false }
        assertTrue(normalMovie.useExo)
        assertEquals(StreamStrategy.DIRECT_PLAY, normalMovie.streamStrategy)
    }
}
