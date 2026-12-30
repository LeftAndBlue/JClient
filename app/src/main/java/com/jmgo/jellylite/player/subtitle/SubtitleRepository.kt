package com.jmgo.jellylite.player.subtitle

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 独立异步字幕下载、编码探测、解析与内存 LRU 缓存仓库。
 *
 * 关键架构设计：
 * - 使用独立 OkHttp Dispatcher 与连接池，与视频主拉流通道完全隔离，防止慢速服务端字幕提取挤占主视频连接；
 * - 协程取消时同步调用 `Call.cancel()`，切轨或退播立即中断无用下载；
 * - 内存 LRU 缓存避免回切字幕轨重复请求服务端提取。
 */
class SubtitleRepository(
    baseOkHttpClient: OkHttpClient,
    private val maxCacheEntries: Int = DEFAULT_CACHE_ENTRIES
) {

    private val subtitleHttpClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .dispatcher(Dispatcher().apply {
            maxRequests = 8
            maxRequestsPerHost = 4
        })
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(SUBTITLE_READ_TIMEOUT_SEC, TimeUnit.SECONDS)
        .build()

    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, ParsedSubtitleDocument>(maxCacheEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ParsedSubtitleDocument>?): Boolean {
            return size > maxCacheEntries
        }
    }

    fun getCached(url: String): ParsedSubtitleDocument? = synchronized(cacheLock) {
        cache[url]
    }

    fun clearCache() = synchronized(cacheLock) {
        cache.clear()
    }

    suspend fun load(
        url: String,
        formatHint: String? = null,
        headers: Map<String, String> = emptyMap()
    ): ParsedSubtitleDocument {
        getCached(url)?.let { return it }

        val rawBytes = downloadBytes(url, headers)
        val parsed = withContext(Dispatchers.Default) {
            val text = decodeBytesWithFallback(rawBytes)
            SubtitleParser.parse(text, formatHint)
        }
        synchronized(cacheLock) {
            cache[url] = parsed
        }
        return parsed
    }

    private suspend fun downloadBytes(
        url: String,
        headers: Map<String, String>
    ): ByteArray = withContext(Dispatchers.IO) {
        val reqBuilder = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        val call = subtitleHttpClient.newCall(reqBuilder.build())
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation {
                try {
                    call.cancel()
                } catch (_: Throwable) {
                }
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) {
                        cont.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        if (!resp.isSuccessful) {
                            if (cont.isActive) {
                                cont.resumeWithException(IOException("字幕请求失败: HTTP ${resp.code}"))
                            }
                            return
                        }
                        val bytes = runCatching { resp.body.bytes() }
                        if (cont.isActive) {
                            bytes.fold(
                                onSuccess = { cont.resume(it) },
                                onFailure = { cont.resumeWithException(it) }
                            )
                        }
                    }
                }
            })
        }
    }

    companion object {
        private const val SUBTITLE_READ_TIMEOUT_SEC = 90L
        private const val DEFAULT_CACHE_ENTRIES = 16

        /**
         * 文本字节解码：支持 UTF-8 BOM / UTF-16 BOM / 严格 UTF-8，回退至 GB18030（兼容中文外挂 SRT/ASS）。
         */
        internal fun decodeBytesWithFallback(bytes: ByteArray): String {
            if (bytes.isEmpty()) return ""
            if (bytes.size >= 3 &&
                bytes[0] == 0xEF.toByte() &&
                bytes[1] == 0xBB.toByte() &&
                bytes[2] == 0xBF.toByte()
            ) {
                return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            }
            if (bytes.size >= 2) {
                if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                    return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
                }
                if (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                    return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
                }
            }
            return try {
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString()
            } catch (_: CharacterCodingException) {
                val gbk = runCatching { Charset.forName("GB18030") }.getOrDefault(Charsets.UTF_8)
                String(bytes, gbk)
            }
        }
    }
}
