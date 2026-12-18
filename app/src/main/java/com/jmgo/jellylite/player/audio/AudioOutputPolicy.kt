package com.jmgo.jellylite.player.audio

import com.jmgo.jellylite.core.settings.AudioPassthroughMode
import com.jmgo.jellylite.core.settings.PlaybackSettings
import com.jmgo.jellylite.player.capability.DeviceMediaCapabilities
import com.jmgo.jellylite.player.capability.DolbyAudioFormat
import kotlinx.coroutines.flow.first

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
        val mode = playbackSettings.audioPassthroughMode.first()
        val formats = when (mode) {
            AudioPassthroughMode.AUTO -> capabilities.dolbyAudioPassthrough()
            AudioPassthroughMode.PASSTHROUGH -> DolbyAudioFormat.entries.toSet()
            AudioPassthroughMode.DECODE -> emptySet()
        }
        return AudioOutputDecision(passthrough = formats)
    }

    fun toMpvAudioSpdif(decision: AudioOutputDecision): String =
        formatSpdif(decision.passthrough)

    companion object {
        fun formatSpdif(formats: Set<DolbyAudioFormat>): String {
            if (formats.isEmpty()) return ""
            val tokens = linkedSetOf<String>()
            if (DolbyAudioFormat.AC3 in formats) tokens += "ac3"
            if (DolbyAudioFormat.EAC3 in formats || DolbyAudioFormat.EAC3_JOC in formats) {
                tokens += "eac3"
            }
            if (DolbyAudioFormat.TRUEHD in formats) tokens += "truehd"
            return tokens.joinToString(",")
        }
    }
}
