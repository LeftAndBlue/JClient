package com.jmgo.jellylite.player.subtitle

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaStream
import com.jmgo.jellylite.core.settings.SubtitleLanguagePreference
import com.jmgo.jellylite.core.settings.SubtitleTrackPreference
import com.jmgo.jellylite.player.engine.EngineTrack
import java.util.Locale

/**
 * 字幕自动匹配与剧集记忆选择器（纯 Kotlin，跨 ExoPlayer / libmpv 通用）。
 *
 * 优先级：
 * 1. 当前剧集（按 seriesId）或当前影片（按 itemId）已记忆的用户手动选择（包含“关闭字幕”）；
 * 2. 设置页全局默认字幕语言策略（中文优先 / 跟随媒体默认 / 英文优先 / 默认关闭）；
 * 3. 媒体自身默认字幕（Jellyfin DefaultSubtitleStreamIndex / IsDefault）。
 */
object SubtitleTrackMatcher {

    private val EPISODE_NOISE_REGEX = Regex(
        pattern = """(?i)\b(?:s\d{1,2}e\d{1,3}|ep?\d{1,3}|\d{1,2}x\d{1,3}|1080p|2160p|720p|4k|x264|x265|hevc|h\.?264|h\.?265|web-?dl|webrip|bluray|bdrip|remux)\b"""
    )
    private val NON_WORD_REGEX = Regex("""[^\p{L}\p{N}\u4e00-\u9fff]+""")

    private val CHINESE_LANG_CODES = setOf(
        "zh", "chi", "zho", "cmn", "yue", "chs", "cht", "zh-cn", "zh-sg",
        "zh-tw", "zh-hk", "zh-mo", "zh-hans", "zh-hant", "zh_cn", "zh_tw",
        "zh_hk", "zh_hans", "zh_hant", "sc", "tc"
    )
    private val SIMPLIFIED_TOKENS = setOf(
        "chs", "sc", "gb", "zh-cn", "zh-sg", "zh-hans", "zh_cn", "zh_hans",
        "simplified", "简体", "简中", "简日", "简英", "简韩", "简繁"
    )
    private val TRADITIONAL_TOKENS = setOf(
        "cht", "tc", "big5", "zh-tw", "zh-hk", "zh-mo", "zh-hant", "zh_tw", "zh_hk", "zh_hant",
        "traditional", "繁体", "繁體", "繁中", "繁日", "繁英"
    )
    private val BILINGUAL_KEYWORDS = listOf("双语", "雙語", "中英", "中日", "中韩", "简英", "简日", "繁英", "繁日", "bilingual")
    private val FORCED_OR_SIGNS_KEYWORDS = listOf("forced", "signs", "songs", "屏幕", "注释", "註釋", "歌词", "歌詞")
    private val ENGLISH_LANG_CODES = setOf("en", "eng", "en-us", "en-gb", "en_us", "en_gb")
    private val JAPANESE_LANG_CODES = setOf("ja", "jpn", "jp")
    private val KOREAN_LANG_CODES = setOf("ko", "kor", "kr")

    /**
     * 剧集按 seriesId 共享字幕记忆，电影等独立条目按 itemId 记忆。
     */
    fun memoryKey(item: BaseItemDto?): String? {
        if (item == null) return null
        val seriesId = item.seriesId?.trim()
        if (!seriesId.isNullOrEmpty()) {
            return "series:$seriesId"
        }
        val itemId = item.id.trim()
        return if (itemId.isNotEmpty()) "item:$itemId" else null
    }

    /**
     * 将用户在当前播放页的手动选择（含关闭字幕 trackId < 0）编码为可跨集复用的偏好指纹。
     */
    fun buildPreferenceFromSelection(
        trackId: Int,
        tracks: List<EngineTrack>,
        nowMs: Long = System.currentTimeMillis()
    ): SubtitleTrackPreference {
        if (trackId < 0) {
            return SubtitleTrackPreference(disabled = true, updatedAtMs = nowMs)
        }
        val idx = tracks.indexOfFirst { it.id == trackId }
        if (idx < 0) {
            return SubtitleTrackPreference(disabled = false, updatedAtMs = nowMs)
        }
        val track = tracks[idx]
        val broad = broadLanguageGroup(track.lang, track.title)
        val groupOrdinal = tracks.take(idx).count { candidate ->
            candidate.external == track.external &&
                broadLanguageGroup(candidate.lang, candidate.title) == broad
        }
        return SubtitleTrackPreference(
            disabled = false,
            lang = track.lang?.trim()?.takeIf { it.isNotEmpty() },
            title = track.title?.trim()?.takeIf { it.isNotEmpty() },
            external = track.external,
            groupOrdinal = groupOrdinal,
            trackIndex = idx,
            updatedAtMs = nowMs
        )
    }

