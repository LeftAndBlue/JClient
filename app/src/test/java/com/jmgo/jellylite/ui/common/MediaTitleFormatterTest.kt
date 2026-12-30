package com.jmgo.jellylite.ui.common

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaTitleFormatterTest {

    @Test
    fun cleanDisplayTitleStripsExtensionsAndNormalizesSeparators() {
        assertEquals("星际穿越", MediaTitleFormatter.cleanDisplayTitle("星际穿越.mkv"))
        assertEquals("The Matrix 1999", MediaTitleFormatter.cleanDisplayTitle("The.Matrix.1999.mp4"))
        assertEquals("My Home Video", MediaTitleFormatter.cleanDisplayTitle("My_Home_Video.MP4"))
        assertEquals("S.H.I.E.L.D.", MediaTitleFormatter.cleanDisplayTitle("S.H.I.E.L.D."))
        assertEquals("Mr. Robot", MediaTitleFormatter.cleanDisplayTitle("Mr. Robot"))
        assertEquals("", MediaTitleFormatter.cleanDisplayTitle("   "))
    }

    @Test
    fun cleanEpisodeTitleRemovesRedundantEpisodePrefixes() {
        assertEquals("破冰", MediaTitleFormatter.cleanEpisodeTitle("第1集 破冰", 1))
        assertEquals("射手与农场主", MediaTitleFormatter.cleanEpisodeTitle("S01E03 - 射手与农场主", 3))
        assertEquals("序章", MediaTitleFormatter.cleanEpisodeTitle("EP01: 序章", 1))
        assertEquals("", MediaTitleFormatter.cleanEpisodeTitle("第 2 集", 2))
        assertEquals("初始的终结", MediaTitleFormatter.cleanEpisodeTitle("初始的终结", 1))
    }

    @Test
    fun formatPlayerHudTitlesBuildsClearHierarchyForEpisodesAndMovies() {
        val episode = BaseItemDto(
            id = "ep-3",
            type = "Episode",
            seriesName = "三体",
            parentIndexNumber = 1,
            indexNumber = 3,
            name = "第3集 射手与农场主"
        )
        assertEquals("三体" to "第1季 第3集 · 射手与农场主", MediaTitleFormatter.formatPlayerHudTitles(episode))

        val episodeNoSubtitle = BaseItemDto(
            id = "ep-2",
            type = "Episode",
            seriesName = "漫长的季节",
            parentIndexNumber = 1,
            indexNumber = 2,
            name = "第2集"
        )
        assertEquals("漫长的季节" to "第1季 第2集", MediaTitleFormatter.formatPlayerHudTitles(episodeNoSubtitle))

        val movie = BaseItemDto(
            id = "mov-1",
            type = "Movie",
            name = "Interstellar.2014.mkv",
            productionYear = 2014,
            mediaStreams = listOf(MediaStream(index = 0, type = "Video", width = 3840, height = 2160))
        )
        assertEquals("Interstellar 2014" to "2014 · 4K", MediaTitleFormatter.formatPlayerHudTitles(movie))
    }

    @Test
    fun formatPosterMetaFormatsYearAndRatingCleanly() {
        assertEquals("2024  ·  ★ 8.7", MediaTitleFormatter.formatPosterMeta(2024, 8.7))
        assertEquals("2024", MediaTitleFormatter.formatPosterMeta(2024, null))
        assertEquals("★ 9.1", MediaTitleFormatter.formatPosterMeta(null, 9.1))
        assertNull(MediaTitleFormatter.formatPosterMeta(null, null))

        assertEquals("2024 · ★8.7", MediaTitleFormatter.formatInlinePosterMeta(2024, 8.7))
        assertEquals("2024", MediaTitleFormatter.formatInlinePosterMeta(2024, null))
        assertEquals("★9.1", MediaTitleFormatter.formatInlinePosterMeta(null, 9.1))
        assertNull(MediaTitleFormatter.formatInlinePosterMeta(null, null))
    }
}
