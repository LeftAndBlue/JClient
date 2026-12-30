package com.jmgo.jellylite.ui.posterwall

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PosterWallLogicTest {

    @Test
    fun calculateWallSpanAdaptsToLandscapeGridWidths() {
        assertEquals(2, PosterWallViewModel.calculateWallSpan(300))
        assertEquals(2, PosterWallViewModel.calculateWallSpan(360))
        assertEquals(2, PosterWallViewModel.calculateWallSpan(720))
        assertEquals(3, PosterWallViewModel.calculateWallSpan(960))
        assertEquals(4, PosterWallViewModel.calculateWallSpan(1080))
        assertEquals(5, PosterWallViewModel.calculateWallSpan(1440))
    }

    @Test
    fun posterWallFiltersMapExpectedJellyfinItemTypes() {
        assertEquals(listOf("Movie", "Series", "MusicAlbum"), PosterWallFilter.ALL.includeTypes)
        assertEquals(listOf("Movie"), PosterWallFilter.MOVIES.includeTypes)
        assertEquals(listOf("Series"), PosterWallFilter.SERIES.includeTypes)
        assertEquals(listOf("MusicAlbum"), PosterWallFilter.MUSIC.includeTypes)
    }

    @Test
    fun resolveWallImageUrlPrefersLandscapeForVideoAndPrimaryForMusicAlbum() {
        val server = "http://nas.local:8096"
        val movie = BaseItemDto(
            id = "m1",
            type = "Movie",
            imageTags = mapOf("Primary" to "pTag", "Thumb" to "tTag"),
            backdropImageTags = listOf("bTag")
        )
        val movieUrl = PosterWallViewModel.resolveWallImageUrl(server, movie)!!
        assertTrue(movieUrl.contains("/Items/m1/Images/Thumb?fillWidth=560"))

        val movieBackdropOnly = BaseItemDto(
            id = "m2",
            type = "Movie",
            imageTags = mapOf("Primary" to "pTag"),
            backdropImageTags = listOf("bTag")
        )
        val bdUrl = PosterWallViewModel.resolveWallImageUrl(server, movieBackdropOnly)!!
        assertTrue(bdUrl.contains("/Items/m2/Images/Backdrop/0?fillWidth=560"))

        val album = BaseItemDto(
            id = "a1",
            type = "MusicAlbum",
            imageTags = mapOf("Primary" to "albumTag", "Thumb" to "tTag")
        )
        val albumUrl = PosterWallViewModel.resolveWallImageUrl(server, album)!!
        assertTrue(albumUrl.contains("/Items/a1/Images/Primary?fillWidth=400"))
    }
}
