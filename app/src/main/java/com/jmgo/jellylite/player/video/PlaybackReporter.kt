package com.jmgo.jellylite.player.video

import android.util.Log
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.PlaybackReport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * 影剧播放进度同步器（DESIGN §3.2-D）：
 * 开始上报、每 15 秒及暂停/快进定时上报、停止时最终上报 PositionTicks。
 */
class PlaybackReporter(
    private val apiClient: JellyfinApiClient,
    private val scope: CoroutineScope
) {

    private var activeItemId: String? = null
    private var activeMediaSourceId: String? = null
    private var activeSessionId: String? = null
    private var activePlayMethod: String = "DirectPlay"
    private var periodicJob: Job? = null
    private var progressJob: Job? = null
    @Volatile
    private var pendingStopJob: Job? = null

    fun onStart(
        itemId: String,
        mediaSourceId: String?,
        playSessionId: String? = null,
        playMethod: String = "DirectPlay",
        positionTicks: Long = 0L,
        positionProvider: () -> Pair<Long, Boolean> = { 0L to false }
    ) {
        periodicJob?.cancel()
        val sessionId = playSessionId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        activeItemId = itemId
        activeMediaSourceId = mediaSourceId
        activeSessionId = sessionId
        activePlayMethod = playMethod

        scope.launch {
            runCatching {
                apiClient.reportPlaybackStart(
                    PlaybackReport(
                        itemId = itemId,
                        mediaSourceId = mediaSourceId,
                        playSessionId = sessionId,
                        positionTicks = positionTicks,
                        isPaused = false,
                        canSeek = true,
                        playMethod = playMethod
                    )
                )
            }.onFailure { Log.w(TAG, "reportPlaybackStart 失败: ${it.message}") }
        }

        periodicJob = scope.launch {
            while (isActive) {
                delay(PROGRESS_INTERVAL_MS)
                val (ticks, paused) = positionProvider()
                sendProgress(ticks, paused)
            }
        }
    }

    fun onProgress(positionTicks: Long, isPaused: Boolean) {
        progressJob?.cancel()
        progressJob = scope.launch {
            sendProgress(positionTicks, isPaused)
        }
    }

    fun onStopped(positionTicks: Long) {
        periodicJob?.cancel()
        periodicJob = null
        progressJob?.cancel()
        progressJob = null

        val itemId = activeItemId ?: return
        val msId = activeMediaSourceId
        val sessionId = activeSessionId
        val playMethod = activePlayMethod
        activeItemId = null
        activeMediaSourceId = null
        activeSessionId = null
        activePlayMethod = "DirectPlay"

        pendingStopJob = scope.launch {
            runCatching {
                apiClient.reportPlaybackStopped(
                    PlaybackReport(
                        itemId = itemId,
                        mediaSourceId = msId,
                        playSessionId = sessionId,
                        positionTicks = positionTicks.coerceAtLeast(0L),
                        playMethod = playMethod
                    )
                )
            }.onFailure { Log.w(TAG, "reportPlaybackStopped 失败: ${it.message}") }
        }
    }

    suspend fun awaitPendingStop(timeoutMs: Long = 1500L) {
        val job = pendingStopJob ?: return
        if (!job.isActive) return
        withTimeoutOrNull(timeoutMs) { job.join() }
    }

    private suspend fun sendProgress(positionTicks: Long, isPaused: Boolean) {
        val itemId = activeItemId ?: return
        runCatching {
            apiClient.reportPlaybackProgress(
                PlaybackReport(
                    itemId = itemId,
                    mediaSourceId = activeMediaSourceId,
                    playSessionId = activeSessionId,
                    positionTicks = positionTicks.coerceAtLeast(0L),
                    isPaused = isPaused,
                    canSeek = true,
                    playMethod = activePlayMethod
                )
            )
        }.onFailure { Log.w(TAG, "reportPlaybackProgress 失败: ${it.message}") }
    }

    companion object {
        private const val TAG = "PlaybackReporter"
        private const val PROGRESS_INTERVAL_MS = 15_000L
    }
}
