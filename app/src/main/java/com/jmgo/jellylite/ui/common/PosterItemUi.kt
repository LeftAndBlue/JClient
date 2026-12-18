package com.jmgo.jellylite.ui.common

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import java.util.Locale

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
    val played: Boolean = false,
    val progressPercent: Double? = null,
    val showUnwatchedBadge: Boolean = true,
    val resolutionBadge: String? = null,
    val subtitleOverride: String? = null,
    val episodeBadge: String? = null
) {
    companion object {
        fun formatEpisodeBadge(seasonNumber: Int?, episodeNumber: Int?): String? {
            val ep = episodeNumber?.takeIf { it >= 0 } ?: return null
            val season = seasonNumber?.takeIf { it >= 0 }
            return if (season != null) {
                String.format(Locale.US, "S%dE%02d", season, ep)
            } else {
                String.format(Locale.US, "E%02d", ep)
            }
        }

        fun formatEpisodeSubtitle(
            seasonNumber: Int?,
            episodeNumber: Int?,
            episodeName: String?
        ): String? {
            val code = formatEpisodeBadge(seasonNumber, episodeNumber)
            val epTitle = episodeName?.trim()?.takeIf { it.isNotBlank() }
            return when {
                code != null && epTitle != null -> "$code · $epTitle"
                code != null -> code
                epTitle != null -> epTitle
                else -> null
            }
        }

        fun resolveResolutionBadge(item: BaseItemDto): String? {
            val streams = item.mediaSources?.firstOrNull()?.mediaStreams
                ?: item.mediaStreams.orEmpty()
            val video = streams.firstOrNull { it.type.equals("Video", ignoreCase = true) }
            val width = video?.width ?: item.width ?: 0
            val height = video?.height ?: item.height ?: 0
            return formatResolution(width, height)
        }

        fun formatResolution(width: Int, height: Int): String? = when {
            width >= 7600 || height >= 4200 -> "8K"
            width >= 3800 || height >= 2000 -> "4K"
            width >= 2500 || height >= 1400 -> "2K"
            width >= 1900 || height >= 1000 -> "1080P"
            width >= 1260 || height >= 700 -> "720P"
            width > 0 && height > 0 -> "SD"
            else -> null
        }
    }
}
