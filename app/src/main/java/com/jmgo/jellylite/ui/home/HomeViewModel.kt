package com.jmgo.jellylite.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthRepository
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.cache.SwrCache
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.ui.common.FocusMemory
import com.jmgo.jellylite.ui.common.PosterItemUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class HomeCardUi(
    val poster: PosterItemUi,
    val item: BaseItemDto
)

data class HomeDataBundle(
    val resume: List<HomeCardUi>,
    val nextUp: List<HomeCardUi>,
    val views: List<HomeCardUi>
)

data class HomeUiState(
    val loading: Boolean = false,
    val resume: List<HomeCardUi> = emptyList(),
    val nextUp: List<HomeCardUi> = emptyList(),
    val views: List<HomeCardUi> = emptyList(),
    val error: String? = null
)

/**
 * 首页状态管理（DESIGN §1.2 & §3.2-A/B）。
 * 使用 SwrCache（5 分钟 TTL）实现切回首页秒出图与后台静默刷新。
 */
class HomeViewModel(
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val authRepository: AuthRepository,
    private val swrCache: SwrCache<String, Any>,
    private val appScope: CoroutineScope
) : ViewModel() {

    val focusMemory = FocusMemory()

    private val _uiState = MutableStateFlow(HomeUiState(loading = true))
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    fun loadHome() {
        viewModelScope.launch {
            val session = authStore.currentSession() ?: authStore.load()
            if (session == null) {
                _uiState.value = HomeUiState(loading = false, error = "会话已失效，请重新登录")
                return@launch
            }

            val cacheKey = "home:${session.userId}"
            val hasCached = swrCache.get(cacheKey) != null
            if (!hasCached) {
                _uiState.value = _uiState.value.copy(loading = true, error = null)
            }

            try {
                val bundle = swrCache.getOrFetch(
                    key = cacheKey,
                    ttlMs = HOME_TTL_MS,
                    scope = appScope,
                    fetch = { fetchHomeBundle(session.serverUrl, session.userId) },
                    onRefreshed = { fresh ->
                        (fresh as? HomeDataBundle)?.let { applyBundle(it) }
                    }
                ) as HomeDataBundle
                applyBundle(bundle)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.value = _uiState.value.copy(
                    loading = false,
                    error = t.message ?: "加载首页失败"
                )
            }
        }
    }

    fun logout(onDone: () -> Unit) {
        viewModelScope.launch {
            authRepository.logout()
            swrCache.clear()
            focusMemory.clear()
            onDone()
        }
    }

    private suspend fun fetchHomeBundle(serverUrl: String, userId: String): HomeDataBundle =
        coroutineScope {
            val viewsDeferred = async { apiClient.getUserViews(userId) }
            val resumeDeferred = async { apiClient.getResumeItems(userId, limit = 12) }
            val nextUpDeferred = async { apiClient.getNextUp(userId, limit = 12) }

            val views = viewsDeferred.await().items.orEmpty().map { it.toHomeCard(serverUrl, preferSeriesPoster = false) }
            val resume = resumeDeferred.await().items.orEmpty().map { it.toHomeCard(serverUrl, preferSeriesPoster = true) }
            val nextUp = nextUpDeferred.await().items.orEmpty().map { it.toHomeCard(serverUrl, preferSeriesPoster = true) }
            HomeDataBundle(resume = resume, nextUp = nextUp, views = views)
        }

    private fun applyBundle(bundle: HomeDataBundle) {
        _uiState.value = HomeUiState(
            loading = false,
            resume = bundle.resume,
            nextUp = bundle.nextUp,
            views = bundle.views,
            error = null
        )
    }

    private fun BaseItemDto.toHomeCard(serverUrl: String, preferSeriesPoster: Boolean): HomeCardUi {
        val isEpisode = type.equals("Episode", ignoreCase = true)
        val sId = seriesId
        val useSeries = preferSeriesPoster && isEpisode && !sId.isNullOrBlank()
        val imgItemId = if (useSeries && sId != null) sId else id
        val imgTag = if (useSeries) seriesPrimaryImageTag else imageTags?.get("Primary")
        val imageUrl = if (imgTag != null || !imageTags.isNullOrEmpty() || useSeries) {
            ImageUrlBuilder.primary(serverUrl = serverUrl, itemId = imgItemId, tag = imgTag)
        } else {
            null
        }
        val title = if (isEpisode && !seriesName.isNullOrBlank()) {
            val epNum = indexNumber?.let { "E$it " }.orEmpty()
            "$seriesName $epNum${name.orEmpty()}".trim()
        } else {
            name.orEmpty()
        }

        return HomeCardUi(
            poster = PosterItemUi(
                id = id,
                title = title,
                year = productionYear,
                rating = communityRating,
                imageUrl = imageUrl,
                isFavorite = userData?.isFavorite == true,
                played = userData?.played == true
            ),
            item = this
        )
    }

    companion object {
        private const val HOME_TTL_MS = 5 * 60 * 1000L
    }
}
