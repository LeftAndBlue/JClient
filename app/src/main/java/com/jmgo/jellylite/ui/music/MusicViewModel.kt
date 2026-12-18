package com.jmgo.jellylite.ui.music

import androidx.lifecycle.ViewModel

/**
 * 音乐库浏览状态管理（DESIGN §1.2, §2, §3.2-E）。
 */
class MusicViewModel : ViewModel() {

    fun loadAlbums(libraryId: String) {
        TODO("M3: 加载音乐专辑/歌手/歌曲列表 (DESIGN §3.2-E)")
    }

    fun loadAlbumTracks(albumId: String) {
        TODO("M3: 加载专辑下曲目并起播队列 (DESIGN §3.2-E)")
    }
}
