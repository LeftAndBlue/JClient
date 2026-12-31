package com.jmgo.jellylite.core.network

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 纯 JVM Jellyfin 10.10.x URL 构造器（DESIGN §3.2）。
 * 支持带子路径的反代基地址（如 http://host:8096/jellyfin）。
 */
object JellyfinUrls {

    private const val DETAIL_FIELDS =
        "Overview,Genres,People,Studios,Taglines,Trickplay,MediaSources,MediaStreams,ChildCount,Chapters"
    private const val EPISODE_FIELDS = "Overview,MediaSources,PrimaryImageAspectRatio"
    private const val RESUME_NEXTUP_FIELDS = "PrimaryImageAspectRatio,MediaSources,MediaStreams"

    fun normalizeServerUrl(raw: String): String {
        val trimmed = raw.trim().replace('：', ':').trimEnd('/')
        if (trimmed.isEmpty()) {
            throw IllegalArgumentException("服务器地址不能为空")
        }
        val withScheme = if (
            trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "http://$trimmed"
        }
        return withScheme.toHttpUrl().toString().trimEnd('/')
    }

    /**
     * 将服务器地址拆分为协议前缀（`http://` 或 `https://`）与主体部分，用于登录页前缀选择与输入框回填。
     */
    fun splitServerUrl(raw: String): Pair<String, String> {
        val cleaned = raw.trim().replace('：', ':').trimEnd('/')
        return when {
            cleaned.startsWith("https://", ignoreCase = true) ->
                "https://" to cleaned.substring("https://".length).trimEnd('/')
            cleaned.startsWith("http://", ignoreCase = true) ->
                "http://" to cleaned.substring("http://".length).trimEnd('/')
            else ->
                "http://" to cleaned
        }
    }

    /**
     * 将选中的协议前缀与用户输入拼接并规范化；若用户输入本身已带协议前缀，则尊重用户输入且不重复拼接。
     */
    fun composeServerUrl(selectedScheme: String, rawInput: String): String {
        val cleaned = rawInput.trim().replace('：', ':')
        if (cleaned.isEmpty()) {
            throw IllegalArgumentException("服务器地址不能为空")
        }
        val withScheme = if (
            cleaned.startsWith("http://", ignoreCase = true) ||
            cleaned.startsWith("https://", ignoreCase = true)
        ) {
            cleaned
        } else {
            val scheme = if (selectedScheme.trim().equals("https://", ignoreCase = true) ||
                selectedScheme.trim().equals("https", ignoreCase = true)
            ) {
                "https://"
            } else {
                "http://"
            }
            "$scheme${cleaned.trimStart('/')}"
        }
        return normalizeServerUrl(withScheme)
    }

    /**
     * 返回与当前规范化地址协议相反的候选地址（`http://` ⇄ `https://`），供连接失败时后台自动兜底探测。
     */
    fun alternateSchemeUrl(normalizedUrl: String): String? {
        val trimmed = normalizedUrl.trim()
        return when {
            trimmed.startsWith("http://", ignoreCase = true) ->
                "https://${trimmed.substring("http://".length)}"
            trimmed.startsWith("https://", ignoreCase = true) ->
                "http://${trimmed.substring("https://".length)}"
            else -> null
        }
    }

    /**
     * 判断请求目标 URL 是否与给定 Jellyfin 服务器地址同源（scheme + host + port 一致），
     * 防止向第三方直连 IPTV 流或外部资源泄露 AccessToken。
     */
    fun isSameOrigin(targetUrl: String, serverUrl: String): Boolean {
        if (targetUrl.isBlank() || serverUrl.isBlank()) return false
        val target = targetUrl.toHttpUrlOrNull() ?: return false
        val server = runCatching { normalizeServerUrl(serverUrl).toHttpUrl() }.getOrNull()
            ?: return false
        return target.scheme.equals(server.scheme, ignoreCase = true) &&
            target.host.equals(server.host, ignoreCase = true) &&
            target.port == server.port
    }

