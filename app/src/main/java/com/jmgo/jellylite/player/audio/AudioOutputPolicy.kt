package com.jmgo.jellylite.player.audio

import com.jmgo.jellylite.core.settings.PlaybackSettings
import com.jmgo.jellylite.player.capability.DeviceMediaCapabilities
import com.jmgo.jellylite.player.capability.DolbyAudioFormat

/**
 * 音频输出直通决策结果（DESIGN §4.4）。
 */
data class AudioOutputDecision(
    val passthrough: Set<DolbyAudioFormat>
)

/**
 * 杜比音效输出策略器（DESIGN §4.4）。
 * 结合设备直通能力与用户设置决定允许直通的音频格式，或回退软解 PCM。
 */
class AudioOutputPolicy(
    private val capabilities: DeviceMediaCapabilities,
    private val playbackSettings: PlaybackSettings
) {

    suspend fun decide(): AudioOutputDecision {
        TODO("M1: 结合 PlaybackSettings 与 DeviceMediaCapabilities 决策直通格式集合 (DESIGN §4.4)")
    }

    fun toMpvAudioSpdif(decision: AudioOutputDecision): String {
        TODO("M1: 将允许直通的格式集合映射为 mpv audio-spdif 参数值如 ac3,eac3,truehd (DESIGN §4.4)")
    }
}
