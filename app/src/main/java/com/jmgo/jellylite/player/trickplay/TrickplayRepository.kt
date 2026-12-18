package com.jmgo.jellylite.player.trickplay

import android.graphics.Bitmap
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.TrickplayInfoDto
import okhttp3.OkHttpClient

/**
 * Trickplay 拼图下载、LruCache 缓存与前后 ±1 拼图预取仓库（DESIGN §2 & §3.2-H）。
 */
class TrickplayRepository(
    private val apiClient: JellyfinApiClient,
    private val okHttpClient: OkHttpClient
) {

    fun selectInfo(item: BaseItemDto, mediaSourceId: String? = null): TrickplayInfoDto? {
        TODO("M1: 从 BaseItemDto.trickplay 中按 mediaSourceId 与最佳分辨率宽度选出 TrickplayInfoDto (DESIGN §3.2-H)")
    }

    suspend fun loadTile(
        serverUrl: String,
        itemId: String,
        width: Int,
        tileIndex: Int,
        mediaSourceId: String? = null
    ): Bitmap? {
        TODO("M1: 命中 LruCache 或下载拼图 JPEG 解码为 Bitmap (DESIGN §3.2-H)")
    }

    fun prefetchAround(
        serverUrl: String,
        itemId: String,
        info: TrickplayInfoDto,
        centerTileIndex: Int,
        mediaSourceId: String? = null
    ) {
        TODO("M1: 异步预取 centerTileIndex ±1 拼图 (DESIGN §2)")
    }

    fun clear() {
        TODO("M1: 清空 Trickplay 拼图内存缓存")
    }
}