    /**
     * 根据已加载字幕轨、剧集记忆、全局语言偏好与媒体默认轨，计算应自动选中的字幕轨 ID。
     *
     * 返回值含义：
     * - `null`：暂不干预（如轨道列表为空、外挂字幕尚未加载完成、或跟随默认且无明确默认轨）；
     * - `-1`：明确关闭字幕；
     * - `>= 0`：选中对应的 `EngineTrack.id`。
     */
    fun selectBestTrack(
        tracks: List<EngineTrack>,
        savedPreference: SubtitleTrackPreference?,
        languagePreference: SubtitleLanguagePreference,
        mediaStreams: List<MediaStream> = emptyList(),
        mediaDefaultStreamIndex: Int? = null,
        awaitingExternalSubtitles: Boolean = false
    ): Int? {
        if (tracks.isEmpty()) return null

        // 1. 剧集 / 条目记忆优先
        if (savedPreference != null) {
            if (savedPreference.disabled) {
                return -1
            }
            // 若记忆的是外挂字幕且外挂字幕还在加载中，先等待，避免误锁内嵌轨
            if (savedPreference.external && awaitingExternalSubtitles) {
                return null
            }
            val matched = matchSavedPreference(tracks, savedPreference)
            if (matched != null) {
                return matched.id
            }
            // 若当前还在等待外挂字幕，且现有内嵌轨未命中记忆，继续等待外挂轨到达
            if (awaitingExternalSubtitles) {
                return null
            }
        }

        // 2. 全局默认语言策略
        return when (languagePreference) {
            SubtitleLanguagePreference.OFF -> -1
            SubtitleLanguagePreference.CHINESE -> {
                val bestChinese = findBestChineseTrack(tracks)
                if (bestChinese != null) {
                    bestChinese.id
                } else if (awaitingExternalSubtitles) {
                    null
                } else {
                    findMediaDefaultTrack(tracks, mediaStreams, mediaDefaultStreamIndex)?.id
                }
            }
            SubtitleLanguagePreference.ENGLISH -> {
                val bestEnglish = findBestEnglishTrack(tracks)
                if (bestEnglish != null) {
                    bestEnglish.id
                } else if (awaitingExternalSubtitles) {
                    null
                } else {
                    findMediaDefaultTrack(tracks, mediaStreams, mediaDefaultStreamIndex)?.id
                }
            }
            SubtitleLanguagePreference.FOLLOW_MEDIA -> {
                val defaultTrack = findMediaDefaultTrack(tracks, mediaStreams, mediaDefaultStreamIndex)
                if (defaultTrack != null) {
                    defaultTrack.id
                } else if (awaitingExternalSubtitles) {
                    null
                } else {
                    null
                }
            }
        }
    }

