package com.jmgo.jellylite.core.settings

/**
 * 服务端转码减负策略：
 * 针对一般硬件配置的客户端，默认将 4K / 高码率 / 10-bit 重编码及重型音轨交由 Jellyfin 服务端完成编码与缩放。
 */
enum class ServerTranscodeMode {
    /**
     * 智能服务端减负（默认）：
     * >1080P（2K/4K）、高码率(>15Mbps)、10-bit/HDR/DV P7/AV1/HEVC 或无直通的重型多声道音频，
     * 自动由 Jellyfin 服务端输出 1080P 8-bit H.264 + AAC 流；轻量 1080P 8-bit H.264 保持直放或零重编码混流。
     */
    SMART_SERVER,

    /**
     * 始终服务端编码：
     * 所有点播视频统一走 Jellyfin 服务端 HLS（≤1080P 8-bit H.264 + AAC），最大化降低客户端解码与内存负载。
     */
    ALWAYS_SERVER,

    /**
     * 原画直放优先：
     * 仅在设备缺少对应视频硬解能力或用户手动限码率时启用服务端转码。
     */
    DIRECT_FIRST;

    fun next(delta: Int = 1): ServerTranscodeMode {
        val all = entries
        val idx = ((ordinal + delta) % all.size + all.size) % all.size
        return all[idx]
    }

    companion object {
        val DEFAULT: ServerTranscodeMode = SMART_SERVER

        fun fromNameOrDefault(raw: String?): ServerTranscodeMode {
            if (raw.isNullOrBlank()) return DEFAULT
            return runCatching { valueOf(raw) }.getOrDefault(DEFAULT)
        }
    }
}
