package com.jmgo.jellylite.ui.player

import androidx.lifecycle.ViewModel

/**
 * 全屏视频 / 直播播放页状态管理（DESIGN §1.2, §3.2-H, §5）。
 */
class PlayerViewModel : ViewModel() {

    fun bindPlayback() {
        TODO("M1/M3: 订阅当前活跃内核状态与事件流并驱动 OSD/浮层 (DESIGN §4.2 & §5)")
    }

    fun onSeekPreview(positionMs: Long) {
        TODO("M1: 按 positionMs 定位 TrickplayFrame 并经 TrickplayRepository 加载与预取 ±1 拼图 (DESIGN §2 & §3.2-H)")
    }
}
