package com.jmgo.jellylite.ui.player

import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaSourceInfo
import com.jmgo.jellylite.core.network.dto.MediaStream
import com.jmgo.jellylite.player.engine.AspectRatioMode
import com.jmgo.jellylite.player.mpv.MpvOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerControlsHelperTest {

    @Test
    fun formatSpeedLabelFormatsIntegersAndDecimalsCleanly() {
        assertEquals("1x", PlayerViewModel.formatSpeedLabel(1.0))
        assertEquals("2x", PlayerViewModel.formatSpeedLabel(2.0))
        assertEquals("0.5x", PlayerViewModel.formatSpeedLabel(0.5))
        assertEquals("0.75x", PlayerViewModel.formatSpeedLabel(0.75))
        assertEquals("1.25x", PlayerViewModel.formatSpeedLabel(1.25))
        assertEquals("1.5x", PlayerViewModel.formatSpeedLabel(1.5))
    }

    @Test
    fun hasPreviousAndNextEpisodeDetectAdjacentEpisodes() {
        val ep1 = BaseItemDto(id = "ep-1", name = "第1集")
        val ep2 = BaseItemDto(id = "ep-2", name = "第2集")
        val ep3 = BaseItemDto(id = "ep-3", name = "第3集")
        val episodes = listOf(ep1, ep2, ep3)

        assertFalse(PlayerViewModel.hasPreviousEpisode(ep1, episodes))
        assertTrue(PlayerViewModel.hasPreviousEpisode(ep2, episodes))
        assertTrue(PlayerViewModel.hasPreviousEpisode(ep3, episodes))
        assertFalse(PlayerViewModel.hasPreviousEpisode(null, episodes))
        assertFalse(PlayerViewModel.hasPreviousEpisode(ep2, emptyList()))

        assertTrue(PlayerViewModel.hasNextEpisode(ep1, episodes))
        assertTrue(PlayerViewModel.hasNextEpisode(ep2, episodes))
        assertFalse(PlayerViewModel.hasNextEpisode(ep3, episodes))
        assertFalse(PlayerViewModel.hasNextEpisode(null, episodes))
        assertFalse(PlayerViewModel.hasNextEpisode(ep1, emptyList()))
    }

    @Test
    fun computeKeySeekStepMsScalesWithConfiguredBaseStep() {
        assertEquals(5_000L, PlayerViewModel.computeKeySeekStepMs(5, 0))
        assertEquals(30_000L, PlayerViewModel.computeKeySeekStepMs(5, 6))
        assertEquals(60_000L, PlayerViewModel.computeKeySeekStepMs(5, 16))

        assertEquals(30_000L, PlayerViewModel.computeKeySeekStepMs(30, 0))
        assertEquals(60_000L, PlayerViewModel.computeKeySeekStepMs(30, 6))
        assertEquals(120_000L, PlayerViewModel.computeKeySeekStepMs(30, 16))
    }

    @Test
    fun buildFallbackTracksExtractsAudioAndSubtitlesWithDefaultSelection() {
        val item = BaseItemDto(
            id = "mov-1",
            mediaSources = listOf(
                MediaSourceInfo(
                    id = "ms-1",
                    defaultAudioStreamIndex = 1,
                    defaultSubtitleStreamIndex = 4,
                    mediaStreams = listOf(
                        MediaStream(index = 0, type = "Video", codec = "hevc"),
                        MediaStream(
                            index = 1,
                            type = "Audio",
                            displayTitle = "原声 TrueHD 7.1 (Atmos)",
                            language = "chi",
                            isDefault = true
                        ),
                        MediaStream(
                            index = 2,
                            type = "Audio",
                            displayTitle = "国语配音 AAC 5.1",
                            language = "chi",
                            isDefault = false
                        ),
                        MediaStream(
                            index = 3,
                            type = "Subtitle",
                            displayTitle = "简体中文 (SRT)",
                            language = "chi",
                            isDefault = false,
                            isExternal = false
                        ),
                        MediaStream(
                            index = 4,
                            type = "Subtitle",
                            displayTitle = "双语中英 (ASS)",
                            language = "chi",
                            isDefault = false,
                            isExternal = true
                        )
                    )
                )
            )
        )

        val audios = PlayerViewModel.buildFallbackTracks(item, "Audio")
        assertEquals(2, audios.size)
        assertEquals(1, audios[0].id)
        assertTrue(audios[0].selected)
        assertFalse(audios[1].selected)

        val subs = PlayerViewModel.buildFallbackTracks(item, "Subtitle")
        assertEquals(2, subs.size)
        assertEquals(3, subs[0].id)
        assertFalse(subs[0].selected)
        assertEquals(4, subs[1].id)
        assertTrue(subs[1].selected)
        assertTrue(subs[1].external)
    }

    @Test
    fun aspectRatioModesContainAllThreePresets() {
        assertEquals(
            listOf(AspectRatioMode.FIT, AspectRatioMode.RATIO_16_9, AspectRatioMode.FILL),
            AspectRatioMode.entries
        )
    }

    @Test
    fun episodeAndChapterCardFormattersAndImageUrlsWork() {
        assertEquals("第1集", PlayerViewModel.formatEpisodeIndexBadge(1, 0))
        assertEquals("第3集", PlayerViewModel.formatEpisodeIndexBadge(null, 2))
        assertEquals("第1章", PlayerViewModel.formatChapterIndexBadge(0))
        assertEquals("第12章", PlayerViewModel.formatChapterIndexBadge(11))

        assertEquals("05:32", PlayerViewModel.formatDurationBadge(332_000L))
        assertEquals("1:05:32", PlayerViewModel.formatDurationBadge(3_932_000L))
        assertEquals("05:32 - 12:10", PlayerViewModel.formatChapterTimeRange(332_000L, 730_000L))
        assertEquals("05:32", PlayerViewModel.formatChapterTimeRange(332_000L, null))

        assertEquals(
            "http://192.168.1.10:8096/Items/item-1/Images/Chapter/2?fillWidth=360&quality=75&format=WebP&tag=abc",
            ImageUrlBuilder.chapter("http://192.168.1.10:8096/", "item-1", 2, "abc")
        )
    }

    @Test
    fun mpvOptionsUseSafeMt9669DefaultsWithoutHeavyGpuShaders() {
        val map = MpvOptions.defaults.toMap()
        assertEquals("mediacodec-copy", map["hwdec"])
        assertEquals("null", map["vo"])
        assertEquals("no", map["dither"])
        assertEquals("bilinear", map["scale"])
        assertEquals("2.4", map["sub-border-size"])
        assertFalse(map.containsKey("tone-mapping"))
        assertFalse(map.containsKey("dither-depth"))
    }
}
