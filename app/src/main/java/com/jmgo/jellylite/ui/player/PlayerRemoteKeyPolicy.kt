package com.jmgo.jellylite.ui.player

/**
 * 播放器遥控器按键状态机（纯 Kotlin，无 Android 依赖，便于单元测试验证所有交互状态）。
 *
 * 遥控器交互约定：
 * 1. 按上（UP）：弹出选集浮层（无选集时弹出章节浮层）。
 * 2. 按下（DOWN）：呼出底部控制栏并将焦点直接定位到「暂停/播放」按钮。
 * 3. 按左 / 按右（LEFT / RIGHT）：全屏状态下仅进入时间预览，不直接跳转；按确认（OK / ENTER）后才真正跳转；
 *    在底部控制栏已显示时，左 / 右用于横向切换底部按钮焦点。
 * 4. 返回（BACK）：必须先回到纯净全屏（取消连播倒计时 / 关闭面板并隐藏控制栏 / 取消预览 / 隐藏控制栏），
 *    仅当界面已处于纯净全屏时，再次按返回才退出播放页。
 */
internal object PlayerRemoteKeyPolicy {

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
        /** 交回系统默认焦点导航或按钮点击 */
        PASS_TO_SYSTEM,
        /** 消费按键但不执行额外操作 */
        CONSUME_NOOP,
        /** 当前已在纯净全屏，放行返回键以退出播放页 */
        EXIT_PLAYER,
        /** 取消下一集自动连播倒计时，回到纯净全屏 */
        DISMISS_NEXT_COUNTDOWN,
        /** 关闭所有浮层与控制栏，回到纯净全屏 */
        RETURN_TO_FULLSCREEN,
        /** 取消方向键寻址预览（不跳转），回到纯净全屏 */
        CANCEL_KEY_SEEK,
        /** 底部按钮区按返回时，先将焦点上移聚集到进度条 */
        FOCUS_SEEK_BAR,
        /** 隐藏底部控制栏，回到纯净全屏 */
        HIDE_HUD,
        /** 呼出底部控制栏并将焦点定位到暂停/播放按钮 */
        SHOW_HUD_FOCUS_PAUSE,
        /** 底部控制栏已显示时将焦点移回暂停/播放按钮 */
        FOCUS_PAUSE_BUTTON,
        /** 取消寻址预览并呼出底部控制栏、聚焦暂停/播放按钮 */
        CANCEL_SEEK_AND_SHOW_HUD_FOCUS_PAUSE,
        /** 打开选集浮层 */
        OPEN_EPISODES,
        /** 打开章节浮层 */
        OPEN_CHAPTERS,
        /** 取消寻址预览并打开选集浮层 */
        CANCEL_SEEK_AND_OPEN_EPISODES,
        /** 取消寻址预览并打开章节浮层 */
        CANCEL_SEEK_AND_OPEN_CHAPTERS,
        /** 打开设置菜单 */
        OPEN_MENU,
        /** 取消寻址预览并打开设置菜单 */
        CANCEL_SEEK_AND_OPEN_MENU,
        /** 左键预览快退（不直接跳转，等待确认） */
        PREVIEW_SEEK_LEFT,
        /** 右键预览快进（不直接跳转，等待确认） */
        PREVIEW_SEEK_RIGHT,
        /** 按确认键提交预览进度并跳转 */
        COMMIT_KEY_SEEK,
        /** 切换暂停/播放 */
        TOGGLE_PAUSE
    }

    fun resolve(state: UiState, key: Key): Action {
        // 1. 返回键最高优先级：底部按钮区按返回先聚焦进度条，再次按返回才隐藏控制栏进入纯净全屏；仅全屏时才退出播放页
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

        // 2. 连播倒计时或子面板/选集浮层打开时，方向键与确认键完全交由系统进行界面焦点导航
        if (state.hasNextCountdown || state.hasActivePanel) {
            return Action.PASS_TO_SYSTEM
        }

        // 3. 方向键进度预览态：左右继续调整预览时间，按确认才执行跳转，按下切至暂停键，按上开选集/章节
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

        // 4. 底部控制栏已显示（无面板、无预览）
        if (state.isHudVisible) {
            if (state.isSeekBarFocused) {
                // 焦点位于进度条：左右预览快进退、按下回到底部按钮、按上开选集/章节、确认播停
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

        // 5. 纯净全屏播放态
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
