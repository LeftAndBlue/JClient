package com.jmgo.jellylite.player.mpv

/**
 * MT9669 + Jellyfin 直放专项调优参数表（DESIGN §4.1 & §4.2）。
 *
 * 关键稳定性约束（坚果 N1S Pro / MT9669 Mali-G52 Android 11）：
 * 1. 初始化时 vo 必须为 null，待 Surface 绑定并设置 android-surface-size 后再切换为 gpu；
 * 2. 使用 mediacodec-copy（硬解出标准 YUV）替代 mediacodec 直通 OES，避免联发科专有帧格式导致黑屏只有声音或 GPU 卡死；
 * 3. 关闭 dither / tone-mapping 等高开销多通 FBO 着色器，使用轻量单通双线性缩放防止 Mali-G52 驱动挂死。
 */
object MpvOptions {

    const val DEFAULT_CACHE_SECS: String = "20"
    const val LIVE_TV_CACHE_SECS: String = "5"
    const val LAN_PROBESIZE_BYTES: String = "2097152"
    const val LAN_ANALYZE_DURATION_SEC: String = "1.5"
    // 取值由 AudioOutputPolicy 按设备直通能力动态生成，例如 "ac3,eac3,truehd" 或 ""（DESIGN §4.4）
    const val AUDIO_SPDIF: String = "audio-spdif"

    val defaults: List<Pair<String, String>> = listOf(
        // 硬件解码：mediacodec-copy 规避 MT9669 OES SurfaceTexture 黑屏/卡死，不支持格式自动回退软解
        "hwdec" to "mediacodec-copy",
        "hwdec-codecs" to "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1",
        // 初始化先置 null，由 attachSurface() 在设置 android-surface-size 后再开启 vo=gpu
        "vo" to "null",
        "gpu-context" to "android",
        "opengl-es" to "yes",
        // 轻量单通 GLES 渲染：禁用多通 FBO/抖动/色调映射，防止 Mali-G52 GPU 与 SurfaceFlinger 死锁
        "dither" to "no",
        "scale" to "bilinear",
        "cscale" to "bilinear",
        "dscale" to "bilinear",
        "correct-downscaling" to "no",
        "sigmoid-upscaling" to "no",
        // 字幕渲染（ASS/SSA 特效与 PGS 图形字幕 + GBK/UTF-8 编码自动兜底 + 抑制过重模糊特效减轻弱客户端压力）
        "sub-auto" to "no",
        "sub-codepage" to "auto",
        "sub-ass-override" to "no",
        "sub-ass-vsfilter-blur-compat" to "no",
        "blend-subtitles" to "no",
        "sub-back-color" to "#00000000",
        "sub-border-size" to "2.4",
        "sub-shadow-offset" to "1",
        // 局域网秒开 + 防抖缓冲策略（限制 48MiB 防止 4K 高码率占满 TV 内存，30s 超时防止外挂字幕提取过早中断）
        "cache" to "yes",
        "cache-secs" to DEFAULT_CACHE_SECS,
        "demuxer-max-bytes" to "48MiB",
        "demuxer-max-back-bytes" to "16MiB",
        "demuxer-readahead-secs" to "15",
        // 收紧 lavf 探测窗口，大幅降低局域网高码率 MKV/TS 起播首帧探测耗时
        "demuxer-lavf-probesize" to LAN_PROBESIZE_BYTES,
        "demuxer-lavf-analyzeduration" to LAN_ANALYZE_DURATION_SEC,
        "network-timeout" to "30",
        // 音频输出
        "ao" to "audiotrack,opensles"
    )
}
