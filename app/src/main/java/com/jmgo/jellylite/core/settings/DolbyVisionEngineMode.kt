package com.jmgo.jellylite.core.settings

/**
 * 视频播放内核策略枚举（DESIGN §4.3）：
 * - AUTO：杜比视界 P5/P8 走 ExoPlayer，其余走 libmpv（保留 ASS 特效字幕）
 * - PREFER_EXO：优先 ExoPlayer 原生 SurfaceView 硬解（MT9669 投影仪最稳，零 GPU 着色器负载）
 * - FORCE_MPV：全部走 libmpv
 */
enum class DolbyVisionEngineMode {
    AUTO,
    PREFER_EXO,
    FORCE_MPV
}
