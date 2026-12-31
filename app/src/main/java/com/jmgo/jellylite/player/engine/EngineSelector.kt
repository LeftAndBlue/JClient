package com.jmgo.jellylite.player.engine

import android.util.Log
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaSourceInfo
import com.jmgo.jellylite.core.settings.DolbyVisionEngineMode
import com.jmgo.jellylite.core.settings.PlaybackSettings
import com.jmgo.jellylite.player.capability.DeviceHardwareProfile
import com.jmgo.jellylite.player.capability.DeviceMediaCapabilities
import com.jmgo.jellylite.player.capability.DolbyVisionInfo
import com.jmgo.jellylite.player.exo.ExoEngine
import com.jmgo.jellylite.player.mpv.MpvEngine
import com.jmgo.jellylite.player.video.PlaybackSafetyGuard
import kotlinx.coroutines.flow.first

enum class StreamStrategy {
    DIRECT_PLAY,
    TRANSCODE_HLS
}

/**
 * 播放内核与推流策略选择结果（DESIGN §4.3）。
 */
data class EngineChoice(
    val engine: PlaybackEngine,
    val streamStrategy: StreamStrategy = StreamStrategy.DIRECT_PLAY,
    val autoMaxBitrateBps: Int? = null,
    val reason: String,
    val warning: String? = null
)

/**
 * 硬件能力自适应播放内核与推流策略选择器：
 * 根据运行时检测到的设备芯片平台、各编码硬解分辨率/10-bit 能力与片源特征，自动在
 * 「ExoPlayer 原生硬解直放 / 服务端 HLS 转码推流 / libmpv 安全模式」之间选择最稳、画质最佳的方案。
 */
