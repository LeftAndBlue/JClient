package com.jmgo.jellylite.player.video

import com.jmgo.jellylite.core.network.JellyfinUrls
import com.jmgo.jellylite.core.network.dto.MediaSourceInfo
import com.jmgo.jellylite.core.network.dto.MediaStream
import com.jmgo.jellylite.core.settings.DolbyVisionEngineMode
import com.jmgo.jellylite.core.settings.SubtitleLanguagePreference
import com.jmgo.jellylite.core.settings.SubtitleTrackPreference
import com.jmgo.jellylite.player.capability.DeviceHardwareProfile
import com.jmgo.jellylite.player.engine.EngineKind
import com.jmgo.jellylite.player.engine.EngineSelector
import com.jmgo.jellylite.player.engine.StreamStrategy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSafetyGuardTest {

    @Test
    fun fallbackLadderDegradesFromDirectTo1080pTo720pThenSafeAbort() {
        val tier1 = PlaybackSafetyGuard.nextFallback(
            currentEngine = EngineKind.MPV,
            currentStrategy = StreamStrategy.DIRECT_PLAY,
            currentTier = 0
        )
        assertNotNull(tier1)
        assertEquals(1, tier1!!.nextTier)
        assertTrue(tier1.useExo)
        assertEquals(StreamStrategy.TRANSCODE_HLS, tier1.streamStrategy)
        assertEquals(1920, tier1.maxWidth)
        assertEquals(1080, tier1.maxHeight)

        val tier2 = PlaybackSafetyGuard.nextFallback(
            currentEngine = EngineKind.EXO,
            currentStrategy = StreamStrategy.TRANSCODE_HLS,
            currentTier = 1
        )
        assertNotNull(tier2)
        assertEquals(2, tier2!!.nextTier)
        assertTrue(tier2.useExo)
        assertEquals(1280, tier2.maxWidth)
        assertEquals(720, tier2.maxHeight)

        val tier3 = PlaybackSafetyGuard.nextFallback(
            currentEngine = EngineKind.EXO,
            currentStrategy = StreamStrategy.TRANSCODE_HLS,
            currentTier = 2
        )
        assertNull(tier3)
    }

    @Test
    fun alreadyTranscodingAtTier0SkipsDirectlyTo720pSafeTier() {
        val step = PlaybackSafetyGuard.nextFallback(
            currentEngine = EngineKind.EXO,
            currentStrategy = StreamStrategy.TRANSCODE_HLS,
            currentTier = 0
        )
        assertNotNull(step)
        assertEquals(2, step!!.nextTier)
        assertEquals(1280, step.maxWidth)
        assertEquals(720, step.maxHeight)
    }

    @Test
    fun mpvCircuitBreakerBypassesMpvEvenForAssSubtitles() {
        val phone = DeviceHardwareProfile(
            isTvDevice = false,
            socVendor = "Qualcomm",
            preferNativeSurfaceEngine = false,
            hwAvcMaxWidth = 3840,
            hwHevcMaxWidth = 3840,
            hwHevc10Bit = true,
            hwVp9MaxWidth = 3840,
            hwAv1MaxWidth = 0,
            maxRecommendedTranscodeBitrateBps = 20_000_000
        )
        val decision = EngineSelector.decide(
            dv = null,
            mode = DolbyVisionEngineMode.AUTO,
            hardwareProfile = phone,
            videoCodec = "hevc",
            width = 1920,
            height = 1080,
            bitDepth = 10,
            container = "mkv",
            hasAssSubtitle = true,
            mpvCircuitBroken = true
        ) { false }
        assertTrue(decision.useExo)
        assertEquals(EngineSelector.WARNING_MPV_CIRCUIT_BROKEN, decision.warning)
    }

    @Test
    fun transcodeHlsUrlAppendsMaxWidthAndMaxHeightWhenProvided() {
        val url = JellyfinUrls.videoTranscodeHls(
            serverUrl = "http://192.168.1.10:8096",
            itemId = "vid-1",
            mediaSourceId = "ms-1",
            maxBitrateBps = 4_000_000,
            playSessionId = "ps-1",
            deviceId = "dev-1",
            maxWidth = 1280,
            maxHeight = 720
        )
        assertTrue(url.contains("maxWidth=1280"))
        assertTrue(url.contains("maxHeight=720"))
        assertTrue(url.contains("videoCodec=h264"))
        assertTrue(url.contains("minSegments=1"))
    }

    @Test
    fun transcodeWatchdogTimeoutAllowsNasColdStartLongerThanDirectPlay() {
        assertTrue(PlaybackSafetyGuard.TRANSCODE_FIRST_FRAME_TIMEOUT_MS >= 15_000L)
        assertTrue(PlaybackSafetyGuard.TRANSCODE_FIRST_FRAME_TIMEOUT_MS > PlaybackSafetyGuard.FIRST_FRAME_TIMEOUT_MS)
    }

    @Test
    fun transcodeHlsUrlAppendsBitmapSubtitleBurnInParams() {
        val url = JellyfinUrls.videoTranscodeHls(
            serverUrl = "http://192.168.1.10:8096",
            itemId = "vid-1",
            mediaSourceId = "ms-1",
            maxBitrateBps = 12_000_000,
            playSessionId = "ps-1",
            deviceId = "dev-1",
            subtitleStreamIndex = 4,
            subtitleMethod = "Encode"
        )
        assertTrue(url.contains("subtitleStreamIndex=4"))
        assertTrue(url.contains("subtitleMethod=Encode"))
    }

    @Test
    fun transcodeSelectsPgsSubtitleForBurnInOnlyWhenBestTrackIsBitmap() {
        val pgsOnlySource = MediaSourceInfo(
            id = "ms-pgs",
            mediaStreams = listOf(
                MediaStream(index = 0, type = "Video", codec = "hevc"),
                MediaStream(index = 2, type = "Subtitle", codec = "pgssub", language = "eng", displayTitle = "English PGS"),
                MediaStream(index = 3, type = "Subtitle", codec = "pgssub", language = "chi", displayTitle = "简体中文 PGS")
            )
        )
        assertEquals(
            3,
            VideoPlaybackController.selectBitmapBurnInSubtitleIndex(
                selectedSource = pgsOnlySource,
                savedPreference = null,
                languagePreference = SubtitleLanguagePreference.CHINESE
            )
        )
        assertNull(
            VideoPlaybackController.selectBitmapBurnInSubtitleIndex(
                selectedSource = pgsOnlySource,
                savedPreference = SubtitleTrackPreference(disabled = true),
                languagePreference = SubtitleLanguagePreference.CHINESE
            )
        )

        val mixedSource = MediaSourceInfo(
            id = "ms-mixed",
            mediaStreams = listOf(
                MediaStream(index = 2, type = "Subtitle", codec = "subrip", language = "chi", displayTitle = "简体中文 SRT"),
                MediaStream(index = 3, type = "Subtitle", codec = "pgssub", language = "eng", displayTitle = "English PGS")
            )
        )
        assertNull(
            VideoPlaybackController.selectBitmapBurnInSubtitleIndex(
                selectedSource = mixedSource,
                savedPreference = null,
                languagePreference = SubtitleLanguagePreference.CHINESE
            )
        )
        assertTrue(VideoPlaybackController.isDeliverableTextSubtitleCodec("mov_text"))
        assertEquals("vtt", VideoPlaybackController.mapSubtitleExt("mov_text"))
    }
}
