package com.jmgo.jellylite.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.cache.SwrCache
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.ItemQuery
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.BaseItemDtoQueryResult
import com.jmgo.jellylite.ui.common.FocusMemory
import com.jmgo.jellylite.ui.common.PosterItemUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
 * 媒体库海报墙与分页状态管理（DESIGN §1.2, §2, §3.2-B）。
 */
class LibraryViewModel(
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val swrCache: SwrCache<String, Any>,
    private val appScope: CoroutineScope
) : ViewModel() {

    val focusMemory = FocusMemory()

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    private var currentLibraryId: String = ""
    private var currentCollectionType: String? = null
    private var isFetching = false

    fun initAndLoad(libraryId: String, collectionType: String?) {
        if (currentLibraryId == libraryId && _uiState.value.items.isNotEmpty()) return
        currentLibraryId = libraryId
        currentCollectionType = collectionType
        _uiState.value = LibraryUiState(loading = true)
        loadPage(libraryId, startIndex = 0)
    }

    fun loadNextPage() {
        val state = _uiState.value
        if (isFetching || !state.hasMore || currentLibraryId.isBlank()) return
        loadPage(currentLibraryId, startIndex = state.items.size)
    }

    fun loadPage(libraryId: String, startIndex: Int = 0) {
        if (isFetching) return
        isFetching = true

        viewModelScope.launch {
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

                val query = ItemQuery(
                    parentId = libraryId,
                    includeItemTypes = types,
                    sortBy = "SortName",
                    sortOrder = "Ascending",
                    startIndex = startIndex,
                    limit = PAGE_SIZE
                )

                val result = if (startIndex == 0) {
                    swrCache.getOrFetch(
                        key = "lib:$libraryId:${types.joinToString(",")}",
                        ttlMs = LIBRARY_TTL_MS,
                        scope = appScope,
                        fetch = { apiClient.getItems(session.userId, query) },
                        onRefreshed = { fresh ->
                            (fresh as? BaseItemDtoQueryResult)?.let {
                                applyPageResult(session.serverUrl, startIndex = 0, result = it)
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
        TODO("M2: 首次拉取并会话级缓存 Genres/Years 字典 (DESIGN §2 & §3.2-B)")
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
