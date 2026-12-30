package com.jmgo.jellylite.player.engine

/**
 * 外挂字幕描述（DESIGN §3.2-D & §4.3）。
 */
data class ExternalSubtitle(
    val url: String,
    val title: String? = null,
    val lang: String? = null,
    val codec: String? = null,
    val isDefault: Boolean = false
)

/**
 * 跨内核统一播放请求参数（DESIGN §1.2 & §4.2/§4.3）。
 */
data class PlaybackRequest(
    val url: String,
    val startSec: Double? = null,
    val headers: Map<String, String> = emptyMap(),
    val externalSubtitles: List<ExternalSubtitle> = emptyList(),
    val mode: PlaybackMode = PlaybackMode.VIDEO,
    val initialSubtitleDisabled: Boolean = false
)
