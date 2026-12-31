package com.jmgo.jellylite.player.video

import android.util.Log
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.JellyfinUrls
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaSourceInfo
import com.jmgo.jellylite.core.settings.PlaybackSettings
import com.jmgo.jellylite.player.audio.AudioOutputPolicy
import com.jmgo.jellylite.player.engine.EngineSelector
import com.jmgo.jellylite.player.engine.StreamStrategy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream

/**
 * 直放流头部预热缓存条目（首 1 MiB 静态字节 + 文件总长，供 ExoPlayer 0ms 内存首包解析）。
 */
data class PreloadedStreamHead(
    val url: String,
    val itemId: String,
    val bytes: ByteArray,
    val totalLength: Long,
    val cachedAtMs: Long
)

/**
 * 直放流投机预热器（Speculative Media Preloading）：
 *
 * 严格护栏：
 * - **严禁对 HLS 转码流（`StreamStrategy.TRANSCODE_HLS` / `.m3u8` / 转码策略）预拉流**，彻底杜绝服务端 FFmpeg 转码惊群；
 * - 仅对确认走 `DirectPlay` 的静态流预拉首 1 MiB（`Range: bytes=0-1048575`），同时完成：
 *   1. OkHttp TCP Keep-Alive 连接池预热 + NAS 磁盘唤醒；
 *   2. MKV EBML/SeekHead/Tracks 或 MP4 moov/首 GOP 写入内存，切入播放页时由 [PreloadedHeadDataSource] 0ms 投喂解码器；
 * - 内存严格封顶 2 槽 × 1 MiB = 2 MiB，绝对不破坏 MT9669 4GB RAM 稳定性。
 */
