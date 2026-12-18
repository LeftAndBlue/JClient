package com.jmgo.jellylite.ui.detail

import androidx.lifecycle.ViewModel
import com.jmgo.jellylite.core.network.dto.BaseItemDto

/**
 * 电影/剧集详情状态管理（DESIGN §1.2, §2, §3.2-B/C）。
 */
class DetailViewModel : ViewModel() {

    fun loadDetail(itemId: String) {
        TODO("M1: 加载详情及季/集列表 (DESIGN §3.2-B)")
    }

    fun loadPeople(item: BaseItemDto) {
        TODO("M1: 过滤 Type=Actor 并取前 20 位映射 PersonUi (DESIGN §2 详情与演员)")
    }

    fun toggleFavorite(itemId: String) {
        TODO("M2: 乐观更新收藏状态并同步服务端 (DESIGN §3.2-C)")
    }

    fun togglePlayed(itemId: String) {
        TODO("M2: 切换已看/未看并刷新继续观看缓存 (DESIGN §3.2-C)")
    }
}
