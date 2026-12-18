package com.jmgo.jellylite.player.music

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class MusicQueueTest {

    private fun tracks(count: Int): List<BaseItemDto> =
        (1..count).map { BaseItemDto(id = "t$it", name = "Track $it") }

    @Test
    fun sequentialNextAndPrevRespectRepeatModeAllAndOff() {
        val q = MusicQueue()
        q.replace(tracks(3), startIndex = 0)
        assertEquals("t1", q.current()?.id)

        // RepeatMode.ALL 默认开启，末尾回绕到首曲
        assertEquals("t2", q.next()?.id)
        assertEquals("t3", q.next()?.id)
        assertEquals("t1", q.next()?.id)
        // 0 位置 prev 回绕到末尾
        assertEquals("t3", q.prev()?.id)

        q.repeatMode = RepeatMode.OFF
        assertNull(q.next())
        assertEquals("t1", q.jump(0)?.id)
        assertEquals("t1", q.prev()?.id)
    }

    @Test
    fun repeatOneKeepsSameTrackOnNextAndPrev() {
        val q = MusicQueue()
        q.replace(tracks(3), startIndex = 1)
        q.repeatMode = RepeatMode.ONE

        assertEquals("t2", q.next()?.id)
        assertEquals("t2", q.prev()?.id)
    }

    @Test
    fun shuffleNextAvoidsImmediateRepeatWhenMultipleTracksExist() {
        val q = MusicQueue(random = Random(42))
        q.replace(tracks(4), startIndex = 2)
        q.shuffle = true

        repeat(10) {
            val prevId = q.current()?.id
            val next = q.next()
            assertNotNull(next)
            assertEquals(true, next?.id != prevId)
        }

        q.clear()
        assertNull(q.current())
        assertNull(q.next())
    }
}