    private fun matchSavedPreference(
        tracks: List<EngineTrack>,
        pref: SubtitleTrackPreference
    ): EngineTrack? {
        val prefVariant = detailedLanguageVariant(pref.lang, pref.title)
        val prefBroad = broadLanguageGroup(pref.lang, pref.title)
        val prefNormTitle = normalizeTitle(pref.title)
        val prefTokens = titleTokens(prefNormTitle)
        val prefHasMetadata = prefNormTitle.isNotEmpty() || prefBroad != null

        var bestTrack: EngineTrack? = null
        var bestScore = Int.MIN_VALUE

        tracks.forEachIndexed { idx, track ->
            var score = 0
            val trackVariant = detailedLanguageVariant(track.lang, track.title)
            val trackBroad = broadLanguageGroup(track.lang, track.title)
            val trackNormTitle = normalizeTitle(track.title)
            val trackTokens = titleTokens(trackNormTitle)

            if (prefNormTitle.isNotEmpty() && trackNormTitle.isNotEmpty()) {
                if (prefNormTitle == trackNormTitle) {
                    score += 100
                } else if (prefTokens.isNotEmpty() && trackTokens.isNotEmpty()) {
                    val overlap = prefTokens.intersect(trackTokens).size
                    if (overlap > 0) {
                        val ratio = overlap.toDouble() / maxOf(prefTokens.size, trackTokens.size)
                        score += (20 + (ratio * 50).toInt())
                    }
                }
            }

            if (prefVariant != null && trackVariant != null) {
                if (prefVariant == trackVariant) {
                    score += 55
                } else if (prefBroad != null && prefBroad == trackBroad) {
                    score += 35
                } else {
                    // 明确不同语种时惩罚，防止把英文误匹配到用户选过的中文
                    score -= 40
                }
            } else if (prefBroad != null && trackBroad != null) {
                if (prefBroad == trackBroad) {
                    score += 40
                } else {
                    score -= 40
                }
            }

            if (track.external == pref.external) {
                score += 25
            }

            val trackGroupOrdinal = tracks.take(idx).count { candidate ->
                candidate.external == track.external &&
                    broadLanguageGroup(candidate.lang, candidate.title) == trackBroad
            }
            if (track.external == pref.external &&
                trackBroad == prefBroad &&
                trackGroupOrdinal == pref.groupOrdinal
            ) {
                score += 20
            }

            if (idx == pref.trackIndex) {
                score += if (!prefHasMetadata && track.external == pref.external) 70 else 10
            }

            if (score > bestScore) {
                bestScore = score
                bestTrack = track
            }
        }

        val threshold = if (prefHasMetadata) 45 else 60
        return if (bestScore >= threshold) bestTrack else null
    }

    private fun findBestChineseTrack(tracks: List<EngineTrack>): EngineTrack? {
        var best: EngineTrack? = null
        var bestScore = Int.MIN_VALUE

        tracks.forEachIndexed { idx, track ->
            val broad = broadLanguageGroup(track.lang, track.title)
            if (broad != "zh") return@forEachIndexed

            var score = 100
            val variant = detailedLanguageVariant(track.lang, track.title)
            score += when (variant) {
                "zh-hans" -> 35
                "zh" -> 20
                "zh-hant" -> 12
                else -> 0
            }
            val lowerTitle = track.title.orEmpty().lowercase(Locale.ROOT)
            if (BILINGUAL_KEYWORDS.any { lowerTitle.contains(it) }) {
                score += 18
            }
            if (!isForcedOrSigns(track.title)) {
                score += 15
            } else {
                score -= 25
            }
            if (track.external) {
                score += 6
            }
            // 同分时保持靠前的轨道顺序
            score -= idx.coerceAtMost(20) / 10

            if (score > bestScore) {
                bestScore = score
                best = track
            }
        }
        return best
    }

    private fun findBestEnglishTrack(tracks: List<EngineTrack>): EngineTrack? {
        var best: EngineTrack? = null
        var bestScore = Int.MIN_VALUE

        tracks.forEachIndexed { idx, track ->
            val broad = broadLanguageGroup(track.lang, track.title)
            if (broad != "en") return@forEachIndexed

            var score = 100
            val lowerTitle = track.title.orEmpty().lowercase(Locale.ROOT)
            if (!isForcedOrSigns(track.title)) {
                score += 15
            } else {
                score -= 25
            }
            if (lowerTitle.contains("sdh") || lowerTitle.contains("cc")) {
                score -= 5
            }
            if (track.external) {
                score += 5
            }
            score -= idx.coerceAtMost(20) / 10

            if (score > bestScore) {
                bestScore = score
                best = track
            }
        }
        return best
    }

    private fun findMediaDefaultTrack(
        tracks: List<EngineTrack>,
        mediaStreams: List<MediaStream>,
        mediaDefaultStreamIndex: Int?
    ): EngineTrack? {
        val subtitleStreams = mediaStreams.filter { it.type.equals("Subtitle", ignoreCase = true) }
        val defaultStream = mediaDefaultStreamIndex?.let { idx ->
            subtitleStreams.firstOrNull { it.index == idx }
        } ?: subtitleStreams.firstOrNull { it.isDefault == true }

        if (defaultStream != null) {
            val streamExternal = defaultStream.isExternal == true
            val streamTitle = defaultStream.displayTitle?.takeIf { it.isNotBlank() }
                ?: defaultStream.title?.takeIf { it.isNotBlank() }
            val streamLang = defaultStream.language
            val streamOrderInExternalGroup = subtitleStreams
                .filter { (it.isExternal == true) == streamExternal }
                .indexOfFirst { it.index == defaultStream.index }
                .coerceAtLeast(0)

            val syntheticPref = SubtitleTrackPreference(
                disabled = false,
                lang = streamLang,
                title = streamTitle,
                external = streamExternal,
                groupOrdinal = streamOrderInExternalGroup,
                trackIndex = subtitleStreams.indexOfFirst { it.index == defaultStream.index }.coerceAtLeast(0)
            )
            matchSavedPreference(tracks, syntheticPref)?.let { return it }

            // 回退按同类型（内嵌/外挂）顺序定位
            val sameExtTracks = tracks.filter { it.external == streamExternal }
            sameExtTracks.getOrNull(streamOrderInExternalGroup)?.let { return it }
        }
        return null
    }

