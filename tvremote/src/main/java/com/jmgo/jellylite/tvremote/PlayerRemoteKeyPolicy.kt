package com.jmgo.jellylite.tvremote

/**
 * 播放器遥控器按键状态机（纯 Kotlin，无 Android 依赖，便于单元测试验证所有交互状态）。
 *
 * 遥控器交互约定：
 * 1. 按上（UP）：弹出选集浮层（无选集时弹出章节浮层）。
 * 2. 按下（DOWN）：呼出底部控制栏并将焦点直接定位到「暂停/播放」按钮。
 * 3. 按左 / 按右（LEFT / RIGHT）：全屏或进度条聚焦态下进入时间预览，按确认（OK）后提交跳转；
 *    在底部按钮区已显示时，左 / 右用于横向切换底部按钮焦点。
 * 4. 返回（BACK）：底部按钮区先聚焦进度条 -> 再按隐藏控制栏进入纯净全屏 -> 仅纯净全屏时再按返回才退出播放页。
 */
object PlayerRemoteKeyPolicy {

    enum class Key {
        UP,
        DOWN,
        LEFT,
        RIGHT,
        OK,
        BACK,
        MENU,
        MEDIA_PLAY_PAUSE,
        OTHER
    }

    fun fromRemoteKey(key: RemoteKey): Key = when (key) {
        RemoteKey.UP -> Key.UP
        RemoteKey.DOWN -> Key.DOWN
        RemoteKey.LEFT -> Key.LEFT
        RemoteKey.RIGHT -> Key.RIGHT
        RemoteKey.OK -> Key.OK
        RemoteKey.BACK -> Key.BACK
        RemoteKey.MENU -> Key.MENU
        RemoteKey.PLAY_PAUSE, RemoteKey.PLAY, RemoteKey.PAUSE -> Key.MEDIA_PLAY_PAUSE
        else -> Key.OTHER
    }

    data class UiState(
        val hasNextCountdown: Boolean = false,
        val hasActivePanel: Boolean = false,
        val isKeySeeking: Boolean = false,
        val isHudVisible: Boolean = false,
        val isSeekBarFocused: Boolean = false,
        val hasEpisodes: Boolean = false,
        val hasChapters: Boolean = false
    )

    enum class Action {
        PASS_TO_SYSTEM,
        CONSUME_NOOP,
        EXIT_PLAYER,
        DISMISS_NEXT_COUNTDOWN,
        RETURN_TO_FULLSCREEN,
        CANCEL_KEY_SEEK,
        FOCUS_SEEK_BAR,
        HIDE_HUD,
        SHOW_HUD_FOCUS_PAUSE,
        FOCUS_PAUSE_BUTTON,
        CANCEL_SEEK_AND_SHOW_HUD_FOCUS_PAUSE,
        OPEN_EPISODES,
        OPEN_CHAPTERS,
        CANCEL_SEEK_AND_OPEN_EPISODES,
        CANCEL_SEEK_AND_OPEN_CHAPTERS,
        OPEN_MENU,
        CANCEL_SEEK_AND_OPEN_MENU,
        PREVIEW_SEEK_LEFT,
        PREVIEW_SEEK_RIGHT,
        COMMIT_KEY_SEEK,
        TOGGLE_PAUSE
    }

    fun resolve(state: UiState, key: Key): Action {
        if (key == Key.BACK) {
            return when {
                state.hasNextCountdown -> Action.DISMISS_NEXT_COUNTDOWN
                state.hasActivePanel -> Action.RETURN_TO_FULLSCREEN
                state.isKeySeeking -> Action.CANCEL_KEY_SEEK
                state.isHudVisible && !state.isSeekBarFocused -> Action.FOCUS_SEEK_BAR
                state.isHudVisible -> Action.HIDE_HUD
                else -> Action.EXIT_PLAYER
            }
        }

        if (state.hasNextCountdown || state.hasActivePanel) {
            return Action.PASS_TO_SYSTEM
        }

        if (state.isKeySeeking) {
            return when (key) {
                Key.LEFT -> Action.PREVIEW_SEEK_LEFT
                Key.RIGHT -> Action.PREVIEW_SEEK_RIGHT
                Key.OK -> Action.COMMIT_KEY_SEEK
                Key.DOWN -> Action.CANCEL_SEEK_AND_SHOW_HUD_FOCUS_PAUSE
                Key.UP -> when {
                    state.hasEpisodes -> Action.CANCEL_SEEK_AND_OPEN_EPISODES
                    state.hasChapters -> Action.CANCEL_SEEK_AND_OPEN_CHAPTERS
                    else -> Action.CANCEL_KEY_SEEK
                }
                Key.MENU -> Action.CANCEL_SEEK_AND_OPEN_MENU
                Key.MEDIA_PLAY_PAUSE -> Action.TOGGLE_PAUSE
                else -> Action.PASS_TO_SYSTEM
            }
        }

        if (state.isHudVisible) {
            if (state.isSeekBarFocused) {
                return when (key) {
                    Key.LEFT -> Action.PREVIEW_SEEK_LEFT
                    Key.RIGHT -> Action.PREVIEW_SEEK_RIGHT
                    Key.DOWN -> Action.FOCUS_PAUSE_BUTTON
                    Key.UP -> when {
                        state.hasEpisodes -> Action.OPEN_EPISODES
                        state.hasChapters -> Action.OPEN_CHAPTERS
                        else -> Action.CONSUME_NOOP
                    }
                    Key.OK, Key.MEDIA_PLAY_PAUSE -> Action.TOGGLE_PAUSE
                    Key.MENU -> Action.OPEN_MENU
                    else -> Action.PASS_TO_SYSTEM
                }
            }
            return when (key) {
                Key.UP -> when {
                    state.hasEpisodes -> Action.OPEN_EPISODES
                    state.hasChapters -> Action.OPEN_CHAPTERS
                    else -> Action.PASS_TO_SYSTEM
                }
                Key.DOWN -> Action.FOCUS_PAUSE_BUTTON
                Key.MENU -> Action.OPEN_MENU
                Key.MEDIA_PLAY_PAUSE -> Action.TOGGLE_PAUSE
                Key.LEFT, Key.RIGHT, Key.OK -> Action.PASS_TO_SYSTEM
                else -> Action.PASS_TO_SYSTEM
            }
        }

        return when (key) {
            Key.UP -> when {
                state.hasEpisodes -> Action.OPEN_EPISODES
                state.hasChapters -> Action.OPEN_CHAPTERS
                else -> Action.CONSUME_NOOP
            }
            Key.DOWN -> Action.SHOW_HUD_FOCUS_PAUSE
            Key.LEFT -> Action.PREVIEW_SEEK_LEFT
            Key.RIGHT -> Action.PREVIEW_SEEK_RIGHT
            Key.OK, Key.MEDIA_PLAY_PAUSE -> Action.TOGGLE_PAUSE
            Key.MENU -> Action.OPEN_MENU
            else -> Action.PASS_TO_SYSTEM
        }
    }
}
