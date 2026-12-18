package com.jmgo.jellylite.player.capability

import android.content.Context

/**
 * 运行时设备音视频硬解与透传能力检测（DESIGN §4.3 & §4.4）。
 */
class DeviceMediaCapabilities(private val context: Context) {

    fun hasDolbyVisionDecoder(profile: Int? = null): Boolean {
        TODO("M1: 扫描 MediaCodecList(REGULAR_CODECS) 检测 video/dolby-vision 解码器 (DESIGN §4.3)")
    }

    fun displayHdrTypes(): IntArray {
        TODO("M1: 查询 Display.HdrCapabilities 支持的 HDR 类型并记录日志 (DESIGN §4.3)")
    }

    fun dolbyAudioPassthrough(): Set<DolbyAudioFormat> {
        TODO("M1: API 29+ 通过 AudioTrack.isDirectPlaybackSupported 检测 AC3/EAC3/EAC3_JOC/TRUEHD (DESIGN §4.4)")
    }
}
