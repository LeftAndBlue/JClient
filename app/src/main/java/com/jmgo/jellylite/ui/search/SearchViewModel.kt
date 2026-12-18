package com.jmgo.jellylite.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.ui.common.PosterItemUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class SearchResultUi(
    val poster: PosterItemUi,
    val item: BaseItemDto
)

data class SearchUiState(
    val loading: Boolean = false,
    val query: String = "",
    val results: List<SearchResultUi> = emptyList(),
    val error: String? = null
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

    fun search(query: String) {
        debounceJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _uiState.value = SearchUiState(query = "")
            return
        }

        debounceJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loading = true, query = trimmed, error = null)
            delay(DEBOUNCE_MS)
            try {
                val session = authStore.currentSession() ?: authStore.load()
                    ?: throw IllegalStateException("会话已失效")
                val res = apiClient.searchItems(session.userId, trimmed, limit = SEARCH_LIMIT)
                val mapped = res.items.orEmpty().map { item ->
                    SearchResultUi(
                        poster = item.toPosterUi(session.serverUrl),
                        item = item
                    )
                }
                _uiState.value = SearchUiState(
                    loading = false,
                    query = trimmed,
                    results = mapped,
                    error = null
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.value = SearchUiState(
                    loading = false,
                    query = trimmed,
                    results = emptyList(),
                    error = t.message ?: "搜索失败"
                )
            }
        }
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
        private const val DEBOUNCE_MS = 400L
        private const val SEARCH_LIMIT = 30
    }
}
