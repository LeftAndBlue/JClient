package com.jmgo.jellylite.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinUrlsTest {

    @Test
    fun normalizeServerUrlHandlesMissingSchemeAndTrailingSlash() {
        assertEquals("http://192.168.1.10:8096", JellyfinUrls.normalizeServerUrl(" 192.168.1.10:8096/ "))
        assertEquals("https://nas.local/jellyfin", JellyfinUrls.normalizeServerUrl("https://nas.local/jellyfin/"))
    }

    @Test
    fun itemsUrlPreservesSubPathAndEncodesGenresWithPipe() {
        val url = JellyfinUrls.items(
            serverUrl = "http://nas.local:8096/jellyfin/",
            userId = "u1",
            query = ItemQuery(
                parentId = "lib1",
                includeItemTypes = listOf("Movie", "Series"),
                genres = listOf("Sci-Fi", "Action"),
                years = listOf(2024, 2025),
                sortBy = "SortName",
                sortOrder = "Ascending",
                startIndex = 40,
                limit = 40
            )
        )
        assertTrue(url.startsWith("http://nas.local:8096/jellyfin/Users/u1/Items?"))
        assertTrue(url.contains("ParentId=lib1"))
        assertTrue(url.contains("IncludeItemTypes=Movie%2CSeries"))
        assertTrue(url.contains("Genres=Sci-Fi%7CAction") || url.contains("Genres=Sci-Fi|Action"))
        assertTrue(url.contains("StartIndex=40"))
        assertTrue(url.contains("Limit=40"))
        assertFalse(url.contains("MinCommunityRating"))
        assertFalse(url.contains("SearchTerm"))
    }

    @Test
    fun videoStreamAndTrickplayUrlsAreBuiltCorrectly() {
        val stream = JellyfinUrls.videoStream("192.168.1.5:8096", "item9", "ms1")
        assertEquals("http://192.168.1.5:8096/Videos/item9/stream?static=true&mediaSourceId=ms1", stream)

        val tile = JellyfinUrls.trickplayTile("http://192.168.1.5:8096/jf", "item9", 320, 2, "ms1")
        assertEquals("http://192.168.1.5:8096/jf/Videos/item9/Trickplay/320/2.jpg?mediaSourceId=ms1", tile)
    }

    @Test
    fun m2FiltersSearchFavoriteAndPlayedUrlsAreBuiltCorrectly() {
        val base = "http://nas.local:8096/jf/"
        assertEquals(
            "http://nas.local:8096/jf/Items/Filters?UserId=u1&ParentId=lib1",
            JellyfinUrls.filters(base, "u1", "lib1")
        )
        val searchUrl = JellyfinUrls.search(base, "u1", "dune", limit = 30)
        assertTrue(searchUrl.startsWith("http://nas.local:8096/jf/Users/u1/Items?"))
        assertTrue(searchUrl.contains("SearchTerm=dune"))
        assertTrue(searchUrl.contains("IncludeItemTypes=Movie%2CSeries%2CAudio%2CMusicAlbum"))
        assertTrue(searchUrl.contains("Limit=30"))
        assertEquals("http://nas.local:8096/jf/UserFavoriteItems/it1", JellyfinUrls.favoriteItem(base, "it1"))
        assertEquals("http://nas.local:8096/jf/UserPlayedItems/it1", JellyfinUrls.playedItem(base, "it1"))
    }
}
