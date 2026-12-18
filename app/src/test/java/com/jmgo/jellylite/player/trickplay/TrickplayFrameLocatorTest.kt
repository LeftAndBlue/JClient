package com.jmgo.jellylite.player.trickplay

import com.jmgo.jellylite.core.network.dto.TrickplayInfoDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TrickplayFrameLocatorTest {

    private val info = TrickplayInfoDto(
        width = 320,
        height = 180,
        tileWidth = 10,
        tileHeight = 10,
        thumbnailCount = 150,
        interval = 10_000
    )

    @Test
    fun locatesZeroPositionAtTileZeroOrigin() {
        val frame = TrickplayFrameLocator.locate(info, 0L)
        assertNotNull(frame)
        assertEquals(0, frame?.tileIndex)
        assertEquals(0, frame?.cropX)
        assertEquals(0, frame?.cropY)
        assertEquals(320, frame?.width)
        assertEquals(180, frame?.height)
    }

    @Test
    fun locatesCrossTilePositionCorrectly() {
        // 1015s = 1015000ms -> n = 101 -> tileIndex = 1, inTile = 1 -> col = 1, row = 0
        val frame = TrickplayFrameLocator.locate(info, 1_015_000L)
        assertNotNull(frame)
        assertEquals(1, frame?.tileIndex)
        assertEquals(320, frame?.cropX)
        assertEquals(0, frame?.cropY)
    }

    @Test
    fun clampsFrameIndexToThumbnailCountMinusOne() {
        // 超出总帧数时应截断至 149 (tileIndex=1, inTile=49 -> col=9, row=4)
        val frame = TrickplayFrameLocator.locate(info, 9_999_000L)
        assertNotNull(frame)
        assertEquals(1, frame?.tileIndex)
        assertEquals(9 * 320, frame?.cropX)
        assertEquals(4 * 180, frame?.cropY)
    }

    @Test
    fun returnsNullOnInvalidMetadata() {
        assertNull(TrickplayFrameLocator.locate(info.copy(interval = 0), 10_000L))
        assertNull(TrickplayFrameLocator.locate(info.copy(width = null), 10_000L))
        assertNull(TrickplayFrameLocator.locate(info.copy(tileWidth = -1), 10_000L))
    }
}
