package com.jmgo.jellylite.player.video

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaSourceInfo
import com.jmgo.jellylite.core.network.dto.MediaStream
import com.jmgo.jellylite.core.settings.ServerTranscodeMode
import com.jmgo.jellylite.core.settings.SubtitleLanguagePreference
import com.jmgo.jellylite.core.settings.VideoBitrateOption
import com.jmgo.jellylite.player.engine.EngineKind
import com.jmgo.jellylite.player.engine.StreamStrategy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscodePlanResolverTest {

    @Test
    fun smartServerAutoOffloads4kHevcHdrTo1080pServerH264EvenWhenSourceBitrateIsLow() {
        val item = BaseItemDto(id = "m4k", width = 3840, height = 2160)
        val source = MediaSourceInfo(
            id = "ms1",
            container = "mkv",
            bitrate = 9_500_000, // 9.5 Mbps 4K Web-DL HEVC 10-bit
            mediaStreams = listOf(
                MediaStream(
                    index = 0,
                    type = "Video",
                    codec = "hevc",
                    width = 3840,
                    height = 2160,
                    bitDepth = 10,
                    videoRangeType = "HDR10"
                ),
                MediaStream(index = 1, type = "Audio", codec = "eac3", channels = 6, isDefault = true)
            )
        )

        val plan = TranscodePlanResolver.resolve(
            item = item,
            source = source,
            serverTranscodeMode = ServerTranscodeMode.SMART_SERVER,
            storedBitrate = VideoBitrateOption.ORIGINAL,
            bitrateOverride = null,
            engineStrategy = StreamStrategy.DIRECT_PLAY,
            engineAutoMaxBitrateBps = null,
            passthroughFormats = emptySet(),
            requestedAudioStreamIndex = null,
            burnInSubtitleStreamIndex = null
        )

        assertTrue(plan.useTranscode)
        assertEquals(VideoBitrateOption.MBPS_12, plan.effectiveBitrateOption)
        assertEquals(12_000_000, plan.targetBitrateBps)
        assertEquals(1920, plan.maxWidth)
        assertEquals(1080, plan.maxHeight)
        assertFalse(plan.allowVideoStreamCopy)
        assertEquals(1, plan.audioStreamIndex)
        assertEquals("服务端编码 · 1080P", plan.hudBadgeLabel)
    }

    @Test
    fun smartServerDirectPlaysLightweight1080p8BitH264StereoStream() {
        val item = BaseItemDto(id = "m1080", width = 1920, height = 1080)
        val source = MediaSourceInfo(
            id = "ms1080",
            container = "mp4",
            bitrate = 6_000_000,
            mediaStreams = listOf(
                MediaStream(
                    index = 0,
                    type = "Video",
                    codec = "h264",
                    width = 1920,
                    height = 1080,
                    bitDepth = 8,
                    videoRangeType = "SDR"
                ),
                MediaStream(index = 1, type = "Audio", codec = "aac", channels = 2, isDefault = true)
            )
        )

        val plan = TranscodePlanResolver.resolve(
            item = item,
            source = source,
            serverTranscodeMode = ServerTranscodeMode.SMART_SERVER,
            storedBitrate = VideoBitrateOption.ORIGINAL,
            bitrateOverride = null,
            engineStrategy = StreamStrategy.DIRECT_PLAY,
            engineAutoMaxBitrateBps = null,
            passthroughFormats = emptySet(),
            requestedAudioStreamIndex = null,
            burnInSubtitleStreamIndex = null
        )

        assertFalse(plan.useTranscode)
        assertEquals(VideoBitrateOption.ORIGINAL, plan.effectiveBitrateOption)
        assertEquals("原画直放", plan.hudBadgeLabel)
    }

    @Test
    fun smartServerDirectPlays1080pSdrHevcWithStandardEac3WhenHardwareSupportsIt() {
        val item = BaseItemDto(id = "mHevc1080", width = 1920, height = 1080)
        val source = MediaSourceInfo(
            id = "msHevc1080",
            container = "mkv",
            bitrate = 8_500_000,
            mediaStreams = listOf(
                MediaStream(
                    index = 0,
                    type = "Video",
                    codec = "hevc",
                    width = 1920,
                    height = 1080,
                    bitDepth = 10,
                    videoRangeType = "SDR"
                ),
                MediaStream(index = 1, type = "Audio", codec = "eac3", channels = 6, isDefault = true)
            )
        )

        val plan = TranscodePlanResolver.resolve(
            item = item,
            source = source,
            serverTranscodeMode = ServerTranscodeMode.SMART_SERVER,
            storedBitrate = VideoBitrateOption.ORIGINAL,
            bitrateOverride = null,
            engineStrategy = StreamStrategy.DIRECT_PLAY,
            engineAutoMaxBitrateBps = null,
            passthroughFormats = emptySet(),
            requestedAudioStreamIndex = null,
            burnInSubtitleStreamIndex = null
        )

        assertFalse(plan.useTranscode)
        assertEquals(VideoBitrateOption.ORIGINAL, plan.effectiveBitrateOption)
        assertEquals("原画直放", plan.hudBadgeLabel)
    }

    @Test
    fun smartServerDirectPlays1080pH264WithMultichannelAacWithoutUnnecessaryTranscode() {
        val item = BaseItemDto(id = "mAac51", width = 1920, height = 1080)
        val source = MediaSourceInfo(
            id = "msAac51",
            container = "mp4",
            bitrate = 7_500_000,
            mediaStreams = listOf(
                MediaStream(index = 0, type = "Video", codec = "h264", width = 1920, height = 1080, bitDepth = 8),
                MediaStream(index = 1, type = "Audio", codec = "aac", channels = 6, isDefault = true)
            )
        )

        val plan = TranscodePlanResolver.resolve(
            item = item,
            source = source,
            serverTranscodeMode = ServerTranscodeMode.SMART_SERVER,
            storedBitrate = VideoBitrateOption.ORIGINAL,
            bitrateOverride = null,
            engineStrategy = StreamStrategy.DIRECT_PLAY,
            engineAutoMaxBitrateBps = null,
            passthroughFormats = emptySet(),
            requestedAudioStreamIndex = null,
            burnInSubtitleStreamIndex = null
        )

        assertFalse(plan.useTranscode)
        assertEquals("原画直放", plan.hudBadgeLabel)
    }

    @Test
    fun smartServerUsesVideoStreamCopyWhenOnlySurroundAudioNeedsServerTranscode() {
        val item = BaseItemDto(id = "mCopy", width = 1920, height = 1080)
        val source = MediaSourceInfo(
            id = "msCopy",
            container = "mkv",
            bitrate = 10_000_000,
            mediaStreams = listOf(
                MediaStream(index = 0, type = "Video", codec = "h264", width = 1920, height = 1080, bitDepth = 8),
                MediaStream(index = 1, type = "Audio", codec = "dts", channels = 6, isDefault = true)
            )
        )

        val plan = TranscodePlanResolver.resolve(
            item = item,
            source = source,
            serverTranscodeMode = ServerTranscodeMode.SMART_SERVER,
            storedBitrate = VideoBitrateOption.ORIGINAL,
            bitrateOverride = null,
            engineStrategy = StreamStrategy.DIRECT_PLAY,
            engineAutoMaxBitrateBps = null,
            passthroughFormats = emptySet(),
            requestedAudioStreamIndex = null,
            burnInSubtitleStreamIndex = null
        )

        assertTrue(plan.useTranscode)
        assertTrue(plan.allowVideoStreamCopy)
        assertEquals("服务端混流 · 1080P", plan.hudBadgeLabel)
    }

    @Test
    fun graphicalPgsSubtitleAutoMatchesForServerBurnInAndExoUsesVttForTextSubtitles() {
        assertEquals("vtt", TranscodePlanResolver.preferredSubtitleExtension("ass", EngineKind.EXO))
        assertEquals("vtt", TranscodePlanResolver.preferredSubtitleExtension("mov_text", EngineKind.EXO))
        assertEquals("ass", TranscodePlanResolver.preferredSubtitleExtension("ass", EngineKind.MPV))
        assertTrue(TranscodePlanResolver.isDeliverableTextSubtitle("mov_text"))
        assertTrue(TranscodePlanResolver.isGraphicalBurnInSubtitle("pgssub"))

        val pgsOnlySource = MediaSourceInfo(
            id = "msPgs",
            defaultSubtitleStreamIndex = 3,
            mediaStreams = listOf(
                MediaStream(index = 0, type = "Video", codec = "hevc", width = 3840, height = 2160),
                MediaStream(index = 1, type = "Audio", codec = "truehd", channels = 8),
                MediaStream(index = 2, type = "Subtitle", codec = "pgssub", language = "eng", displayTitle = "English PGS"),
                MediaStream(index = 3, type = "Subtitle", codec = "pgssub", language = "chi", displayTitle = "简中 PGS")
            )
        )

        val burnIdx = TranscodePlanResolver.resolveInitialBurnInSubtitleIndex(
            source = pgsOnlySource,
            savedPreference = null,
            languagePreference = SubtitleLanguagePreference.CHINESE
        )
        assertEquals(3, burnIdx)

        // 当同时存在简中 SRT 文本字幕时，优先使用轻量外挂/提取文本字幕，避免不必要的视频重烧录
        val mixedSource = pgsOnlySource.copy(
            mediaStreams = pgsOnlySource.mediaStreams.orEmpty() +
                MediaStream(index = 4, type = "Subtitle", codec = "subrip", language = "zh-CN", displayTitle = "简体中文 SRT")
        )
        val mixedBurnIdx = TranscodePlanResolver.resolveInitialBurnInSubtitleIndex(
            source = mixedSource,
            savedPreference = null,
            languagePreference = SubtitleLanguagePreference.CHINESE
        )
        assertNull(mixedBurnIdx)
    }
}
