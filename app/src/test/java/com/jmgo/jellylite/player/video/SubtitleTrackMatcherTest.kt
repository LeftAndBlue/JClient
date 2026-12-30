package com.jmgo.jellylite.player.video

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaStream
import com.jmgo.jellylite.core.settings.SubtitleLanguagePreference
import com.jmgo.jellylite.player.engine.EngineTrack
import com.jmgo.jellylite.player.subtitle.SubtitleTrackMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitleTrackMatcherTest {

    @Test
    fun memoryKeySharesSeriesIdForEpisodesAndUsesItemIdForMovies() {
        val ep1 = BaseItemDto(id = "ep-1", type = "Episode", seriesId = "series-42")
        val ep2 = BaseItemDto(id = "ep-2", type = "Episode", seriesId = "series-42")
        val movie = BaseItemDto(id = "mov-9", type = "Movie")

        assertEquals("series:series-42", SubtitleTrackMatcher.memoryKey(ep1))
        assertEquals(SubtitleTrackMatcher.memoryKey(ep1), SubtitleTrackMatcher.memoryKey(ep2))
        assertEquals("item:mov-9", SubtitleTrackMatcher.memoryKey(movie))
        assertNull(SubtitleTrackMatcher.memoryKey(null))
    }

    @Test
    fun remembersSelectedSubtitleAcrossEpisodesEvenWithDifferentTrackIds() {
        val ep1Tracks = listOf(
            EngineTrack(id = 10000, type = "sub", title = "English", lang = "eng", external = false),
            EngineTrack(id = 20000, type = "sub", title = "繁体中文 (ASS)", lang = "chi", external = false),
            EngineTrack(id = 30000, type = "sub", title = "简日双语 (ASS)", lang = "chi", external = false)
        )
        val pref = SubtitleTrackMatcher.buildPreferenceFromSelection(30000, ep1Tracks, nowMs = 1L)

        val ep2Tracks = listOf(
            EngineTrack(id = 1, type = "sub", title = "English", lang = "eng", external = false),
            EngineTrack(id = 2, type = "sub", title = "繁体中文 (ASS)", lang = "chi", external = false),
            EngineTrack(id = 3, type = "sub", title = "简日双语 (ASS)", lang = "chi", external = false)
        )
        val picked = SubtitleTrackMatcher.selectBestTrack(
            tracks = ep2Tracks,
            savedPreference = pref,
            languagePreference = SubtitleLanguagePreference.OFF
        )
        assertEquals(3, picked)
    }

    @Test
    fun remembersExternalSubtitleAcrossEpisodeNumberFilenames() {
        val ep1Tracks = listOf(
            EngineTrack(id = 1, type = "sub", title = "English", lang = "eng", external = false),
            EngineTrack(id = 2, type = "sub", title = "Show.S01E01.1080p.chs.srt", lang = "chi", external = true)
        )
        val pref = SubtitleTrackMatcher.buildPreferenceFromSelection(2, ep1Tracks, nowMs = 1L)

        val ep2Tracks = listOf(
            EngineTrack(id = 1, type = "sub", title = "English", lang = "eng", external = false),
            EngineTrack(id = 5, type = "sub", title = "Show.S01E02.1080p.chs.srt", lang = "chi", external = true)
        )
        // 外挂字幕尚未在 mpv 加载完成前先等待，不误选内嵌英文字幕
        assertNull(
            SubtitleTrackMatcher.selectBestTrack(
                tracks = listOf(ep2Tracks[0]),
                savedPreference = pref,
                languagePreference = SubtitleLanguagePreference.CHINESE,
                awaitingExternalSubtitles = true
            )
        )
        // 外挂字幕到达后精准选中
        assertEquals(
            5,
            SubtitleTrackMatcher.selectBestTrack(
                tracks = ep2Tracks,
                savedPreference = pref,
                languagePreference = SubtitleLanguagePreference.CHINESE,
                awaitingExternalSubtitles = false
            )
        )
    }

    @Test
    fun remembersExplicitlyDisabledSubtitleAcrossEpisodes() {
        val ep1Tracks = listOf(
            EngineTrack(id = 1, type = "sub", title = "简体中文", lang = "chi", external = false)
        )
        val pref = SubtitleTrackMatcher.buildPreferenceFromSelection(-1, ep1Tracks, nowMs = 1L)

        val picked = SubtitleTrackMatcher.selectBestTrack(
            tracks = ep1Tracks,
            savedPreference = pref,
            languagePreference = SubtitleLanguagePreference.CHINESE
        )
        assertEquals(-1, picked)
    }

    @Test
    fun remembersUntitledSubtitleTrackByIndex() {
        val ep1Tracks = listOf(
            EngineTrack(id = 1, type = "sub", title = null, lang = null, external = false),
            EngineTrack(id = 2, type = "sub", title = null, lang = null, external = false)
        )
        val pref = SubtitleTrackMatcher.buildPreferenceFromSelection(2, ep1Tracks, nowMs = 1L)

        val ep2Tracks = listOf(
            EngineTrack(id = 10, type = "sub", title = null, lang = null, external = false),
            EngineTrack(id = 20, type = "sub", title = null, lang = null, external = false)
        )
        val picked = SubtitleTrackMatcher.selectBestTrack(
            tracks = ep2Tracks,
            savedPreference = pref,
            languagePreference = SubtitleLanguagePreference.FOLLOW_MEDIA
        )
        assertEquals(20, picked)
    }

    @Test
    fun chinesePreferencePicksSimplifiedFullOverForcedAndTraditional() {
        val tracks = listOf(
            EngineTrack(id = 1, type = "sub", title = "English", lang = "eng"),
            EngineTrack(id = 2, type = "sub", title = "简体中文 (Forced / Signs)", lang = "chi"),
            EngineTrack(id = 3, type = "sub", title = "繁體中文", lang = "cht"),
            EngineTrack(id = 4, type = "sub", title = "简体中英双语", lang = "chs")
        )
        val picked = SubtitleTrackMatcher.selectBestTrack(
            tracks = tracks,
            savedPreference = null,
            languagePreference = SubtitleLanguagePreference.CHINESE
        )
        assertEquals(4, picked)
    }

    @Test
    fun followMediaSelectsJellyfinDefaultSubtitleForExoPlayer() {
        val streams = listOf(
            MediaStream(index = 2, type = "Subtitle", language = "eng", displayTitle = "English", isDefault = false),
            MediaStream(index = 3, type = "Subtitle", language = "chi", displayTitle = "简体中文", isDefault = true)
        )
        val tracks = listOf(
            EngineTrack(id = 10000, type = "sub", title = "English", lang = "eng", selected = false),
            EngineTrack(id = 20000, type = "sub", title = "简体中文", lang = "chi", selected = false)
        )
        val picked = SubtitleTrackMatcher.selectBestTrack(
            tracks = tracks,
            savedPreference = null,
            languagePreference = SubtitleLanguagePreference.FOLLOW_MEDIA,
            mediaStreams = streams,
            mediaDefaultStreamIndex = 3
        )
        assertEquals(20000, picked)
    }

    @Test
    fun offPreferenceDisablesSubtitleWhenNoSeriesMemoryExists() {
        val tracks = listOf(
            EngineTrack(id = 1, type = "sub", title = "简体中文", lang = "chi", selected = true)
        )
        val picked = SubtitleTrackMatcher.selectBestTrack(
            tracks = tracks,
            savedPreference = null,
            languagePreference = SubtitleLanguagePreference.OFF
        )
        assertEquals(-1, picked)
    }
}
