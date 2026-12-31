package com.jmgo.jellylite.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.cache.FilterDictionaryCache
import com.jmgo.jellylite.core.cache.SwrCache
import com.jmgo.jellylite.core.cache.SwrCacheKeys
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.ItemQuery
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.BaseItemDtoQueryResult
import com.jmgo.jellylite.core.network.dto.QueryFiltersLegacy
import com.jmgo.jellylite.tvremote.FocusMemory
import com.jmgo.jellylite.ui.common.PosterItemUi
import com.jmgo.jellylite.ui.home.HomeImageResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class LibraryUiState(
    val loading: Boolean = false,
    val items: List<PosterItemUi> = emptyList(),
    val totalCount: Int = 0,
    val hasMore: Boolean = true,
    val error: String? = null
)

/**
 * 媒体库海报墙、筛选排序与分页状态管理（DESIGN §1.2, §2, §3.2-B/C）。
 */
class LibraryViewModel(
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val swrCache: SwrCache<String, Any>,
    private val filterDictionaryCache: FilterDictionaryCache,
    private val appScope: CoroutineScope
) : ViewModel() {

    val focusMemory = FocusMemory()

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    private val _filterState = MutableStateFlow(LibraryFilterState())
    val filterState: StateFlow<LibraryFilterState> = _filterState.asStateFlow()

    private val _filters = MutableStateFlow<QueryFiltersLegacy?>(null)
    val filters: StateFlow<QueryFiltersLegacy?> = _filters.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    private val _recommendedRecent = MutableStateFlow<List<PosterItemUi>>(emptyList())
    val recommendedRecent: StateFlow<List<PosterItemUi>> = _recommendedRecent.asStateFlow()

    private val _recommendedTopRated = MutableStateFlow<List<PosterItemUi>>(emptyList())
    val recommendedTopRated: StateFlow<List<PosterItemUi>> = _recommendedTopRated.asStateFlow()

    private var currentLibraryId: String = ""
    private var currentCollectionType: String? = null
    private var fetchJob: Job? = null
    private var isFetching = false

    fun initAndLoad(libraryId: String, collectionType: String?) {
        val types = resolveItemTypes(collectionType)
        val cacheKey = SwrCacheKeys.library(libraryId, types)
        if (currentLibraryId == libraryId && _uiState.value.items.isNotEmpty()) {
            // 若在详情页或播放页变更了收藏/已看/进度导致 SWR 缓存被标脏或失效，返回时静默刷新首屏与推荐栏
            if (swrCache.isStaleOrMissing(cacheKey)) {
                loadRecommendedShelves(libraryId, collectionType)
                if (_uiState.value.items.size <= PAGE_SIZE) {
                    fetchJob?.cancel()
                    isFetching = false
                    loadPage(libraryId, startIndex = 0)
                }
            }
            return
        }
        currentLibraryId = libraryId
        currentCollectionType = collectionType
        val hasCached = swrCache.get(cacheKey) != null
        _uiState.value = LibraryUiState(loading = !hasCached)
        loadFilterDictionary(libraryId)
        loadRecommendedShelves(libraryId, collectionType)
        loadPage(libraryId, startIndex = 0)
    }

    fun refreshIfStale() {
        if (currentLibraryId.isBlank() || _uiState.value.items.isEmpty()) return
        initAndLoad(currentLibraryId, currentCollectionType)
    }

    private fun resolveItemTypes(collectionType: String?): List<String> =
        when (collectionType?.lowercase()) {
            "movies" -> listOf("Movie")
            "tvshows" -> listOf("Series")
            else -> listOf("Movie", "Series")
        }

    private fun loadRecommendedShelves(libraryId: String, collectionType: String?) {
        viewModelScope.launch {
            val session = authStore.currentSession() ?: authStore.load() ?: return@launch
            val types = when (collectionType?.lowercase()) {
                "movies" -> listOf("Movie")
                "tvshows" -> listOf("Series")
                else -> listOf("Movie", "Series")
            }
            try {
                coroutineScope {
                    val recentDeferred = async {
                        runCatching {
                            apiClient.getItems(
                                userId = session.userId,
                                query = ItemQuery(
                                    parentId = libraryId,
                                    includeItemTypes = types,
                                    sortBy = "DateCreated",
                                    sortOrder = "Descending",
                                    limit = 14
                                )
                            ).items.orEmpty()
                        }.getOrDefault(emptyList())
                    }
                    val topDeferred = async {
                        runCatching {
                            apiClient.getItems(
                                userId = session.userId,
                                query = ItemQuery(
                                    parentId = libraryId,
                                    includeItemTypes = types,
                                    sortBy = "CommunityRating",
                                    sortOrder = "Descending",
                                    limit = 14
                                )
                            ).items.orEmpty()
                        }.getOrDefault(emptyList())
                    }
                    _recommendedRecent.value = recentDeferred.await().map { it.toPosterUi(session.serverUrl) }
                    _recommendedTopRated.value = topDeferred.await().map { it.toPosterUi(session.serverUrl) }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // 推荐横排加载失败不阻塞主海报墙网格
            }
        }
    }

    fun updateFilter(transform: (LibraryFilterState) -> LibraryFilterState) {
        val next = transform(_filterState.value)
        if (next == _filterState.value) return
        _filterState.value = next
        if (currentLibraryId.isNotBlank()) {
            fetchJob?.cancel()
            isFetching = false
            _uiState.value = _uiState.value.copy(loading = true, error = null)
            loadPage(currentLibraryId, startIndex = 0)
        }
    }

    fun loadNextPage() {
        val state = _uiState.value
        if (isFetching || !state.hasMore || currentLibraryId.isBlank()) return
        loadPage(currentLibraryId, startIndex = state.items.size)
    }

    fun loadPage(libraryId: String, startIndex: Int = 0) {
        if (isFetching) return
        isFetching = true

        fetchJob = viewModelScope.launch {
            try {
                val session = authStore.currentSession() ?: authStore.load()
                if (session == null) {
                    _uiState.value = _uiState.value.copy(loading = false, error = "会话已失效")
                    _toastEvents.tryEmit("会话已失效")
                    return@launch
                }

                val types = resolveItemTypes(currentCollectionType)

                val activeFilter = _filterState.value
                val query = activeFilter.toItemQuery(
                    parentId = libraryId,
                    includeItemTypes = types,
                    startIndex = startIndex,
                    limit = PAGE_SIZE
                )

                val result = if (startIndex == 0 && activeFilter.isDefault()) {
                    swrCache.getOrFetch(
                        key = SwrCacheKeys.library(libraryId, types),
                        ttlMs = LIBRARY_TTL_MS,
                        scope = appScope,
                        fetch = { apiClient.getItems(session.userId, query) },
                        onRefreshed = { fresh ->
                            if (_filterState.value.isDefault()) {
                                (fresh as? BaseItemDtoQueryResult)?.let {
                                    applySwrPageZeroRefresh(session.serverUrl, it)
                                }
                            }
                        }
                    ) as BaseItemDtoQueryResult
                } else {
                    apiClient.getItems(session.userId, query)
                }

                applyPageResult(session.serverUrl, startIndex, result)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val msg = t.message ?: "加载媒体库失败"
                _uiState.value = _uiState.value.copy(
                    loading = false,
                    error = msg
                )
                _toastEvents.tryEmit(msg)
            } finally {
                isFetching = false
            }
        }
    }

    fun loadFilterDictionary(libraryId: String) {
        if (libraryId.isBlank()) return
        filterDictionaryCache.get(libraryId)?.let { cached ->
            _filters.value = cached
            return
        }
        viewModelScope.launch {
            try {
                val session = authStore.currentSession() ?: authStore.load() ?: return@launch
                val dict = apiClient.getFilters(session.userId, libraryId)
                filterDictionaryCache.put(libraryId, dict)
                _filters.value = dict
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // 筛选字典拉取失败不阻塞列表浏览
            }
        }
    }

    fun toggleFavorite(itemId: String) {
        val target = findPosterById(itemId) ?: return
        val nextFav = !target.isFavorite

        updatePosterStatusEverywhere(itemId) { it.copy(isFavorite = nextFav) }

        viewModelScope.launch {
            try {
                val updated = if (nextFav) apiClient.markFavorite(itemId) else apiClient.unmarkFavorite(itemId)
                SwrCacheKeys.invalidateForItemMutation(swrCache, itemId = itemId)
                val confirmedFav = updated.isFavorite ?: nextFav
                updatePosterStatusEverywhere(itemId) { it.copy(isFavorite = confirmedFav) }
                _toastEvents.tryEmit(if (confirmedFav) "已加入收藏" else "已取消收藏")
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                updatePosterStatusEverywhere(itemId) { it.copy(isFavorite = target.isFavorite) }
                _toastEvents.tryEmit(t.message ?: "收藏操作失败")
            }
        }
    }

    fun togglePlayed(itemId: String) {
        val target = findPosterById(itemId) ?: return
        val nextPlayed = !target.played

        updatePosterStatusEverywhere(itemId) { it.copy(played = nextPlayed) }

        viewModelScope.launch {
            try {
                val updated = if (nextPlayed) apiClient.markPlayed(itemId) else apiClient.unmarkPlayed(itemId)
                SwrCacheKeys.invalidateForItemMutation(swrCache, itemId = itemId)
                val confirmedPlayed = updated.played ?: nextPlayed
                updatePosterStatusEverywhere(itemId) { it.copy(played = confirmedPlayed) }
                _toastEvents.tryEmit(if (confirmedPlayed) "已标记为已看" else "已标记为未看")
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                updatePosterStatusEverywhere(itemId) { it.copy(played = target.played) }
                _toastEvents.tryEmit(t.message ?: "标记已看失败")
            }
        }
    }

    private fun findPosterById(itemId: String): PosterItemUi? =
        _uiState.value.items.firstOrNull { it.id == itemId }
            ?: _recommendedRecent.value.firstOrNull { it.id == itemId }
            ?: _recommendedTopRated.value.firstOrNull { it.id == itemId }

    private fun updatePosterStatusEverywhere(
        itemId: String,
        transform: (PosterItemUi) -> PosterItemUi
    ) {
        _uiState.value = _uiState.value.copy(
            items = _uiState.value.items.map { if (it.id == itemId) transform(it) else it }
        )
        _recommendedRecent.value = _recommendedRecent.value.map {
            if (it.id == itemId) transform(it) else it
        }
        _recommendedTopRated.value = _recommendedTopRated.value.map {
            if (it.id == itemId) transform(it) else it
        }
    }

    /**
     * SWR 后台刷新第 0 页完成时：若用户尚未翻到第 2 页则整体更新；若已翻出多页，仅按 ID 就地更新状态避免吞掉后续分页。
     */
    private fun applySwrPageZeroRefresh(
        serverUrl: String,
        result: BaseItemDtoQueryResult
    ) {
        val curItems = _uiState.value.items
        if (curItems.size <= PAGE_SIZE) {
            applyPageResult(serverUrl, startIndex = 0, result = result)
        } else {
            val freshById = result.items.orEmpty()
                .associate { it.id to it.toPosterUi(serverUrl) }
            if (freshById.isNotEmpty()) {
                _uiState.value = _uiState.value.copy(
                    items = curItems.map { freshById[it.id] ?: it }
                )
            }
        }
    }

    private fun applyPageResult(
        serverUrl: String,
        startIndex: Int,
        result: BaseItemDtoQueryResult
    ) {
        val mapped = result.items.orEmpty().map { it.toPosterUi(serverUrl) }
        val merged = if (startIndex == 0) mapped else (_uiState.value.items + mapped)
        val total = result.totalRecordCount ?: merged.size
        val hasMore = mapped.isNotEmpty() && merged.size < total
        _uiState.value = LibraryUiState(
            loading = false,
            items = merged,
            totalCount = total,
            hasMore = hasMore,
            error = null
        )
    }

    private fun BaseItemDto.toPosterUi(serverUrl: String): PosterItemUi {
        val url = HomeImageResolver.resolveLandscapeImageUrl(serverUrl, this)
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
        private const val PAGE_SIZE = 40
        private const val LIBRARY_TTL_MS = 3 * 60 * 1000L
    }
}
