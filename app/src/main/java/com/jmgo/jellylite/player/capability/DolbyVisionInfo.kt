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
            if (!stream.type.equals("Video", ignoreCase = true)) return null
            val rangeType = stream.videoRangeType
            val isDoviRange = rangeType?.startsWith("DOVI", ignoreCase = true) == true
            if (!isDoviRange && stream.dvProfile == null) return null

            return DolbyVisionInfo(
                profile = stream.dvProfile,
                level = stream.dvLevel,
                rpuPresent = stream.rpuPresentFlag == 1,
                elPresent = stream.elPresentFlag == 1,
                blPresent = stream.blPresentFlag == 1,
                blCompatibilityId = stream.dvBlSignalCompatibilityId,
                rangeType = rangeType
            )
        }
    }
}
