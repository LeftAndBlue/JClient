package com.jmgo.jellylite.player.video

import android.os.Build
import android.util.Log
import android.view.Surface
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaSourceInfo
import java.lang.ref.WeakReference
import kotlin.math.abs

/**
 * 视频源帧率匹配器（Surface.setFrameRate）：
 * - API 30（Android 11，含 MT9669 坚果 N1S Pro）：调用 `Surface.setFrameRate(fps, FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)`；
 * - API 31+（Android 12+）：附带 `CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS` 避免 HDMI 切刷新率黑屏闪断；
 * - 退出播放或 Surface 解绑时复位至 `0f`（`FRAME_RATE_COMPATIBILITY_DEFAULT`），恢复系统 UI 默认刷新率。
 */
class SurfaceFrameRateMatcher {

    private var lastSurfaceRef: WeakReference<Surface>? = null
    private var lastAppliedFps: Float = 0f

    fun applyIfReady(surface: Surface?, frameRate: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        if (surface == null || !surface.isValid) return
        val validFps = normalizeFrameRate(frameRate) ?: return
        if (lastSurfaceRef?.get() === surface && abs(lastAppliedFps - validFps) < FPS_EPSILON) {
            return
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                surface.setFrameRate(
                    validFps,
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS
                )
            } else {
                surface.setFrameRate(
                    validFps,
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE
                )
            }
            lastSurfaceRef = WeakReference(surface)
            lastAppliedFps = validFps
            Log.i(TAG, "Surface.setFrameRate applied: fps=$validFps (API ${Build.VERSION.SDK_INT})")
        }.onFailure { e ->
            Log.w(TAG, "Surface.setFrameRate 失败（已忽略保底流畅）", e)
        }
    }

    fun reset(surface: Surface?) {
        lastSurfaceRef = null
        lastAppliedFps = 0f
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        if (surface == null || !surface.isValid) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                surface.setFrameRate(
                    0f,
                    Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                    Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS
                )
            } else {
                surface.setFrameRate(0f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
            }
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val TAG = "FrameRateMatcher"
        private const val MIN_VALID_FPS = 10f
        private const val MAX_VALID_FPS = 120f
        private const val FPS_EPSILON = 0.01f

        /**
         * 校验并规范化视频帧率：过滤无效值（0/NaN/Infinity/超界）。
         */
        fun normalizeFrameRate(fps: Float?): Float? {
            if (fps == null || !fps.isFinite()) return null
            if (fps < MIN_VALID_FPS || fps > MAX_VALID_FPS) return null
            return fps
        }

        /**
         * 按优先级解析视频源帧率：实测解码帧率 > MediaStream.realFrameRate > MediaStream.averageFrameRate。
         */
        fun resolveSourceFrameRate(
            item: BaseItemDto?,
            selectedSource: MediaSourceInfo?,
            engineReportedFps: Float? = null
        ): Float? {
            normalizeFrameRate(engineReportedFps)?.let { return it }
            val streams = selectedSource?.mediaStreams ?: item?.mediaStreams.orEmpty()
            val videoStream = streams.firstOrNull { it.type.equals("Video", ignoreCase = true) }
            normalizeFrameRate(videoStream?.realFrameRate)?.let { return it }
            normalizeFrameRate(videoStream?.averageFrameRate)?.let { return it }
            return null
        }
    }
}
