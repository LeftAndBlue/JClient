package com.jmgo.jellylite.ui.library

import androidx.lifecycle.ViewModel

/**
 * 媒体库列表与筛选状态管理（DESIGN §1.2, §2, §3.2-B）。
 */
class LibraryViewModel : ViewModel() {

    fun loadPage(libraryId: String, startIndex: Int = 0) {
        TODO("M1/M2: 分页拉取媒体库条目 (Limit=40) 与筛选排序 (DESIGN §3.2-B)")
    }

    fun loadFilterDictionary(libraryId: String) {
        TODO("M2: 首次拉取并会话级缓存 Genres/Years 字典 (DESIGN §2 & §3.2-B)")
    }
}