    /**
     * 安全拼接服务端返回的相对路径（如外挂字幕 DeliveryUrl），自动去重反代子路径（如 /jellyfin）。
     */
    fun resolveServerRelativeUrl(serverUrl: String, pathOrUrl: String): String {
        val trimmed = pathOrUrl.trim()
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        val baseHttp = normalizeServerUrl(serverUrl).toHttpUrl()
        val origin = baseHttp.newBuilder()
            .encodedPath("/")
            .query(null)
            .fragment(null)
            .build()
            .toString()
            .trimEnd('/')
        val basePath = baseHttp.encodedPath.trimEnd('/')
        val rel = "/" + trimmed.trimStart('/')
        return if (basePath.isNotEmpty() && (rel == basePath || rel.startsWith("$basePath/"))) {
            "$origin$rel"
        } else {
            "$origin$basePath$rel"
        }
    }

    private fun baseBuilder(serverUrl: String, pathSegments: String): HttpUrl.Builder {
        return normalizeServerUrl(serverUrl)
            .toHttpUrl()
            .newBuilder()
            .addPathSegments(pathSegments.trimStart('/'))
    }

    // ---- A. 认证与基础信息 ----

    fun publicInfo(serverUrl: String): String =
        baseBuilder(serverUrl, "System/Info/Public").build().toString()

    fun authByName(serverUrl: String): String =
        baseBuilder(serverUrl, "Users/AuthenticateByName").build().toString()

    fun qcInitiate(serverUrl: String): String =
        baseBuilder(serverUrl, "QuickConnect/Initiate").build().toString()

    fun qcConnect(serverUrl: String, secret: String): String =
        baseBuilder(serverUrl, "QuickConnect/Connect")
            .addQueryParameter("secret", secret)
            .build()
            .toString()

    fun qcAuth(serverUrl: String): String =
        baseBuilder(serverUrl, "Users/AuthenticateWithQuickConnect").build().toString()

    fun user(serverUrl: String, userId: String): String =
        baseBuilder(serverUrl, "Users/$userId").build().toString()

    fun views(serverUrl: String, userId: String): String =
        baseBuilder(serverUrl, "Users/$userId/Views").build().toString()

    // ---- B. 浏览、继续观看、详情与剧集 ----

    fun resume(
        serverUrl: String,
        userId: String,
        limit: Int = 12,
        parentId: String? = null
    ): String {
        val builder = baseBuilder(serverUrl, "Users/$userId/Items/Resume")
            .addQueryParameter("Limit", limit.toString())
            .addQueryParameter("MediaTypes", "Video")
            .addQueryParameter("Fields", RESUME_NEXTUP_FIELDS)
        parentId?.takeIf { it.isNotBlank() }?.let {
            builder.addQueryParameter("ParentId", it)
        }
        return builder.build().toString()
    }

    fun nextUp(
        serverUrl: String,
        userId: String,
        limit: Int = 12,
        seriesId: String? = null,
        enableResumable: Boolean? = null
    ): String {
        val builder = baseBuilder(serverUrl, "Shows/NextUp")
            .addQueryParameter("UserId", userId)
            .addQueryParameter("Limit", limit.toString())
            .addQueryParameter("Fields", RESUME_NEXTUP_FIELDS)
        seriesId?.takeIf { it.isNotBlank() }?.let {
            builder.addQueryParameter("SeriesId", it)
        }
        enableResumable?.let {
            builder.addQueryParameter("EnableResumable", it.toString())
        }
        return builder.build().toString()
    }

    fun latestItems(
        serverUrl: String,
        userId: String,
        parentId: String? = null,
        limit: Int = 16
    ): String {
        val builder = baseBuilder(serverUrl, "Users/$userId/Items/Latest")
            .addQueryParameter("Limit", limit.toString())
            .addQueryParameter("Fields", "PrimaryImageAspectRatio")
        parentId?.takeIf { it.isNotBlank() }?.let {
            builder.addQueryParameter("ParentId", it)
        }
        return builder.build().toString()
    }

