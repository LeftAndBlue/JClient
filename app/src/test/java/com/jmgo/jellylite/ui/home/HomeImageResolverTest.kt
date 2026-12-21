package com.jmgo.jellylite.ui.home

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeImageResolverTest {

    private val server = "http://nas.local:8096"

    @Test
    fun landscapeImageFollowsThumbThenParentThenSeriesThenBackdropThenPrimaryPriority() {
        val ownThumb = BaseItemDto(
            id = "ep1",
            type = "Episode",
            seriesId = "s1",
            seriesThumbImageTag = "sThumb",
            parentThumbItemId = "p1",
            parentThumbImageTag = "pThumb",
            imageTags = mapOf("Thumb" to "ownThumb", "Primary" to "ownPrimary"),
            backdropImageTags = listOf("ownBd")
        )
        assertTrue(
            HomeImageResolver.resolveLandscapeImageUrl(server, ownThumb)!!
                .contains("/Items/ep1/Images/Thumb?fillWidth=560")
        )

        val parentThumb = ownThumb.copy(imageTags = mapOf("Primary" to "ownPrimary"))
        assertTrue(
            HomeImageResolver.resolveLandscapeImageUrl(server, parentThumb)!!
                .contains("/Items/p1/Images/Thumb?fillWidth=560")
        )

        val seriesThumb = parentThumb.copy(parentThumbItemId = null, parentThumbImageTag = null)
        assertTrue(
            HomeImageResolver.resolveLandscapeImageUrl(server, seriesThumb)!!
                .contains("/Items/s1/Images/Thumb?fillWidth=560")
        )

        val ownBackdrop = seriesThumb.copy(seriesThumbImageTag = null)
        assertTrue(
            HomeImageResolver.resolveLandscapeImageUrl(server, ownBackdrop)!!
                .contains("/Items/ep1/Images/Backdrop/0?fillWidth=560")
        )

        val parentBackdrop = ownBackdrop.copy(
            backdropImageTags = null,
            parentBackdropItemId = "pBdItem",
            parentBackdropImageTags = listOf("pBdTag")
        )
        assertTrue(
            HomeImageResolver.resolveLandscapeImageUrl(server, parentBackdrop)!!
                .contains("/Items/pBdItem/Images/Backdrop/0?fillWidth=560")
        )

        val episodePrimary = parentBackdrop.copy(parentBackdropImageTags = null)
        assertTrue(
            HomeImageResolver.resolveLandscapeImageUrl(server, episodePrimary)!!
                .contains("/Items/ep1/Images/Primary?fillWidth=560")
        )

        val fallbackSeriesPrimary = episodePrimary.copy(
            imageTags = null,
            seriesPrimaryImageTag = "sPri"
        )
        assertTrue(
            HomeImageResolver.resolveLandscapeImageUrl(server, fallbackSeriesPrimary)!!
                .contains("/Items/s1/Images/Primary?fillWidth=420")
        )
    }

    @Test
    fun ambientBackdropPicksFirstOwnOrParentBackdrop() {
        val noBackdrop = BaseItemDto(id = "i1", type = "Movie")
        val parentOnly = BaseItemDto(
            id = "ep2",
            type = "Episode",
            seriesId = "series2",
            parentBackdropImageTags = listOf("pTag")
        )
        val url = HomeImageResolver.resolveAmbientBackdropUrl(server, listOf(noBackdrop, parentOnly))
        assertEquals(
            "http://nas.local:8096/Items/series2/Images/Backdrop/0?fillWidth=1280&quality=55&format=WebP&tag=pTag",
            url
        )
        assertNull(HomeImageResolver.resolveAmbientBackdropUrl(server, listOf(noBackdrop)))
    }

    @Test
    fun homeShelfLibraryFilterExcludesNonPosterCollections() {
        assertTrue(HomeImageResolver.isHomeShelfLibrary(BaseItemDto(id = "1", collectionType = "movies")))
        assertTrue(HomeImageResolver.isHomeShelfLibrary(BaseItemDto(id = "2", collectionType = "tvshows")))
        assertTrue(HomeImageResolver.isHomeShelfLibrary(BaseItemDto(id = "3", collectionType = "music")))
        assertTrue(HomeImageResolver.isHomeShelfLibrary(BaseItemDto(id = "4", collectionType = null)))
        assertFalse(HomeImageResolver.isHomeShelfLibrary(BaseItemDto(id = "5", collectionType = "livetv")))
        assertFalse(HomeImageResolver.isHomeShelfLibrary(BaseItemDto(id = "6", collectionType = "playlists")))
        assertFalse(HomeImageResolver.isHomeShelfLibrary(BaseItemDto(id = "7", collectionType = "books")))
        assertFalse(HomeImageResolver.isHomeShelfLibrary(BaseItemDto(id = "8", collectionType = "folders")))
    }
}
