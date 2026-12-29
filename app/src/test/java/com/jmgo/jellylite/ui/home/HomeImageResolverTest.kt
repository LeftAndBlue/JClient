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
        assertTrue(HomeImageResolver.isHomeShelfLibrary(BaseItemDto(id = "4", name = "纪录片", collectionType = null)))
        assertFalse(HomeImageResolver.isHomeShelfLibrary(BaseItemDto(id = "5", collectionType = "livetv")))
        assertFalse(HomeImageResolver.isHomeShelfLibrary(BaseItemDto(id = "6", collectionType = "playlists")))
        assertFalse(HomeImageResolver.isHomeShelfLibrary(BaseItemDto(id = "7", collectionType = "books")))
        assertFalse(HomeImageResolver.isHomeShelfLibrary(BaseItemDto(id = "8", collectionType = "folders")))
        assertFalse(HomeImageResolver.isHomeShelfLibrary(BaseItemDto(id = "9", name = "合集", collectionType = "boxsets")))
        assertFalse(HomeImageResolver.isHomeShelfLibrary(BaseItemDto(id = "10", name = "合集", collectionType = null)))
        assertFalse(HomeImageResolver.isHomeShelfLibrary(BaseItemDto(id = "11", name = "Collections", collectionType = null)))
        assertFalse(HomeImageResolver.isHomeShelfLibrary(BaseItemDto(id = "12", type = "BoxSet", collectionType = null)))
    }

    @Test
    fun logoUrlPrefersOwnLogoThenParentLogoWithSeriesFallback() {
        val ownLogo = BaseItemDto(
            id = "m1",
            type = "Movie",
            imageTags = mapOf("Logo" to "logoTag1"),
            parentLogoItemId = "p1",
            parentLogoImageTag = "pLogo"
        )
        assertEquals(
            "http://nas.local:8096/Items/m1/Images/Logo?maxWidth=640&maxHeight=180&quality=85&format=WebP&tag=logoTag1",
            HomeImageResolver.resolveLogoUrl(server, ownLogo)
        )

        val epParentLogo = BaseItemDto(
            id = "ep1",
            type = "Episode",
            seriesId = "s1",
            parentLogoImageTag = "seriesLogo"
        )
        assertEquals(
            "http://nas.local:8096/Items/s1/Images/Logo?maxWidth=640&maxHeight=180&quality=85&format=WebP&tag=seriesLogo",
            HomeImageResolver.resolveLogoUrl(server, epParentLogo)
        )

        assertNull(HomeImageResolver.resolveLogoUrl(server, BaseItemDto(id = "m2", type = "Movie")))
    }

    @Test
    fun heroCandidatePrioritizesResumeWithWideArtworkAndSkipsMusic() {
        val album = BaseItemDto(
            id = "a1",
            type = "MusicAlbum",
            backdropImageTags = listOf("aBd")
        )
        val resumeWithoutWide = BaseItemDto(
            id = "m1",
            type = "Movie",
            imageTags = mapOf("Primary" to "p1")
        )
        val topMovieWithBackdrop = BaseItemDto(
            id = "m2",
            type = "Movie",
            backdropImageTags = listOf("bd2")
        )
        val picked = HomeImageResolver.pickHeroCandidate(
            resume = listOf(album, resumeWithoutWide),
            nextUp = emptyList(),
            topRated = listOf(topMovieWithBackdrop),
            latest = emptyList()
        )
        assertEquals("m2", picked?.first?.id)
        assertEquals(HeroSource.FEATURED, picked?.second)

        val fallback = HomeImageResolver.pickHeroCandidate(
            resume = listOf(album, resumeWithoutWide),
            nextUp = emptyList(),
            topRated = emptyList(),
            latest = emptyList()
        )
        assertEquals("m1", fallback?.first?.id)
        assertEquals(HeroSource.RESUME, fallback?.second)
    }
}
