package com.jmgo.jellylite.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.cache.FilterDictionaryCache
import com.jmgo.jellylite.core.cache.SwrCache
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.BaseItemDtoQueryResult
import com.jmgo.jellylite.core.network.dto.QueryFiltersLegacy
import com.jmgo.jellylite.ui.common.FocusMemory
import com.jmgo.jellylite.ui.common.PosterItemUi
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

    private var currentLibraryId: String = ""
    private var currentCollectionType: String? = null
    private var fetchJob: Job? = null
    private var isFetching = false

    fun initAndLoad(libraryId: String, collectionType: String?) {
        if (currentLibraryId == libraryId && _uiState.value.items.isNotEmpty()) return
        currentLibraryId = libraryId
        currentCollectionType = collectionType
        _uiState.value = LibraryUiState(loading = true)
        loadFilterDictionary(libraryId)
        loadPage(libraryId, startIndex = 0)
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
                    return@launch
                }

                val types = when (currentCollectionType?.lowercase()) {
                    "movies" -> listOf("Movie")
                    "tvshows" -> listOf("Series")
                    else -> listOf("Movie", "Series")
                }

                val activeFilter = _filterState.value
                val query = activeFilter.toItemQuery(
                    parentId = libraryId,
                    includeItemTypes = types,
                    startIndex = startIndex,
                    limit = PAGE_SIZE
                )

                val result = if (startIndex == 0 && activeFilter.isDefault()) {
                    swrCache.getOrFetch(
                        key = "lib:$libraryId:${types.joinToString(",")}",
                        ttlMs = LIBRARY_TTL_MS,
                        scope = appScope,
                        fetch = { apiClient.getItems(session.userId, query) },
                        onRefreshed = { fresh ->
                            if (_filterState.value.isDefault()) {
                                (fresh as? BaseItemDtoQueryResult)?.let {
                                    applyPageResult(session.serverUrl, startIndex = 0, result = it)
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
                _uiState.value = _uiState.value.copy(
                    loading = false,
                    error = t.message ?: "加载媒体库失败"
                )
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
        val currentList = _uiState.value.items
        val target = currentList.firstOrNull { it.id == itemId } ?: return
        val nextFav = !target.isFavorite

        _uiState.value = _uiState.value.copy(
            items = currentList.map { if (it.id == itemId) it.copy(isFavorite = nextFav) else it }
        )

        viewModelScope.launch {
            try {
                val updated = if (nextFav) apiClient.markFavorite(itemId) else apiClient.unmarkFavorite(itemId)
                swrCache.clear()
                val confirmedFav = updated.isFavorite ?: nextFav
                _uiState.value = _uiState.value.copy(
                    items = _uiState.value.items.map {
                        if (it.id == itemId) it.copy(isFavorite = confirmedFav) else it
                    }
                )
                _toastEvents.tryEmit(if (confirmedFav) "已加入收藏" else "已取消收藏")
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.value = _uiState.value.copy(
                    items = _uiState.value.items.map {
                        if (it.id == itemId) it.copy(isFavorite = target.isFavorite) else it
                    }
                )
                _toastEvents.tryEmit(t.message ?: "收藏操作失败")
            }
        }
    }

    fun togglePlayed(itemId: String) {
        val currentList = _uiState.value.items
        val target = currentList.firstOrNull { it.id == itemId } ?: return
        val nextPlayed = !target.played

        _uiState.value = _uiState.value.copy(
            items = currentList.map { if (it.id == itemId) it.copy(played = nextPlayed) else it }
        )

        viewModelScope.launch {
            try {
                val updated = if (nextPlayed) apiClient.markPlayed(itemId) else apiClient.unmarkPlayed(itemId)
                swrCache.clear()
                val confirmedPlayed = updated.played ?: nextPlayed
                _uiState.value = _uiState.value.copy(
                    items = _uiState.value.items.map {
                        if (it.id == itemId) it.copy(played = confirmedPlayed) else it
                    }
                )
                _toastEvents.tryEmit(if (confirmedPlayed) "已标记为已看" else "已标记为未看")
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.value = _uiState.value.copy(
                    items = _uiState.value.items.map {
                        if (it.id == itemId) it.copy(played = target.played) else it
                    }
                )
                _toastEvents.tryEmit(t.message ?: "标记已看失败")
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
        val tag = imageTags?.get("Primary")
        val url = if (tag != null || !imageTags.isNullOrEmpty()) {
            ImageUrlBuilder.primary(serverUrl = serverUrl, itemId = id, tag = tag)
        } else {
            null
        }
        return PosterItemUi(
            id = id,
            title = name.orEmpty(),
            year = productionYear,
            rating = communityRating,
            imageUrl = url,
            isFavorite = userData?.isFavorite == true,
            played = userData?.played == true
        )
    }

    companion object {
        private const val PAGE_SIZE = 40
        private const val LIBRARY_TTL_MS = 3 * 60 * 1000L
    }
}
