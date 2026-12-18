package com.jmgo.jellylite.player.capability

import com.jmgo.jellylite.core.network.dto.MediaStream

/**
 * 片源视频流的杜比视界元数据快照（DESIGN §4.3）。
 */
data class DolbyVisionInfo(
    val profile: Int?,
    val level: Int?,
    val rpuPresent: Boolean,
    val elPresent: Boolean,
    val blPresent: Boolean,
    val blCompatibilityId: Int?,
    val rangeType: String?
) {
    companion object {
        fun from(stream: MediaStream): DolbyVisionInfo? {
            TODO("M1: 根据 VideoRangeType(DOVI*) 与 DvProfile 解析片源 DV 元数据 (DESIGN §4.3)")
        }
    }
}
