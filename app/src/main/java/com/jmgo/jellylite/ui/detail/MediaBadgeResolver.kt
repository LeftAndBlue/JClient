package com.jmgo.jellylite.ui.detail

import com.jmgo.jellylite.core.network.dto.MediaSourceInfo
import com.jmgo.jellylite.player.capability.DolbyVisionInfo

/**
 * 将 MediaSourceInfo 视频/音频流字段映射为可读规格角标列表（DESIGN §2 & §4.3/§4.4）。
 */
object MediaBadgeResolver {

    fun resolve(mediaSource: MediaSourceInfo): List<MediaBadge> {
        val streams = mediaSource.mediaStreams.orEmpty()
        val badges = linkedSetOf<MediaBadge>()

        val video = streams.firstOrNull { it.type.equals("Video", ignoreCase = true) }
        if (video != null) {
            if ((video.width ?: 0) >= 3800) {
                badges += MediaBadge.UHD_4K
            }
            if (DolbyVisionInfo.from(video) != null) {
                badges += MediaBadge.DOLBY_VISION
            }
            when (video.videoRangeType?.uppercase()) {
                "HDR10" -> badges += MediaBadge.HDR10
                "HDR10PLUS" -> badges += MediaBadge.HDR10_PLUS
                "HLG" -> badges += MediaBadge.HLG
            }
        }

        val audioStreams = streams.filter { it.type.equals("Audio", ignoreCase = true) }
        for (audio in audioStreams) {
            val spatial = audio.audioSpatialFormat
            val profile = audio.profile.orEmpty()
            val title = audio.displayTitle.orEmpty()
            val codec = audio.codec.orEmpty().lowercase()

            if (spatial.equals("DolbyAtmos", ignoreCase = true) ||
                profile.contains("Atmos", ignoreCase = true) ||
                title.contains("Atmos", ignoreCase = true)
            ) {
                badges += MediaBadge.DOLBY_ATMOS
            }
            when (codec) {
                "truehd" -> badges += MediaBadge.DOLBY_TRUEHD
                "eac3" -> badges += MediaBadge.DOLBY_DIGITAL_PLUS
                "ac3" -> badges += MediaBadge.DOLBY_DIGITAL
            }
            if (spatial.equals("DTSX", ignoreCase = true) ||
                title.contains("DTS:X", ignoreCase = true)
            ) {
                badges += MediaBadge.DTS_X
            }
        }

        return MediaBadge.entries.filter { it in badges }
    }
}
