package com.jmgo.jellylite.player.capability

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.view.Display
import com.jmgo.jellylite.ui.common.DeviceFormFactor

/**
 * 硬件解码与平台画像：用于在播放前自动匹配最稳、画质最佳的播放内核与推流策略。
 */
data class DeviceHardwareProfile(
    val isTvDevice: Boolean,
    val socVendor: String,
    val preferNativeSurfaceEngine: Boolean,
    val hwAvcMaxWidth: Int,
    val hwHevcMaxWidth: Int,
    val hwHevc10Bit: Boolean,
    val hwVp9MaxWidth: Int,
    val hwAv1MaxWidth: Int,
    val maxRecommendedTranscodeBitrateBps: Int,
    val hwVp8MaxWidth: Int = 0,
    val hwMpeg2MaxWidth: Int = 0
) {
    fun supportsHardwareVideo(
        codec: String?,
        width: Int,
        height: Int,
        bitDepth: Int?
    ): Boolean {
        val norm = codec?.lowercase()?.trim().orEmpty()
        val reqWidth = width.coerceAtLeast(if (height >= 2000) 3840 else if (height >= 1000) 1920 else 1280)
        return when (norm) {
            "h264", "avc", "avc1" -> {
                if ((bitDepth ?: 8) >= 10) false else hwAvcMaxWidth >= reqWidth
            }
            "hevc", "h265", "hev1", "hvc1" -> {
                if ((bitDepth ?: 8) >= 10 && !hwHevc10Bit) false else hwHevcMaxWidth >= reqWidth
            }
            "vp9" -> hwVp9MaxWidth >= reqWidth
            "av1", "av01" -> hwAv1MaxWidth >= reqWidth
            "vp8" -> hwVp8MaxWidth >= reqWidth
            "mpeg2video", "mpeg2" -> hwMpeg2MaxWidth >= reqWidth
            else -> false
        }
    }
}

/**
 * 运行时设备音视频硬解与透传能力检测（DESIGN §4.3 & §4.4）。
 */
class DeviceMediaCapabilities(private val context: Context) {

    private val appContext: Context = context.applicationContext

