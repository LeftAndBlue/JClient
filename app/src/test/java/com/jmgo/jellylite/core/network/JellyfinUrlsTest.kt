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
}
