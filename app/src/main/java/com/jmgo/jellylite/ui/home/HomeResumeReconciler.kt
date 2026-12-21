package com.jmgo.jellylite.ui.home

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import java.time.OffsetDateTime

data class ReconciledHomeShelves(
    val resume: List<BaseItemDto>,
    val nextUp: List<BaseItemDto>
)

/**
 * 协调首页「继续观看 (Resume)」「下一集 (NextUp)」「最近已看单集」之间的同剧时间线：
 * 当用户先看了第 1 集几分钟（留下未清零断点），随后跳看第 6 集并看完时，
 * Jellyfin `/Items/Resume` 仍会返回旧的第 1 集；本工具按最后播放时间/集序识别过期断点，
 * 用 `NextUp`（第 7 集）替换或移除过期条目，并同步去重「下一集」货架。
 */
object HomeResumeReconciler {

    fun reconcile(
        resumeItems: List<BaseItemDto>,
        nextUpItems: List<BaseItemDto>,
        recentPlayedEpisodes: List<BaseItemDto>
    ): ReconciledHomeShelves {
        val latestPlayedBySeries = mutableMapOf<String, BaseItemDto>()
        for (ep in recentPlayedEpisodes) {
            val sId = ep.seriesId?.takeIf { it.isNotBlank() } ?: continue
            val existing = latestPlayedBySeries[sId]
            if (existing == null || episodeRecencyComparator.compare(ep, existing) > 0) {
                latestPlayedBySeries[sId] = ep
            }
        }

        val nextUpBySeries = mutableMapOf<String, BaseItemDto>()
        for (ep in nextUpItems) {
            val sId = ep.seriesId?.takeIf { it.isNotBlank() } ?: continue
            if (sId !in nextUpBySeries) {
                nextUpBySeries[sId] = ep
            }
        }

        val bestResumeBySeries = mutableMapOf<String, BaseItemDto>()
        for (item in resumeItems) {
            if (!item.type.equals("Episode", ignoreCase = true)) continue
            val sId = item.seriesId?.takeIf { it.isNotBlank() } ?: continue
            val existing = bestResumeBySeries[sId]
            if (existing == null || episodeRecencyComparator.compare(item, existing) > 0) {
                bestResumeBySeries[sId] = item
            }
        }

        val processedSeriesIds = mutableSetOf<String>()
        val promotedSeriesIds = mutableSetOf<String>()
        val finalResume = mutableListOf<BaseItemDto>()

        for (item in resumeItems) {
            val isEpisode = item.type.equals("Episode", ignoreCase = true)
            val sId = item.seriesId?.takeIf { it.isNotBlank() }
            if (!isEpisode || sId == null) {
                finalResume += item
                continue
            }
            if (!processedSeriesIds.add(sId)) continue

            val bestResume = bestResumeBySeries[sId] ?: item
            val latestPlayed = latestPlayedBySeries[sId]
            val nextUp = nextUpBySeries[sId]

            val stale = when {
                latestPlayed != null -> isPlayedMoreRecentThanResume(latestPlayed, bestResume)
                bestResume.userData?.lastPlayedDate.isNullOrBlank() && nextUp != null ->
                    compareEpisodeOrder(nextUp, bestResume) > 0
                else -> false
            }

            if (stale) {
                if (nextUp != null) {
                    finalResume += nextUp
                    promotedSeriesIds += sId
                }
            } else {
                finalResume += bestResume
            }
        }

        val finalResumeIds = finalResume.mapTo(mutableSetOf()) { it.id }
        val finalNextUp = nextUpItems.filter { ep ->
            ep.id !in finalResumeIds &&
                (ep.seriesId.isNullOrBlank() || ep.seriesId !in promotedSeriesIds)
        }

        return ReconciledHomeShelves(
            resume = finalResume,
            nextUp = finalNextUp
        )
    }

    /**
     * 判断已看单集是否比某个未看完的断点单集更新。
     * 双方均有 `LastPlayedDate` 时严格比较时间戳；任一方缺失时回退比较 `(season, episode)` 顺序。
     */
    fun isPlayedMoreRecentThanResume(latestPlayed: BaseItemDto, resumeEp: BaseItemDto): Boolean {
        val playedDate = latestPlayed.userData?.lastPlayedDate?.takeIf { it.isNotBlank() }
        val resumeDate = resumeEp.userData?.lastPlayedDate?.takeIf { it.isNotBlank() }
        return if (playedDate != null && resumeDate != null) {
            compareIsoDates(playedDate, resumeDate) > 0
        } else {
            compareEpisodeOrder(latestPlayed, resumeEp) > 0
        }
    }

    fun compareEpisodeOrder(a: BaseItemDto, b: BaseItemDto): Int {
        val seasonCmp = (a.parentIndexNumber ?: 0).compareTo(b.parentIndexNumber ?: 0)
        if (seasonCmp != 0) return seasonCmp
        return (a.indexNumber ?: 0).compareTo(b.indexNumber ?: 0)
    }

    internal fun compareIsoDates(a: String, b: String): Int {
        val instantA = runCatching { OffsetDateTime.parse(a).toInstant() }.getOrNull()
        val instantB = runCatching { OffsetDateTime.parse(b).toInstant() }.getOrNull()
        return if (instantA != null && instantB != null) {
            instantA.compareTo(instantB)
        } else {
            a.compareTo(b)
        }
    }

    private val episodeRecencyComparator = Comparator<BaseItemDto> { a, b ->
        val dateA = a.userData?.lastPlayedDate?.takeIf { it.isNotBlank() }
        val dateB = b.userData?.lastPlayedDate?.takeIf { it.isNotBlank() }
        val hasCmp = (dateA != null).compareTo(dateB != null)
        if (hasCmp != 0) return@Comparator hasCmp
        if (dateA != null && dateB != null) {
            val dateCmp = compareIsoDates(dateA, dateB)
            if (dateCmp != 0) return@Comparator dateCmp
        }
        compareEpisodeOrder(a, b)
    }
}