    fun items(serverUrl: String, userId: String, query: ItemQuery): String {
        val builder = baseBuilder(serverUrl, "Users/$userId/Items")
            .addQueryParameter("Recursive", "true")
            .addQueryParameter("StartIndex", query.startIndex.toString())
            .addQueryParameter("Limit", query.limit.toString())
            .addQueryParameter("EnableTotalRecordCount", "true")

        query.parentId?.takeIf { it.isNotBlank() }?.let {
            builder.addQueryParameter("ParentId", it)
        }
        if (query.includeItemTypes.isNotEmpty()) {
            builder.addQueryParameter("IncludeItemTypes", query.includeItemTypes.joinToString(","))
        }
        if (query.filters.isNotEmpty()) {
            builder.addQueryParameter("Filters", query.filters.joinToString(","))
        }
        if (query.genres.isNotEmpty()) {
            // Jellyfin Genres 查询参数以 '|' 分隔
            builder.addQueryParameter("Genres", query.genres.joinToString("|"))
        }
        if (query.years.isNotEmpty()) {
            builder.addQueryParameter("Years", query.years.joinToString(","))
        }
        if (query.personIds.isNotEmpty()) {
            builder.addQueryParameter("PersonIds", query.personIds.joinToString(","))
        }
        query.minCommunityRating?.let {
            builder.addQueryParameter("MinCommunityRating", it.toString())
        }
        query.sortBy?.takeIf { it.isNotBlank() }?.let {
            builder.addQueryParameter("SortBy", it)
        }
        query.sortOrder?.takeIf { it.isNotBlank() }?.let {
            builder.addQueryParameter("SortOrder", it)
        }
        query.searchTerm?.takeIf { it.isNotBlank() }?.let {
            builder.addQueryParameter("SearchTerm", it)
        }
        if (query.fields.isNotEmpty()) {
            builder.addQueryParameter("Fields", query.fields.joinToString(","))
        }
        return builder.build().toString()
    }

    fun itemDetail(serverUrl: String, userId: String, itemId: String): String =
        baseBuilder(serverUrl, "Users/$userId/Items/$itemId")
            .addQueryParameter("Fields", DETAIL_FIELDS)
            .build()
            .toString()

    fun seasons(serverUrl: String, seriesId: String, userId: String): String =
        baseBuilder(serverUrl, "Shows/$seriesId/Seasons")
            .addQueryParameter("UserId", userId)
            .build()
            .toString()

    fun episodes(
        serverUrl: String,
        seriesId: String,
        userId: String,
        seasonId: String? = null
    ): String {
        val builder = baseBuilder(serverUrl, "Shows/$seriesId/Episodes")
            .addQueryParameter("UserId", userId)
            .addQueryParameter("Fields", EPISODE_FIELDS)
        seasonId?.takeIf { it.isNotBlank() }?.let {
            builder.addQueryParameter("SeasonId", it)
        }
        return builder.build().toString()
    }

    fun filters(serverUrl: String, userId: String, parentId: String): String =
        baseBuilder(serverUrl, "Items/Filters")
            .addQueryParameter("UserId", userId)
            .addQueryParameter("ParentId", parentId)
            .build()
            .toString()

    fun search(serverUrl: String, userId: String, searchTerm: String, limit: Int = 30): String =
        baseBuilder(serverUrl, "Users/$userId/Items")
            .addQueryParameter("SearchTerm", searchTerm)
            .addQueryParameter("Recursive", "true")
            .addQueryParameter("IncludeItemTypes", "Movie,Series,Audio,MusicAlbum")
            .addQueryParameter("Limit", limit.toString())
            .addQueryParameter("Fields", "BasicSyncInfo,PrimaryImageAspectRatio,Genres,MediaStreams")
            .build()
            .toString()

    fun similarItems(
        serverUrl: String,
        itemId: String,
        userId: String,
        limit: Int = 12
    ): String =
        baseBuilder(serverUrl, "Items/$itemId/Similar")
            .addQueryParameter("UserId", userId)
            .addQueryParameter("Limit", limit.toString())
            .addQueryParameter("Fields", "PrimaryImageAspectRatio")
            .build()
            .toString()

    fun mediaSegments(serverUrl: String, itemId: String): String =
        baseBuilder(serverUrl, "MediaSegments/$itemId").build().toString()

    // ---- C. 收藏与已看状态 (DESIGN §3.2-C) ----

