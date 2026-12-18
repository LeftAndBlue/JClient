package com.jmgo.jellylite.ui.detail

import com.jmgo.jellylite.core.network.dto.MediaSourceInfo

/**
 * 将 MediaSourceInfo 视频/音频流字段映射为可读规格角标列表（DESIGN §2 & §4.3/§4.4）。
 */
object MediaBadgeResolver {

    fun resolve(mediaSource: MediaSourceInfo): List<MediaBadge> {
        TODO("M1: 根据 Width/VideoRangeType/DvProfile/Codec/AudioSpatialFormat 映射角标列表 (DESIGN §2)")
    }
}