    internal fun broadLanguageGroup(lang: String?, title: String?): String? {
        val variant = detailedLanguageVariant(lang, title) ?: return null
        return when {
            variant.startsWith("zh") -> "zh"
            else -> variant
        }
    }

    internal fun detailedLanguageVariant(lang: String?, title: String?): String? {
        val normLang = lang?.trim()?.lowercase(Locale.ROOT)?.replace('_', '-').orEmpty()
        val lowerTitle = title?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val tokens = titleTokens(lowerTitle)

        // 先检测简繁中文细节
        val isSimplified = normLang in setOf("zh-cn", "zh-sg", "zh-hans", "chs", "sc") ||
            tokens.any { it in SIMPLIFIED_TOKENS } ||
            lowerTitle.contains("简体") || lowerTitle.contains("简中") ||
            lowerTitle.contains("简日") || lowerTitle.contains("简英") || lowerTitle.contains("简韩")
        if (isSimplified) return "zh-hans"

        val isTraditional = normLang in setOf("zh-tw", "zh-hk", "zh-mo", "zh-hant", "cht", "tc") ||
            tokens.any { it in TRADITIONAL_TOKENS } ||
            lowerTitle.contains("繁体") || lowerTitle.contains("繁體") || lowerTitle.contains("繁中") ||
            lowerTitle.contains("繁日") || lowerTitle.contains("繁英")
        if (isTraditional) return "zh-hant"

        if (normLang in CHINESE_LANG_CODES ||
            normLang.startsWith("zh-") ||
            lowerTitle.contains("中文") || lowerTitle.contains("汉语") || lowerTitle.contains("國語") ||
            lowerTitle.contains("国语") || lowerTitle.contains("中英") || lowerTitle.contains("中日") ||
            lowerTitle.contains("中韩") || lowerTitle.contains("双语") || lowerTitle.contains("雙語") ||
            lowerTitle.contains("chinese") || lowerTitle.contains("mandarin") || lowerTitle.contains("cantonese")
        ) {
            return "zh"
        }

        if (normLang in ENGLISH_LANG_CODES || normLang.startsWith("en-") ||
            lowerTitle.contains("english") || lowerTitle.contains("英文") || lowerTitle.contains("英语")
        ) {
            return "en"
        }
        if (normLang in JAPANESE_LANG_CODES || normLang.startsWith("ja-") ||
            lowerTitle.contains("japanese") || lowerTitle.contains("日文") || lowerTitle.contains("日语")
        ) {
            return "ja"
        }
        if (normLang in KOREAN_LANG_CODES || normLang.startsWith("ko-") ||
            lowerTitle.contains("korean") || lowerTitle.contains("韩文") || lowerTitle.contains("韩语")
        ) {
            return "ko"
        }

        if (normLang.isNotEmpty() && normLang != "und" && normLang != "unknown") {
            return normLang.substringBefore('-')
        }
        return null
    }

    internal fun normalizeTitle(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val stripped = EPISODE_NOISE_REGEX.replace(raw.lowercase(Locale.ROOT), " ")
        return NON_WORD_REGEX.replace(stripped, " ").trim()
    }

    private fun titleTokens(normalized: String): Set<String> {
        if (normalized.isBlank()) return emptySet()
        return normalized.split(' ').filter { it.isNotEmpty() }.toSet()
    }

    private fun isForcedOrSigns(title: String?): Boolean {
        if (title.isNullOrBlank()) return false
        val lower = title.lowercase(Locale.ROOT)
        return FORCED_OR_SIGNS_KEYWORDS.any { lower.contains(it) }
    }
}
