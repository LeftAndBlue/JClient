package com.jmgo.jellylite.player.audio

import com.jmgo.jellylite.player.capability.DolbyAudioFormat
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioSpdifTest {

    @Test
    fun mapsFormatsToOrderedUniqueSpdifString() {
        assertEquals("", AudioOutputPolicy.formatSpdif(emptySet()))
        assertEquals("ac3", AudioOutputPolicy.formatSpdif(setOf(DolbyAudioFormat.AC3)))
        assertEquals(
            "ac3,eac3,truehd",
            AudioOutputPolicy.formatSpdif(
                setOf(
                    DolbyAudioFormat.TRUEHD,
                    DolbyAudioFormat.EAC3_JOC,
                    DolbyAudioFormat.EAC3,
                    DolbyAudioFormat.AC3
                )
            )
        )
        assertEquals("eac3", AudioOutputPolicy.formatSpdif(setOf(DolbyAudioFormat.EAC3_JOC)))
    }
}
