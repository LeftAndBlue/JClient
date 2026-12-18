package com.jmgo.jellylite.player.engine

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaSourceInfo
import com.jmgo.jellylite.core.settings.PlaybackSettings
import com.jmgo.jellylite.player.capability.DeviceMediaCapabilities
import com.jmgo.jellylite.player.exo.ExoEngine
import com.jmgo.jellylite.player.mpv.MpvEngine

/**
 * 内核选择结果（DESIGN §4.3）。
 */
data class EngineChoice(
    val engine: PlaybackEngine,
    val reason: String,
    val warning: String? = null
)

/**
 * 杜比视界双内核选择器（DESIGN §4.3）：
 * P5/P8 + 检测到 video/dolby-vision 解码器 + AUTO 设置 -> ExoEngine；其余回退 MpvEngine。
 */
class EngineSelector(
    private val mpvEngine: MpvEngine,
    private val exoEngine: ExoEngine,
    private val capabilities: DeviceMediaCapabilities,
    private val playbackSettings: PlaybackSettings
) {

    suspend fun select(item: BaseItemDto, mediaSource: MediaSourceInfo): EngineChoice {
        TODO("M1: 按 DESIGN §4.3 规则判定走 ExoEngine 或 MpvEngine，并在 P5 回退时给出 warning")
    }
}
