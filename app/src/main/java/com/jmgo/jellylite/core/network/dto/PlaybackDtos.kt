package com.jmgo.jellylite.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// DESIGN §3.2-D/E/F 播放、进度同步与歌词 DTO

@Serializable
data class PlaybackInfoRequest(
    @SerialName("UserId") val userId: String? = null,
    @SerialName("AutoOpenLiveStream") val autoOpenLiveStream: Boolean? = null
)

@Serializable
data class PlaybackInfoResponse(
    @SerialName("MediaSources") val mediaSources: List<MediaSourceInfo>? = null,
    @SerialName("PlaySessionId") val playSessionId: String? = null
)

@Serializable
data class PlaybackReport(
    @SerialName("ItemId") val itemId: String,
    @SerialName("MediaSourceId") val mediaSourceId: String? = null,
    @SerialName("PlaySessionId") val playSessionId: String? = null,
    @SerialName("LiveStreamId") val liveStreamId: String? = null,
    @SerialName("PositionTicks") val positionTicks: Long? = null,
    @SerialName("IsPaused") val isPaused: Boolean? = null,
    @SerialName("CanSeek") val canSeek: Boolean? = null,
    @SerialName("PlayMethod") val playMethod: String? = "DirectPlay"
)

@Serializable
data class LyricDto(
    @SerialName("Lyrics") val lyrics: List<LyricLine>? = null
)

@Serializable
data class LyricLine(
    @SerialName("Text") val text: String? = null,
    @SerialName("Start") val start: Long? = null
)

@Serializable
data class MediaSegmentQueryResult(
    @SerialName("Items") val items: List<MediaSegmentDto>? = null,
    @SerialName("TotalRecordCount") val totalRecordCount: Int? = null
)

@Serializable
data class MediaSegmentDto(
    @SerialName("Id") val id: String? = null,
    @SerialName("ItemId") val itemId: String? = null,
    @SerialName("Type") val type: String? = null,
    @SerialName("StartTicks") val startTicks: Long? = null,
    @SerialName("EndTicks") val endTicks: Long? = null
)
