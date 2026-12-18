package com.jmgo.jellylite.ui.music

import com.jmgo.jellylite.core.network.dto.LyricLine
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricMatcherTest {

    private val timedLyrics = listOf(
        LyricLine(text = "Line 0", start = 10_000_000L), // 1.0s
        LyricLine(text = "Line 1", start = 50_000_000L), // 5.0s
        LyricLine(text = "Line 2", start = 120_000_000L) // 12.0s
    )

    @Test
    fun emptyLyricsReturnsMinusOne() {
        assertEquals(-1, MusicPlayerViewModel.findActiveLyricIndex(emptyList(), 50_000_000L))
    }

    @Test
    fun beforeFirstTimestampReturnsMinusOne() {
        assertEquals(-1, MusicPlayerViewModel.findActiveLyricIndex(timedLyrics, 5_000_000L))
    }

    @Test
    fun exactTimestampMatchesThatLine() {
        assertEquals(0, MusicPlayerViewModel.findActiveLyricIndex(timedLyrics, 10_000_000L))
        assertEquals(1, MusicPlayerViewModel.findActiveLyricIndex(timedLyrics, 50_000_000L))
    }

    @Test
    fun midTrackMatchesLatestStartedLine() {
        assertEquals(1, MusicPlayerViewModel.findActiveLyricIndex(timedLyrics, 95_000_000L))
    }

    @Test
    fun pastLastLineMatchesLastIndex() {
        assertEquals(2, MusicPlayerViewModel.findActiveLyricIndex(timedLyrics, 500_000_000L))
    }

    @Test
    fun untimedLinesAreSkippedCleanly() {
        val untimed = listOf(
            LyricLine(text = "No time A", start = null),
            LyricLine(text = "No time B", start = null)
        )
        assertEquals(-1, MusicPlayerViewModel.findActiveLyricIndex(untimed, 100_000_000L))

        val mixed = listOf(
            LyricLine(text = "Intro", start = 0L),
            LyricLine(text = "Break", start = null),
            LyricLine(text = "Verse", start = 30_000_000L)
        )
        assertEquals(0, MusicPlayerViewModel.findActiveLyricIndex(mixed, 15_000_000L))
        assertEquals(2, MusicPlayerViewModel.findActiveLyricIndex(mixed, 35_000_000L))
    }

    @Test
    fun binarySearchHandlesDuplicateTimestampsByPickingLatestLine() {
        val dup = listOf(
            LyricLine(text = "Line A", start = 10_000_000L),
            LyricLine(text = "Translation A", start = 10_000_000L),
            LyricLine(text = "Line B", start = 30_000_000L)
        )
        assertEquals(1, MusicPlayerViewModel.findActiveLyricIndex(dup, 10_000_000L))
        assertEquals(1, MusicPlayerViewModel.findActiveLyricIndex(dup, 20_000_000L))
        assertEquals(2, MusicPlayerViewModel.findActiveLyricIndex(dup, 30_000_000L))
    }
}
