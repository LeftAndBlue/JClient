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

/**
 * 运行时设备音视频硬解与透传能力检测（DESIGN §4.3 & §4.4）。
 */
class DeviceMediaCapabilities(private val context: Context) {

    private val appContext: Context = context.applicationContext

    private val dvDecoders: List<MediaCodecInfo> by lazy {
        runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { info ->
                    !info.isEncoder && info.supportedTypes.any {
                        it.equals(MIME_DOLBY_VISION, ignoreCase = true)
                    }
                }
        }.getOrDefault(emptyList())
    }

    private val passthroughFormats: Set<DolbyAudioFormat> by lazy {
        detectDolbyAudioPassthrough()
    }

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

    @Suppress("DEPRECATION")
    fun displayHdrTypes(): IntArray {
        val dm = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
        return display?.hdrCapabilities?.supportedHdrTypes ?: IntArray(0)
    }

    fun dolbyAudioPassthrough(): Set<DolbyAudioFormat> = passthroughFormats

    private fun detectDolbyAudioPassthrough(): Set<DolbyAudioFormat> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptySet()

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
            .build()

        val result = linkedSetOf<DolbyAudioFormat>()
        if (isDirectSupported(AudioFormat.ENCODING_AC3, AudioFormat.CHANNEL_OUT_STEREO, attrs)) {
            result += DolbyAudioFormat.AC3
        }
        if (isDirectSupported(AudioFormat.ENCODING_E_AC3, AudioFormat.CHANNEL_OUT_STEREO, attrs)) {
            result += DolbyAudioFormat.EAC3
        }
        if (isDirectSupported(AudioFormat.ENCODING_E_AC3_JOC, AudioFormat.CHANNEL_OUT_STEREO, attrs)) {
            result += DolbyAudioFormat.EAC3_JOC
        }
        val trueHdSupported = isDirectSupported(
            AudioFormat.ENCODING_DOLBY_TRUEHD,
            AudioFormat.CHANNEL_OUT_7POINT1_SURROUND,
            attrs
        ) || isDirectSupported(
            AudioFormat.ENCODING_DOLBY_TRUEHD,
            AudioFormat.CHANNEL_OUT_STEREO,
            attrs
        )
        if (trueHdSupported) {
            result += DolbyAudioFormat.TRUEHD
        }
        return result
    }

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

        return buildString {
            appendLine("【设备音视频能力诊断】")
            appendLine("• DV 解码器（video/dolby-vision）：$decoderNames")
            appendLine("  - P5: ${if (hasDolbyVisionDecoder(5)) "支持" else "不支持"} | P8: ${if (hasDolbyVisionDecoder(8)) "支持" else "不支持"}")
            appendLine("• 显示器 HDR 上报：$hdrText")
            append("• 杜比音频直通（API ${Build.VERSION.SDK_INT}）：$audioText")
        }
    }

    companion object {
        private const val MIME_DOLBY_VISION = "video/dolby-vision"
    }
}
