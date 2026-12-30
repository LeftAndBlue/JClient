package com.jmgo.jellylite.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.ItemQuery
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaSourceInfo
import com.jmgo.jellylite.ui.common.PosterItemUi
import com.jmgo.jellylite.ui.home.HomeImageResolver
import com.jmgo.jellylite.ui.detail.MediaBadge
import com.jmgo.jellylite.ui.detail.MediaBadgeResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

data class SearchResultUi(
    val poster: PosterItemUi,
    val item: BaseItemDto,
    val metaLine: String = "",
    val ratingText: String? = null
)

data class SearchUiState(
    val loading: Boolean = false,
    val query: String = "",
    val results: List<SearchResultUi> = emptyList(),
    val error: String? = null,
    val isShowingSuggestions: Boolean = false
)

/**
 * 遥控器搜索状态管理（400ms 防抖，DESIGN §1.2 & §3.2-B）。
 */
class SearchViewModel(
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var debounceJob: Job? = null
    private var suggestionsJob: Job? = null
    private var lastCompletedQuery: String? = null
    private var cachedSuggestions: List<SearchResultUi> = emptyList()

    fun loadSuggestions() {
        if (cachedSuggestions.isNotEmpty()) {
            if (_uiState.value.query.isEmpty()) {
                _uiState.value = SearchUiState(
                    loading = false,
                    query = "",
                    results = cachedSuggestions,
                    isShowingSuggestions = true
                )
            }
            return
        }
        suggestionsJob?.cancel()
        suggestionsJob = viewModelScope.launch {
            if (_uiState.value.query.isEmpty()) {
                _uiState.value = _uiState.value.copy(loading = true, error = null, isShowingSuggestions = true)
            }
            try {
                val session = authStore.currentSession() ?: authStore.load()
                    ?: throw IllegalStateException("会话已失效")
                val res = apiClient.getItems(
                    session.userId,
                    ItemQuery(
                        includeItemTypes = listOf("Movie", "Series", "MusicAlbum"),
                        sortBy = "CommunityRating",
                        sortOrder = "Descending",
                        limit = SUGGESTION_LIMIT,
                        fields = listOf("BasicSyncInfo", "PrimaryImageAspectRatio", "Genres", "MediaStreams")
                    )
                )
                val mapped = res.items.orEmpty().map { it.toResultUi(session.serverUrl) }
                cachedSuggestions = mapped
                if (_uiState.value.query.isEmpty()) {
                    _uiState.value = SearchUiState(
                        loading = false,
                        query = "",
                        results = mapped,
                        error = null,
                        isShowingSuggestions = true
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                if (_uiState.value.query.isEmpty()) {
                    _uiState.value = _uiState.value.copy(loading = false, isShowingSuggestions = true)
                }
            }
        }
    }

    fun search(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            debounceJob?.cancel()
            lastCompletedQuery = null
            if (cachedSuggestions.isNotEmpty()) {
                _uiState.value = SearchUiState(
                    loading = false,
                    query = "",
                    results = cachedSuggestions,
                    error = null,
                    isShowingSuggestions = true
                )
            } else {
                _uiState.value = SearchUiState(query = "", isShowingSuggestions = true)
                loadSuggestions()
            }
            return
        }
        // 从详情页返回重建视图恢复输入框文本时，避免相同关键词重复触发防抖请求
        if (trimmed == lastCompletedQuery && !_uiState.value.loading && _uiState.value.error == null) {
            return
        }
        debounceJob?.cancel()

        debounceJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                loading = true,
                query = trimmed,
                error = null,
                isShowingSuggestions = false
            )
            delay(DEBOUNCE_MS)
            try {
                val session = authStore.currentSession() ?: authStore.load()
                    ?: throw IllegalStateException("会话已失效")
                val res = apiClient.searchItems(session.userId, trimmed, limit = SEARCH_LIMIT)
                val mapped = res.items.orEmpty().map { it.toResultUi(session.serverUrl) }
                lastCompletedQuery = trimmed
                _uiState.value = SearchUiState(
                    loading = false,
                    query = trimmed,
                    results = mapped,
                    error = null,
                    isShowingSuggestions = false
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.value = SearchUiState(
                    loading = false,
                    query = trimmed,
                    results = emptyList(),
                    error = t.message ?: "搜索失败",
                    isShowingSuggestions = false
                )
            }
        }
    }

    private fun BaseItemDto.toResultUi(serverUrl: String): SearchResultUi = SearchResultUi(
        poster = toPosterUi(serverUrl),
        item = this,
        metaLine = buildMetaLine(this),
        ratingText = formatRating(communityRating)
    )

    private fun BaseItemDto.toPosterUi(serverUrl: String): PosterItemUi {
        val url = if (type.equals("MusicAlbum", ignoreCase = true) ||
            type.equals("Audio", ignoreCase = true)
        ) {
            val tag = imageTags?.get("Primary")?.takeIf { it.isNotBlank() }
            tag?.let { ImageUrlBuilder.primary(serverUrl = serverUrl, itemId = id, tag = it) }
        } else {
            HomeImageResolver.resolveLandscapeImageUrl(serverUrl, this)
        }
        return PosterItemUi(
            id = id,
            title = name.orEmpty(),
            year = productionYear,
            rating = communityRating,
            imageUrl = url,
            isFavorite = userData?.isFavorite == true,
            played = userData?.played == true,
            progressPercent = userData?.playedPercentage,
            resolutionBadge = PosterItemUi.resolveResolutionBadge(this)
        )
    }

    companion object {
        private const val DEBOUNCE_MS = 250L
        private const val SEARCH_LIMIT = 30
        private const val SUGGESTION_LIMIT = 12

        fun buildMetaLine(item: BaseItemDto): String {
            val parts = mutableListOf<String>()
            item.productionYear?.takeIf { it > 0 }?.let { parts += it.toString() }

            val typeLabel = when (item.type?.lowercase(Locale.ROOT)) {
                "movie" -> "电影"
                "series" -> "剧集"
                "episode" -> "单集"
                "musicalbum" -> "专辑"
                "audio" -> "音乐"
                "person" -> "演职员"
                else -> null
            }
            if (typeLabel != null) {
                parts += typeLabel
            }

            val specTag = resolveSpecTag(item)
            if (!specTag.isNullOrBlank()) {
                parts += specTag
            } else {
                val genreText = item.genres?.filter { it.isNotBlank() }?.take(2)?.joinToString(" / ")
                val fallback = genreText?.takeIf { it.isNotBlank() }
                    ?: item.albumArtist?.takeIf { it.isNotBlank() }
                    ?: item.seriesName?.takeIf { it.isNotBlank() }
                if (!fallback.isNullOrBlank()) {
                    parts += fallback
                }
            }
            return parts.joinToString(" · ")
        }

        private fun resolveSpecTag(item: BaseItemDto): String? {
            val source = item.mediaSources?.firstOrNull()
                ?: item.mediaStreams?.takeIf { it.isNotEmpty() }?.let { streams ->
                    MediaSourceInfo(id = item.id, mediaStreams = streams)
                }
                ?: return null
            val badges = MediaBadgeResolver.resolve(source)
            val video = source.mediaStreams.orEmpty().firstOrNull { it.type.equals("Video", ignoreCase = true) }
            val resTag = when {
                MediaBadge.UHD_4K in badges -> "4K"
                (video?.width ?: 0) >= 1900 || (video?.height ?: 0) >= 1000 -> "1080P"
                else -> null
            }
            val rangeTag = when {
                MediaBadge.DOLBY_VISION in badges -> "DV"
                MediaBadge.HDR10_PLUS in badges -> "HDR10+"
                MediaBadge.HDR10 in badges -> "HDR10"
                MediaBadge.HLG in badges -> "HLG"
                else -> null
            }
            return listOfNotNull(resTag, rangeTag).joinToString(" ").ifBlank { null }
        }

        fun formatRating(rating: Double?): String? {
            if (rating == null || rating <= 0.0) return null
            return String.format(Locale.US, "★ %.1f", rating)
        }
    }
}
