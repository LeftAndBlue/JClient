package com.jmgo.jellylite.player.mpv

/**
 * MT9669 + Jellyfin 直放专项调优参数表（DESIGN §4.1 & §4.2）。
 */
object MpvOptions {

    const val DEFAULT_CACHE_SECS: String = "20"
    const val LIVE_TV_CACHE_SECS: String = "5"
    // 取值由 AudioOutputPolicy 按设备直通能力动态生成，例如 "ac3,eac3,truehd" 或 ""（DESIGN §4.4）
    const val AUDIO_SPDIF: String = "audio-spdif"

    val defaults: List<Pair<String, String>> = listOf(
        // 硬件解码优先（MT9669 MediaCodec 4K HEVC/H.264/VP9，失败自动回退软解）
        "hwdec" to "mediacodec,mediacodec-copy",
        "vo" to "gpu",
        "gpu-context" to "android",
        "opengl-es" to "yes",
        // 画质与 HDR 色调映射（兼顾 SDR 屏幕观感与 MT9669 帧率，关闭高开销动态峰值计算）
        "tone-mapping" to "hable",
        "hdr-compute-peak" to "no",
        "dither-depth" to "auto",
        "video-sync" to "audio",
        // 字幕渲染（ASS/SSA 特效与 PGS 图形字幕，清晰描边与阴影）
        "sub-auto" to "no",
        "sub-ass-override" to "no",
        "blend-subtitles" to "no",
        "sub-border-size" to "2.4",
        "sub-shadow-offset" to "1",
        // 局域网秒开 + 防抖缓冲策略
        "cache" to "yes",
        "cache-secs" to DEFAULT_CACHE_SECS,
        "demuxer-max-bytes" to "64MiB",
        "demuxer-max-back-bytes" to "16MiB",
        "demuxer-readahead-secs" to "15",
        "network-timeout" to "10",
        // 音频输出
        "ao" to "audiotrack,opensles"
    )
}
