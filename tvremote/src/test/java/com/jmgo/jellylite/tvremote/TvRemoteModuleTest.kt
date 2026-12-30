package com.jmgo.jellylite.tvremote

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvRemoteModuleTest {

    @Test
    fun remoteKeyMapperNormalizesTvRemoteKeyboardAndMediaKeys() {
        assertEquals(RemoteKey.UP, RemoteKeyMapper.mapKeyCode(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(RemoteKey.DOWN, RemoteKeyMapper.mapKeyCode(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(RemoteKey.LEFT, RemoteKeyMapper.mapKeyCode(KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(RemoteKey.RIGHT, RemoteKeyMapper.mapKeyCode(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(RemoteKey.LEFT.isDirectional)
        assertFalse(RemoteKey.OK.isDirectional)

        assertEquals(RemoteKey.OK, RemoteKeyMapper.mapKeyCode(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(RemoteKey.OK, RemoteKeyMapper.mapKeyCode(KeyEvent.KEYCODE_ENTER))
        assertEquals(RemoteKey.OK, RemoteKeyMapper.mapKeyCode(KeyEvent.KEYCODE_NUMPAD_ENTER))

        assertEquals(RemoteKey.BACK, RemoteKeyMapper.mapKeyCode(KeyEvent.KEYCODE_BACK))
        assertEquals(RemoteKey.BACK, RemoteKeyMapper.mapKeyCode(KeyEvent.KEYCODE_ESCAPE))

        assertEquals(RemoteKey.SEARCH, RemoteKeyMapper.mapKeyCode(KeyEvent.KEYCODE_SEARCH))
        assertEquals(RemoteKey.SEARCH, RemoteKeyMapper.mapKeyCode(KeyEvent.KEYCODE_K, isCtrlPressed = true))
        assertEquals(RemoteKey.OTHER, RemoteKeyMapper.mapKeyCode(KeyEvent.KEYCODE_K, isCtrlPressed = false))

        assertEquals(RemoteKey.PLAY_PAUSE, RemoteKeyMapper.mapKeyCode(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertEquals(RemoteKey.NEXT, RemoteKeyMapper.mapKeyCode(KeyEvent.KEYCODE_MEDIA_NEXT))
        assertEquals(RemoteKey.PREVIOUS, RemoteKeyMapper.mapKeyCode(KeyEvent.KEYCODE_MEDIA_PREVIOUS))
        assertEquals(RemoteKey.CAPTIONS, RemoteKeyMapper.mapKeyCode(KeyEvent.KEYCODE_CAPTIONS))
        assertEquals(RemoteKey.AUDIO_TRACK, RemoteKeyMapper.mapKeyCode(KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK))
    }

    @Test
    fun remoteBackCoordinatorPairsDownRepeatAndUpAndPassesThroughWhenAlreadyAtTop() {
        var inContent = true
        var interceptCount = 0
        val coordinator = RemoteBackCoordinator(
            onInterceptBack = {
                if (inContent) {
                    inContent = false
                    interceptCount++
                    true
                } else {
                    false
                }
            }
        )

        val down = RemoteKeyEvent(RemoteKey.BACK, KeyEvent.ACTION_DOWN, 0, KeyEvent.KEYCODE_BACK)
        val repeat = RemoteKeyEvent(RemoteKey.BACK, KeyEvent.ACTION_DOWN, 1, KeyEvent.KEYCODE_BACK)
        val up = RemoteKeyEvent(RemoteKey.BACK, KeyEvent.ACTION_UP, 0, KeyEvent.KEYCODE_BACK)

        // 第一次按返回：回到顶栏菜单，成对消费 DOWN / repeat / UP
        assertTrue(coordinator.onRemoteKey(down))
        assertTrue(coordinator.onRemoteKey(repeat))
        assertTrue(coordinator.onRemoteKey(up))
        assertEquals(1, interceptCount)

        // 已在顶栏菜单时再次按返回：放行退出
        assertFalse(coordinator.onRemoteKey(down))
        assertFalse(coordinator.onRemoteKey(up))
        assertEquals(1, interceptCount)
    }

    @Test
    fun focusMemorySavesRestoresAndClearsByScope() {
        val memory = FocusMemory()
        assertNull(memory.restore("home"))
        memory.save("home", 5)
        memory.save("library", 12)
        assertEquals(5, memory.restore("home"))
        assertEquals(12, memory.restore("library"))

        memory.clear("home")
        assertNull(memory.restore("home"))
        assertEquals(12, memory.restore("library"))

        memory.clear()
        assertNull(memory.restore("library"))
    }

    @Test
    fun playerRemoteKeyPolicyMapsSemanticRemoteKeysAccurately() {
        assertEquals(PlayerRemoteKeyPolicy.Key.UP, PlayerRemoteKeyPolicy.fromRemoteKey(RemoteKey.UP))
        assertEquals(PlayerRemoteKeyPolicy.Key.OK, PlayerRemoteKeyPolicy.fromRemoteKey(RemoteKey.OK))
        assertEquals(PlayerRemoteKeyPolicy.Key.BACK, PlayerRemoteKeyPolicy.fromRemoteKey(RemoteKey.BACK))
        assertEquals(
            PlayerRemoteKeyPolicy.Key.MEDIA_PLAY_PAUSE,
            PlayerRemoteKeyPolicy.fromRemoteKey(RemoteKey.PLAY_PAUSE)
        )
    }
}
