package com.jmgo.jellylite.ui.detail

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.UserItemDataDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DetailEpisodeLocatorTest {

    private fun season(
        id: String,
        indexNumber: Int?,
        played: Boolean? = null
    ) = BaseItemDto(
        id = id,
        type = "Season",
        indexNumber = indexNumber,
        userData = if (played != null) UserItemDataDto(played = played) else null
    )

    private fun episode(
        id: String,
        indexNumber: Int?,
        seasonId: String? = null,
        parentIndexNumber: Int? = null,
        played: Boolean? = null,
        positionTicks: Long? = null,
        lastPlayedDate: String? = null
    ) = BaseItemDto(
        id = id,
        type = "Episode",
        indexNumber = indexNumber,
        seasonId = seasonId,
        parentIndexNumber = parentIndexNumber,
        userData = UserItemDataDto(
            played = played,
            playbackPositionTicks = positionTicks,
            lastPlayedDate = lastPlayedDate
        )
    )

    @Test
    fun selectInitialSeasonReturnsNullWhenEmpty() {
        assertNull(DetailEpisodeLocator.selectInitialSeason(emptyList(), null))
    }

    @Test
    fun selectInitialSeasonMatchesAnchorBySeasonIdFirst() {
        val seasons = listOf(
            season("s0", indexNumber = 0, played = false),
            season("s1", indexNumber = 1, played = false),
            season("s2", indexNumber = 2, played = false)
        )
        val anchor = episode("e5", indexNumber = 5, seasonId = "s2", parentIndexNumber = 1)
        assertEquals("s2", DetailEpisodeLocator.selectInitialSeason(seasons, anchor)?.id)
    }

    @Test
    fun selectInitialSeasonFallsBackToParentIndexNumber() {
        val seasons = listOf(
            season("s0", indexNumber = 0, played = false),
            season("s1", indexNumber = 1, played = true),
            season("s2", indexNumber = 2, played = false)
        )
        val anchor = episode("e1", indexNumber = 1, seasonId = "missing", parentIndexNumber = 2)
        assertEquals("s2", DetailEpisodeLocator.selectInitialSeason(seasons, anchor)?.id)
    }

    @Test
    fun selectInitialSeasonSkipsSpecialsWhenNoAnchor() {
        val seasons = listOf(
            season("s0", indexNumber = 0, played = false),
            season("s1", indexNumber = 1, played = true),
            season("s2", indexNumber = 2, played = false)
        )
        assertEquals("s2", DetailEpisodeLocator.selectInitialSeason(seasons, null)?.id)
    }

    @Test
    fun selectInitialSeasonReturnsFirstRegularWhenAllPlayed() {
        val seasons = listOf(
            season("s0", indexNumber = 0, played = false),
            season("s1", indexNumber = 1, played = true),
            season("s2", indexNumber = 2, played = true)
        )
        assertEquals("s1", DetailEpisodeLocator.selectInitialSeason(seasons, null)?.id)
    }

    @Test
    fun selectInitialSeasonFallsBackToSpecialsWhenOnlySpecialsExist() {
        val seasons = listOf(season("s0", indexNumber = 0, played = false))
        assertEquals("s0", DetailEpisodeLocator.selectInitialSeason(seasons, null)?.id)
    }

    @Test
    fun selectTargetEpisodePrefersAnchorWhenPresent() {
        val eps = listOf(
            episode("e1", 1, played = false, positionTicks = 1000L),
            episode("e2", 2, played = false, positionTicks = 500L),
            episode("e3", 3, played = false)
        )
        assertEquals("e3", DetailEpisodeLocator.selectTargetEpisode(eps, anchorEpisodeId = "e3")?.id)
    }

    @Test
    fun selectTargetEpisodePrefersResumingOverEarlierUnplayed() {
        val eps = listOf(
            episode("e1", 1, played = false),
            episode("e2", 2, played = false),
            episode("e3", 3, played = false, positionTicks = 30_000_000_000L)
        )
        assertEquals("e3", DetailEpisodeLocator.selectTargetEpisode(eps)?.id)
    }

    @Test
    fun selectTargetEpisodePicksLatestResumingByLastPlayedDate() {
        val eps = listOf(
            episode("e2", 2, played = false, positionTicks = 10_000_000L, lastPlayedDate = "2026-12-01T10:00:00Z"),
            episode("e4", 4, played = false, positionTicks = 20_000_000L, lastPlayedDate = "2026-12-10T10:00:00Z"),
            episode("e5", 5, played = false, positionTicks = 15_000_000L, lastPlayedDate = "2026-12-05T10:00:00Z")
        )
        assertEquals("e4", DetailEpisodeLocator.selectTargetEpisode(eps)?.id)
    }

    @Test
    fun selectTargetEpisodeAdvancesPastLatestPlayedEpisode() {
        val eps = listOf(
            episode("e1", 1, played = false),
            episode("e2", 2, played = true, lastPlayedDate = "2026-12-01T10:00:00Z"),
            episode("e3", 3, played = true, lastPlayedDate = "2026-12-05T10:00:00Z"),
            episode("e4", 4, played = false)
        )
        assertEquals("e4", DetailEpisodeLocator.selectTargetEpisode(eps)?.id)
    }

    @Test
    fun selectTargetEpisodeFallsBackToFirstUnplayedThenFirstEpisode() {
        val mixed = listOf(
            episode("e1", 1, played = true, lastPlayedDate = "2026-12-05T10:00:00Z"),
            episode("e2", 2, played = false),
            episode("e3", 3, played = true, lastPlayedDate = "2026-12-10T10:00:00Z")
        )
        assertEquals("e2", DetailEpisodeLocator.selectTargetEpisode(mixed)?.id)

        val allPlayed = listOf(
            episode("e1", 1, played = true),
            episode("e2", 2, played = true)
        )
        assertEquals("e1", DetailEpisodeLocator.selectTargetEpisode(allPlayed)?.id)
    }

    @Test
    fun selectSeriesAnchorIgnoresStaleResumeWhenLaterEpisodeWasPlayed() {
        val e1Resume = episode("e1", 1, played = false, positionTicks = 200_000_000L, lastPlayedDate = "2026-12-21T13:00:00Z")
        val e6Played = episode("e6", 6, played = true, lastPlayedDate = "2026-12-21T13:20:00Z")
        val e7NextUp = episode("e7", 7, played = false)

        assertEquals(
            "e7",
            DetailEpisodeLocator.selectSeriesAnchor(e1Resume, e7NextUp, e6Played)?.id
        )
    }

    @Test
    fun selectSeriesAnchorKeepsResumeWhenUserActivelyRewatchedAfterEpisode6() {
        val e1Resume = episode("e1", 1, played = false, positionTicks = 400_000_000L, lastPlayedDate = "2026-12-21T13:30:00Z")
        val e6Played = episode("e6", 6, played = true, lastPlayedDate = "2026-12-21T13:20:00Z")
        val e7NextUp = episode("e7", 7, played = false)

        assertEquals(
            "e1",
            DetailEpisodeLocator.selectSeriesAnchor(e1Resume, e7NextUp, e6Played)?.id
        )
    }

    @Test
    fun selectTargetEpisodeAdvancesPastEpisode6EvenWhenEpisode1HasStaleResume() {
        val eps = listOf(
            episode("e1", 1, played = false, positionTicks = 200_000_000L, lastPlayedDate = "2026-12-21T13:00:00Z"),
            episode("e2", 2, played = false),
            episode("e6", 6, played = true, lastPlayedDate = "2026-12-21T13:20:00Z"),
            episode("e7", 7, played = false)
        )
        assertEquals("e7", DetailEpisodeLocator.selectTargetEpisode(eps)?.id)
    }
}
