package com.jmgo.jellylite.core.settings

import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * 全局默认字幕语言策略（仅在某部剧集/影片尚未有手动字幕记忆时生效）。
 */
enum class SubtitleLanguagePreference(val displayLabel: String) {
    CHINESE("中文优先"),
    FOLLOW_MEDIA("跟随媒体默认"),
    ENGLISH("英文优先"),
    OFF("默认关闭");

    fun next(delta: Int = 1): SubtitleLanguagePreference {
        val list = entries
        val idx = ((ordinal + delta) % list.size + list.size) % list.size
        return list[idx]
    }

    companion object {
        val DEFAULT: SubtitleLanguagePreference = CHINESE

        fun fromNameOrDefault(raw: String?): SubtitleLanguagePreference {
            if (raw.isNullOrBlank()) return DEFAULT
            return runCatching { valueOf(raw) }.getOrDefault(DEFAULT)
        }
    }
}

/**
 * 字幕字号缩放档位（ExoPlayer 与 libmpv 共用）。
 */
enum class SubtitleSizeOption(
    val scale: Double,
    val shortLabel: String,
    val displayLabel: String
) {
    SMALL(0.75, "小", "小（75%）"),
    STANDARD(1.0, "标准", "标准（100%）"),
    LARGE(1.25, "大", "大（125%）"),
    EXTRA_LARGE(1.5, "特大", "特大（150%）"),
    HUGE(1.75, "超大", "超大（175%）");

    fun next(delta: Int = 1): SubtitleSizeOption {
        val list = entries
        val idx = ((ordinal + delta) % list.size + list.size) % list.size
        return list[idx]
    }

    companion object {
        val DEFAULT: SubtitleSizeOption = STANDARD

        fun fromNameOrDefault(raw: String?): SubtitleSizeOption {
            if (raw.isNullOrBlank()) return DEFAULT
            return runCatching { valueOf(raw) }.getOrDefault(DEFAULT)
        }

        fun fromScale(scale: Double): SubtitleSizeOption {
            return entries.minByOrNull { abs(it.scale - scale) } ?: DEFAULT
        }
    }
}

/**
 * 字幕文字颜色预设。
 */
enum class SubtitleTextColor(
    val argb: Int,
    val mpvColor: String,
    val displayLabel: String
) {
    WHITE(0xFFFFFFFF.toInt(), "#FFFFFF", "纯白"),
    SOFT_WHITE(0xFFDCDCDC.toInt(), "#DCDCDC", "柔和浅灰"),
    YELLOW(0xFFFFE066.toInt(), "#FFE066", "暖黄"),
    CYAN(0xFF80E8FF.toInt(), "#80E8FF", "浅青");

    fun next(delta: Int = 1): SubtitleTextColor {
        val list = entries
        val idx = ((ordinal + delta) % list.size + list.size) % list.size
        return list[idx]
    }

    companion object {
        val DEFAULT: SubtitleTextColor = WHITE

        fun fromNameOrDefault(raw: String?): SubtitleTextColor {
            if (raw.isNullOrBlank()) return DEFAULT
            return runCatching { valueOf(raw) }.getOrDefault(DEFAULT)
        }
    }
}

/**
 * 字幕描边与背景样式预设。
 */
enum class SubtitleBackgroundStyle(val displayLabel: String) {
    OUTLINE("黑色描边"),
    SHADOW("柔和阴影"),
    TRANSLUCENT_BOX("半透明黑底");

    fun next(delta: Int = 1): SubtitleBackgroundStyle {
        val list = entries
        val idx = ((ordinal + delta) % list.size + list.size) % list.size
        return list[idx]
    }

    companion object {
        val DEFAULT: SubtitleBackgroundStyle = OUTLINE

        fun fromNameOrDefault(raw: String?): SubtitleBackgroundStyle {
            if (raw.isNullOrBlank()) return DEFAULT
            return runCatching { valueOf(raw) }.getOrDefault(DEFAULT)
        }
    }
}

/**
 * 字幕渲染样式配置快照（跨 ExoPlayer 与 libmpv 同步应用）。
 */
data class SubtitleStyleConfig(
    val size: SubtitleSizeOption = SubtitleSizeOption.DEFAULT,
    val bottomPosition: Int = DEFAULT_POSITION,
    val textColor: SubtitleTextColor = SubtitleTextColor.DEFAULT,
    val backgroundStyle: SubtitleBackgroundStyle = SubtitleBackgroundStyle.DEFAULT,
    val bold: Boolean = false
) {
    val scale: Double
        get() = size.scale

    val isDefaultAppearance: Boolean
        get() = textColor == SubtitleTextColor.WHITE &&
            backgroundStyle == SubtitleBackgroundStyle.OUTLINE &&
            !bold

    companion object {
        const val MIN_POSITION: Int = 70
        const val MAX_POSITION: Int = 100
        const val DEFAULT_POSITION: Int = 100
        const val POSITION_STEP: Int = 5

        val POSITION_PRESETS: List<Int> = listOf(100, 95, 90, 85, 80, 75, 70)

        val DEFAULT: SubtitleStyleConfig = SubtitleStyleConfig()

        fun clampPosition(pos: Int): Int = pos.coerceIn(MIN_POSITION, MAX_POSITION)

        fun cyclePosition(current: Int, delta: Int = 1): Int {
            val snapped = POSITION_PRESETS.minByOrNull { abs(it - current) } ?: DEFAULT_POSITION
            val curIdx = POSITION_PRESETS.indexOf(snapped).coerceAtLeast(0)
            val nextIdx = ((curIdx + delta) % POSITION_PRESETS.size + POSITION_PRESETS.size) % POSITION_PRESETS.size
            return POSITION_PRESETS[nextIdx]
        }

        fun formatPositionLabel(pos: Int): String {
            val safe = clampPosition(pos)
            return when (safe) {
                100 -> "底部（100%）"
                95 -> "偏底（95%）"
                90 -> "略高（90%）"
                70 -> "偏高（70%）"
                else -> "${safe}%"
            }
        }

        /**
         * 将 70..100 的垂直位置百分比映射为 Media3 SubtitleView 的 bottomPaddingFraction。
         * 100% 对应默认底部边距 0.08f；每上移 5% 增加 0.05f 底部留白。
         */
        fun exoBottomPaddingFraction(pos: Int): Float {
            val safe = clampPosition(pos)
            return (0.08f + (MAX_POSITION - safe) * 0.01f).coerceIn(0.05f, 0.45f)
        }
    }
}

/**
 * 针对某部剧集（按 seriesId）或单部影片（按 itemId）记录的用户字幕偏好。
 */
@Serializable
data class SubtitleTrackPreference(
    val disabled: Boolean = false,
    val lang: String? = null,
    val title: String? = null,
    val external: Boolean = false,
    val groupOrdinal: Int = 0,
    val trackIndex: Int = 0,
    val updatedAtMs: Long = 0L
)
