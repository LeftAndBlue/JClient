package com.jmgo.jellylite.ui.home

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.cache.SwrCache
import com.jmgo.jellylite.core.cache.SwrCacheKeys
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.ItemQuery
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.player.video.PlaybackReporter
import com.jmgo.jellylite.tvremote.FocusMemory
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

data class HomeHeroUi(
    val item: BaseItemDto,
    val title: String,
    val meta: String,
    val source: HeroSource,
    val backdropUrl: String?,
    val logoUrl: String?,
    val isResumable: Boolean,
    val progressPercent: Double?
)

data class HomeLibraryShelfUi(
    val libraryId: String,
    val libraryName: String,
    val collectionType: String?,
    val items: List<HomeCardUi>
)

data class HomeDataBundle(
    val hero: HomeHeroUi? = null,
    val resume: List<HomeCardUi>,
    val nextUp: List<HomeCardUi>,
    val libraryShelves: List<HomeLibraryShelfUi>,
    val recentlyAdded: List<HomeCardUi>,
    val topRated: List<HomeCardUi>,
    val views: List<HomeCardUi>,
    val ambientBackdropUrl: String? = null,
    val serverName: String,
    val userName: String,
    val avatarUrl: String? = null
)

data class HomeUiState(
    val loading: Boolean = false,
    val hero: HomeHeroUi? = null,
    val resume: List<HomeCardUi> = emptyList(),
    val nextUp: List<HomeCardUi> = emptyList(),
    val libraryShelves: List<HomeLibraryShelfUi> = emptyList(),
    val recentlyAdded: List<HomeCardUi> = emptyList(),
    val topRated: List<HomeCardUi> = emptyList(),
    val views: List<HomeCardUi> = emptyList(),
    val ambientBackdropUrl: String? = null,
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

            val cacheKey = SwrCacheKeys.home(session.userId)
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

    /**
     * 视图保活从详情/播放页返回首页时调用：若首页缓存被局部标脏或失效，
     * 立即保持现有界面不闪烁并在后台静默 SWR 刷新「继续观看 / 下一集」。
     */
    fun refreshIfStale() {
        val session = authStore.currentSession() ?: return
        val cacheKey = SwrCacheKeys.home(session.userId)
        if (swrCache.isStaleOrMissing(cacheKey)) {
            loadHome()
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

        val rawViews = viewsDeferred.await().items.orEmpty()
        val visibleViews = rawViews.filter { HomeImageResolver.isHomeShelfLibrary(it) }
        val views = visibleViews.map { it.toPosterHomeCard(serverUrl) }

        val shelfViews = visibleViews.take(MAX_LIBRARY_SHELVES)

        val shelfResults = shelfViews.map { view ->
            async {
                val rawItems = fetchLatestForLibrary(userId = userId, libraryId = view.id)
                view to rawItems
            }
        }.map { it.await() }

        val libraryShelves = shelfResults.mapNotNull { (view, rawItems) ->
            if (rawItems.isEmpty()) return@mapNotNull null
            HomeLibraryShelfUi(
                libraryId = view.id,
                libraryName = view.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null,
                collectionType = view.collectionType,
                items = rawItems.map { item ->
                    if (view.collectionType.equals("music", ignoreCase = true) ||
                        item.type.equals("MusicAlbum", ignoreCase = true)
                    ) {
                        item.toPosterHomeCard(serverUrl)
                    } else {
                        item.toLandscapeHomeCard(serverUrl)
                    }
                }
            )
        }
        val rawLibraryItems = shelfResults.flatMap { it.second }

        val rawRecentItems = if (libraryShelves.isEmpty()) {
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
        } else {
            emptyList()
        }

        val reconciled = HomeResumeReconciler.reconcile(
            resumeItems = resumeDeferred.await().items.orEmpty(),
            nextUpItems = nextUpDeferred.await().items.orEmpty(),
            recentPlayedEpisodes = recentPlayedEpisodesDeferred.await()
        )
        val resume = reconciled.resume.map { it.toLandscapeHomeCard(serverUrl) }
        val nextUp = reconciled.nextUp.map { it.toLandscapeHomeCard(serverUrl) }
        val recentlyAdded = rawRecentItems.map { it.toLandscapeHomeCard(serverUrl) }
        val rawTopRated = topDeferred.await()
        val topRated = rawTopRated.map { it.toLandscapeHomeCard(serverUrl) }
        val hero = HomeImageResolver.pickHeroCandidate(
            resume = reconciled.resume,
            nextUp = reconciled.nextUp,
            topRated = rawTopRated,
            latest = rawLibraryItems + rawRecentItems
        )?.let { (item, source) ->
            item.toHomeHeroUi(serverUrl, source)
        }
        val ambientBackdropUrl = HomeImageResolver.resolveAmbientBackdropUrl(
            serverUrl = serverUrl,
            candidates = reconciled.resume + reconciled.nextUp + rawLibraryItems + rawRecentItems
        )

        HomeDataBundle(
            hero = hero,
            resume = resume,
            nextUp = nextUp,
            libraryShelves = libraryShelves,
            recentlyAdded = recentlyAdded,
            topRated = topRated,
            views = views,
            ambientBackdropUrl = ambientBackdropUrl,
            serverName = serverName,
            userName = resolvedUserName,
            avatarUrl = avatarUrl
        )
    }

    private suspend fun fetchLatestForLibrary(userId: String, libraryId: String): List<BaseItemDto> {
        val latest = try {
            apiClient.getLatestItems(userId = userId, parentId = libraryId, limit = LATEST_SHELF_LIMIT)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }.filterNot { it.type.equals("BoxSet", ignoreCase = true) }
        if (latest.isNotEmpty()) return latest
        return try {
            apiClient.getItems(
                userId = userId,
                query = ItemQuery(
                    parentId = libraryId,
                    sortBy = "DateCreated",
                    sortOrder = "Descending",
                    limit = LATEST_SHELF_LIMIT
                )
            ).items.orEmpty().filterNot { it.type.equals("BoxSet", ignoreCase = true) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun applyBundle(bundle: HomeDataBundle) {
        _uiState.value = HomeUiState(
            loading = false,
            hero = bundle.hero,
            resume = bundle.resume,
            nextUp = bundle.nextUp,
            libraryShelves = bundle.libraryShelves,
            recentlyAdded = bundle.recentlyAdded,
            topRated = bundle.topRated,
            views = bundle.views,
            ambientBackdropUrl = bundle.ambientBackdropUrl,
            serverName = bundle.serverName,
            userName = bundle.userName,
            avatarUrl = bundle.avatarUrl,
            error = null
        )
    }

    private fun BaseItemDto.toHomeHeroUi(serverUrl: String, source: HeroSource): HomeHeroUi {
        val isEpisode = type.equals("Episode", ignoreCase = true)
        val hasSeriesTitle = isEpisode && !seriesName.isNullOrBlank()
        val displayTitle = if (hasSeriesTitle) seriesName.orEmpty() else name.orEmpty()
        val parts = mutableListOf<String>()
        if (hasSeriesTitle) {
            PosterItemUi.formatEpisodeSubtitle(parentIndexNumber, indexNumber, name)
                ?.takeIf { it.isNotBlank() }
                ?.let { parts.add(it) }
        }
        productionYear?.takeIf { it > 0 }?.let { parts.add(it.toString()) }
        communityRating?.takeIf { it > 0.0 }?.let {
            parts.add(String.format(java.util.Locale.US, "★ %.1f", it))
        }
        officialRating?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
        runTimeTicks?.takeIf { it > 0L }?.let { ticks ->
            val minutes = (ticks / 600_000_000L).toInt()
            if (minutes > 0) parts.add("${minutes} 分钟")
        }
        val pct = userData?.playedPercentage
        val isResumable = (userData?.playbackPositionTicks ?: 0L) > 0L ||
            (pct != null && pct > 0.5 && userData.played != true)
        return HomeHeroUi(
            item = this,
            title = displayTitle,
            meta = parts.joinToString(" · "),
            source = source,
            backdropUrl = HomeImageResolver.resolveHeroBackdropUrl(serverUrl, this),
            logoUrl = HomeImageResolver.resolveLogoUrl(serverUrl, this),
            isResumable = isResumable,
            progressPercent = if (isResumable && pct != null && pct > 0.5) pct else null
        )
    }

    private fun BaseItemDto.toLandscapeHomeCard(serverUrl: String): HomeCardUi {
        val isEpisode = type.equals("Episode", ignoreCase = true)
        val hasSeriesTitle = isEpisode && !seriesName.isNullOrBlank()
        val title = if (hasSeriesTitle) seriesName else name.orEmpty()
        val subtitleOverride = if (hasSeriesTitle) {
            PosterItemUi.formatEpisodeSubtitle(parentIndexNumber, indexNumber, name)
        } else {
            productionYear?.takeIf { it > 0 }?.toString()
        }
        val imageUrl = HomeImageResolver.resolveLandscapeImageUrl(serverUrl, this)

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
                resolutionBadge = null,
                subtitleOverride = subtitleOverride,
                episodeBadge = null
            ),
            item = this
        )
    }

    private fun BaseItemDto.toPosterHomeCard(serverUrl: String): HomeCardUi {
        val isEpisode = type.equals("Episode", ignoreCase = true)
        val isMusicAlbum = type.equals("MusicAlbum", ignoreCase = true)
        val hasSeriesTitle = isEpisode && !seriesName.isNullOrBlank()
        val title = if (hasSeriesTitle) seriesName else name.orEmpty()
        val subtitleOverride = when {
            hasSeriesTitle -> PosterItemUi.formatEpisodeSubtitle(parentIndexNumber, indexNumber, name)
            isMusicAlbum -> albumArtist?.takeIf { it.isNotBlank() } ?: productionYear?.takeIf { it > 0 }?.toString()
            else -> productionYear?.takeIf { it > 0 }?.toString()
        }
        val imageUrl = HomeImageResolver.resolvePosterImageUrl(serverUrl, this)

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
                resolutionBadge = null,
                subtitleOverride = subtitleOverride,
                episodeBadge = null
            ),
            item = this
        )
    }

    companion object {
        private const val HOME_TTL_MS = 5 * 60 * 1000L
        private const val MAX_LIBRARY_SHELVES = 6
        private const val LATEST_SHELF_LIMIT = 16
    }
}
