package com.jmgo.jellylite.player.capability

import com.jmgo.jellylite.core.network.dto.MediaStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DolbyVisionInfoTest {

    @Test
    fun parsesDoviVideoStream() {
        val stream = MediaStream(
            index = 0,
            type = "Video",
            codec = "hevc",
            videoRangeType = "DOVIWithHDR10",
            dvProfile = 8,
            dvLevel = 6,
            rpuPresentFlag = 1,
            elPresentFlag = 0,
            blPresentFlag = 1,
            dvBlSignalCompatibilityId = 1
        )
        val info = DolbyVisionInfo.from(stream)
        assertNotNull(info)
        assertEquals(8, info?.profile)
        assertEquals(6, info?.level)
        assertTrue(info?.rpuPresent == true)
        assertFalse(info?.elPresent == true)
        assertTrue(info?.blPresent == true)
        assertEquals(1, info?.blCompatibilityId)
    }

    @Test
    fun ignoresAudioStreamAndPlainHdr10Video() {
        val audio = MediaStream(type = "Audio", videoRangeType = "DOVI", dvProfile = 5)
        val hdr10 = MediaStream(type = "Video", videoRangeType = "HDR10")
        assertNull(DolbyVisionInfo.from(audio))
        assertNull(DolbyVisionInfo.from(hdr10))
    }
}
