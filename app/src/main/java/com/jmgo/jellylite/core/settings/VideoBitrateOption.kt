package com.jmgo.jellylite.core.settings

import java.util.Locale

/**
 * 播放码率 / 画质档位：
 * [ORIGINAL] 走原画直放（DirectPlay），其余档位通过 Jellyfin HLS 服务端转码限速。
 */
enum class VideoBitrateOption(
    val maxBitrateBps: Int?,
    val shortLabel: String,
    val displayLabel: String
) {
    ORIGINAL(null, "原画", "原画 (直放)"),
    MBPS_40(40_000_000, "40M", "40 Mbps (4K)"),
    MBPS_20(20_000_000, "20M", "20 Mbps (4K)"),
    MBPS_12(12_000_000, "12M", "12 Mbps (1080p)"),
    MBPS_8(8_000_000, "8M", "8 Mbps (1080p)"),
    MBPS_4(4_000_000, "4M", "4 Mbps (720p)"),
    MBPS_2(2_000_000, "2M", "2 Mbps (720p)"),
    MBPS_1_5(1_500_000, "1.5M", "1.5 Mbps (480p)");

    val isDirectPlay: Boolean
        get() = maxBitrateBps == null

    companion object {
        fun fromNameOrDefault(raw: String?): VideoBitrateOption {
            if (raw.isNullOrBlank()) return ORIGINAL
            return runCatching { valueOf(raw) }.getOrDefault(ORIGINAL)
        }

        /**
         * 根据片源自身码率过滤高于片源的无意义转码档位；片源码率未知时展示全部档位。
         */
        fun availableOptions(sourceBitrateBps: Int?): List<VideoBitrateOption> {
            if (sourceBitrateBps == null || sourceBitrateBps <= 0) {
                return entries
            }
            return entries.filter { option ->
                option.maxBitrateBps == null || option.maxBitrateBps < sourceBitrateBps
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
