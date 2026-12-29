package com.jmgo.jellylite.core.network

import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.network.dto.AuthenticateByNameRequest
import com.jmgo.jellylite.core.network.dto.AuthenticationResult
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.BaseItemDtoQueryResult
import com.jmgo.jellylite.core.network.dto.LyricDto
import com.jmgo.jellylite.core.network.dto.MediaSegmentQueryResult
import com.jmgo.jellylite.core.network.dto.PlaybackInfoRequest
import com.jmgo.jellylite.core.network.dto.PlaybackInfoResponse
import com.jmgo.jellylite.core.network.dto.PlaybackReport
import com.jmgo.jellylite.core.network.dto.PublicSystemInfo
import com.jmgo.jellylite.core.network.dto.QueryFiltersLegacy
import com.jmgo.jellylite.core.network.dto.QuickConnectAuthRequest
import com.jmgo.jellylite.core.network.dto.QuickConnectResult
import com.jmgo.jellylite.core.network.dto.UserDto
import com.jmgo.jellylite.core.network.dto.UserItemDataDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 媒体库列表查询参数（DESIGN §3.2-B）。
 * 默认 Limit=40，严禁列表请求传入 Overview/People/MediaStreams 字段。
 */
data class ItemQuery(
    val parentId: String? = null,
    val includeItemTypes: List<String> = emptyList(),
    val filters: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val years: List<Int> = emptyList(),
    val minCommunityRating: Double? = null,
    val sortBy: String? = null,
    val sortOrder: String? = null,
    val startIndex: Int = 0,
    val limit: Int = 40,
    val searchTerm: String? = null,
    val personIds: List<String> = emptyList(),
    val fields: List<String> = listOf("BasicSyncInfo", "PrimaryImageAspectRatio", "MediaStreams")
)

/**
 * Jellyfin 10.10.x REST API 客户端与直放/转码 URL 构造（DESIGN §3.2）。
 * 覆盖认证、媒体库浏览/筛选/详情、收藏与已看、影剧播放、音乐与歌词、Live TV 频道与 EPG 全量接口。
 */
