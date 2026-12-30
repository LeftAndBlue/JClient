package com.jmgo.jellylite.tvremote

import android.view.KeyEvent

/**
 * 硬件无关的电视遥控器语义按键枚举（参考 Jellyfin Android TV / Kodi / SmartTube 按键抽象层）。
 * 统一归一化不同品牌 TV 遥控器、蓝牙键盘与 HDMI-CEC 上报的物理键码。
 */
enum class RemoteKey {
    UP,
    DOWN,
    LEFT,
    RIGHT,
    OK,
    BACK,
    MENU,
    SEARCH,
    PLAY_PAUSE,
    PLAY,
    PAUSE,
    NEXT,
    PREVIOUS,
    FAST_FORWARD,
    REWIND,
    CHANNEL_UP,
    CHANNEL_DOWN,
    CAPTIONS,
    AUDIO_TRACK,
    INFO,
    OTHER;

    val isDirectional: Boolean
        get() = this == UP || this == DOWN || this == LEFT || this == RIGHT
}

/**
 * 归一化后的遥控器事件快照。
 */
data class RemoteKeyEvent(
    val key: RemoteKey,
    val action: Int,
    val repeatCount: Int,
    val keyCode: Int,
    val isCtrlPressed: Boolean = false,
    val rawEvent: KeyEvent? = null
) {
    val isActionDown: Boolean get() = action == KeyEvent.ACTION_DOWN
    val isActionUp: Boolean get() = action == KeyEvent.ACTION_UP
    val isInitialDown: Boolean get() = action == KeyEvent.ACTION_DOWN && repeatCount == 0
    val isRepeatDown: Boolean get() = action == KeyEvent.ACTION_DOWN && repeatCount > 0
}

/**
 * 物理 KeyCode -> 语义 RemoteKey 映射器（纯函数，完整支持 JVM 单元测试）。
 */
object RemoteKeyMapper {

    fun mapKeyCode(keyCode: Int, isCtrlPressed: Boolean = false): RemoteKey = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> RemoteKey.UP
        KeyEvent.KEYCODE_DPAD_DOWN -> RemoteKey.DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> RemoteKey.LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> RemoteKey.RIGHT
        KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER -> RemoteKey.OK
        KeyEvent.KEYCODE_BACK,
        KeyEvent.KEYCODE_ESCAPE -> RemoteKey.BACK
        KeyEvent.KEYCODE_MENU -> RemoteKey.MENU
        KeyEvent.KEYCODE_SEARCH -> RemoteKey.SEARCH
        KeyEvent.KEYCODE_K -> if (isCtrlPressed) RemoteKey.SEARCH else RemoteKey.OTHER
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_SPACE -> RemoteKey.PLAY_PAUSE
        KeyEvent.KEYCODE_MEDIA_PLAY -> RemoteKey.PLAY
        KeyEvent.KEYCODE_MEDIA_PAUSE -> RemoteKey.PAUSE
        KeyEvent.KEYCODE_MEDIA_NEXT -> RemoteKey.NEXT
        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> RemoteKey.PREVIOUS
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> RemoteKey.FAST_FORWARD
        KeyEvent.KEYCODE_MEDIA_REWIND -> RemoteKey.REWIND
        KeyEvent.KEYCODE_CHANNEL_UP,
        KeyEvent.KEYCODE_PAGE_UP -> RemoteKey.CHANNEL_UP
        KeyEvent.KEYCODE_CHANNEL_DOWN,
        KeyEvent.KEYCODE_PAGE_DOWN -> RemoteKey.CHANNEL_DOWN
        KeyEvent.KEYCODE_CAPTIONS -> RemoteKey.CAPTIONS
        KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> RemoteKey.AUDIO_TRACK
        KeyEvent.KEYCODE_INFO -> RemoteKey.INFO
        else -> RemoteKey.OTHER
    }

    fun fromKeyEvent(event: KeyEvent): RemoteKeyEvent = RemoteKeyEvent(
        key = mapKeyCode(event.keyCode, event.isCtrlPressed),
        action = event.action,
        repeatCount = event.repeatCount,
        keyCode = event.keyCode,
        isCtrlPressed = event.isCtrlPressed,
        rawEvent = event
    )
}
