package com.jmgo.jellylite.ui.detail

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.ui.home.HomeResumeReconciler

/**
 * 剧集详情页的初始分季与目标单集定位规则（纯逻辑，便于单元测试）。
 */
object DetailEpisodeLocator {

    /**
     * 选择详情页默认选中的季：
     * 1. 若有服务端锚点集（Resume 或 NextUp），优先匹配 seasonId，其次匹配 parentIndexNumber；
     * 2. 否则在正片季（indexNumber == null || indexNumber > 0）中优先取首个未看完的季，全已看则取首个正片季；
     * 3. 仅当无正片季时回退 seasons.firstOrNull()。
     */
    fun selectInitialSeason(
        seasons: List<BaseItemDto>,
        anchorEpisode: BaseItemDto?
    ): BaseItemDto? {
        if (seasons.isEmpty()) return null
        if (anchorEpisode != null) {
            val anchorSeasonId = anchorEpisode.seasonId
            if (!anchorSeasonId.isNullOrBlank()) {
                seasons.firstOrNull { it.id == anchorSeasonId }?.let { return it }
            }
            val anchorSeasonNumber = anchorEpisode.parentIndexNumber
            if (anchorSeasonNumber != null) {
                seasons.firstOrNull { it.indexNumber == anchorSeasonNumber }?.let { return it }
            }
        }
        val regularSeasons = seasons.filter { it.indexNumber == null || it.indexNumber > 0 }
        val pool = regularSeasons.ifEmpty { seasons }
        return pool.firstOrNull { it.userData?.played != true } ?: pool.firstOrNull()
    }

    /**
     * 在服务端 `Resume`、`NextUp` 与最新已看单集之间选择剧集真正的锚点集：
     * 若 `Resume` 断点早于最新已看集（例如先看第 1 集几分钟，随后跳看完第 6 集），
     * 忽略过期旧断点，优先使用 `NextUp`（第 7 集）。
     */
    fun selectSeriesAnchor(
        resumeEpisode: BaseItemDto?,
        nextUpEpisode: BaseItemDto?,
        latestPlayedEpisode: BaseItemDto?
    ): BaseItemDto? {
        if (resumeEpisode == null) return nextUpEpisode
        if (latestPlayedEpisode != null &&
            HomeResumeReconciler.isPlayedMoreRecentThanResume(latestPlayedEpisode, resumeEpisode)
        ) {
            return nextUpEpisode
        }
        return resumeEpisode
    }

    /**
     * 选择当前季应定位/继续播放的目标单集：
     * 1. 若 anchorEpisodeId 命中当前列表，直接返回该集；
     * 2. 同时查找最新续播集（playbackPositionTicks > 0 且未标已看）与最新已看集：
     *    若最新已看集比最新续播集更新，优先推进到该已看集的下一集（若存在且未看）；
     * 3. 否则有续播集则返回最新续播集；
     * 4. 否则若存在已看集且其下一集存在且未看，返回该下一集；
     * 5. 否则取首个未标已看的集；
     * 6. 兜底返回 episodes.firstOrNull()。
     */
    fun selectTargetEpisode(
        episodes: List<BaseItemDto>,
        anchorEpisodeId: String? = null
    ): BaseItemDto? {
        if (episodes.isEmpty()) return null
        if (!anchorEpisodeId.isNullOrBlank()) {
            episodes.firstOrNull { it.id == anchorEpisodeId }?.let { return it }
        }

        val resuming = episodes.withIndex().filter { (_, ep) ->
            (ep.userData?.playbackPositionTicks ?: 0L) > 0L && ep.userData?.played != true
        }
        val latestResuming = if (resuming.isNotEmpty()) pickLatestByLastPlayedDate(resuming) else null

        val played = episodes.withIndex().filter { (_, ep) ->
            ep.userData?.played == true
        }
        val latestPlayed = if (played.isNotEmpty()) pickLatestByLastPlayedDate(played) else null

        if (latestResuming != null && latestPlayed != null &&
            HomeResumeReconciler.isPlayedMoreRecentThanResume(latestPlayed.value, latestResuming.value)
        ) {
            val nextEp = episodes.getOrNull(latestPlayed.index + 1)
            if (nextEp != null && nextEp.userData?.played != true) {
                return nextEp
            }
            return episodes.firstOrNull { it.userData?.played != true } ?: episodes.firstOrNull()
        }

        if (latestResuming != null) {
            return latestResuming.value
        }

        if (latestPlayed != null) {
            val nextEp = episodes.getOrNull(latestPlayed.index + 1)
            if (nextEp != null && nextEp.userData?.played != true) {
                return nextEp
            }
        }

        return episodes.firstOrNull { it.userData?.played != true } ?: episodes.firstOrNull()
    }

    private fun pickLatestByLastPlayedDate(
        candidates: List<IndexedValue<BaseItemDto>>
    ): IndexedValue<BaseItemDto> {
        return candidates.maxWith(
            compareBy<IndexedValue<BaseItemDto>>(
                { !it.value.userData?.lastPlayedDate.isNullOrBlank() },
                { it.value.userData?.lastPlayedDate.orEmpty() },
                { it.index }
            )
        )
    }
}