class JellyfinApiClient(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val authStore: AuthStore
) {

    private fun baseUrl(): String =
        authStore.currentSession()?.serverUrl
            ?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("未登录，无法获取服务器地址")

    private suspend inline fun <reified T> getJson(
        url: String,
        preAuth: Boolean = false
    ): T = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
        if (preAuth) {
            builder.header(AuthInterceptor.HEADER_PREAUTH, "1")
        }
        okHttpClient.newCall(builder.build()).execute().use { resp ->
            val raw = resp.body.string()
            if (!resp.isSuccessful) {
                throw JellyfinApiException(resp.code, raw.take(200))
            }
            json.decodeFromString<T>(raw)
        }
    }

    private suspend inline fun <reified T> postJson(
        url: String,
        bodyJson: String? = null,
        preAuth: Boolean = false
    ): T = withContext(Dispatchers.IO) {
        val body = (bodyJson ?: "").toRequestBody(JSON_MEDIA_TYPE)
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .post(body)
        if (preAuth) {
            builder.header(AuthInterceptor.HEADER_PREAUTH, "1")
        }
        okHttpClient.newCall(builder.build()).execute().use { resp ->
            val raw = resp.body.string()
            if (!resp.isSuccessful) {
                throw JellyfinApiException(resp.code, raw.take(200))
            }
            json.decodeFromString<T>(raw)
        }
    }

    private suspend inline fun <reified T> deleteJson(url: String): T =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .delete()
                .build()
            okHttpClient.newCall(request).execute().use { resp ->
                val raw = resp.body.string()
                if (!resp.isSuccessful) {
                    throw JellyfinApiException(resp.code, raw.take(200))
                }
                json.decodeFromString<T>(raw)
            }
        }

    private suspend fun postNoContent(url: String, bodyJson: String? = null) {
        withContext(Dispatchers.IO) {
            val body = (bodyJson ?: "").toRequestBody(JSON_MEDIA_TYPE)
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .post(body)
                .build()
            okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val raw = resp.body.string()
                    throw JellyfinApiException(resp.code, raw.take(200))
                }
            }
        }
    }

    private suspend fun deleteNoContent(url: String) {
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .delete()
                .build()
            okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 404) {
                    val raw = resp.body.string()
                    throw JellyfinApiException(resp.code, raw.take(200))
                }
            }
        }
    }

    // ---- A. 认证与基础信息 (DESIGN §3.2-A) ----

    suspend fun getPublicSystemInfo(serverUrl: String): PublicSystemInfo =
        getJson(JellyfinUrls.publicInfo(serverUrl), preAuth = true)

    suspend fun authenticateByName(
        serverUrl: String,
        request: AuthenticateByNameRequest
    ): AuthenticationResult =
        postJson(JellyfinUrls.authByName(serverUrl), json.encodeToString(request), preAuth = true)

    suspend fun initiateQuickConnect(serverUrl: String): QuickConnectResult =
        postJson(JellyfinUrls.qcInitiate(serverUrl), null, preAuth = true)

    suspend fun pollQuickConnect(serverUrl: String, secret: String): QuickConnectResult =
        getJson(JellyfinUrls.qcConnect(serverUrl, secret), preAuth = true)

    suspend fun authenticateWithQuickConnect(
        serverUrl: String,
        request: QuickConnectAuthRequest
    ): AuthenticationResult =
        postJson(JellyfinUrls.qcAuth(serverUrl), json.encodeToString(request), preAuth = true)

    suspend fun getUser(userId: String): UserDto =
        getJson(JellyfinUrls.user(baseUrl(), userId))

    suspend fun getUserViews(userId: String): BaseItemDtoQueryResult =
        getJson(JellyfinUrls.views(baseUrl(), userId))

    // ---- B. 影视浏览、继续观看、搜索、筛选与排序 (DESIGN §3.2-B) ----

    suspend fun getResumeItems(
        userId: String,
        limit: Int = 12,
        parentId: String? = null
    ): BaseItemDtoQueryResult =
        getJson(JellyfinUrls.resume(baseUrl(), userId, limit, parentId))

    suspend fun getNextUp(
        userId: String,
        limit: Int = 12,
        seriesId: String? = null,
        enableResumable: Boolean? = null
    ): BaseItemDtoQueryResult =
        getJson(JellyfinUrls.nextUp(baseUrl(), userId, limit, seriesId, enableResumable))

    suspend fun getItems(userId: String, query: ItemQuery): BaseItemDtoQueryResult =
        getJson(JellyfinUrls.items(baseUrl(), userId, query))

    suspend fun getLatestItems(
        userId: String,
        parentId: String? = null,
        limit: Int = 16
    ): List<BaseItemDto> =
        getJson(JellyfinUrls.latestItems(baseUrl(), userId, parentId, limit))

    suspend fun getFilters(userId: String, parentId: String): QueryFiltersLegacy =
        getJson(JellyfinUrls.filters(baseUrl(), userId, parentId))

    suspend fun searchItems(
        userId: String,
        searchTerm: String,
        limit: Int = 30
    ): BaseItemDtoQueryResult =
        getJson(JellyfinUrls.search(baseUrl(), userId, searchTerm, limit))

    suspend fun getItemDetail(userId: String, itemId: String): BaseItemDto =
        getJson(JellyfinUrls.itemDetail(baseUrl(), userId, itemId))

    suspend fun getSeasons(seriesId: String, userId: String): BaseItemDtoQueryResult =
        getJson(JellyfinUrls.seasons(baseUrl(), seriesId, userId))

    suspend fun getEpisodes(
        seriesId: String,
        userId: String,
        seasonId: String? = null
    ): BaseItemDtoQueryResult =
        getJson(JellyfinUrls.episodes(baseUrl(), seriesId, userId, seasonId))

    suspend fun getSimilarItems(
        itemId: String,
        userId: String,
        limit: Int = 12
    ): BaseItemDtoQueryResult =
        getJson(JellyfinUrls.similarItems(baseUrl(), itemId, userId, limit))

    suspend fun getMediaSegments(itemId: String): MediaSegmentQueryResult =
        getJson(JellyfinUrls.mediaSegments(baseUrl(), itemId))

    // ---- C. 收藏与已看状态 (DESIGN §3.2-C) ----

    suspend fun markFavorite(itemId: String): UserItemDataDto =
        postJson(JellyfinUrls.favoriteItem(baseUrl(), itemId), null)

    suspend fun unmarkFavorite(itemId: String): UserItemDataDto =
        deleteJson(JellyfinUrls.favoriteItem(baseUrl(), itemId))

    suspend fun markPlayed(itemId: String): UserItemDataDto =
        postJson(JellyfinUrls.playedItem(baseUrl(), itemId), null)

    suspend fun unmarkPlayed(itemId: String): UserItemDataDto =
        deleteJson(JellyfinUrls.playedItem(baseUrl(), itemId))

    // ---- D. 影剧直放与播放进度同步 (DESIGN §3.2-D) ----

    fun videoStreamUrl(serverUrl: String, itemId: String, mediaSourceId: String?): String =
        JellyfinUrls.videoStream(serverUrl, itemId, mediaSourceId)

    fun videoTranscodeHlsUrl(
        serverUrl: String,
        itemId: String,
        mediaSourceId: String?,
        maxBitrateBps: Int,
        playSessionId: String,
        deviceId: String,
        audioStreamIndex: Int? = null,
        maxWidth: Int? = null,
        maxHeight: Int? = null,
        subtitleStreamIndex: Int? = null,
        subtitleMethod: String? = null,
        allowVideoStreamCopy: Boolean = false
    ): String = JellyfinUrls.videoTranscodeHls(
        serverUrl = serverUrl,
        itemId = itemId,
        mediaSourceId = mediaSourceId,
        maxBitrateBps = maxBitrateBps,
        playSessionId = playSessionId,
        deviceId = deviceId,
        audioStreamIndex = audioStreamIndex,
        maxWidth = maxWidth,
        maxHeight = maxHeight,
        subtitleStreamIndex = subtitleStreamIndex,
        subtitleMethod = subtitleMethod,
        allowVideoStreamCopy = allowVideoStreamCopy
    )

    suspend fun stopActiveEncodings(
        deviceId: String,
        playSessionId: String? = null,
        serverUrlOverride: String? = null
    ) {
        val url = serverUrlOverride?.takeIf { it.isNotBlank() } ?: baseUrl()
        deleteNoContent(JellyfinUrls.activeEncodings(url, deviceId, playSessionId))
    }

    fun subtitleUrl(
        serverUrl: String,
        itemId: String,
        mediaSourceId: String,
        index: Int,
        ext: String
    ): String = JellyfinUrls.subtitle(serverUrl, itemId, mediaSourceId, index, ext)

    // ---- H. 进度条预览图 Trickplay (DESIGN §3.2-H) ----

    fun trickplayTileUrl(
        serverUrl: String,
        itemId: String,
        width: Int,
        tileIndex: Int,
        mediaSourceId: String? = null
    ): String = JellyfinUrls.trickplayTile(serverUrl, itemId, width, tileIndex, mediaSourceId)

    suspend fun reportPlaybackStart(report: PlaybackReport) {
        postNoContent(JellyfinUrls.sessionsPlaying(baseUrl()), json.encodeToString(report))
    }

    suspend fun reportPlaybackProgress(report: PlaybackReport) {
        postNoContent(JellyfinUrls.sessionsProgress(baseUrl()), json.encodeToString(report))
    }

    suspend fun reportPlaybackStopped(report: PlaybackReport) {
        postNoContent(JellyfinUrls.sessionsStopped(baseUrl()), json.encodeToString(report))
    }

    // ---- E. 音乐库播放 (DESIGN §3.2-E) ----

    suspend fun getAlbumTracks(userId: String, albumId: String): BaseItemDtoQueryResult =
        getJson(JellyfinUrls.albumTracks(baseUrl(), userId, albumId))

    fun audioStreamUrl(serverUrl: String, itemId: String): String =
        JellyfinUrls.audioStream(serverUrl, itemId)

    suspend fun getLyrics(itemId: String): LyricDto =
        getJson(JellyfinUrls.lyrics(baseUrl(), itemId))

    // ---- F. 直播电视 (DESIGN §3.2-F) ----

    suspend fun getLiveTvChannels(userId: String): BaseItemDtoQueryResult =
        getJson(JellyfinUrls.liveTvChannels(baseUrl(), userId))

    suspend fun getLiveTvPrograms(
        userId: String,
        channelIds: List<String>,
        minStartDateIso: String,
        maxEndDateIso: String
    ): BaseItemDtoQueryResult = getJson(
        JellyfinUrls.liveTvPrograms(
            serverUrl = baseUrl(),
            userId = userId,
            channelIds = channelIds,
            minStartDateIso = minStartDateIso,
            maxEndDateIso = maxEndDateIso
        )
    )

    suspend fun getLivePlaybackInfo(
        channelId: String,
        request: PlaybackInfoRequest
    ): PlaybackInfoResponse =
        postJson(JellyfinUrls.playbackInfo(baseUrl(), channelId), json.encodeToString(request))

    fun liveStreamUrl(
        serverUrl: String,
        channelId: String,
        liveStreamId: String,
        mediaSourceId: String
    ): String = JellyfinUrls.liveStream(serverUrl, channelId, liveStreamId, mediaSourceId)

    suspend fun closeLiveStream(liveStreamId: String) {
        postNoContent(JellyfinUrls.closeLiveStream(baseUrl(), liveStreamId), null)
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
