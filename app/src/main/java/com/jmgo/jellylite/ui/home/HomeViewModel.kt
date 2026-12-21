package com.jmgo.jellylite.ui.home

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.cache.SwrCache
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.ItemQuery
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.player.video.PlaybackReporter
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
    val recentlyAdded: List<HomeCardUi>,
    val topRated: List<HomeCardUi>,
    val views: List<HomeCardUi>,
    val serverName: String,
    val userName: String,
    val avatarUrl: String? = null
)

data class HomeUiState(
    val loading: Boolean = false,
    val resume: List<HomeCardUi> = emptyList(),
    val nextUp: List<HomeCardUi> = emptyList(),
    val recentlyAdded: List<HomeCardUi> = emptyList(),
    val topRated: List<HomeCardUi> = emptyList(),
    val views: List<HomeCardUi> = emptyList(),
    val serverName: String = "",
    val userName: String = "",
    val avatarUrl: String? = null,
    val error: String? = null
)

/**
 * 首页状态管理（DESIGN §1.2 & §3.2-A/B）。
 * 使用 SwrCache（5 分钟 TTL）实现切回首页秒出图与后台静默刷新。
 */
class HomeViewModel(
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val swrCache: SwrCache<String, Any>,
    private val appScope: CoroutineScope,
    private val playbackReporter: PlaybackReporter? = null
) : ViewModel() {

    val focusMemory = FocusMemory()
    var selectedTab: Int = 0
    var musicShowAllTracks: Boolean = false

    private val _uiState = MutableStateFlow(HomeUiState(loading = true))
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    fun loadHome() {
        viewModelScope.launch {
            val session = authStore.currentSession() ?: authStore.load()
            if (session == null) {
                _uiState.value = HomeUiState(loading = false, error = "会话已失效，请重新登录")
                return@launch
            }

            val serverLabel = runCatching { Uri.parse(session.serverUrl).host }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: "Jellyfin"

            val cacheKey = "home:${session.userId}"
            playbackReporter?.awaitPendingStop()
            val hasCached = swrCache.get(cacheKey) != null
            if (!hasCached) {
                _uiState.value = _uiState.value.copy(
                    loading = true,
                    serverName = serverLabel,
                    userName = session.userName,
                    error = null
                )
            }

            try {
                val bundle = swrCache.getOrFetch(
                    key = cacheKey,
                    ttlMs = HOME_TTL_MS,
                    scope = appScope,
                    fetch = {
                        fetchHomeBundle(
                            serverUrl = session.serverUrl,
                            userId = session.userId,
                            serverName = serverLabel,
                            userName = session.userName
                        )
                    },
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

    private suspend fun fetchHomeBundle(
        serverUrl: String,
        userId: String,
        serverName: String,
        userName: String
    ): HomeDataBundle = coroutineScope {
        val userDeferred = async {
            try {
                apiClient.getUser(userId)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        }
        val viewsDeferred = async { apiClient.getUserViews(userId) }
        val resumeDeferred = async { apiClient.getResumeItems(userId, limit = 14) }
        val nextUpDeferred = async { apiClient.getNextUp(userId, limit = 14, enableResumable = false) }
        val recentPlayedEpisodesDeferred = async {
            try {
                apiClient.getItems(
                    userId = userId,
                    query = ItemQuery(
                        includeItemTypes = listOf("Episode"),
                        filters = listOf("IsPlayed"),
                        sortBy = "DatePlayed",
                        sortOrder = "Descending",
                        limit = 30,
                        fields = listOf("BasicSyncInfo")
                    )
                ).items.orEmpty()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyList()
            }
        }
        val recentDeferred = async {
            try {
                apiClient.getItems(
                    userId = userId,
                    query = ItemQuery(
                        includeItemTypes = listOf("Movie", "Series"),
                        sortBy = "DateCreated",
                        sortOrder = "Descending",
                        limit = 14
                    )
                ).items.orEmpty()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyList()
            }
        }
        val topDeferred = async {
            try {
                apiClient.getItems(
                    userId = userId,
                    query = ItemQuery(
                        includeItemTypes = listOf("Movie", "Series"),
                        sortBy = "CommunityRating",
                        sortOrder = "Descending",
                        limit = 14
                    )
                ).items.orEmpty()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyList()
            }
        }

        val user = userDeferred.await()
        val avatarUrl = user?.primaryImageTag?.takeIf { it.isNotBlank() }?.let { tag ->
            ImageUrlBuilder.userAvatar(serverUrl = serverUrl, userId = userId, tag = tag)
        }
        val resolvedUserName = user?.name?.takeIf { it.isNotBlank() } ?: userName

        val views = viewsDeferred.await().items.orEmpty().map { it.toHomeCard(serverUrl, preferSeriesPoster = false) }
        val reconciled = HomeResumeReconciler.reconcile(
            resumeItems = resumeDeferred.await().items.orEmpty(),
            nextUpItems = nextUpDeferred.await().items.orEmpty(),
            recentPlayedEpisodes = recentPlayedEpisodesDeferred.await()
        )
        val resume = reconciled.resume.map { it.toHomeCard(serverUrl, preferSeriesPoster = true) }
        val nextUp = reconciled.nextUp.map { it.toHomeCard(serverUrl, preferSeriesPoster = true) }
        val recentlyAdded = recentDeferred.await().map { it.toHomeCard(serverUrl, preferSeriesPoster = false) }
        val topRated = topDeferred.await().map { it.toHomeCard(serverUrl, preferSeriesPoster = false) }

        HomeDataBundle(
            resume = resume,
            nextUp = nextUp,
            recentlyAdded = recentlyAdded,
            topRated = topRated,
            views = views,
            serverName = serverName,
            userName = resolvedUserName,
            avatarUrl = avatarUrl
        )
    }

    private fun applyBundle(bundle: HomeDataBundle) {
        _uiState.value = HomeUiState(
            loading = false,
            resume = bundle.resume,
            nextUp = bundle.nextUp,
            recentlyAdded = bundle.recentlyAdded,
            topRated = bundle.topRated,
            views = bundle.views,
            serverName = bundle.serverName,
            userName = bundle.userName,
            avatarUrl = bundle.avatarUrl,
            error = null
        )
    }

    private fun BaseItemDto.toHomeCard(serverUrl: String, preferSeriesPoster: Boolean): HomeCardUi {
        val isEpisode = type.equals("Episode", ignoreCase = true)
        val sId = seriesId
        val seriesTag = seriesPrimaryImageTag?.takeIf { it.isNotBlank() }
        val ownPrimaryTag = imageTags?.get("Primary")?.takeIf { it.isNotBlank() }
        val useSeries = preferSeriesPoster && isEpisode && !sId.isNullOrBlank() && seriesTag != null
        val imgItemId = if (useSeries) sId else id
        val imgTag = if (useSeries) seriesTag else ownPrimaryTag
        val imageUrl = imgTag?.let { tag ->
            ImageUrlBuilder.primary(serverUrl = serverUrl, itemId = imgItemId, tag = tag)
        }
        val hasSeriesTitle = isEpisode && !seriesName.isNullOrBlank()
        val title = if (hasSeriesTitle) seriesName else name.orEmpty()
        val episodeBadge = if (isEpisode) {
            PosterItemUi.formatEpisodeBadge(parentIndexNumber, indexNumber)
        } else {
            null
        }
        val subtitleOverride = if (hasSeriesTitle) {
            PosterItemUi.formatEpisodeSubtitle(parentIndexNumber, indexNumber, name)
        } else {
            null
        }

        return HomeCardUi(
            poster = PosterItemUi(
                id = id,
                title = title,
                year = productionYear,
                rating = communityRating,
                imageUrl = imageUrl,
                isFavorite = userData?.isFavorite == true,
                played = userData?.played == true,
                progressPercent = userData?.playedPercentage,
                showUnwatchedBadge = false,
                resolutionBadge = PosterItemUi.resolveResolutionBadge(this),
                subtitleOverride = subtitleOverride,
                episodeBadge = episodeBadge
            ),
            item = this
        )
    }

    companion object {
        private const val HOME_TTL_MS = 5 * 60 * 1000L
    }
}
