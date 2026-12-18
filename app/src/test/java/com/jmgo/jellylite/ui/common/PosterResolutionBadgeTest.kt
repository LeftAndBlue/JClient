package com.jmgo.jellylite.ui.common

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaSourceInfo
import com.jmgo.jellylite.core.network.dto.MediaStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PosterResolutionBadgeTest {

    @Test
    fun formatResolutionCoversAllStandardAndCinemaAspectWidths() {
        assertEquals("8K", PosterItemUi.formatResolution(7680, 4320))
        assertEquals("4K", PosterItemUi.formatResolution(3840, 2160))
        assertEquals("4K", PosterItemUi.formatResolution(3840, 1600))
        assertEquals("2K", PosterItemUi.formatResolution(2560, 1440))
        assertEquals("1080P", PosterItemUi.formatResolution(1920, 1080))
        assertEquals("1080P", PosterItemUi.formatResolution(1920, 800))
        assertEquals("720P", PosterItemUi.formatResolution(1280, 720))
        assertEquals("SD", PosterItemUi.formatResolution(720, 480))
        assertNull(PosterItemUi.formatResolution(0, 0))
    }

    @Test
    fun resolveResolutionBadgePrefersVideoStreamAndFallsBackToTopLevelDimensions() {
        val fromMediaSource = BaseItemDto(
            id = "mov-1",
            mediaSources = listOf(
                MediaSourceInfo(
                    id = "ms-1",
                    mediaStreams = listOf(
                        MediaStream(index = 0, type = "Audio", width = null, height = null),
                        MediaStream(index = 1, type = "Video", width = 3840, height = 2160)
                    )
                )
            )
        )
        assertEquals("4K", PosterItemUi.resolveResolutionBadge(fromMediaSource))

        val fromDirectStreams = BaseItemDto(
            id = "mov-2",
            mediaStreams = listOf(
                MediaStream(index = 0, type = "Video", width = 1920, height = 1080)
            )
        )
        assertEquals("1080P", PosterItemUi.resolveResolutionBadge(fromDirectStreams))

        val fromTopLevelDims = BaseItemDto(
            id = "ep-1",
            width = 1280,
            height = 720
        )
        assertEquals("720P", PosterItemUi.resolveResolutionBadge(fromTopLevelDims))

        val musicAlbum = BaseItemDto(
            id = "alb-1",
            type = "MusicAlbum",
            mediaStreams = listOf(MediaStream(index = 0, type = "Audio"))
        )
        assertNull(PosterItemUi.resolveResolutionBadge(musicAlbum))
    }

    @Test
    fun formatEpisodeBadgeAndSubtitleSeparateEpisodeCodeFromLongSeriesTitle() {
        assertEquals("S1E01", PosterItemUi.formatEpisodeBadge(1, 1))
        assertEquals("S2E12", PosterItemUi.formatEpisodeBadge(2, 12))
        assertEquals("E05", PosterItemUi.formatEpisodeBadge(null, 5))
        assertNull(PosterItemUi.formatEpisodeBadge(1, null))

        assertEquals(
            "S1E01 · 初始的终结与终结的开始",
            PosterItemUi.formatEpisodeSubtitle(1, 1, "初始的终结与终结的开始")
        )
        assertEquals("E03 · 序章", PosterItemUi.formatEpisodeSubtitle(null, 3, "序章"))
        assertEquals("S1E02", PosterItemUi.formatEpisodeSubtitle(1, 2, "  "))
        assertNull(PosterItemUi.formatEpisodeSubtitle(null, null, null))
    }
}
