package com.jmgo.jellylite.player.subtitle

import com.jmgo.jellylite.player.engine.EngineTrack

/**
 * 独立字幕子系统核心数据模型（解耦于 ExoPlayer MergingMediaSource，避免阻塞视频起播）。
 */
data class ParsedSubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val isTopAligned: Boolean = false
)

/**
 * 已解析并按起始时间排序的字幕时间轴文档，支持 O(log N) 快速二分查询任意播放时刻的生效字幕。
 */
data class ParsedSubtitleDocument(
    val format: String,
    val cues: List<ParsedSubtitleCue>
) {
    private val maxCueDurationMs: Long = cues.maxOfOrNull { (it.endMs - it.startMs).coerceAtLeast(0L) } ?: 0L

    /**
     * 查询在 `positionMs` 时刻处于激活状态的全部字幕条目（按原始顺序返回）。
     */
    fun activeCuesAt(positionMs: Long): List<ParsedSubtitleCue> {
        if (cues.isEmpty() || positionMs < 0L) return emptyList()
        // 二分找到最后一个 startMs <= positionMs 的下标
        var lo = 0
        var hi = cues.size - 1
        var upper = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= positionMs) {
                upper = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (upper < 0) return emptyList()

        val earliestStart = (positionMs - maxCueDurationMs).coerceAtLeast(0L)
        var scanStart = upper
        while (scanStart > 0 && cues[scanStart - 1].startMs >= earliestStart) {
            scanStart--
        }

        val active = ArrayList<ParsedSubtitleCue>(2)
        for (i in scanStart..upper) {
            val cue = cues[i]
            if (positionMs >= cue.startMs && positionMs < cue.endMs) {
                active += cue
            }
        }
        return active
    }

    companion object {
        val EMPTY = ParsedSubtitleDocument(format = "empty", cues = emptyList())
    }
}

/**
 * 异步 HTTP 字幕轨描述（外挂侧车文件或 Jellyfin 服务端按需提取的 VTT/SRT/ASS）。
 */
data class AsyncSubtitleTrack(
    val trackId: Int,
    val streamIndex: Int,
    val url: String,
    val title: String?,
    val lang: String?,
    val codec: String?,
    val isExternalFile: Boolean,
    val headers: Map<String, String> = emptyMap()
) {
    fun toEngineTrack(selected: Boolean): EngineTrack = EngineTrack(
        id = trackId,
        type = "sub",
        title = title,
        lang = lang,
        external = isExternalFile,
        selected = selected
    )
}

/**
 * 异步字幕后台加载状态（绝不阻塞视频首帧起播）。
 */
sealed class SubtitleLoadState {
    data object Idle : SubtitleLoadState()
    data class Loading(val trackId: Int) : SubtitleLoadState()
    data class Ready(val trackId: Int, val cueCount: Int) : SubtitleLoadState()
    data class Error(val trackId: Int, val message: String) : SubtitleLoadState()
}

object SubtitleTrackIdRanges {
    /** 异步外挂/服务端提取字幕轨 ID 起始段（与 Exo 0..99999、转码音轨 100000..、烧录字幕 200000.. 彻底隔离）。 */
    const val ASYNC_SUB_ID_BASE: Int = 300_000
    private const val ASYNC_SUB_ID_LIMIT: Int = 400_000

    fun toAsyncTrackId(streamIndex: Int): Int = ASYNC_SUB_ID_BASE + streamIndex

    fun isAsyncSubtitleTrackId(trackId: Int): Boolean =
        trackId in ASYNC_SUB_ID_BASE until ASYNC_SUB_ID_LIMIT
}