class DirectPlayPreloader(
    private val okHttpClient: OkHttpClient,
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val engineSelector: EngineSelector,
    private val audioOutputPolicy: AudioOutputPolicy,
    private val playbackSettings: PlaybackSettings,
    private val scope: CoroutineScope,
    private val nowMs: () -> Long = System::currentTimeMillis
) {

    private val cache = object : LinkedHashMap<String, PreloadedStreamHead>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PreloadedStreamHead>?): Boolean {
            return size > MAX_CACHED_STREAMS
        }
    }
    private val inFlightUrls = HashSet<String>()
    private var pendingJob: Job? = null
    private var pendingItemId: String? = null

    /**
     * 详情页播放按钮获焦阶段调用（默认 150ms 防抖），预热目标电影/剧集直放流。
     */
    fun schedulePreload(item: BaseItemDto?, dwellMs: Long = DETAIL_FOCUS_DWELL_MS) {
        val target = item ?: return
        if (target.id.isBlank()) return
        if (pendingItemId == target.id && pendingJob?.isActive == true) return
        pendingJob?.cancel()
        pendingItemId = target.id
        pendingJob = scope.launch {
            try {
                if (dwellMs > 0L) delay(dwellMs)
                preloadDirectPlayInternal(target)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // 预热失败绝不干扰前台交互
            } finally {
                if (pendingItemId == target.id) {
                    pendingItemId = null
                }
            }
        }
    }

    /**
     * 剧集片尾倒计时阶段调用：立即预热下一集直放流（无防抖等待）。
     */
    fun preloadImmediate(item: BaseItemDto?) {
        schedulePreload(item, dwellMs = 0L)
    }

    fun cancelPending() {
        pendingJob?.cancel()
        pendingJob = null
        pendingItemId = null
    }

    @Synchronized
    fun getCachedHead(url: String): PreloadedStreamHead? {
        val entry = cache[url] ?: return null
        if (nowMs() - entry.cachedAtMs > ENTRY_TTL_MS) {
            cache.remove(url)
            return null
        }
        return entry
    }

    @Synchronized
    fun hasCachedHead(url: String): Boolean = getCachedHead(url) != null

    @Synchronized
    fun clear() {
        cancelPending()
        cache.clear()
        inFlightUrls.clear()
    }

    private suspend fun preloadDirectPlayInternal(item: BaseItemDto) {
        val session = authStore.currentSession() ?: return
        val source = item.mediaSources?.firstOrNull() ?: return
        val directChoice = engineSelector.select(item, source)
        val storedBitrate = playbackSettings.videoBitrateOption.first()
        val serverTranscodeMode = playbackSettings.serverTranscodeMode.first()
        val audioDecision = audioOutputPolicy.decide()
        val plan = TranscodePlanResolver.resolve(
            item = item,
            source = source,
            serverTranscodeMode = serverTranscodeMode,
            storedBitrate = storedBitrate,
            bitrateOverride = null,
            engineStrategy = directChoice.streamStrategy,
            engineAutoMaxBitrateBps = directChoice.autoMaxBitrateBps,
            passthroughFormats = audioDecision.passthrough,
            requestedAudioStreamIndex = null,
            burnInSubtitleStreamIndex = null
        )

        val streamUrl = apiClient.videoStreamUrl(session.serverUrl, item.id, source.id)
        if (!isEligibleForDirectPlayPreload(
                streamUrl = streamUrl,
                source = source,
                engineStrategy = directChoice.streamStrategy,
                plan = plan
            )
        ) {
            return
        }

        if (hasCachedHead(streamUrl)) return
        val acquired = synchronized(this) { inFlightUrls.add(streamUrl) }
        if (!acquired) return

        try {
            val headers = if (JellyfinUrls.isSameOrigin(streamUrl, session.serverUrl)) {
                mapOf("X-Emby-Token" to session.accessToken)
            } else {
                emptyMap()
            }
            val head = fetchHeadBytes(
                url = streamUrl,
                itemId = item.id,
                headers = headers
            ) ?: return
            synchronized(this) {
                cache[streamUrl] = head
            }
            Log.i(
                TAG,
                "Speculative DirectPlay preloaded: item=${item.id}, bytes=${head.bytes.size}, total=${head.totalLength}"
            )
        } finally {
            synchronized(this) {
                inFlightUrls.remove(streamUrl)
            }
        }
    }

    private suspend fun fetchHeadBytes(
        url: String,
        itemId: String,
        headers: Map<String, String>
    ): PreloadedStreamHead? = withContext(Dispatchers.IO) {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-${PRELOAD_HEAD_BYTES - 1}")
            .get()
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }

        okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext null
            val body = resp.body
            val totalLength = parseTotalLength(
                contentRange = resp.header("Content-Range"),
                contentLength = body.contentLength(),
                responseCode = resp.code
            )
            val stream = body.byteStream()
            val out = ByteArrayOutputStream(PRELOAD_HEAD_BYTES.coerceAtMost(256 * 1024))
            val buf = ByteArray(16 * 1024)
            var remaining = PRELOAD_HEAD_BYTES
            while (remaining > 0) {
                val read = stream.read(buf, 0, minOf(buf.size, remaining))
                if (read <= 0) break
                out.write(buf, 0, read)
                remaining -= read
            }
            val bytes = out.toByteArray()
            if (bytes.isEmpty()) return@withContext null
            PreloadedStreamHead(
                url = url,
                itemId = itemId,
                bytes = bytes,
                totalLength = totalLength,
                cachedAtMs = nowMs()
            )
        }
    }

    companion object {
        private const val TAG = "DirectPlayPreloader"
        const val PRELOAD_HEAD_BYTES: Int = 1024 * 1024 // 1 MiB
        private const val MAX_CACHED_STREAMS: Int = 2
        private const val ENTRY_TTL_MS: Long = 3 * 60 * 1000L
        const val DETAIL_FOCUS_DWELL_MS: Long = 150L

        /**
         * 投机预拉流安全护栏：
         * 严格拦截任何 HLS 转码流（`TRANSCODE_HLS` / `plan.useTranscode` / `.m3u8` / `supportsDirectPlay == false`），
         * 防止在详情页快速浏览或切集时触发 Jellyfin 服务端 FFmpeg 转码惊群。
         */
        fun isEligibleForDirectPlayPreload(
            streamUrl: String,
            source: MediaSourceInfo?,
            engineStrategy: StreamStrategy,
            plan: TranscodePlan
        ): Boolean {
            if (streamUrl.isBlank()) return false
            if (streamUrl.contains(".m3u8", ignoreCase = true)) return false
            if (engineStrategy != StreamStrategy.DIRECT_PLAY) return false
            if (plan.useTranscode) return false
            if (source == null || source.supportsDirectPlay == false) return false
            if (!source.liveStreamId.isNullOrBlank()) return false
            return true
        }

        internal fun parseTotalLength(
            contentRange: String?,
            contentLength: Long,
            responseCode: Int
        ): Long {
            if (!contentRange.isNullOrBlank()) {
                val slashIdx = contentRange.lastIndexOf('/')
                if (slashIdx >= 0 && slashIdx + 1 < contentRange.length) {
                    val totalPart = contentRange.substring(slashIdx + 1).trim()
                    totalPart.toLongOrNull()?.takeIf { it > 0L }?.let { return it }
                }
            }
            if (responseCode == 200 && contentLength > 0L) {
                return contentLength
            }
            return -1L
        }
    }
}
