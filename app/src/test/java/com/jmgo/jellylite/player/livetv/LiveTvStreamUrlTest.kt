package com.jmgo.jellylite.player.livetv

import com.jmgo.jellylite.core.network.dto.MediaSourceInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveTvStreamUrlTest {

    @Test
    fun usesDirectPathWhenHttpAndNoLiveStreamId() {
        val source = MediaSourceInfo(
            id = "ms1",
            path = "http://192.168.1.2:8080/live/cctv1.m3u8",
            supportsDirectPlay = true,
            liveStreamId = null
        )
        val url = LiveTvSession.resolveStreamUrl("http://192.168.1.10:8096", "ch1", source)
        assertEquals("http://192.168.1.2:8080/live/cctv1.m3u8", url)
    }

    @Test
    fun fallsBackToJellyfinLiveStreamEndpointWhenLiveStreamIdPresent() {
        val source = MediaSourceInfo(
            id = "ms1",
            path = "http://192.168.1.2:8080/live/cctv1.ts",
            supportsDirectPlay = true,
            liveStreamId = "ls999"
        )
        val url = LiveTvSession.resolveStreamUrl("http://192.168.1.10:8096/jf", "ch1", source)
        assertEquals(
            "http://192.168.1.10:8096/jf/Videos/ch1/stream?static=true&LiveStreamId=ls999&MediaSourceId=ms1",
            url
        )
    }
}
