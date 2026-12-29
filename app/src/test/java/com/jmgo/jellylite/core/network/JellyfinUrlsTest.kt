package com.jmgo.jellylite.core.network

import com.jmgo.jellylite.core.image.ImageUrlBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinUrlsTest {

    @Test
    fun normalizeServerUrlHandlesMissingSchemeAndTrailingSlash() {
        assertEquals("http://192.168.1.10:8096", JellyfinUrls.normalizeServerUrl(" 192.168.1.10:8096/ "))
        assertEquals("https://nas.local/jellyfin", JellyfinUrls.normalizeServerUrl("https://nas.local/jellyfin/"))
        assertEquals("http://192.168.1.10:8096", JellyfinUrls.normalizeServerUrl("192.168.1.10：8096/"))
    }

    @Test
    fun splitComposeAndAlternateSchemeUrlsWorkCorrectly() {
        assertEquals("https://" to "nas.local:8920", JellyfinUrls.splitServerUrl("https://nas.local:8920/"))
        assertEquals("http://" to "192.168.1.10:8096", JellyfinUrls.splitServerUrl("http://192.168.1.10:8096"))
        assertEquals("http://" to "192.168.1.10:8096", JellyfinUrls.splitServerUrl("192.168.1.10：8096/"))

        assertEquals("http://192.168.1.10:8096", JellyfinUrls.composeServerUrl("http://", "192.168.1.10:8096"))
        assertEquals("https://nas.local:8920", JellyfinUrls.composeServerUrl("https://", "nas.local:8920/"))
        assertEquals(
            "https://nas.local:8920",
            JellyfinUrls.composeServerUrl("http://", "https://nas.local:8920/")
        )
        assertEquals("http://192.168.1.10:8096", JellyfinUrls.composeServerUrl("http://", "192.168.1.10：8096"))

        assertEquals("https://192.168.1.10:8096", JellyfinUrls.alternateSchemeUrl("http://192.168.1.10:8096"))
        assertEquals("http://nas.local:8920", JellyfinUrls.alternateSchemeUrl("https://nas.local:8920"))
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
    fun resumeAndNextUpUrlsSupportOptionalSeriesFilters() {
        val base = "http://nas.local:8096/jf/"
        val resumeAll = JellyfinUrls.resume(base, "u1", limit = 14)
        assertTrue(resumeAll.startsWith("http://nas.local:8096/jf/Users/u1/Items/Resume?"))
        assertTrue(resumeAll.contains("Limit=14"))
        assertTrue(resumeAll.contains("MediaTypes=Video"))
        assertFalse(resumeAll.contains("ParentId="))

        val resumeSeries = JellyfinUrls.resume(base, "u1", limit = 1, parentId = "series1")
        assertTrue(resumeSeries.contains("Limit=1"))
        assertTrue(resumeSeries.contains("ParentId=series1"))

        val nextUpAll = JellyfinUrls.nextUp(base, "u1", limit = 14)
        assertTrue(nextUpAll.startsWith("http://nas.local:8096/jf/Shows/NextUp?"))
        assertTrue(nextUpAll.contains("UserId=u1"))
        assertTrue(nextUpAll.contains("Limit=14"))
        assertFalse(nextUpAll.contains("SeriesId="))

        val nextUpSeries = JellyfinUrls.nextUp(base, "u1", limit = 1, seriesId = "series1")
        assertTrue(nextUpSeries.contains("Limit=1"))
        assertTrue(nextUpSeries.contains("SeriesId=series1"))
        assertFalse(nextUpSeries.contains("EnableResumable="))

        val nextUpNoResumable = JellyfinUrls.nextUp(base, "u1", limit = 14, enableResumable = false)
        assertTrue(nextUpNoResumable.contains("EnableResumable=false"))
    }

    @Test
    fun latestItemsAndThumbImageUrlsAreBuiltCorrectly() {
        val base = "http://nas.local:8096/jf/"
        val latest = JellyfinUrls.latestItems(base, "u1", parentId = "libMovies", limit = 16)
        assertTrue(latest.startsWith("http://nas.local:8096/jf/Users/u1/Items/Latest?"))
        assertTrue(latest.contains("ParentId=libMovies"))
        assertTrue(latest.contains("Limit=16"))
        assertTrue(latest.contains("Fields=PrimaryImageAspectRatio"))

        val latestAll = JellyfinUrls.latestItems(base, "u1", parentId = null, limit = 10)
        assertFalse(latestAll.contains("ParentId="))

        val thumb = ImageUrlBuilder.thumb(base, "it1", tag = "t123", fillWidth = 560, quality = 78)
        assertEquals(
            "http://nas.local:8096/jf/Items/it1/Images/Thumb?fillWidth=560&quality=78&format=WebP&tag=t123",
            thumb
        )
    }

    @Test
    fun videoStreamAndTrickplayUrlsAreBuiltCorrectly() {
        val stream = JellyfinUrls.videoStream("192.168.1.5:8096", "item9", "ms1")
        assertEquals("http://192.168.1.5:8096/Videos/item9/stream?static=true&mediaSourceId=ms1", stream)

        val tile = JellyfinUrls.trickplayTile("http://192.168.1.5:8096/jf", "item9", 320, 2, "ms1")
        assertEquals("http://192.168.1.5:8096/jf/Videos/item9/Trickplay/320/2.jpg?mediaSourceId=ms1", tile)

        val hls = JellyfinUrls.videoTranscodeHls(
            serverUrl = "http://192.168.1.5:8096/jf/",
            itemId = "item9",
            mediaSourceId = "ms1",
            maxBitrateBps = 4_000_000,
            playSessionId = "ps1",
            deviceId = "dev1",
            audioStreamIndex = 1,
            maxWidth = 1920,
            maxHeight = 1080,
            subtitleStreamIndex = 3,
            subtitleMethod = "Encode"
        )
        assertTrue(hls.startsWith("http://192.168.1.5:8096/jf/Videos/item9/master.m3u8?"))
        assertTrue(hls.contains("mediaSourceId=ms1"))
        assertTrue(hls.contains("videoBitrate=3808000"))
        assertTrue(hls.contains("audioBitrate=192000"))
        assertTrue(hls.contains("playSessionId=ps1"))
        assertTrue(hls.contains("deviceId=dev1"))
        assertTrue(hls.contains("audioStreamIndex=1"))
        assertTrue(hls.contains("maxWidth=1920"))
        assertTrue(hls.contains("maxHeight=1080"))
        assertTrue(hls.contains("h264-level=41"))
        assertTrue(hls.contains("maxVideoBitDepth=8"))
        assertTrue(hls.contains("breakOnNonKeyFrames=false"))
        assertTrue(hls.contains("subtitleStreamIndex=3"))
        assertTrue(hls.contains("subtitleMethod=Encode"))

        val activeEnc = JellyfinUrls.activeEncodings("http://192.168.1.5:8096/jf/", "dev1", "ps1")
        assertEquals(
            "http://192.168.1.5:8096/jf/Videos/ActiveEncodings?deviceId=dev1&playSessionId=ps1",
            activeEnc
        )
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

    @Test
    fun m3MusicAndLiveTvUrlsAreBuiltCorrectly() {
        val base = "http://nas.local:8096/jf"
        val tracks = JellyfinUrls.albumTracks(base, "u1", "alb1")
        assertTrue(tracks.contains("ParentId=alb1"))
        assertTrue(tracks.contains("SortBy=ParentIndexNumber%2CIndexNumber"))
        assertEquals("http://nas.local:8096/jf/Audio/song1/stream?static=true", JellyfinUrls.audioStream(base, "song1"))
        assertEquals("http://nas.local:8096/jf/Audio/song1/Lyrics", JellyfinUrls.lyrics(base, "song1"))

        val channels = JellyfinUrls.liveTvChannels(base, "u1")
        assertTrue(channels.contains("LiveTv/Channels"))
        assertTrue(channels.contains("AddCurrentProgram=true"))

        val programs = JellyfinUrls.liveTvPrograms(
            base,
            "u1",
            listOf("c1", "c2"),
            "2026-12-18T00:00:00Z",
            "2026-12-18T06:00:00Z"
        )
        assertTrue(programs.contains("ChannelIds=c1%2Cc2"))
        assertTrue(programs.contains("MinStartDate=2026-12-18T00%3A00%3A00Z"))
        assertEquals(
            "http://nas.local:8096/jf/LiveStreams/Close?liveStreamId=ls77",
            JellyfinUrls.closeLiveStream(base, "ls77")
        )
    }

    @Test
    fun isSameOriginMatchesSchemeHostAndPortOnly() {
        val server = "http://192.168.1.10:8096/jellyfin"
        assertTrue(JellyfinUrls.isSameOrigin("http://192.168.1.10:8096/Videos/1/stream", server))
        assertTrue(JellyfinUrls.isSameOrigin("HTTP://192.168.1.10:8096/jellyfin/Items/1", server))
        assertFalse(JellyfinUrls.isSameOrigin("http://192.168.1.10:8080/live/ch1.m3u8", server))
        assertFalse(JellyfinUrls.isSameOrigin("https://192.168.1.10:8096/Videos/1/stream", server))
        assertFalse(JellyfinUrls.isSameOrigin("http://iptv.example.com/live.m3u8", server))
    }

    @Test
    fun resolveServerRelativeUrlDeduplicatesReverseProxySubpath() {
        val subServer = "http://nas.local:8096/jellyfin/"
        assertEquals(
            "http://nas.local:8096/jellyfin/Videos/it1/ms1/Subtitles/2/Stream.ass",
            JellyfinUrls.resolveServerRelativeUrl(
                subServer,
                "/jellyfin/Videos/it1/ms1/Subtitles/2/Stream.ass"
            )
        )
        assertEquals(
            "http://nas.local:8096/jellyfin/Videos/it1/ms1/Subtitles/2/Stream.srt",
            JellyfinUrls.resolveServerRelativeUrl(
                subServer,
                "/Videos/it1/ms1/Subtitles/2/Stream.srt"
            )
        )
        assertEquals(
            "https://cdn.example.com/sub.vtt",
            JellyfinUrls.resolveServerRelativeUrl(subServer, "https://cdn.example.com/sub.vtt")
        )
    }

    @Test
    fun segmentsSimilarChaptersAndPersonFilterUrlsAreBuiltCorrectly() {
        val base = "http://nas.local:8096/jf"
        val detail = JellyfinUrls.itemDetail(base, "u1", "mov1")
        assertTrue(detail.contains("Chapters"))

        val similar = JellyfinUrls.similarItems(base, "mov1", "u1", limit = 12)
        assertEquals("http://nas.local:8096/jf/Items/mov1/Similar?UserId=u1&Limit=12&Fields=PrimaryImageAspectRatio", similar)

        val seg = JellyfinUrls.mediaSegments(base, "ep1")
        assertEquals("http://nas.local:8096/jf/MediaSegments/ep1", seg)

        val personItems = JellyfinUrls.items(
            base,
            "u1",
            ItemQuery(personIds = listOf("person-1"), includeItemTypes = listOf("Movie", "Series"))
        )
        assertTrue(personItems.contains("PersonIds=person-1"))

        assertEquals("http://nas.local:8096/jf/Users/u1", JellyfinUrls.user(base, "u1"))
        assertEquals(
            "http://nas.local:8096/jf/Users/u1/Images/Primary?fillWidth=120&quality=80&format=WebP&tag=t1",
            ImageUrlBuilder.userAvatar("http://nas.local:8096/jf/", "u1", "t1")
        )
    }
}
