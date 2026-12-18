package com.jmgo.jellylite.player.engine

/**
 * 播放内核复用状态机模式（DESIGN §4.2）。
 */
enum class PlaybackMode {
    VIDEO,
    MUSIC,
    LIVE_TV
}
