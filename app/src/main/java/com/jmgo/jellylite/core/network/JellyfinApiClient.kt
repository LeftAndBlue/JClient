package com.jmgo.jellylite.core.network

import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.network.dto.AuthenticateByNameRequest
import com.jmgo.jellylite.core.network.dto.AuthenticationResult
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.BaseItemDtoQueryResult
import com.jmgo.jellylite.core.network.dto.LyricDto
import com.jmgo.jellylite.core.network.dto.PlaybackInfoRequest
import com.jmgo.jellylite.core.network.dto.PlaybackInfoResponse
import com.jmgo.jellylite.core.network.dto.PlaybackReport
import com.jmgo.jellylite.core.network.dto.PublicSystemInfo
import com.jmgo.jellylite.core.network.dto.QueryFiltersLegacy
import com.jmgo.jellylite.core.network.dto.QuickConnectAuthRequest
import com.jmgo.jellylite.core.network.dto.QuickConnectResult
import com.jmgo.jellylite.core.network.dto.UserItemDataDto
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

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
    val fields: List<String> = listOf("BasicSyncInfo", "PrimaryImageAspectRatio")
)

/**
 * Jellyfin 10.10.x REST API 客户端接口与直放 URL 构造（DESIGN §3.2）。
 */
class JellyfinApiClient(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val authStore: AuthStore
) {

    // ---- A. 认证与基础信息 (DESIGN §3.2-A) ----

    suspend fun getPublicSystemInfo(serverUrl: String): PublicSystemInfo {
        TODO("M1: GET /System/Info/Public (DESIGN §3.2-A)")
    }

    suspend fun authenticateByName(
        serverUrl: String,
        request: AuthenticateByNameRequest
    ): AuthenticationResult {
        TODO("M1: POST /Users/AuthenticateByName (DESIGN §3.2-A)")
    }

    suspend fun initiateQuickConnect(serverUrl: String): QuickConnectResult {
        TODO("M1: POST /QuickConnect/Initiate (DESIGN §3.2-A)")
    }

    suspend fun pollQuickConnect(serverUrl: String, secret: String): QuickConnectResult {
        TODO("M1: GET /QuickConnect/Connect?secret={s} (DESIGN §3.2-A)")
    }

    suspend fun authenticateWithQuickConnect(
        serverUrl: String,
        request: QuickConnectAuthRequest
    ): AuthenticationResult {
        TODO("M1: POST /Users/AuthenticateWithQuickConnect (DESIGN §3.2-A)")
    }

    suspend fun getUserViews(userId: String): BaseItemDtoQueryResult {
        TODO("M1: GET /Users/{userId}/Views (DESIGN §3.2-A)")
    }

    // ---- B. 影视浏览、继续观看、搜索、筛选与排序 (DESIGN §3.2-B) ----

    suspend fun getResumeItems(userId: String, limit: Int = 12): BaseItemDtoQueryResult {
        TODO("M1: GET /Users/{userId}/Items/Resume (DESIGN §3.2-B)")
    }

    suspend fun getNextUp(userId: String, limit: Int = 12): BaseItemDtoQueryResult {
        TODO("M1: GET /Shows/NextUp (DESIGN §3.2-B)")
    }

    suspend fun getItems(userId: String, query: ItemQuery): BaseItemDtoQueryResult {
        TODO("M1/M2: GET /Users/{userId}/Items 支持分页/筛选/排序 (DESIGN §3.2-B)")
    }

    suspend fun getFilters(userId: String, parentId: String): QueryFiltersLegacy {
        TODO("M2: GET /Items/Filters 获取可用类型与年份字典 (DESIGN §3.2-B)")
    }

    suspend fun searchItems(
        userId: String,
        searchTerm: String,
        limit: Int = 30
    ): BaseItemDtoQueryResult {
        TODO("M2: GET /Users/{userId}/Items?SearchTerm=... (DESIGN §3.2-B)")
    }

    suspend fun getItemDetail(userId: String, itemId: String): BaseItemDto {
        TODO("M1: GET /Users/{userId}/Items/{itemId}?Fields=Overview,Genres,People,Studios,Taglines,Trickplay,MediaSources,MediaStreams,ChildCount (DESIGN §3.2-B)")
    }

    suspend fun getSeasons(seriesId: String, userId: String): BaseItemDtoQueryResult {
        TODO("M1: GET /Shows/{seriesId}/Seasons (DESIGN §3.2-B)")
    }

    suspend fun getEpisodes(
        seriesId: String,
        userId: String,
        seasonId: String? = null
    ): BaseItemDtoQueryResult {
        TODO("M1: GET /Shows/{seriesId}/Episodes (DESIGN §3.2-B)")
    }

    // ---- C. 收藏与已看状态 (DESIGN §3.2-C) ----

    suspend fun markFavorite(itemId: String): UserItemDataDto {
        TODO("M2: POST /UserFavoriteItems/{itemId} (DESIGN §3.2-C)")
    }

    suspend fun unmarkFavorite(itemId: String): UserItemDataDto {
        TODO("M2: DELETE /UserFavoriteItems/{itemId} (DESIGN §3.2-C)")
    }

    suspend fun markPlayed(itemId: String): UserItemDataDto {
        TODO("M2: POST /UserPlayedItems/{itemId} (DESIGN §3.2-C)")
    }

    suspend fun unmarkPlayed(itemId: String): UserItemDataDto {
        TODO("M2: DELETE /UserPlayedItems/{itemId} (DESIGN §3.2-C)")
    }

    // ---- D. 影剧直放与播放进度同步 (DESIGN §3.2-D) ----

    fun videoStreamUrl(serverUrl: String, itemId: String, mediaSourceId: String?): String {
        TODO("M1: 构造 GET /Videos/{itemId}/stream?static=true&mediaSourceId={msId} URL (DESIGN §3.2-D)")
    }

    fun subtitleUrl(
        serverUrl: String,
        itemId: String,
        mediaSourceId: String,
        index: Int,
        ext: String
    ): String {
        TODO("M1: 构造外挂字幕 URL (DESIGN §3.2-D)")
    }

    // ---- H. 进度条预览图 Trickplay (DESIGN §3.2-H) ----

    fun trickplayTileUrl(
        serverUrl: String,
        itemId: String,
        width: Int,
        tileIndex: Int,
        mediaSourceId: String? = null
    ): String {
        TODO("M1: 构造 GET /Videos/{itemId}/Trickplay/{width}/{index}.jpg?mediaSourceId={msId} URL (DESIGN §3.2-H)")
    }

    suspend fun reportPlaybackStart(report: PlaybackReport) {
        TODO("M1: POST /Sessions/Playing (DESIGN §3.2-D)")
    }

    suspend fun reportPlaybackProgress(report: PlaybackReport) {
        TODO("M1: POST /Sessions/Playing/Progress (DESIGN §3.2-D)")
    }

    suspend fun reportPlaybackStopped(report: PlaybackReport) {
        TODO("M1: POST /Sessions/Playing/Stopped (DESIGN §3.2-D)")
    }

    // ---- E. 音乐库播放 (DESIGN §3.2-E) ----

    suspend fun getAlbumTracks(userId: String, albumId: String): BaseItemDtoQueryResult {
        TODO("M3: GET /Users/{userId}/Items?ParentId={albumId}&SortBy=ParentIndexNumber,IndexNumber (DESIGN §3.2-E)")
    }

    fun audioStreamUrl(serverUrl: String, itemId: String): String {
        TODO("M3: 构造 GET /Audio/{itemId}/stream?static=true URL (DESIGN §3.2-E)")
    }

    suspend fun getLyrics(itemId: String): LyricDto {
        TODO("M3: GET /Audio/{itemId}/Lyrics (DESIGN §3.2-E)")
    }

    // ---- F. 直播电视 (DESIGN §3.2-F) ----

    suspend fun getLiveTvChannels(userId: String): BaseItemDtoQueryResult {
        TODO("M3: GET /LiveTv/Channels?AddCurrentProgram=true (DESIGN §3.2-F)")
    }

    suspend fun getLiveTvPrograms(
        userId: String,
        channelIds: List<String>,
        minStartDateIso: String,
        maxEndDateIso: String
    ): BaseItemDtoQueryResult {
        TODO("M3: GET /LiveTv/Programs 按 6 小时窗口拉取 EPG (DESIGN §3.2-F)")
    }

    suspend fun getLivePlaybackInfo(
        channelId: String,
        request: PlaybackInfoRequest
    ): PlaybackInfoResponse {
        TODO("M3: POST /Items/{channelId}/PlaybackInfo (DESIGN §3.2-F)")
    }

    fun liveStreamUrl(
        serverUrl: String,
        channelId: String,
        liveStreamId: String,
        mediaSourceId: String
    ): String {
        TODO("M3: 构造直播直放流 URL (DESIGN §3.2-F)")
    }

    suspend fun closeLiveStream(liveStreamId: String) {
        TODO("M3: POST /LiveTv/LiveStreams/Close?liveStreamId={lsId} 释放 Tuner (DESIGN §3.2-F)")
    }
}