    fun favoriteItem(serverUrl: String, itemId: String): String =
        baseBuilder(serverUrl, "UserFavoriteItems/$itemId").build().toString()

    fun playedItem(serverUrl: String, itemId: String): String =
        baseBuilder(serverUrl, "UserPlayedItems/$itemId").build().toString()

    // ---- D. 直放流、外挂字幕、进度上报 ----

    fun videoStream(serverUrl: String, itemId: String, mediaSourceId: String? = null): String {
        val builder = baseBuilder(serverUrl, "Videos/$itemId/stream")
            .addQueryParameter("static", "true")
        mediaSourceId?.takeIf { it.isNotBlank() }?.let {
            builder.addQueryParameter("mediaSourceId", it)
        }
        return builder.build().toString()
    }

    /**
     * 服务端 HLS 按目标码率与分辨率转码播放 URL：
     * - 默认关键帧对齐切片（breakOnNonKeyFrames=false + minSegments=2），消除弱客户端 MediaCodec 花屏与切片边界微卡顿；
     * - 约束 8-bit H.264（Level 4.1 / 5.1），由 Jellyfin 服务端完成 4K 缩放、10-bit/HDR 色调映射与可选图形字幕烧录。
     */
    fun videoTranscodeHls(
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
    ): String {
        val audioBitrate = if (maxBitrateBps <= 2_000_000) 128_000 else 192_000
        val videoBitrate = (maxBitrateBps - audioBitrate).coerceAtLeast(300_000)
        val h264Level = if ((maxWidth ?: 1920) <= 1920 && (maxHeight ?: 1080) <= 1080) "41" else "51"
        val canCopyVideo = allowVideoStreamCopy && subtitleMethod == null
        val builder = baseBuilder(serverUrl, "Videos/$itemId/master.m3u8")
            .addQueryParameter("videoCodec", "h264")
            .addQueryParameter("audioCodec", "aac")
            .addQueryParameter("videoBitrate", videoBitrate.toString())
            .addQueryParameter("audioBitrate", audioBitrate.toString())
            .addQueryParameter("maxAudioChannels", "2")
            .addQueryParameter("transcodingMaxAudioChannels", "2")
            .addQueryParameter("h264-profile", "high,main,baseline,constrainedbaseline")
            .addQueryParameter("h264-level", h264Level)
            .addQueryParameter("maxVideoBitDepth", "8")
            .addQueryParameter("segmentContainer", "ts")
            .addQueryParameter("minSegments", "1")
            .addQueryParameter("breakOnNonKeyFrames", "false")
            .addQueryParameter("allowVideoStreamCopy", canCopyVideo.toString())
            .addQueryParameter("allowAudioStreamCopy", "true")
            .addQueryParameter("playSessionId", playSessionId)
            .addQueryParameter("deviceId", deviceId)
        maxWidth?.takeIf { it > 0 }?.let {
            builder.addQueryParameter("maxWidth", it.toString())
        }
        maxHeight?.takeIf { it > 0 }?.let {
            builder.addQueryParameter("maxHeight", it.toString())
        }
        mediaSourceId?.takeIf { it.isNotBlank() }?.let {
            builder.addQueryParameter("mediaSourceId", it)
        }
        audioStreamIndex?.let {
            builder.addQueryParameter("audioStreamIndex", it.toString())
        }
        subtitleStreamIndex?.let {
            builder.addQueryParameter("subtitleStreamIndex", it.toString())
            builder.addQueryParameter("subtitleMethod", subtitleMethod ?: "Encode")
        }
        if (subtitleStreamIndex == null && !subtitleMethod.isNullOrBlank()) {
            builder.addQueryParameter("subtitleMethod", subtitleMethod)
        }
        return builder.build().toString()
    }

    fun activeEncodings(
        serverUrl: String,
        deviceId: String,
        playSessionId: String? = null
    ): String {
        val builder = baseBuilder(serverUrl, "Videos/ActiveEncodings")
            .addQueryParameter("deviceId", deviceId)
        playSessionId?.takeIf { it.isNotBlank() }?.let {
            builder.addQueryParameter("playSessionId", it)
        }
        return builder.build().toString()
    }

