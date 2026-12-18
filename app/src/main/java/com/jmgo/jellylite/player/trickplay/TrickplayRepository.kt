package com.jmgo.jellylite.player.trickplay

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.TrickplayInfoDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.abs

/**
 * Trickplay 拼图下载、6 张 RGB_565 LRU 缓存、在途请求合并与前后 ±1 拼图预取仓库（DESIGN §2 & §3.2-H）。
 */
class TrickplayRepository(
    private val apiClient: JellyfinApiClient,
    private val okHttpClient: OkHttpClient,
    private val scope: CoroutineScope
) {

    private val cache = object : LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean {
            return size > MAX_CACHED_TILES
        }
    }
    private val inFlight = HashMap<String, Deferred<Bitmap?>>()

    fun selectInfo(item: BaseItemDto, mediaSourceId: String? = null): TrickplayInfoDto? {
        val bySource = item.trickplay ?: return null
        val byWidth = (mediaSourceId?.let { bySource[it] }
            ?: bySource.values.firstOrNull())
            ?: return null

        byWidth[PREFERRED_WIDTH.toString()]?.let { return it }
        return byWidth.entries
            .mapNotNull { (key, info) ->
                val w = info.width ?: key.toIntOrNull() ?: return@mapNotNull null
                w to info
            }
            .minByOrNull { (w, _) -> abs(w - PREFERRED_WIDTH) }
            ?.second
    }

    suspend fun loadTile(
        serverUrl: String,
        itemId: String,
        width: Int,
        tileIndex: Int,
        mediaSourceId: String? = null
    ): Bitmap? {
        val key = tileKey(itemId, mediaSourceId, width, tileIndex)
        val deferred = getOrLaunchTileFetch(key, serverUrl, itemId, width, tileIndex, mediaSourceId)
            ?: return synchronized(this) { cache[key] }
        return deferred.await()
    }

    fun prefetchAround(
        serverUrl: String,
        itemId: String,
        info: TrickplayInfoDto,
        centerTileIndex: Int,
        mediaSourceId: String? = null
    ) {
        val width = info.width ?: return
        val tileWidth = info.tileWidth ?: return
        val tileHeight = info.tileHeight ?: return
        val perTile = tileWidth * tileHeight
        if (perTile <= 0) return

        val count = info.thumbnailCount ?: 0
        val maxTile = if (count > 0) (count - 1) / perTile else centerTileIndex + 1

        val start = (centerTileIndex - 1).coerceAtLeast(0)
        val end = (centerTileIndex + 1).coerceAtMost(maxTile)

        for (idx in start..end) {
            val key = tileKey(itemId, mediaSourceId, width, idx)
            getOrLaunchTileFetch(key, serverUrl, itemId, width, idx, mediaSourceId)
        }
    }

    private fun getOrLaunchTileFetch(
        key: String,
        serverUrl: String,
        itemId: String,
        width: Int,
        tileIndex: Int,
        mediaSourceId: String?
    ): Deferred<Bitmap?>? = synchronized(this) {
        if (cache.containsKey(key)) return null
        inFlight[key]?.let { return it }

        val url = apiClient.trickplayTileUrl(
            serverUrl = serverUrl,
            itemId = itemId,
            width = width,
            tileIndex = tileIndex,
            mediaSourceId = mediaSourceId
        )
        val job = scope.async(Dispatchers.IO) {
            try {
                val decoded = runCatching {
                    val req = Request.Builder().url(url).get().build()
                    okHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        // Trickplay JPEG 无透明通道，使用 RGB_565 将单张 3200x1800 拼图内存占用从 23MB 腰斩至 11.5MB
                        val opts = BitmapFactory.Options().apply {
                            inPreferredConfig = Bitmap.Config.RGB_565
                        }
                        resp.body.byteStream().use { stream ->
                            BitmapFactory.decodeStream(stream, null, opts)
                        }
                    }
                }.getOrNull()
                if (decoded != null) {
                    synchronized(this@TrickplayRepository) {
                        cache[key] = decoded
                    }
                }
                decoded
            } finally {
                synchronized(this@TrickplayRepository) {
                    inFlight.remove(key)
                }
            }
        }
        inFlight[key] = job
        job
    }

    @Synchronized
    fun clear() {
        inFlight.values.forEach { it.cancel() }
        inFlight.clear()
        cache.clear()
    }

    private fun tileKey(
        itemId: String,
        mediaSourceId: String?,
        width: Int,
        tileIndex: Int
    ): String = "$itemId:${mediaSourceId.orEmpty()}:$width:$tileIndex"

    companion object {
        private const val MAX_CACHED_TILES = 6
        private const val PREFERRED_WIDTH = 320
    }
}