class EngineSelector(
    private val mpvEngine: MpvEngine,
    private val exoEngine: ExoEngine,
    private val capabilities: DeviceMediaCapabilities,
    private val playbackSettings: PlaybackSettings,
    private val safetyGuard: PlaybackSafetyGuard? = null
) {

    data class Decision(
        val useExo: Boolean,
        val streamStrategy: StreamStrategy = StreamStrategy.DIRECT_PLAY,
        val autoMaxBitrateBps: Int? = null,
        val reason: String,
        val warning: String? = null
    )

    suspend fun select(item: BaseItemDto, mediaSource: MediaSourceInfo): EngineChoice {
        val streams = mediaSource.mediaStreams ?: item.mediaStreams.orEmpty()
        val videoStream = streams.firstOrNull { it.type.equals("Video", ignoreCase = true) }
        val hasAssSubtitle = streams.any {
            it.type.equals("Subtitle", ignoreCase = true) &&
                (it.codec.equals("ass", ignoreCase = true) || it.codec.equals("ssa", ignoreCase = true))
        }

        val dvInfo = videoStream?.let { DolbyVisionInfo.from(it) }
        val mode = playbackSettings.dolbyVisionEngineMode.first()
        val profile = capabilities.hardwareProfile

        val width = videoStream?.width ?: item.width ?: 0
        val height = videoStream?.height ?: item.height ?: 0
        val codec = videoStream?.codec
        val bitDepth = videoStream?.bitDepth
        val container = mediaSource.container

        Log.i(
            TAG,
            "soc=${profile.socVendor}, tv=${profile.isTvDevice}, codec=$codec ${width}x${height} ${bitDepth ?: 8}bit, " +
                "container=$container, dvProfile=${dvInfo?.profile}, ass=$hasAssSubtitle, mode=$mode"
        )

        val decision = decide(
            dv = dvInfo,
            mode = mode,
            hardwareProfile = profile,
            videoCodec = codec,
            width = width,
            height = height,
            bitDepth = bitDepth,
            container = container,
            hasAssSubtitle = hasAssSubtitle,
            mpvCircuitBroken = safetyGuard?.isMpvCircuitBroken() == true
        ) { dvProfile ->
            capabilities.hasDolbyVisionDecoder(dvProfile)
        }
        Log.i(TAG, "selected: useExo=${decision.useExo}, strategy=${decision.streamStrategy}, reason=${decision.reason}")

        val engine: PlaybackEngine = if (decision.useExo) exoEngine else mpvEngine
        return EngineChoice(
            engine = engine,
            streamStrategy = decision.streamStrategy,
            autoMaxBitrateBps = decision.autoMaxBitrateBps,
            reason = decision.reason,
            warning = decision.warning
        )
    }

    suspend fun selectForTranscode(): EngineChoice {
        val mode = playbackSettings.dolbyVisionEngineMode.first()
        val circuitBroken = safetyGuard?.isMpvCircuitBroken() == true
        val useExo = when (mode) {
            DolbyVisionEngineMode.FORCE_MPV -> false
            DolbyVisionEngineMode.PREFER_EXO -> true
            DolbyVisionEngineMode.AUTO -> circuitBroken || capabilities.hardwareProfile.preferNativeSurfaceEngine
        }
        return EngineChoice(
            engine = if (useExo) exoEngine else mpvEngine,
            streamStrategy = StreamStrategy.TRANSCODE_HLS,
            reason = if (useExo) "转码 HLS 流走 ExoPlayer 原生硬解" else "转码 HLS 流走 libmpv 播放"
        )
    }

    companion object {
        private const val TAG = "EngineSelector"
        const val WARNING_P5_UNSUPPORTED = "设备不支持杜比视界，画面可能偏色"
        const val WARNING_AUTO_TRANSCODE = "设备不支持该视频编码硬解，已自动切换服务端转码推流"
        const val WARNING_MPV_CIRCUIT_BROKEN = "检测到上次 libmpv 播放异常，已启用 ExoPlayer 防卡死保护模式"

        private val EXO_FRIENDLY_CONTAINERS = setOf(
            "mkv", "matroska", "mp4", "m4v", "mov", "webm", "ts", "m2ts", "mpegts", "flv", "avi", "mp4,m4a,3gp,3g2,mj2"
        )

        fun isExoFriendlyContainer(container: String?): Boolean {
            val norm = container?.lowercase()?.trim().orEmpty()
            if (norm.isEmpty()) return true
            return norm.split(',').any { it.trim() in EXO_FRIENDLY_CONTAINERS }
        }

        /**
         * 判断杜比视界片源是否具备 Media3 ExoPlayer 可自动回退硬解的兼容基础层（HDR10 / SDR / HLG）：
         * - Profile 8（最常见 4K WEB-DL）与 Profile 4 可回退至 HEVC 10-bit 基础层；
         * - Profile 9 可回退至 H.264 基础层。
         */
        fun canExoDecodeDvBaseLayer(
            dv: DolbyVisionInfo,
            hardwareProfile: DeviceHardwareProfile,
            container: String?,
            width: Int,
            height: Int,
            bitDepth: Int?
        ): Boolean {
            if (!isExoFriendlyContainer(container) || !dv.blPresent) return false
            return when (dv.profile) {
                8 -> {
                    val compatibleBl = dv.blCompatibilityId == null ||
                        dv.blCompatibilityId in setOf(1, 2, 4)
                    compatibleBl && hardwareProfile.supportsHardwareVideo("hevc", width, height, bitDepth ?: 10)
                }
                4 -> hardwareProfile.supportsHardwareVideo("hevc", width, height, bitDepth ?: 10)
                9 -> hardwareProfile.supportsHardwareVideo("h264", width, height, bitDepth ?: 8)
                else -> false
            }
        }

        fun decide(
            dv: DolbyVisionInfo?,
            mode: DolbyVisionEngineMode,
            hardwareProfile: DeviceHardwareProfile? = null,
            videoCodec: String? = null,
            width: Int = 0,
            height: Int = 0,
            bitDepth: Int? = null,
            container: String? = null,
            hasAssSubtitle: Boolean = false,
            mpvCircuitBroken: Boolean = false,
            hasDecoder: (Int?) -> Boolean
        ): Decision {
            if (mode == DolbyVisionEngineMode.FORCE_MPV) {
                return Decision(useExo = false, reason = "设置已强制使用 libmpv")
            }

            // 熔断保护：若上次 libmpv 触发黑屏/系统卡死，AUTO 模式下自动锁定 ExoPlayer + 必要时服务端转码
            if (mpvCircuitBroken && mode == DolbyVisionEngineMode.AUTO) {
                val canDirectHw = when {
                    hardwareProfile == null -> dv == null || ((dv.profile == 5 || dv.profile == 8) && hasDecoder(dv.profile))
                    dv == null -> videoCodec.isNullOrBlank() ||
                        (isExoFriendlyContainer(container) &&
                            hardwareProfile.supportsHardwareVideo(videoCodec, width, height, bitDepth))
                    (dv.profile == 5 || dv.profile == 8) && hasDecoder(dv.profile) ->
                        isExoFriendlyContainer(container)
                    else -> canExoDecodeDvBaseLayer(dv, hardwareProfile, container, width, height, bitDepth)
                }
                return if (canDirectHw) {
                    Decision(
                        useExo = true,
                        streamStrategy = StreamStrategy.DIRECT_PLAY,
                        reason = "libmpv 熔断保护已触发，强制走 ExoPlayer 原生硬解直放",
                        warning = WARNING_MPV_CIRCUIT_BROKEN
                    )
                } else {
                    Decision(
                        useExo = true,
                        streamStrategy = StreamStrategy.TRANSCODE_HLS,
                        autoMaxBitrateBps = hardwareProfile?.maxRecommendedTranscodeBitrateBps,
                        reason = "libmpv 熔断保护已触发，自动切换服务端 H.264 转码由 ExoPlayer 播放",
                        warning = WARNING_MPV_CIRCUIT_BROKEN
                    )
                }
            }

            // 1. 杜比视界专项判断
            if (dv != null) {
                val dvProfile = dv.profile
                if ((dvProfile == 5 || dvProfile == 8) && hasDecoder(dvProfile)) {
                    return Decision(useExo = true, reason = "杜比视界 Profile $dvProfile 走 ExoPlayer 原生硬解")
                }
                // TV / 投影仪平台（MT9669 等）：严禁在无 DV 硬解器时将 4K DV 扔给 libmpv 导致 Mali GPU 卡死
                if (hardwareProfile?.preferNativeSurfaceEngine == true) {
                    if (canExoDecodeDvBaseLayer(dv, hardwareProfile, container, width, height, bitDepth)) {
                        return Decision(
                            useExo = true,
                            streamStrategy = StreamStrategy.DIRECT_PLAY,
                            reason = "杜比视界 Profile $dvProfile 由 ExoPlayer 原生硬解兼容基础层（避免 TV GPU 卡死）"
                        )
                    }
                    return Decision(
                        useExo = true,
                        streamStrategy = StreamStrategy.TRANSCODE_HLS,
                        autoMaxBitrateBps = hardwareProfile.maxRecommendedTranscodeBitrateBps,
                        reason = "TV/投影仪缺少杜比视界 Profile ${dvProfile ?: "?"} 硬解，自动切换服务端 HLS 转码由 ExoPlayer 稳定播放",
                        warning = WARNING_AUTO_TRANSCODE
                    )
                }
                if (dvProfile == 7) {
                    return Decision(useExo = false, reason = "杜比视界 Profile 7 双层走 libmpv 播放基础层")
                }
                // 手机/平板等非 TV 端：若硬件支持 DV Profile 8/4/9 兼容基础层，同样最大化路由至 ExoPlayer SurfaceView 零拷贝硬解
                if (hardwareProfile != null &&
                    canExoDecodeDvBaseLayer(dv, hardwareProfile, container, width, height, bitDepth)
                ) {
                    return Decision(
                        useExo = true,
                        streamStrategy = StreamStrategy.DIRECT_PLAY,
                        reason = "杜比视界 Profile $dvProfile 走 ExoPlayer 零拷贝硬解兼容基础层"
                    )
                }
                val warning = if (dvProfile == 5) WARNING_P5_UNSUPPORTED else null
                return Decision(
                    useExo = false,
                    reason = "设备缺少杜比视界解码器，回退 libmpv",
                    warning = warning
                )
            }

            // 2. 手动优先 ExoPlayer
            if (mode == DolbyVisionEngineMode.PREFER_EXO) {
                val canDirectHw = hardwareProfile == null ||
                    videoCodec.isNullOrBlank() ||
                    (isExoFriendlyContainer(container) &&
                        hardwareProfile.supportsHardwareVideo(videoCodec, width, height, bitDepth))
                return if (canDirectHw) {
                    Decision(useExo = true, reason = "设置已优先使用 ExoPlayer 原生硬解直放")
                } else {
                    Decision(
                        useExo = true,
                        streamStrategy = StreamStrategy.TRANSCODE_HLS,
                        autoMaxBitrateBps = hardwareProfile.maxRecommendedTranscodeBitrateBps,
                        reason = "片源超出硬解范围，优先 ExoPlayer 走服务端 HLS 转码",
                        warning = WARNING_AUTO_TRANSCODE
                    )
                }
            }

            // 3. AUTO 模式：无硬件画像时保持经典保守策略
            if (hardwareProfile == null) {
                return Decision(useExo = false, reason = "非杜比视界片源")
            }

            val exoContainerOk = isExoFriendlyContainer(container)
            val hwSupported = videoCodec.isNullOrBlank() ||
                hardwareProfile.supportsHardwareVideo(videoCodec, width, height, bitDepth)
            val isHighRes = width >= 1900 || height >= 1000

            // 3a. 投影仪 / TV 平台（MT9669 / Amlogic / Rockchip 等）：原生 SurfaceView 硬解最稳，杜绝 GPU 卡死与黑屏
            if (hardwareProfile.preferNativeSurfaceEngine) {
                if (hwSupported && exoContainerOk) {
                    return Decision(
                        useExo = true,
                        streamStrategy = StreamStrategy.DIRECT_PLAY,
                        reason = "检测到 ${hardwareProfile.socVendor} TV/投影仪硬件支持硬解，自动走 ExoPlayer 原生直放"
                    )
                }
                if (isHighRes || !exoContainerOk) {
                    return Decision(
                        useExo = true,
                        streamStrategy = StreamStrategy.TRANSCODE_HLS,
                        autoMaxBitrateBps = hardwareProfile.maxRecommendedTranscodeBitrateBps,
                        reason = "设备不支持 ${videoCodec ?: "当前格式"} 硬解，自动切换服务端 HLS 转码由 ExoPlayer 硬解播放",
                        warning = WARNING_AUTO_TRANSCODE
                    )
                }
                return Decision(
                    useExo = false,
                    streamStrategy = StreamStrategy.DIRECT_PLAY,
                    reason = "低分辨率非常规封装，交由 libmpv 软解直放"
                )
            }

            // 3b. 手机 / 平板平台：带 ASS 特效字幕或非常规封装走 libmpv，其余优先 ExoPlayer 低功耗硬解
            if (hasAssSubtitle || !exoContainerOk) {
                return Decision(
                    useExo = false,
                    streamStrategy = StreamStrategy.DIRECT_PLAY,
                    reason = if (hasAssSubtitle) "含 ASS 特效字幕，走 libmpv 保留完整排版" else "非常规封装走 libmpv 兼容播放"
                )
            }
            if (hwSupported) {
                return Decision(
                    useExo = true,
                    streamStrategy = StreamStrategy.DIRECT_PLAY,
                    reason = "硬件支持直解，自动走 ExoPlayer 低功耗直放"
                )
            }
            if (isHighRes) {
                return Decision(
                    useExo = true,
                    streamStrategy = StreamStrategy.TRANSCODE_HLS,
                    autoMaxBitrateBps = hardwareProfile.maxRecommendedTranscodeBitrateBps,
                    reason = "高分辨率编码超出设备硬解能力，自动切换服务端 HLS 转码",
                    warning = WARNING_AUTO_TRANSCODE
                )
            }
            return Decision(
                useExo = false,
                streamStrategy = StreamStrategy.DIRECT_PLAY,
                reason = "走 libmpv 兼容播放"
            )
        }
    }
}
