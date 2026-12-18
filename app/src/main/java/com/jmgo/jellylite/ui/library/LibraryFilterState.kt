package com.jmgo.jellylite.ui.library

import com.jmgo.jellylite.core.network.ItemQuery

enum class LibraryStatusFilter(val label: String) {
    ALL("全部"),
    FAVORITE("收藏"),
    PLAYED("已看"),
    UNPLAYED("未看")
}

enum class LibrarySortBy(val apiValue: String, val label: String) {
    SORT_NAME("SortName", "名称"),
    DATE_CREATED("DateCreated", "入库时间"),
    COMMUNITY_RATING("CommunityRating", "评分"),
    PREMIERE_DATE("PremiereDate", "发行日期")
}

/**
 * 媒体库筛选与排序内存状态（DESIGN §2 & §3.2-B）。
 */
data class LibraryFilterState(
    val genre: String? = null,
    val year: Int? = null,
    val minRating: Double? = null,
    val status: LibraryStatusFilter = LibraryStatusFilter.ALL,
    val sortBy: LibrarySortBy = LibrarySortBy.SORT_NAME,
    val descending: Boolean = false
) {

    fun isDefault(): Boolean =
        genre == null &&
            year == null &&
            minRating == null &&
            status == LibraryStatusFilter.ALL &&
            sortBy == LibrarySortBy.SORT_NAME &&
            !descending

    fun toItemQuery(
        parentId: String,
        includeItemTypes: List<String>,
        startIndex: Int,
        limit: Int = 40
    ): ItemQuery {
        val filters = when (status) {
            LibraryStatusFilter.ALL -> emptyList()
            LibraryStatusFilter.FAVORITE -> listOf("IsFavorite")
            LibraryStatusFilter.PLAYED -> listOf("IsPlayed")
            LibraryStatusFilter.UNPLAYED -> listOf("IsUnplayed")
        }
        return ItemQuery(
            parentId = parentId,
            includeItemTypes = includeItemTypes,
            filters = filters,
            genres = genre?.let { listOf(it) } ?: emptyList(),
            years = year?.let { listOf(it) } ?: emptyList(),
            minCommunityRating = minRating,
            sortBy = sortBy.apiValue,
            sortOrder = if (descending) "Descending" else "Ascending",
            startIndex = startIndex,
            limit = limit
        )
    }
}
