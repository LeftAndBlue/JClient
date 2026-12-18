package com.jmgo.jellylite.core.network

import com.jmgo.jellylite.core.network.dto.PlaybackReport
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackReportJsonTest {

    @Test
    fun encodesDefaultPlayMethodAndOmitsNullFields() {
        val report = PlaybackReport(
            itemId = "item123",
            mediaSourceId = "ms456",
            positionTicks = 150_000_000L,
            isPaused = false
        )
        val encoded = JsonProvider.json.encodeToString(report)
        assertTrue(encoded.contains("\"PlayMethod\":\"DirectPlay\""))
        assertTrue(encoded.contains("\"ItemId\":\"item123\""))
        assertTrue(encoded.contains("\"PositionTicks\":150000000"))
        assertFalse(encoded.contains("LiveStreamId"))
        assertFalse(encoded.contains("PlaySessionId"))
        assertFalse(encoded.contains("CanSeek"))
    }
}
