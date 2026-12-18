package com.jmgo.jellylite.ui.common

/**
 * 2:3 海报墙卡片展示模型（DESIGN §2 海报墙）。
 */
data class PosterItemUi(
    val id: String,
    val title: String,
    val year: Int? = null,
    val rating: Double? = null,
    val imageUrl: String? = null,
    val isFavorite: Boolean = false,
    val played: Boolean = false
)
