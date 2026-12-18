package com.jmgo.jellylite.ui.player

import com.jmgo.jellylite.core.network.dto.ChapterInfoDto
import com.jmgo.jellylite.core.network.dto.MediaSegmentDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaSegmentMatcherTest {

    private val segments = listOf(
        MediaSegmentDto(id = "s-recap", type = "Recap", startTicks = 0L, endTicks = 150_000_000L),
        MediaSegmentDto(id = "s-intro", type = "Intro", startTicks = 200_000_000L, endTicks = 900_000_000L),
        MediaSegmentDto(id = "s-unknown", type = "Unknown", startTicks = 1_000_000_000L, endTicks = 1_200_000_000L),
        MediaSegmentDto(id = "s-outro", type = "Outro", startTicks = 2_000_000_000L, endTicks = 2_500_000_000L)
    )

    @Test
    fun activeSkipSegmentMatchesInsideValidRangeOnly() {
        assertNull(PlayerViewModel.findActiveSkipSegment(emptyList(), 250_000_000L))
        assertEquals("s-recap", PlayerViewModel.findActiveSkipSegment(segments, 0L)?.id)
        assertNull(PlayerViewModel.findActiveSkipSegment(segments, 175_000_000L))
        assertEquals("s-intro", PlayerViewModel.findActiveSkipSegment(segments, 500_000_000L)?.id)
        assertNull(PlayerViewModel.findActiveSkipSegment(segments, 900_000_000L))
        assertNull(PlayerViewModel.findActiveSkipSegment(segments, 1_100_000_000L))
        assertEquals("s-outro", PlayerViewModel.findActiveSkipSegment(segments, 2_200_000_000L)?.id)
    }

    @Test
    fun invalidSegmentBoundsAreIgnored() {
        val invalid = listOf(
            MediaSegmentDto(id = "bad1", type = "Intro", startTicks = 500L, endTicks = 500L),
            MediaSegmentDto(id = "bad2", type = "Intro", startTicks = 600L, endTicks = 400L),
            MediaSegmentDto(id = "bad3", type = "Intro", startTicks = null, endTicks = 900L)
        )
        assertNull(PlayerViewModel.findActiveSkipSegment(invalid, 500L))
    }

    @Test
    fun activeChapterIndexMatchesCurrentPlaybackPosition() {
        val chapters = listOf(
            ChapterInfoDto(startPositionTicks = 0L, name = "片头"),
            ChapterInfoDto(startPositionTicks = 300_000_000L, name = "第一幕"),
            ChapterInfoDto(startPositionTicks = 1_200_000_000L, name = "高潮")
        )
        assertEquals(-1, PlayerViewModel.findActiveChapterIndex(emptyList(), 100L))
        assertEquals(0, PlayerViewModel.findActiveChapterIndex(chapters, 100_000_000L))
        assertEquals(1, PlayerViewModel.findActiveChapterIndex(chapters, 300_000_000L))
        assertEquals(1, PlayerViewModel.findActiveChapterIndex(chapters, 900_000_000L))
        assertEquals(2, PlayerViewModel.findActiveChapterIndex(chapters, 1_800_000_000L))
    }
}