    private val allDecoders: List<MediaCodecInfo> by lazy {
        runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }
        }.getOrDefault(emptyList())
    }

    private val hardwareVideoDecoders: List<MediaCodecInfo> by lazy {
        allDecoders.filter { info ->
            isHardwareDecoder(info) && info.supportedTypes.any { it.startsWith("video/", ignoreCase = true) }
        }
    }

    private val dvDecoders: List<MediaCodecInfo> by lazy {
        allDecoders.filter { info ->
            info.supportedTypes.any { it.equals(MIME_DOLBY_VISION, ignoreCase = true) }
        }
    }

    val hardwareProfile: DeviceHardwareProfile by lazy { detectHardwareProfile() }

    fun hasDolbyVisionDecoder(profile: Int? = null): Boolean {
        if (dvDecoders.isEmpty()) return false
        if (profile == null) return true

        val targetProfileConst = when (profile) {
            4 -> MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheDtr
            5 -> MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheStn
            7 -> MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheDtb
            8 -> MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheSt
            else -> null
        }

        return dvDecoders.any { info ->
            val type = info.supportedTypes.firstOrNull {
                it.equals(MIME_DOLBY_VISION, ignoreCase = true)
            } ?: return@any false
            val levels = runCatching { info.getCapabilitiesForType(type).profileLevels }
                .getOrNull()
                ?: return@any true
            if (levels.isEmpty()) return@any true
            if (targetProfileConst == null) return@any true
            levels.any { it.profile == targetProfileConst }
        }
    }

    private fun detectHardwareProfile(): DeviceHardwareProfile {
        val isTv = DeviceFormFactor.isTv(appContext)
        val socVendor = detectSocVendor(hardwareVideoDecoders)
        val avcMax = maxHardwareWidth(MIME_AVC)
        val hevcMax = maxHardwareWidth(MIME_HEVC)
        val hevc10 = supportsHevcMain10()
        val vp9Max = maxHardwareWidth(MIME_VP9)
        val av1Max = maxHardwareWidth(MIME_AV1)
        val vp8Max = maxHardwareWidth(MIME_VP8)
        val mpeg2Max = maxHardwareWidth(MIME_MPEG2)

        // 投影仪/电视端（尤其是 MediaTek / Amlogic / Rockchip 等芯片）原生 SurfaceView + HWComposer（ExoPlayer）
        // 零 OpenGL ES 着色器负载，可彻底规避 Mali GPU / OES 纹理卡死与黑屏
        val isTvSoc = socVendor in setOf("MediaTek", "Amlogic", "Rockchip", "HiSilicon", "Allwinner", "Realtek")
        val preferNative = isTv || isTvSoc
        val maxTranscodeBitrate = if (avcMax >= 3840) 20_000_000 else 12_000_000

        return DeviceHardwareProfile(
            isTvDevice = isTv,
            socVendor = socVendor,
            preferNativeSurfaceEngine = preferNative,
            hwAvcMaxWidth = avcMax,
            hwHevcMaxWidth = hevcMax,
            hwHevc10Bit = hevc10,
            hwVp9MaxWidth = vp9Max,
            hwAv1MaxWidth = av1Max,
            maxRecommendedTranscodeBitrateBps = maxTranscodeBitrate,
            hwVp8MaxWidth = vp8Max,
            hwMpeg2MaxWidth = mpeg2Max
        )
    }

    private fun isHardwareDecoder(info: MediaCodecInfo): Boolean {
        val name = info.name.lowercase()
        if (name.startsWith("omx.google.") ||
            name.startsWith("c2.android.") ||
            name.contains(".sw.") ||
            name.contains("ffmpeg")
        ) {
            return false
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            !info.isSoftwareOnly
        } else {
            true
        }
    }

    private fun detectSocVendor(decoders: List<MediaCodecInfo>): String {
        val joined = buildString {
            append(Build.HARDWARE).append(' ')
            append(Build.BOARD).append(' ')
            append(Build.MANUFACTURER).append(' ')
            append(Build.MODEL).append(' ')
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                append(Build.SOC_MANUFACTURER).append(' ')
                append(Build.SOC_MODEL).append(' ')
            }
            decoders.forEach { append(it.name).append(' ') }
        }.lowercase()

        return when {
            joined.contains("mtk") || joined.contains("mediatek") || joined.contains("mt9") -> "MediaTek"
            joined.contains("amlogic") || joined.contains("meson") -> "Amlogic"
            joined.contains("rockchip") || joined.contains(".rk.") || joined.contains("rk3") -> "Rockchip"
            joined.contains("qti") || joined.contains("qcom") || joined.contains("qualcomm") -> "Qualcomm"
            joined.contains("exynos") || joined.contains("samsung") -> "Samsung"
            joined.contains("kirin") || joined.contains("hisi") -> "HiSilicon"
            joined.contains("allwinner") || joined.contains("sunxi") -> "Allwinner"
            joined.contains("realtek") || joined.contains("rtk") -> "Realtek"
            else -> Build.HARDWARE.ifBlank { "Generic" }
        }
    }

    private fun maxHardwareWidth(mime: String): Int {
        var maxW = 0
        for (info in hardwareVideoDecoders) {
            val matchedType = info.supportedTypes.firstOrNull { it.equals(mime, ignoreCase = true) } ?: continue
            val videoCaps = runCatching { info.getCapabilitiesForType(matchedType).videoCapabilities }
                .getOrNull() ?: continue
            val upper = videoCaps.supportedWidths.upper
            if (upper > maxW) {
                maxW = upper
            }
        }
        return maxW
    }

    private fun supportsHevcMain10(): Boolean {
        for (info in hardwareVideoDecoders) {
            val matchedType = info.supportedTypes.firstOrNull { it.equals(MIME_HEVC, ignoreCase = true) } ?: continue
            val levels = runCatching { info.getCapabilitiesForType(matchedType).profileLevels }
                .getOrNull() ?: continue
            if (levels.any {
                    it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
                        it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 ||
                        it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus
                }
            ) {
                return true
            }
        }
        return false
    }

    @Suppress("DEPRECATION")
    fun displayHdrTypes(): IntArray {
        val dm = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
        return display?.hdrCapabilities?.supportedHdrTypes ?: IntArray(0)
    }

    // 实时探测杜比音频直通能力，以支持投影仪运行期间后开启回音壁/功放的 HDMI ARC/eARC 热插拔场景
    fun dolbyAudioPassthrough(): Set<DolbyAudioFormat> = detectDolbyAudioPassthrough()

    private fun detectDolbyAudioPassthrough(): Set<DolbyAudioFormat> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptySet()

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
            .build()

        val result = linkedSetOf<DolbyAudioFormat>()
        if (isDirectSupportedAnyMask(
                AudioFormat.ENCODING_AC3,
                intArrayOf(AudioFormat.CHANNEL_OUT_5POINT1, AudioFormat.CHANNEL_OUT_STEREO),
                attrs
            )
        ) {
            result += DolbyAudioFormat.AC3
        }
        if (isDirectSupportedAnyMask(
                AudioFormat.ENCODING_E_AC3,
                intArrayOf(AudioFormat.CHANNEL_OUT_5POINT1, AudioFormat.CHANNEL_OUT_STEREO),
                attrs
            )
        ) {
            result += DolbyAudioFormat.EAC3
        }
        if (isDirectSupportedAnyMask(
                AudioFormat.ENCODING_E_AC3_JOC,
                intArrayOf(
                    AudioFormat.CHANNEL_OUT_7POINT1_SURROUND,
                    AudioFormat.CHANNEL_OUT_5POINT1,
                    AudioFormat.CHANNEL_OUT_STEREO
                ),
                attrs
            )
        ) {
            result += DolbyAudioFormat.EAC3_JOC
        }
        if (isDirectSupportedAnyMask(
                AudioFormat.ENCODING_DOLBY_TRUEHD,
                intArrayOf(
                    AudioFormat.CHANNEL_OUT_7POINT1_SURROUND,
                    AudioFormat.CHANNEL_OUT_5POINT1,
                    AudioFormat.CHANNEL_OUT_STEREO
                ),
                attrs
            )
        ) {
            result += DolbyAudioFormat.TRUEHD
        }
        return result
    }

    private fun isDirectSupportedAnyMask(
        encoding: Int,
        channelMasks: IntArray,
        attrs: AudioAttributes
    ): Boolean = channelMasks.any { mask -> isDirectSupported(encoding, mask, attrs) }

    @Suppress("DEPRECATION")
    private fun isDirectSupported(encoding: Int, channelMask: Int, attrs: AudioAttributes): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return runCatching {
            val format = AudioFormat.Builder()
                .setEncoding(encoding)
                .setSampleRate(48_000)
                .setChannelMask(channelMask)
                .build()
            AudioTrack.isDirectPlaybackSupported(format, attrs)
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    fun summary(): String {
        val hp = hardwareProfile
        val decoderNames = if (dvDecoders.isEmpty()) {
            "无"
        } else {
            dvDecoders.joinToString(", ") { it.name }
        }
        val hdrLabels = displayHdrTypes().map { type ->
            when (type) {
                Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
                Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
                Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
                Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
                else -> "HDR($type)"
            }
        }
        val hdrText = if (hdrLabels.isEmpty()) "无/未上报" else hdrLabels.joinToString(", ")
        val audioSet = dolbyAudioPassthrough()
        val audioText = if (audioSet.isEmpty()) {
            "不支持直通（将软解 PCM）"
        } else {
            audioSet.joinToString(", ") { it.name }
        }
        val hwCodecSummary = buildList {
            if (hp.hwAvcMaxWidth > 0) add("H.264(${formatMaxRes(hp.hwAvcMaxWidth)})")
            if (hp.hwHevcMaxWidth > 0) {
                val bitTag = if (hp.hwHevc10Bit) "/10bit" else ""
                add("HEVC(${formatMaxRes(hp.hwHevcMaxWidth)}$bitTag)")
            }
            if (hp.hwVp9MaxWidth > 0) add("VP9(${formatMaxRes(hp.hwVp9MaxWidth)})")
            if (hp.hwAv1MaxWidth > 0) add("AV1(${formatMaxRes(hp.hwAv1MaxWidth)})")
        }.ifEmpty { listOf("未检测到硬件视频解码器") }.joinToString(" · ")
        val autoStrategy = if (hp.preferNativeSurfaceEngine) {
            "优先 ExoPlayer 原生硬解直放（不支持编码自动切 HLS 转码）"
        } else {
            "常规/HDR 走 ExoPlayer 硬解，ASS 特效字幕走 libmpv"
        }

        return buildString {
            appendLine("【设备音视频能力诊断】")
            appendLine("• 平台形态：${if (hp.isTvDevice) "TV / 投影仪" else "手机 / 平板"}（${hp.socVendor}）")
            appendLine("• 视频硬解：$hwCodecSummary")
            appendLine("• 智能策略：$autoStrategy")
            appendLine("• DV 解码器：$decoderNames")
            appendLine("  - P5: ${if (hasDolbyVisionDecoder(5)) "支持" else "不支持"} | P8: ${if (hasDolbyVisionDecoder(8)) "支持" else "不支持"}")
            appendLine("• 显示器 HDR 上报：$hdrText")
            append("• 杜比音频直通（API ${Build.VERSION.SDK_INT}）：$audioText")
        }
    }

    private fun formatMaxRes(width: Int): String = when {
        width >= 7600 -> "8K"
        width >= 3800 -> "4K"
        width >= 2500 -> "2K"
        width >= 1900 -> "1080P"
        else -> "${width}px"
    }

    companion object {
        private const val MIME_DOLBY_VISION = "video/dolby-vision"
        private const val MIME_AVC = "video/avc"
        private const val MIME_HEVC = "video/hevc"
        private const val MIME_VP9 = "video/x-vnd.on2.vp9"
        private const val MIME_VP8 = "video/x-vnd.on2.vp8"
        private const val MIME_MPEG2 = "video/mpeg2"
        private const val MIME_AV1 = "video/av01"
    }
}