    fun subtitle(
        serverUrl: String,
        itemId: String,
        mediaSourceId: String,
        index: Int,
        ext: String
    ): String = baseBuilder(
        serverUrl,
        "Videos/$itemId/$mediaSourceId/Subtitles/$index/Stream.${ext.trimStart('.')}"
    ).build().toString()

    fun trickplayTile(
        serverUrl: String,
        itemId: String,
        width: Int,
        tileIndex: Int,
        mediaSourceId: String? = null
    ): String {
        val builder = baseBuilder(serverUrl, "Videos/$itemId/Trickplay/$width/$tileIndex.jpg")
        mediaSourceId?.takeIf { it.isNotBlank() }?.let {
            builder.addQueryParameter("mediaSourceId", it)
        }
        return builder.build().toString()
    }

    fun sessionsPlaying(serverUrl: String): String =
        baseBuilder(serverUrl, "Sessions/Playing").build().toString()

    fun sessionsProgress(serverUrl: String): String =
        baseBuilder(serverUrl, "Sessions/Playing/Progress").build().toString()

    fun sessionsStopped(serverUrl: String): String =
        baseBuilder(serverUrl, "Sessions/Playing/Stopped").build().toString()

    // ---- E. 音乐库与歌词 (DESIGN §3.2-E) ----

    fun albumTracks(serverUrl: String, userId: String, albumId: String): String =
        baseBuilder(serverUrl, "Users/$userId/Items")
            .addQueryParameter("ParentId", albumId)
            .addQueryParameter("SortBy", "ParentIndexNumber,IndexNumber")
            .addQueryParameter("Fields", "BasicSyncInfo,PrimaryImageAspectRatio")
            .build()
            .toString()

    fun audioStream(serverUrl: String, itemId: String): String =
        baseBuilder(serverUrl, "Audio/$itemId/stream")
            .addQueryParameter("static", "true")
            .build()
            .toString()

    fun lyrics(serverUrl: String, itemId: String): String =
        baseBuilder(serverUrl, "Audio/$itemId/Lyrics").build().toString()

    // ---- F. 直播电视 (DESIGN §3.2-F) ----

    fun liveTvChannels(serverUrl: String, userId: String): String =
        baseBuilder(serverUrl, "LiveTv/Channels")
            .addQueryParameter("UserId", userId)
            .addQueryParameter("EnableImages", "true")
            .addQueryParameter("EnableUserData", "true")
            .addQueryParameter("AddCurrentProgram", "true")
            .build()
            .toString()

    fun liveTvPrograms(
        serverUrl: String,
        userId: String,
        channelIds: List<String>,
        minStartDateIso: String,
        maxEndDateIso: String
    ): String {
        val builder = baseBuilder(serverUrl, "LiveTv/Programs")
            .addQueryParameter("UserId", userId)
        if (channelIds.isNotEmpty()) {
            builder.addQueryParameter("ChannelIds", channelIds.joinToString(","))
        }
        return builder
            .addQueryParameter("MinStartDate", minStartDateIso)
            .addQueryParameter("MaxEndDate", maxEndDateIso)
            .build()
            .toString()
    }

    fun playbackInfo(serverUrl: String, itemId: String): String =
        baseBuilder(serverUrl, "Items/$itemId/PlaybackInfo").build().toString()

    fun liveStream(
        serverUrl: String,
        channelId: String,
        liveStreamId: String,
        mediaSourceId: String
    ): String {
        val builder = baseBuilder(serverUrl, "Videos/$channelId/stream")
            .addQueryParameter("static", "true")
        if (liveStreamId.isNotBlank()) {
            builder.addQueryParameter("LiveStreamId", liveStreamId)
        }
        if (mediaSourceId.isNotBlank()) {
            builder.addQueryParameter("MediaSourceId", mediaSourceId)
        }
        return builder.build().toString()
    }

    fun closeLiveStream(serverUrl: String, liveStreamId: String): String =
        baseBuilder(serverUrl, "LiveStreams/Close")
            .addQueryParameter("liveStreamId", liveStreamId)
            .build()
            .toString()
}
