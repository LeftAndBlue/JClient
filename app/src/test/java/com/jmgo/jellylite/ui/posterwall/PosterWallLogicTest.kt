package com.jmgo.jellylite.ui.posterwall

import org.junit.Assert.assertEquals
import org.junit.Test

class PosterWallLogicTest {

    @Test
    fun calculateWallSpanAdaptsToMobileLandscapeAndTvWidths() {
        assertEquals(3, PosterWallViewModel.calculateWallSpan(300))
        assertEquals(3, PosterWallViewModel.calculateWallSpan(360))
        assertEquals(6, PosterWallViewModel.calculateWallSpan(720))
        assertEquals(8, PosterWallViewModel.calculateWallSpan(1080))
        assertEquals(8, PosterWallViewModel.calculateWallSpan(1440))
    }

    @Test
    fun posterWallFiltersMapExpectedJellyfinItemTypes() {
        assertEquals(listOf("Movie", "Series", "MusicAlbum"), PosterWallFilter.ALL.includeTypes)
        assertEquals(listOf("Movie"), PosterWallFilter.MOVIES.includeTypes)
        assertEquals(listOf("Series"), PosterWallFilter.SERIES.includeTypes)
        assertEquals(listOf("MusicAlbum"), PosterWallFilter.MUSIC.includeTypes)
    }
}
