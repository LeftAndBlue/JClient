package com.jmgo.jellylite.player.video

import androidx.media3.common.C
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaSourceInfo
import com.jmgo.jellylite.core.network.dto.MediaStream
import com.jmgo.jellylite.core.settings.DolbyVisionEngineMode
import com.jmgo.jellylite.core.settings.VideoBitrateOption
import com.jmgo.jellylite.player.capability.DeviceHardwareProfile
import com.jmgo.jellylite.player.capability.DolbyVisionInfo
import com.jmgo.jellylite.player.engine.EngineSelector
import com.jmgo.jellylite.player.engine.StreamStrategy
import com.jmgo.jellylite.player.exo.ExoEngine
import com.jmgo.jellylite.player.exo.PreloadedHeadStreamReader
import com.jmgo.jellylite.player.mpv.MpvOptions
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPerformancePipelineTest {

    @Test
    fun directPlayPreloaderAllowsDirectPlayAndStrictlyBlocksHlsTranscode() {
        val directSource = MediaSourceInfo(id = "ms-1", supportsDirectPlay = true)
        val directPlan = TranscodePlan(
            useTranscode = false,
            effectiveBitrateOption = VideoBitrateOption.ORIGINAL,
            targetBitrateBps = null,
            maxWidth = null,
            maxHeight = null,
            allowVideoStreamCopy = false,
            audioStreamIndex = null,
            burnInSubtitleStreamIndex = null,
            hudBadgeLabel = "原画直放"
        )
        val transcodePlan = directPlan.copy(useTranscode = true, targetBitrateBps = 12_000_000)

        assertTrue(
            DirectPlayPreloader.isEligibleForDirectPlayPreload(
                streamUrl = "http://nas.local:8096/Videos/v1/stream?static=true&mediaSourceId=ms-1",
                source = directSource,
                engineStrategy = StreamStrategy.DIRECT_PLAY,
                plan = directPlan
            )
        )

        // 严禁对 HLS 转码流预拉流以防服务端转码惊群
        assertFalse(
            DirectPlayPreloader.isEligibleForDirectPlayPreload(
                streamUrl = "http://nas.local:8096/Videos/v1/master.m3u8?playSessionId=1",
                source = directSource,
                engineStrategy = StreamStrategy.DIRECT_PLAY,
                plan = directPlan
            )
        )
        assertFalse(
            DirectPlayPreloader.isEligibleForDirectPlayPreload(
                streamUrl = "http://nas.local:8096/Videos/v1/stream?static=true",
                source = directSource,
                engineStrategy = StreamStrategy.TRANSCODE_HLS,
                plan = directPlan
            )
        )
        assertFalse(
            DirectPlayPreloader.isEligibleForDirectPlayPreload(
                streamUrl = "http://nas.local:8096/Videos/v1/stream?static=true",
                source = directSource,
                engineStrategy = StreamStrategy.DIRECT_PLAY,
                plan = transcodePlan
            )
        )
        assertFalse(
            DirectPlayPreloader.isEligibleForDirectPlayPreload(
                streamUrl = "http://nas.local:8096/Videos/v1/stream?static=true",
                source = directSource.copy(supportsDirectPlay = false),
                engineStrategy = StreamStrategy.DIRECT_PLAY,
                plan = directPlan
            )
        )
    }

    @Test
    fun directPlayPreloaderParsesContentRangeTotalLength() {
        assertEquals(
            1_234_567_890L,
            DirectPlayPreloader.parseTotalLength("bytes 0-1048575/1234567890", 1_048_576L, 206)
        )
        assertEquals(
            4096L,
            DirectPlayPreloader.parseTotalLength(null, 4096L, 200)
        )
        assertEquals(
            -1L,
            DirectPlayPreloader.parseTotalLength("bytes 0-1023/*", 1024L, 206)
        )
    }

    @Test
    fun preloadedHeadDataSourceServesPrefixFromMemoryAndSeamlesslyContinuesUpstream() {
        val fullPayload = ByteArray(256) { it.toByte() }
        val preloadedHead = PreloadedStreamHead(
            url = "http://nas.local:8096/Videos/item1/stream?static=true",
            itemId = "item1",
            bytes = fullPayload.copyOfRange(0, 64),
            totalLength = fullPayload.size.toLong(),
            cachedAtMs = 1_000L
        )
        var upstreamOpenCount = 0
        var lastUpstreamOpenPos = -1L
        var upstreamPos = 0
        var upstreamEnd = fullPayload.size

        val reader = PreloadedHeadStreamReader(
            head = preloadedHead,
            openUpstream = { position, length ->
                upstreamOpenCount++
                lastUpstreamOpenPos = position
                upstreamPos = position.toInt()
                upstreamEnd = if (length != C.LENGTH_UNSET.toLong()) {
                    (upstreamPos + length.toInt()).coerceAtMost(fullPayload.size)
                } else {
                    fullPayload.size
                }
            },
            readUpstream = { buffer, offset, length ->
                if (upstreamPos >= upstreamEnd) {
                    C.RESULT_END_OF_INPUT
                } else {
                    val n = minOf(length, upstreamEnd - upstreamPos)
                    System.arraycopy(fullPayload, upstreamPos, buffer, offset, n)
                    upstreamPos += n
                    n
                }
            }
        )

        // 1. 仅读取预热前缀内前 32 字节：零上游回源
        val returnedLen = reader.open(position = 0L, requestedLength = C.LENGTH_UNSET.toLong())
        assertEquals(256L, returnedLen)
        val firstChunk = ByteArray(32)
        assertEquals(32, reader.read(firstChunk, 0, 32))
        assertArrayEquals(fullPayload.copyOfRange(0, 32), firstChunk)
        assertEquals(0, upstreamOpenCount)
        assertFalse(reader.upstreamOpened)

        // 2. 继续跨过 64 字节预热边界读完剩余 224 字节：无缝衔接至上游 64 偏移
        val rest = ByteArray(224)
        var filled = 0
        while (filled < rest.size) {
            val n = reader.read(rest, filled, rest.size - filled)
            if (n == C.RESULT_END_OF_INPUT) break
            filled += n
        }
        assertEquals(224, filled)
        assertArrayEquals(fullPayload.copyOfRange(32, 256), rest)
        assertEquals(1, upstreamOpenCount)
        assertTrue(reader.upstreamOpened)
        assertEquals(64L, lastUpstreamOpenPos)
        assertEquals(C.RESULT_END_OF_INPUT, reader.read(ByteArray(8), 0, 8))
    }

    @Test
    fun dualWatermarkLoadControlAndMpvMt9669GuardrailsArePreserved() {
        assertEquals(250, ExoEngine.EXO_BUFFER_FOR_PLAYBACK_MS)
        assertEquals(1_500, ExoEngine.EXO_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS)
        assertTrue(ExoEngine.EXO_MIN_BUFFER_MS >= 10_000)

        val mpvMap = MpvOptions.defaults.toMap()
        // 严禁破坏 MT9669 稳定性护栏
        assertEquals("mediacodec-copy", mpvMap["hwdec"])
        assertEquals("null", mpvMap["vo"])
        assertEquals("no", mpvMap["dither"])
        assertEquals("bilinear", mpvMap["scale"])
        assertEquals("bilinear", mpvMap["cscale"])
        assertEquals("bilinear", mpvMap["dscale"])
        assertEquals("no", mpvMap["correct-downscaling"])
        assertEquals("no", mpvMap["sigmoid-upscaling"])
        assertEquals("48MiB", mpvMap["demuxer-max-bytes"])
        // 局域网快速探测调优生效
        assertEquals(MpvOptions.LAN_PROBESIZE_BYTES, mpvMap["demuxer-lavf-probesize"])
        assertEquals(MpvOptions.LAN_ANALYZE_DURATION_SEC, mpvMap["demuxer-lavf-analyzeduration"])
    }

    @Test
    fun surfaceFrameRateMatcherPrioritizesEngineThenRealThenAverageFps() {
        val stream = MediaStream(
            index = 0,
            type = "Video",
            codec = "hevc",
            realFrameRate = 23.976f,
            averageFrameRate = 24.0f
        )
        val source = MediaSourceInfo(id = "ms1", mediaStreams = listOf(stream))
        val item = BaseItemDto(id = "m1", mediaSources = listOf(source))

        assertEquals(23.976f, SurfaceFrameRateMatcher.resolveSourceFrameRate(item, source)!!, 1e-4f)
        assertEquals(59.94f, SurfaceFrameRateMatcher.resolveSourceFrameRate(item, source, engineReportedFps = 59.94f)!!, 1e-4f)
        assertNull(SurfaceFrameRateMatcher.normalizeFrameRate(0f))
        assertNull(SurfaceFrameRateMatcher.normalizeFrameRate(Float.NaN))
        assertNull(SurfaceFrameRateMatcher.normalizeFrameRate(240f))
    }

    @Test
    fun playbackItemHandoffDeliversCachedDtoWithoutRedundantFetch() {
        PlaybackItemHandoff.clear()
        val dto = BaseItemDto(id = "ep-99", name = "Episode 99", mediaSources = listOf(MediaSourceInfo(id = "ms-99")))
        PlaybackItemHandoff.put(dto)
        assertEquals("ep-99", PlaybackItemHandoff.peek("ep-99")?.id)
        assertEquals("ep-99", PlaybackItemHandoff.take("ep-99")?.id)
        assertNull(PlaybackItemHandoff.take("ep-99"))
    }

    @Test
    fun engineSelectorMaximizesZeroCopyExoRoutingForExpandedContainersAndDvBaseLayer() {
        val phone = DeviceHardwareProfile(
            isTvDevice = false,
            socVendor = "Qualcomm",
            preferNativeSurfaceEngine = false,
            hwAvcMaxWidth = 3840,
            hwHevcMaxWidth = 3840,
            hwHevc10Bit = true,
            hwVp9MaxWidth = 3840,
            hwAv1MaxWidth = 3840,
            maxRecommendedTranscodeBitrateBps = 20_000_000,
            hwMpeg2MaxWidth = 1920
        )
        assertTrue(EngineSelector.isExoFriendlyContainer("flv"))
        assertTrue(EngineSelector.isExoFriendlyContainer("avi"))
        assertTrue(phone.supportsHardwareVideo("mpeg2video", 1920, 1080, 8))

        val dv8Phone = EngineSelector.decide(
            dv = DolbyVisionInfo(
                profile = 8,
                level = 6,
                rpuPresent = true,
                elPresent = false,
                blPresent = true,
                blCompatibilityId = 1,
                rangeType = "DOVIWithHDR10"
            ),
            mode = DolbyVisionEngineMode.AUTO,
            hardwareProfile = phone,
            videoCodec = "hevc",
            width = 3840,
            height = 2160,
            bitDepth = 10,
            container = "mkv"
        ) { false }
        assertTrue(dv8Phone.useExo)
        assertEquals(StreamStrategy.DIRECT_PLAY, dv8Phone.streamStrategy)
    }
}
