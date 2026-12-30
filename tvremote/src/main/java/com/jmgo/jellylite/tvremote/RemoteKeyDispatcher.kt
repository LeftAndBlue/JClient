package com.jmgo.jellylite.tvremote

import android.view.KeyEvent
import android.view.View
import android.widget.EditText

/**
 * Activity 级 TV 遥控器统一按键路由器（参考 Jellyfin Android TV / SmartTube 全局 KeyProcessor 架构）：
 * 1. 确认键按压反馈钩子（OK / Enter）；
 * 2. 全局快捷键（搜索键 / Ctrl+K）；
 * 3. 前台页面 [RemoteKeyHandler] 优先消费；
 * 4. 方向键长按 S 型缓动节流（防焦框飞冲）；
 * 5. 全局后台媒体键与菜单键快捷操作。
 */
class RemoteKeyDispatcher(
    private val dpadRepeatThrottle: RemoteKeyThrottle = RemoteKeyThrottle.eased(),
    private val onConfirmKeyDown: (View) -> Unit = {},
    private val onConfirmKeyUp: (View?) -> Unit = {},
    private val onSearchShortcut: () -> Boolean = { false },
    private val onGlobalMediaKey: (RemoteKey) -> Boolean = { false }
) {

    private var pressedConfirmView: View? = null

    fun dispatch(
        event: KeyEvent,
        currentFocus: View?,
        foregroundHandler: RemoteKeyHandler?
    ): Boolean {
        val remoteEvent = RemoteKeyMapper.fromKeyEvent(event)

        if (remoteEvent.key == RemoteKey.OK) {
            if (remoteEvent.isInitialDown) {
                if (currentFocus != null && currentFocus !is EditText) {
                    pressedConfirmView = currentFocus
                    onConfirmKeyDown(currentFocus)
                }
            } else if (remoteEvent.isActionUp) {
                onConfirmKeyUp(pressedConfirmView)
                pressedConfirmView = null
            }
        }

        if (remoteEvent.isInitialDown && remoteEvent.key == RemoteKey.SEARCH) {
            if (onSearchShortcut()) return true
        }

        if (foregroundHandler != null && foregroundHandler.onKey(event)) {
            return true
        }

        if (remoteEvent.key.isDirectional) {
            if (remoteEvent.isActionUp) {
                dpadRepeatThrottle.reset()
            } else if (remoteEvent.isRepeatDown && currentFocus !is EditText) {
                if (!dpadRepeatThrottle.shouldAccept(event.keyCode)) {
                    return true
                }
            }
        }

        if (remoteEvent.isInitialDown && isGlobalMediaOrMenuKey(remoteEvent.key)) {
            if (onGlobalMediaKey(remoteEvent.key)) return true
        }

        return false
    }

    fun reset() {
        pressedConfirmView = null
        dpadRepeatThrottle.reset()
    }

    private fun isGlobalMediaOrMenuKey(key: RemoteKey): Boolean =
        key == RemoteKey.PLAY_PAUSE ||
            key == RemoteKey.NEXT ||
            key == RemoteKey.PREVIOUS ||
            key == RemoteKey.MENU
}
