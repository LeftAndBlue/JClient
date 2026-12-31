package com.jmgo.jellylite.core.cache

/**
 * 统一 SWR 缓存键命名与细粒度局部失效策略：
 * - 避免在播放结束/切集/收藏变更时调用全局 `swrCache.clear()` 误伤无关详情页与海报墙缓存；
 * - 对受影响的 `itemId` / `seriesId` 精确移除详情缓存，并对首页/列表页采用标脏（markStale）以保留切回瞬间的零等待渲染。
 */
object SwrCacheKeys {

    private const val PREFIX_HOME = "home_v3:"
    private const val PREFIX_LIBRARY = "lib:"
    private const val PREFIX_POSTER_WALL = "poster_wall:"
    private const val PREFIX_DETAIL_ITEM = "detail_item:"
    private const val PREFIX_DETAIL_BUNDLE = "detail_bundle:"

    fun home(userId: String): String = "$PREFIX_HOME$userId"

    fun library(libraryId: String, types: List<String>): String =
        "$PREFIX_LIBRARY$libraryId:${types.joinToString(",")}"

    fun posterWall(userId: String, filterName: String): String =
        "$PREFIX_POSTER_WALL$userId:$filterName"

    fun itemDetail(userId: String, itemId: String): String =
        "$PREFIX_DETAIL_ITEM$userId:$itemId"

    fun detailBundle(userId: String, itemId: String): String =
        "$PREFIX_DETAIL_BUNDLE$userId:$itemId"

    /**
     * 播放完成、切集或停止播放后的细粒度局部失效：
     * 1. 精确移除该 `itemId` 与所属 `seriesId` 的详情条目及详情聚合缓存（确保重进详情立刻拿到最新断点与续播集）；
     * 2. 仅将首页与列表页标记为 stale（不删除条目），使返回首页/海报墙仍可 0ms 呈现旧视图并在后台静默拉新。
     */
    fun invalidateForItemPlayback(
        swrCache: SwrCache<String, Any>,
        itemId: String?,
        seriesId: String? = null
    ) {
        val targetIds = buildSet {
            itemId?.takeIf { it.isNotBlank() }?.let(::add)
            seriesId?.takeIf { it.isNotBlank() }?.let(::add)
        }
        if (targetIds.isNotEmpty()) {
            swrCache.invalidateWhere { key -> matchesAnyDetailId(key, targetIds) }
        }
        // 首页「继续观看/下一集」及列表进度角标标脏：下次展示先出缓存再静默刷新
        swrCache.markStaleWhere { key ->
            key.startsWith(PREFIX_HOME) ||
                key.startsWith(PREFIX_LIBRARY) ||
                key.startsWith(PREFIX_POSTER_WALL)
        }
    }

    /**
     * 收藏/已看状态变更后的细粒度局部失效：与播放局部失效一致，不波及无关详情页缓存。
     */
    fun invalidateForItemMutation(
        swrCache: SwrCache<String, Any>,
        itemId: String?,
        seriesId: String? = null
    ) {
        invalidateForItemPlayback(swrCache, itemId, seriesId)
    }

    private fun matchesAnyDetailId(key: String, targetIds: Set<String>): Boolean {
        if (!key.startsWith(PREFIX_DETAIL_ITEM) && !key.startsWith(PREFIX_DETAIL_BUNDLE)) {
            return false
        }
        val sepIdx = key.lastIndexOf(':')
        if (sepIdx < 0 || sepIdx + 1 >= key.length) return false
        val idPart = key.substring(sepIdx + 1)
        return idPart in targetIds
    }
}
