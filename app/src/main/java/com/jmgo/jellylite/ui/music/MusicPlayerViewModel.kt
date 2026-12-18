package com.jmgo.jellylite.ui.music

import androidx.lifecycle.ViewModel

/**
 * 音乐歌词与封面播放页状态管理（DESIGN §1.2 & §3.2-E）。
 */
class MusicPlayerViewModel : ViewModel() {

    fun loadLyrics(itemId: String) {
        TODO("M3: 调用 GET /Audio/{itemId}/Lyrics 加载结构化歌词 (DESIGN §3.2-E)")
    }
}
