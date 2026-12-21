package com.jmgo.jellylite.ui.home

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.UserItemDataDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeResumeReconcilerTest {

    private fun episode(
        id: String,
        seriesId: String = "s1",
        season: Int = 1,
        epNum: Int,
        played: Boolean = false,
        positionTicks: Long = 0L,
        lastPlayedDate: String? = null
    ) = BaseItemDto(
        id = id,
        name = "E$epNum",
        type = "Episode",
        seriesId = seriesId,
        parentIndexNumber = season,
        indexNumber = epNum,
        userData = UserItemDataDto(
            played = played,
            playbackPositionTicks = positionTicks,
            lastPlayedDate = lastPlayedDate
        )
    )

    private fun movie(
        id: String,
        positionTicks: Long = 10_000_000L,
        lastPlayedDate: String? = "2026-12-20T10:00:00Z"
    ) = BaseItemDto(
        id = id,
        name = "Movie $id",
        type = "Movie",
        userData = UserItemDataDto(
            played = false,
            playbackPositionTicks = positionTicks,
            lastPlayedDate = lastPlayedDate
        )
    )

    @Test
    fun replacesStaleEpisode1WithNextUpEpisode7WhenEpisode6FinishedLater() {
        val e1 = episode("e1", epNum = 1, played = false, positionTicks = 300_000_000L, lastPlayedDate = "2026-12-21T13:00:00Z")
        val e6 = episode("e6", epNum = 6, played = true, positionTicks = 0L, lastPlayedDate = "2026-12-21T13:20:00Z")
        val e7 = episode("e7", epNum = 7, played = false, positionTicks = 0L)
        val otherNext = episode("o1", seriesId = "s2", epNum = 2, played = false)

        val result = HomeResumeReconciler.reconcile(
            resumeItems = listOf(e1),
            nextUpItems = listOf(e7, otherNext),
            recentPlayedEpisodes = listOf(e6)
        )

        assertEquals(listOf("e7"), result.resume.map { it.id })
        assertEquals(listOf("o1"), result.nextUp.map { it.id })
    }

    @Test
    fun removesStaleEpisodeWhenSeriesFinishedWithoutNextUp() {
        val e1 = episode("e1", epNum = 1, played = false, positionTicks = 300_000_000L, lastPlayedDate = "2026-12-21T13:00:00Z")
        val e6 = episode("e6", epNum = 6, played = true, positionTicks = 0L, lastPlayedDate = "2026-12-21T13:25:00Z")

        val result = HomeResumeReconciler.reconcile(
            resumeItems = listOf(e1),
            nextUpItems = emptyList(),
            recentPlayedEpisodes = listOf(e6)
        )

        assertTrue(result.resume.isEmpty())
        assertTrue(result.nextUp.isEmpty())
    }

    @Test
    fun keepsEpisode1WhenUserActivelyRewatchedAfterEpisode6() {
        val e1 = episode("e1", epNum = 1, played = false, positionTicks = 500_000_000L, lastPlayedDate = "2026-12-21T13:30:00Z")
        val e6 = episode("e6", epNum = 6, played = true, positionTicks = 0L, lastPlayedDate = "2026-12-21T13:20:00Z")
        val e7 = episode("e7", epNum = 7, played = false)

        val result = HomeResumeReconciler.reconcile(
            resumeItems = listOf(e1),
            nextUpItems = listOf(e7),
            recentPlayedEpisodes = listOf(e6)
        )

        assertEquals(listOf("e1"), result.resume.map { it.id })
        assertEquals(listOf("e7"), result.nextUp.map { it.id })
    }

    @Test
    fun deduplicatesMultipleResumableEpisodesOfSameSeriesKeepingLatest() {
        val e1 = episode("e1", epNum = 1, positionTicks = 100_000_000L, lastPlayedDate = "2026-12-21T12:00:00Z")
        val e4 = episode("e4", epNum = 4, positionTicks = 200_000_000L, lastPlayedDate = "2026-12-21T13:00:00Z")

        val result = HomeResumeReconciler.reconcile(
            resumeItems = listOf(e1, e4),
            nextUpItems = emptyList(),
            recentPlayedEpisodes = emptyList()
        )

        assertEquals(listOf("e4"), result.resume.map { it.id })
    }

    @Test
    fun handlesCrossSeasonJumpToNextSeasonEpisode() {
        val s1e1 = episode("s1e1", season = 1, epNum = 1, positionTicks = 100_000_000L, lastPlayedDate = "2026-12-21T12:00:00Z")
        val s2e3 = episode("s2e3", season = 2, epNum = 3, played = true, lastPlayedDate = "2026-12-21T13:20:00Z")
        val s2e4 = episode("s2e4", season = 2, epNum = 4, played = false)

        val result = HomeResumeReconciler.reconcile(
            resumeItems = listOf(s1e1),
            nextUpItems = listOf(s2e4),
            recentPlayedEpisodes = listOf(s2e3)
        )

        assertEquals(listOf("s2e4"), result.resume.map { it.id })
        assertTrue(result.nextUp.isEmpty())
    }

    @Test
    fun preservesMoviesUntouched() {
        val m1 = movie("m1")
        val e1 = episode("e1", epNum = 1, positionTicks = 100_000_000L, lastPlayedDate = "2026-12-21T12:00:00Z")
        val e6 = episode("e6", epNum = 6, played = true, lastPlayedDate = "2026-12-21T13:20:00Z")
        val e7 = episode("e7", epNum = 7)

        val result = HomeResumeReconciler.reconcile(
            resumeItems = listOf(m1, e1),
            nextUpItems = listOf(e7),
            recentPlayedEpisodes = listOf(e6)
        )

        assertEquals(listOf("m1", "e7"), result.resume.map { it.id })
        assertTrue(result.nextUp.isEmpty())
    }
}
