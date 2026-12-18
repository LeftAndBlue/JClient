package com.jmgo.jellylite.core.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekStepAndBitrateTest {

    @Test
    fun seekStepOptionParsesAndCyclesCleanly() {
        assertEquals(SeekStepOption.SEC_15, SeekStepOption.fromNameOrDefault(null))
        assertEquals(SeekStepOption.SEC_15, SeekStepOption.fromNameOrDefault("BAD"))
        assertEquals(SeekStepOption.SEC_30, SeekStepOption.fromNameOrDefault("SEC_30"))

        assertEquals(SeekStepOption.SEC_10, SeekStepOption.SEC_5.next(1))
        assertEquals(SeekStepOption.SEC_15, SeekStepOption.SEC_10.next(1))
        assertEquals(SeekStepOption.SEC_30, SeekStepOption.SEC_15.next(1))
        assertEquals(SeekStepOption.SEC_60, SeekStepOption.SEC_30.next(1))
        assertEquals(SeekStepOption.SEC_5, SeekStepOption.SEC_60.next(1))
        assertEquals(SeekStepOption.SEC_60, SeekStepOption.SEC_5.next(-1))
    }

    @Test
    fun videoBitrateOptionFiltersAboveSourceBitrate() {
        assertTrue(VideoBitrateOption.ORIGINAL.isDirectPlay)
        assertFalse(VideoBitrateOption.MBPS_8.isDirectPlay)
        assertEquals(VideoBitrateOption.ORIGINAL, VideoBitrateOption.fromNameOrDefault(null))
        assertEquals(VideoBitrateOption.MBPS_4, VideoBitrateOption.fromNameOrDefault("MBPS_4"))

        // 片源码率未知时返回全部档位
        assertEquals(VideoBitrateOption.entries, VideoBitrateOption.availableOptions(null))

        // 6 Mbps 片源仅保留原画与低于 6 Mbps 的 4M / 2M / 1.5M
        assertEquals(
            listOf(
                VideoBitrateOption.ORIGINAL,
                VideoBitrateOption.MBPS_4,
                VideoBitrateOption.MBPS_2,
                VideoBitrateOption.MBPS_1_5
            ),
            VideoBitrateOption.availableOptions(6_000_000)
        )

        assertEquals("原画 (直放)", VideoBitrateOption.formatOriginalLabel(null))
        assertEquals("原画 (48.2 Mbps)", VideoBitrateOption.formatOriginalLabel(48_200_000))
        assertEquals("原画 (850 Kbps)", VideoBitrateOption.formatOriginalLabel(850_000))
    }
}
