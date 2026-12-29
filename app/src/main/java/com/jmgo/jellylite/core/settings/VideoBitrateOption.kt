package com.jmgo.jellylite.core.settings

import java.util.Locale

/**
 * 播放码率 / 画质档位：
 * [ORIGINAL] 走原画直放（DirectPlay），其余档位通过 Jellyfin HLS 服务端转码限速。
 */
enum class VideoBitrateOption(
    val maxBitrateBps: Int?,
    val maxWidth: Int?,
    val maxHeight: Int?,
    val shortLabel: String,
    val displayLabel: String
) {
    ORIGINAL(null, null, null, "原画", "原画 (直放)"),
    MBPS_40(40_000_000, 3840, 2160, "40M", "40 Mbps (4K)"),
    MBPS_20(20_000_000, 3840, 2160, "20M", "20 Mbps (4K)"),
    MBPS_12(12_000_000, 1920, 1080, "12M", "12 Mbps (1080p)"),
    MBPS_8(8_000_000, 1920, 1080, "8M", "8 Mbps (1080p)"),
    MBPS_4(4_000_000, 1280, 720, "4M", "4 Mbps (720p)"),
    MBPS_2(2_000_000, 1280, 720, "2M", "2 Mbps (720p)"),
    MBPS_1_5(1_500_000, 854, 480, "1.5M", "1.5 Mbps (480p)");

    val isDirectPlay: Boolean
        get() = maxBitrateBps == null

    companion object {
        fun fromNameOrDefault(raw: String?): VideoBitrateOption {
            if (raw.isNullOrBlank()) return ORIGINAL
            return runCatching { valueOf(raw) }.getOrDefault(ORIGINAL)
        }

        /**
         * 根据片源码率与分辨率过滤无意义档位；
         * 若片源为 4K 低码率（如 9 Mbps 4K HEVC/AV1），仍保留 12M (1080p) 等降分辨率服务端转码档位。
         */
        fun availableOptions(
            sourceBitrateBps: Int?,
            sourceWidth: Int? = null,
            sourceHeight: Int? = null
        ): List<VideoBitrateOption> {
            if (sourceBitrateBps == null || sourceBitrateBps <= 0) {
                return entries
            }
            val srcW = sourceWidth ?: 0
            val srcH = sourceHeight ?: 0
            return entries.filter { option ->
                val capBps = option.maxBitrateBps ?: return@filter true
                val downscalesResolution =
                    (option.maxWidth != null && srcW > option.maxWidth) ||
                        (option.maxHeight != null && srcH > option.maxHeight)
                capBps < sourceBitrateBps || downscalesResolution
            }
        }

        fun formatOriginalLabel(sourceBitrateBps: Int?): String {
            if (sourceBitrateBps == null || sourceBitrateBps <= 0) {
                return ORIGINAL.displayLabel
            }
            return if (sourceBitrateBps >= 1_000_000) {
                val mbps = sourceBitrateBps / 1_000_000.0
                String.format(Locale.US, "原画 (%.1f Mbps)", mbps)
            } else {
                val kbps = sourceBitrateBps / 1_000
                "原画 (${kbps} Kbps)"
            }
        }
    }
}
