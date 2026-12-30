package com.jmgo.jellylite.player.video

import android.content.Context
import com.jmgo.jellylite.player.engine.EngineKind
import com.jmgo.jellylite.player.engine.StreamStrategy

/**
 * 播放异常降级目标步骤：用于在黑屏无画面、解码失败或超时卡死时逐级退守至最稳推流方案。
 */
data class PlaybackFallbackStep(
    val nextTier: Int,
    val useExo: Boolean,
    val streamStrategy: StreamStrategy,
    val maxBitrateBps: Int,
    val maxWidth: Int?,
    val maxHeight: Int?,
    val notice: String
)

/**
 * 播放防黑屏 / 防卡死安全守卫与降级策略：
 * 1. 断路器（Circuit Breaker）：若上次使用 libmpv 起播视频在首帧前发生进程崩溃或断电重启，
 *    下次启动自动熔断 libmpv 视频通道，改由 ExoPlayer + 服务端 H.264 转码兜底，杜绝重复卡死循环。
 * 2. 多级降级阶梯：
 *    - Tier 1：ExoPlayer + 服务端 1080P H.264 12Mbps 转码（8-bit 通用硬解，投影仪零黑屏风险）
 *    - Tier 2：ExoPlayer + 服务端 720P H.264 4Mbps 极稳兼容转码
 *    - Tier 3：安全中止并退出播放页，绝不僵死阻塞设备
 */
class PlaybackSafetyGuard(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var circuitBroken: Boolean = false

    init {
        val now = System.currentTimeMillis()
        val wasDirty = prefs.getBoolean(KEY_MPV_DIRTY_START, false)
        val storedBroken = prefs.getBoolean(KEY_MPV_CIRCUIT_BROKEN, false)
        val brokenAtMs = prefs.getLong(KEY_MPV_CIRCUIT_BROKEN_AT_MS, 0L)
        if (wasDirty) {
            circuitBroken = true
            prefs.edit()
                .putBoolean(KEY_MPV_DIRTY_START, false)
                .putBoolean(KEY_MPV_CIRCUIT_BROKEN, true)
                .putLong(KEY_MPV_CIRCUIT_BROKEN_AT_MS, now)
                .apply()
        } else if (storedBroken) {
            val expired = brokenAtMs <= 0L || (now - brokenAtMs) >= CIRCUIT_BREAKER_TTL_MS
            if (expired) {
                circuitBroken = false
                prefs.edit()
                    .putBoolean(KEY_MPV_CIRCUIT_BROKEN, false)
                    .remove(KEY_MPV_CIRCUIT_BROKEN_AT_MS)
                    .apply()
            } else {
                circuitBroken = true
            }
        } else {
            circuitBroken = false
        }
    }

    fun isMpvCircuitBroken(): Boolean {
        if (!circuitBroken) return false
        val brokenAtMs = prefs.getLong(KEY_MPV_CIRCUIT_BROKEN_AT_MS, 0L)
        if (brokenAtMs > 0L && (System.currentTimeMillis() - brokenAtMs) >= CIRCUIT_BREAKER_TTL_MS) {
            resetMpvCircuitBreaker()
            return false
        }
        return true
    }

    /**
     * 在 libmpv 视频起播前同步落盘标记；若驱动死锁导致系统断电重启，下次启动即可检测并触发熔断。
     */
    fun markMpvVideoStarting() {
        prefs.edit().putBoolean(KEY_MPV_DIRTY_START, true).commit()
    }

    /**
     * 首帧成功渲染或正常停止时清除起播风险标记。
     */
    fun markMpvVideoHealthy() {
        if (prefs.getBoolean(KEY_MPV_DIRTY_START, false)) {
            prefs.edit().putBoolean(KEY_MPV_DIRTY_START, false).apply()
        }
    }

    fun tripMpvCircuitBreaker() {
        circuitBroken = true
        prefs.edit()
            .putBoolean(KEY_MPV_DIRTY_START, false)
            .putBoolean(KEY_MPV_CIRCUIT_BROKEN, true)
            .putLong(KEY_MPV_CIRCUIT_BROKEN_AT_MS, System.currentTimeMillis())
            .apply()
    }

    fun resetMpvCircuitBreaker() {
        circuitBroken = false
        prefs.edit()
            .putBoolean(KEY_MPV_DIRTY_START, false)
            .putBoolean(KEY_MPV_CIRCUIT_BROKEN, false)
            .remove(KEY_MPV_CIRCUIT_BROKEN_AT_MS)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "jellylite_playback_safety"
        private const val KEY_MPV_DIRTY_START = "mpv_video_dirty_start"
        private const val KEY_MPV_CIRCUIT_BROKEN = "mpv_circuit_broken"
        private const val KEY_MPV_CIRCUIT_BROKEN_AT_MS = "mpv_circuit_broken_at_ms"
        private const val CIRCUIT_BREAKER_TTL_MS = 24L * 60 * 60 * 1000

        const val FIRST_FRAME_TIMEOUT_MS = 6_000L
        const val TRANSCODE_FIRST_FRAME_TIMEOUT_MS = 15_000L
        const val AUDIO_ONLY_BLACK_SCREEN_TIMEOUT_MS = 3_500L
        const val SAFE_ABORT_MESSAGE = "画面渲染异常，已安全停止播放以防设备卡死"

        fun nextFallback(
            currentEngine: EngineKind,
            currentStrategy: StreamStrategy,
            currentTier: Int
        ): PlaybackFallbackStep? {
            if (currentTier <= 0) {
                return if (currentStrategy == StreamStrategy.DIRECT_PLAY || currentEngine == EngineKind.MPV) {
                    PlaybackFallbackStep(
                        nextTier = 1,
                        useExo = true,
                        streamStrategy = StreamStrategy.TRANSCODE_HLS,
                        maxBitrateBps = 12_000_000,
                        maxWidth = 1920,
                        maxHeight = 1080,
                        notice = "检测到画面异常，已自动降级为服务端 1080P H.264 转码播放"
                    )
                } else {
                    PlaybackFallbackStep(
                        nextTier = 2,
                        useExo = true,
                        streamStrategy = StreamStrategy.TRANSCODE_HLS,
                        maxBitrateBps = 4_000_000,
                        maxWidth = 1280,
                        maxHeight = 720,
                        notice = "转码画面异常，已自动降级为 720P 极稳兼容模式"
                    )
                }
            }
            if (currentTier == 1) {
                return PlaybackFallbackStep(
                    nextTier = 2,
                    useExo = true,
                    streamStrategy = StreamStrategy.TRANSCODE_HLS,
                    maxBitrateBps = 4_000_000,
                    maxWidth = 1280,
                    maxHeight = 720,
                    notice = "已进一步降级为 720P 极稳兼容模式"
                )
            }
            return null
        }
    }
}
