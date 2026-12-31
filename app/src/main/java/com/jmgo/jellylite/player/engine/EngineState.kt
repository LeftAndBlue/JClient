package com.jmgo.jellylite.player.engine

/**
 * 画面比例模式。
 */
enum class AspectRatioMode {
    FIT,
    RATIO_16_9,
    FILL
}

/**
 * 音轨 / 字幕轨道元数据（DESIGN §2 Video 模块 & §4.3）。
 */
data class EngineTrack(
    val id: Int,
    val type: String,
    val title: String? = null,
    val lang: String? = null,
    val external: Boolean = false,
    val selected: Boolean = false
)

/**
 * PlaybackEngine 对外暴露的统一只读播放状态快照（DESIGN §1.2）。
 */
data class EngineState(
    val positionSec: Double = 0.0,
    val durationSec: Double = 0.0,
    val paused: Boolean = false,
    val idle: Boolean = true,
    val mode: PlaybackMode = PlaybackMode.VIDEO,
    val audioTracks: List<EngineTrack> = emptyList(),
    val subtitleTracks: List<EngineTrack> = emptyList(),
    val speed: Double = 1.0,
    val aspectRatioMode: AspectRatioMode = AspectRatioMode.FIT,
    val videoAspectRatio: Float = 0f,
    val videoFrameRate: Float = 0f,
    val firstFrameRendered: Boolean = false
)
