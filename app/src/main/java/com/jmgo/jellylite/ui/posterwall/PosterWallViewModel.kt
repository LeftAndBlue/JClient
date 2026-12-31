package com.jmgo.jellylite.ui.posterwall

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.cache.SwrCache
import com.jmgo.jellylite.core.cache.SwrCacheKeys
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.ItemQuery
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.BaseItemDtoQueryResult
import com.jmgo.jellylite.ui.common.PosterItemUi
import com.jmgo.jellylite.ui.home.HomeImageResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class PosterWallFilter(val includeTypes: List<String>) {
    ALL(listOf("Movie", "Series", "MusicAlbum")),
    MOVIES(listOf("Movie")),
    SERIES(listOf("Series")),
    MUSIC(listOf("MusicAlbum"))
}

data class PosterWallItemUi(
    val poster: PosterItemUi,
    val itemType: String?
)

data class PosterWallUiState(
    val loading: Boolean = false,
    val filter: PosterWallFilter = PosterWallFilter.ALL,
    val items: List<PosterWallItemUi> = emptyList(),
    val totalCount: Int = 0,
    val hasMore: Boolean = false,
    val error: String? = null
)

/**
 * 全站资源海报墙状态管理：聚合全部电影、剧集与音乐专辑海报，支持 SWR 缓存秒出图、轻量筛选与分页加载。
 */
