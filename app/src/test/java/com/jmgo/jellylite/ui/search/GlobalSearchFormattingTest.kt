package com.jmgo.jellylite.ui.search

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaSourceInfo
import com.jmgo.jellylite.core.network.dto.MediaStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GlobalSearchFormattingTest {

    @Test
    fun buildMetaLineFormatsMovieWith4kDolbyVision() {
        val item = BaseItemDto(
            id = "mov-1",
            name = "银翼杀手 2049",
            type = "Movie",
            productionYear = 2017,
            genres = listOf("科幻", "悬疑"),
            mediaSources = listOf(
                MediaSourceInfo(
                    id = "ms-1",
                    mediaStreams = listOf(
                        MediaStream(
                            index = 0,
                            type = "Video",
                            width = 3840,
                            height = 2160,
                            videoRangeType = "DOVIWithHDR10",
                            videoDoViTitle = "Dolby Vision Profile 8.1",
                            dvProfile = 8
                        )
                    )
                )
            )
        )
        assertEquals("2017 · 电影 · 4K DV", SearchViewModel.buildMetaLine(item))
    }

    @Test
    fun buildMetaLineFormats1080pAndFallbacksCleanly() {
        val series = BaseItemDto(
            id = "ser-1",
            name = "葬送的芙莉莲",
            type = "Series",
            productionYear = 2023,
            mediaStreams = listOf(
                MediaStream(index = 0, type = "Video", width = 1920, height = 1080)
            )
        )
        assertEquals("2023 · 剧集 · 1080P", SearchViewModel.buildMetaLine(series))

        val album = BaseItemDto(
            id = "alb-1",
            name = "夜航声景",
            type = "MusicAlbum",
            productionYear = 2024,
            albumArtist = "林屿"
        )
        assertEquals("2024 · 专辑 · 林屿", SearchViewModel.buildMetaLine(album))

        val genreFallback = BaseItemDto(
            id = "mov-9",
            name = "测试影片",
            type = "Movie",
            productionYear = 2025,
            genres = listOf("科幻", "冒险", "剧情")
        )
        assertEquals("2025 · 电影 · 科幻 / 冒险", SearchViewModel.buildMetaLine(genreFallback))
    }

    @Test
    fun formatRatingFormatsValidPositiveScoresOnly() {
        assertEquals("★ 8.5", SearchViewModel.formatRating(8.5))
        assertEquals("★ 9.0", SearchViewModel.formatRating(9.0))
        assertNull(SearchViewModel.formatRating(null))
        assertNull(SearchViewModel.formatRating(0.0))
        assertNull(SearchViewModel.formatRating(-1.0))
    }
}
