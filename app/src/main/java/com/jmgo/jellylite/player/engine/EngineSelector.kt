package com.jmgo.jellylite.player.engine

import android.util.Log
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaSourceInfo
import com.jmgo.jellylite.core.settings.DolbyVisionEngineMode
import com.jmgo.jellylite.core.settings.PlaybackSettings
import com.jmgo.jellylite.player.capability.DeviceMediaCapabilities
import com.jmgo.jellylite.player.capability.DolbyVisionInfo
import com.jmgo.jellylite.player.exo.ExoEngine
import com.jmgo.jellylite.player.mpv.MpvEngine
import kotlinx.coroutines.flow.first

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

    data class Decision(
        val useExo: Boolean,
        val reason: String,
        val warning: String? = null
    )

    suspend fun select(item: BaseItemDto, mediaSource: MediaSourceInfo): EngineChoice {
        val videoStream = mediaSource.mediaStreams
            ?.firstOrNull { it.type.equals("Video", ignoreCase = true) }
            ?: item.mediaStreams?.firstOrNull { it.type.equals("Video", ignoreCase = true) }

        val dvInfo = videoStream?.let { DolbyVisionInfo.from(it) }
        val mode = playbackSettings.dolbyVisionEngineMode.first()

        Log.i(
            TAG,
            "displayHdrTypes=${capabilities.displayHdrTypes().contentToString()}, dvProfile=${dvInfo?.profile}, mode=$mode"
        )

        val decision = decide(dvInfo, mode) { profile ->
            capabilities.hasDolbyVisionDecoder(profile)
        }
        val engine: PlaybackEngine = if (decision.useExo) exoEngine else mpvEngine
        return EngineChoice(
            engine = engine,
            reason = decision.reason,
            warning = decision.warning
        )
    }

    fun selectForTranscode(): EngineChoice = EngineChoice(
        engine = mpvEngine,
        reason = "码率转码 HLS 流走 libmpv 播放"
    )

    companion object {
        private const val TAG = "EngineSelector"
        const val WARNING_P5_UNSUPPORTED = "设备不支持杜比视界，画面可能偏色"

        fun decide(
            dv: DolbyVisionInfo?,
            mode: DolbyVisionEngineMode,
            hasDecoder: (Int?) -> Boolean
        ): Decision {
            if (mode == DolbyVisionEngineMode.FORCE_MPV) {
                return Decision(useExo = false, reason = "设置已强制使用 libmpv")
            }
            if (dv == null) {
                return Decision(useExo = false, reason = "非杜比视界片源")
            }
            val profile = dv.profile
            if ((profile == 5 || profile == 8) && hasDecoder(profile)) {
                return Decision(useExo = true, reason = "杜比视界 Profile $profile 走 ExoPlayer 硬解")
            }
            val warning = if (profile == 5) WARNING_P5_UNSUPPORTED else null
            val reason = when {
                profile == 7 -> "杜比视界 Profile 7 双层走 libmpv 播放基础层"
                profile == 5 || profile == 8 -> "设备缺少杜比视界解码器，回退 libmpv"
                else -> "杜比视界 Profile ${profile ?: "未知"} 回退 libmpv"
            }
            return Decision(useExo = false, reason = reason, warning = warning)
        }
    }
}