class PosterWallViewModel(
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val swrCache: SwrCache<String, Any>,
    private val appScope: CoroutineScope
) : ViewModel() {

    private val _uiState = MutableStateFlow(PosterWallUiState())
    val uiState: StateFlow<PosterWallUiState> = _uiState.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    private var fetchJob: Job? = null
    private var isFetching = false

    fun loadInitial() {
        if (_uiState.value.items.isNotEmpty() || isFetching) return
        val session = authStore.currentSession()
        val cacheKey = session?.let { SwrCacheKeys.posterWall(it.userId, _uiState.value.filter.name) }
        val hasCached = cacheKey != null && swrCache.get(cacheKey) != null
        if (!hasCached) {
            _uiState.value = _uiState.value.copy(loading = true, error = null)
        }
        loadPage(startIndex = 0)
    }

    /**
     * 视图保活从详情/播放页返回海报墙时调用：若当前筛选的首页缓存已标脏，保持列表不闪烁并后台 SWR 静默刷新。
     */
    fun refreshIfStale() {
        if (isFetching || _uiState.value.items.isEmpty()) return
        val session = authStore.currentSession() ?: return
        val cacheKey = SwrCacheKeys.posterWall(session.userId, _uiState.value.filter.name)
        if (swrCache.isStaleOrMissing(cacheKey)) {
            loadPage(startIndex = 0)
        }
    }

    fun selectFilter(filter: PosterWallFilter) {
        if (_uiState.value.filter == filter && _uiState.value.items.isNotEmpty()) return
        fetchJob?.cancel()
        isFetching = false
        val session = authStore.currentSession()
        val cacheKey = session?.let { SwrCacheKeys.posterWall(it.userId, filter.name) }
        val hasCached = cacheKey != null && swrCache.get(cacheKey) != null
        _uiState.value = PosterWallUiState(loading = !hasCached, filter = filter)
        loadPage(startIndex = 0)
    }

    fun loadNextPage() {
        val state = _uiState.value
        if (isFetching || !state.hasMore) return
        loadPage(startIndex = state.items.size)
    }

    private fun loadPage(startIndex: Int) {
        if (isFetching) return
        isFetching = true
        val targetFilter = _uiState.value.filter

        fetchJob = viewModelScope.launch {
            try {
                val session = authStore.currentSession() ?: authStore.load()
                    ?: throw IllegalStateException("会话已失效")

                val query = ItemQuery(
                    parentId = null,
                    includeItemTypes = targetFilter.includeTypes,
                    sortBy = "DateCreated",
                    sortOrder = "Descending",
                    startIndex = startIndex,
                    limit = PAGE_SIZE
                )
                val result = if (startIndex == 0) {
                    swrCache.getOrFetch(
                        key = SwrCacheKeys.posterWall(session.userId, targetFilter.name),
                        ttlMs = POSTER_WALL_TTL_MS,
                        scope = appScope,
                        fetch = { apiClient.getItems(session.userId, query) },
                        onRefreshed = { fresh ->
                            if (_uiState.value.filter == targetFilter) {
                                (fresh as? BaseItemDtoQueryResult)?.let {
                                    applySwrPageZeroRefresh(session.serverUrl, targetFilter, it)
                                }
                            }
                        }
                    ) as BaseItemDtoQueryResult
                } else {
                    apiClient.getItems(session.userId, query)
                }
                if (_uiState.value.filter != targetFilter) return@launch

                applyPageResult(session.serverUrl, targetFilter, startIndex, result)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val msg = t.message ?: "加载海报墙失败"
                _uiState.value = _uiState.value.copy(loading = false, error = msg)
                _toastEvents.tryEmit(msg)
            } finally {
                isFetching = false
            }
        }
    }

    private fun applySwrPageZeroRefresh(
        serverUrl: String,
        targetFilter: PosterWallFilter,
        result: BaseItemDtoQueryResult
    ) {
        val curItems = _uiState.value.items
        if (curItems.size <= PAGE_SIZE) {
            applyPageResult(serverUrl, targetFilter, startIndex = 0, result = result)
        } else {
            val freshById = result.items.orEmpty().associate { dto ->
                dto.id to PosterWallItemUi(
                    poster = dto.toPosterUi(serverUrl),
                    itemType = dto.type
                )
            }
            if (freshById.isNotEmpty()) {
                _uiState.value = _uiState.value.copy(
                    items = curItems.map { freshById[it.poster.id] ?: it }
                )
            }
        }
    }

    private fun applyPageResult(
        serverUrl: String,
        targetFilter: PosterWallFilter,
        startIndex: Int,
        result: BaseItemDtoQueryResult
    ) {
        val mapped = result.items.orEmpty().map { dto ->
            PosterWallItemUi(
                poster = dto.toPosterUi(serverUrl),
                itemType = dto.type
            )
        }
        val merged = if (startIndex == 0) mapped else (_uiState.value.items + mapped)
        val total = result.totalRecordCount ?: merged.size
        val hasMore = mapped.isNotEmpty() && merged.size < total
        _uiState.value = PosterWallUiState(
            loading = false,
            filter = targetFilter,
            items = merged,
            totalCount = total,
            hasMore = hasMore,
            error = null
        )
    }

    fun toggleFavorite(itemId: String) {
        val target = _uiState.value.items.firstOrNull { it.poster.id == itemId }?.poster ?: return
        val nextFav = !target.isFavorite
        updatePoster(itemId) { it.copy(isFavorite = nextFav) }

        viewModelScope.launch {
            try {
                val updated = if (nextFav) apiClient.markFavorite(itemId) else apiClient.unmarkFavorite(itemId)
                SwrCacheKeys.invalidateForItemMutation(swrCache, itemId = itemId)
                val confirmedFav = updated.isFavorite ?: nextFav
                updatePoster(itemId) { it.copy(isFavorite = confirmedFav) }
                _toastEvents.tryEmit(if (confirmedFav) "已加入收藏" else "已取消收藏")
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                updatePoster(itemId) { it.copy(isFavorite = target.isFavorite) }
                _toastEvents.tryEmit(t.message ?: "收藏操作失败")
            }
        }
    }

    fun togglePlayed(itemId: String) {
        val target = _uiState.value.items.firstOrNull { it.poster.id == itemId }?.poster ?: return
        val nextPlayed = !target.played
        updatePoster(itemId) {
            it.copy(
                played = nextPlayed,
                progressPercent = if (nextPlayed) null else 0.0
            )
        }

        viewModelScope.launch {
            try {
                val updated = if (nextPlayed) apiClient.markPlayed(itemId) else apiClient.unmarkPlayed(itemId)
                SwrCacheKeys.invalidateForItemMutation(swrCache, itemId = itemId)
                val confirmedPlayed = updated.played ?: nextPlayed
                updatePoster(itemId) {
                    it.copy(
                        played = confirmedPlayed,
                        progressPercent = updated.playedPercentage ?: if (confirmedPlayed) null else 0.0
                    )
                }
                _toastEvents.tryEmit(if (confirmedPlayed) "已标为已看" else "已标为未看")
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                updatePoster(itemId) {
                    it.copy(played = target.played, progressPercent = target.progressPercent)
                }
                _toastEvents.tryEmit(t.message ?: "状态更新失败")
            }
        }
    }

    private fun updatePoster(itemId: String, transform: (PosterItemUi) -> PosterItemUi) {
        _uiState.value = _uiState.value.copy(
            items = _uiState.value.items.map { entry ->
                if (entry.poster.id == itemId) entry.copy(poster = transform(entry.poster)) else entry
            }
        )
    }

    private fun BaseItemDto.toPosterUi(serverUrl: String): PosterItemUi {
        val url = resolveWallImageUrl(serverUrl, this)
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
        private const val PAGE_SIZE = 48
        private const val POSTER_WALL_TTL_MS = 3 * 60 * 1000L

        fun calculateWallSpan(screenWidthDp: Int): Int =
            ((screenWidthDp - 24) / 260).coerceIn(2, 5)

        fun resolveWallImageUrl(serverUrl: String, dto: BaseItemDto): String? {
            if (dto.type.equals("MusicAlbum", ignoreCase = true)) {
                val tag = dto.imageTags?.get("Primary")?.takeIf { it.isNotBlank() }
                return tag?.let {
                    ImageUrlBuilder.primary(
                        serverUrl = serverUrl,
                        itemId = dto.id,
                        tag = it,
                        fillWidth = 400,
                        quality = 78
                    )
                }
            }
            return HomeImageResolver.resolveLandscapeImageUrl(serverUrl, dto)
        }
    }
}
