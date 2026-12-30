package com.jmgo.jellylite.ui.common

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import java.util.Locale

/**
 * 视频资源名称清洗与层级格式化工具：
 * 1. 去除未刮削视频名末尾扩展名、下划线/多点分隔符与多余空白；
 * 2. 去除剧集标题中与集数角标重复的「第X集 / S01E01 / EP01」前缀；
 * 3. 为播放页顶栏与卡片提供清晰的主/副标题层级。
 */
object MediaTitleFormatter {

    private val VIDEO_EXT_REGEX =
        Regex("\\.(mkv|mp4|avi|mov|m4v|ts|m2ts|wmv|flv|webm|rmvb|iso)$", RegexOption.IGNORE_CASE)

    private val REDUNDANT_EPISODE_PREFIX_REGEX = Regex(
        "^(?:(?:S\\d{1,2}\\s*[-_.·]?\\s*)?E(?:P)?\\s*\\d{1,4}|Episode\\s*\\d{1,4}|第\\s*\\d{1,4}\\s*[集话話回期])\\s*[-_.·:：\\s]*",
        RegexOption.IGNORE_CASE
    )

    private val MULTI_SPACE_REGEX = Regex("\\s+")

    /**
     * 清洗视频展示标题：去除扩展名，对纯点号/下划线拼接的文件名自动还原为空格。
     */
    fun cleanDisplayTitle(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        val hadVideoExt = VIDEO_EXT_REGEX.containsMatchIn(trimmed)
        var s = VIDEO_EXT_REGEX.replace(trimmed, "").trim()

        // 仅当标题不含空白且包含下划线时将下划线转为空格
        if (!s.contains(' ') && s.contains('_')) {
            s = s.replace('_', ' ')
        }

        // 仅当标题不含空白、且（带视频扩展名含点号 或 出现 >= 2 个点号）且非英文缩写（如 S.H.I.E.L.D.）时将点号转空格
        val dotCount = s.count { it == '.' }
        if (!s.contains(' ') && (dotCount >= 2 || (hadVideoExt && dotCount >= 1))) {
            val parts = s.split('.').filter { it.isNotEmpty() }
            val looksLikeAcronym = parts.isNotEmpty() && parts.all { it.length == 1 }
            if (!looksLikeAcronym) {
                s = s.replace('.', ' ')
            }
        }

        return MULTI_SPACE_REGEX.replace(s, " ").trim()
    }

    /**
     * 清洗单集标题：若已通过独立角标展示集数，去掉标题开头重复的「第1集 / E01 / S01E01」前缀。
     * 若整条标题只有集数本身（无独立分集名），返回空串由调用方决定展示方式。
     */
    fun cleanEpisodeTitle(rawName: String?, indexNumber: Int? = null): String {
        val cleaned = cleanDisplayTitle(rawName)
        if (cleaned.isEmpty()) return ""
        val stripped = REDUNDANT_EPISODE_PREFIX_REGEX.replaceFirst(cleaned, "").trim()
        if (stripped.isNotEmpty()) return stripped
        // 若原始名称仅包含集数且没有额外标题，返回空串避免与角标重复
        return if (indexNumber != null) "" else cleaned
    }

    /**
     * 构造播放器顶部栏的「主标题 + 副标题」：
     * - 剧集：主标题为剧名，副标题为「第X季 第Y集 · 分集名」
     * - 电影/单视频：主标题为清洗后片名，副标题为「年份 · 分辨率」
     */
    fun formatPlayerHudTitles(item: BaseItemDto?): Pair<String, String> {
        if (item == null) return "" to ""
        val isEpisode = item.type.equals("Episode", ignoreCase = true) || !item.seriesName.isNullOrBlank()
        if (isEpisode) {
            val series = cleanDisplayTitle(item.seriesName)
            val epRaw = cleanDisplayTitle(item.name)
            val epNum = item.indexNumber?.takeIf { it > 0 }
            val seasonNum = item.parentIndexNumber?.takeIf { it > 0 }
            val cleanEp = cleanEpisodeTitle(item.name, epNum)
            val epLabel = when {
                seasonNum != null && epNum != null -> "第${seasonNum}季 第${epNum}集"
                epNum != null -> "第${epNum}集"
                else -> ""
            }
            val primary = series.ifBlank { epRaw }
            val secondary = when {
                series.isNotBlank() && epLabel.isNotBlank() && cleanEp.isNotBlank() -> "$epLabel · $cleanEp"
                series.isNotBlank() && epLabel.isNotBlank() -> epLabel
                series.isNotBlank() && cleanEp.isNotBlank() -> cleanEp
                series.isBlank() && epLabel.isNotBlank() -> epLabel
                else -> ""
            }
            return primary to secondary
        }

        val primary = cleanDisplayTitle(item.name)
        val res = PosterItemUi.resolveResolutionBadge(item)
        val secondary = buildList {
            item.productionYear?.takeIf { it > 0 }?.let { add(it.toString()) }
            res?.let { add(it) }
        }.joinToString(" · ")
        return primary to secondary
    }

    /**
     * 格式化单集副标题（用于首页继续观看/下一集）：避免「S1E03 · 第3集」重复。
     */
    fun formatEpisodeCompactSubtitle(
        seasonNumber: Int?,
        episodeNumber: Int?,
        episodeName: String?
    ): String? {
        val code = PosterItemUi.formatEpisodeBadge(seasonNumber, episodeNumber)
        val cleanEp = cleanEpisodeTitle(episodeName, episodeNumber)
        return when {
            code != null && cleanEp.isNotEmpty() -> "$code · $cleanEp"
            code != null -> code
            cleanEp.isNotEmpty() -> cleanEp
            else -> cleanDisplayTitle(episodeName).takeIf { it.isNotEmpty() }
        }
    }

    /**
     * 格式化评分与年份元数据（用于海报卡片副标题）。
     */
    fun formatPosterMeta(year: Int?, rating: Double?): String? {
        return buildList {
            if (year != null && year > 0) add(year.toString())
            if (rating != null && rating > 0.0) add(String.format(Locale.US, "★ %.1f", rating))
        }.takeIf { it.isNotEmpty() }?.joinToString("  ·  ")
    }

    /**
     * 紧跟片名右侧的紧凑单行元信息（如 `2024 · ★8.5`）。
     */
    fun formatInlinePosterMeta(year: Int?, rating: Double?): String? {
        return buildList {
            if (year != null && year > 0) add(year.toString())
            if (rating != null && rating > 0.0) add(String.format(Locale.US, "★%.1f", rating))
        }.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }
}
