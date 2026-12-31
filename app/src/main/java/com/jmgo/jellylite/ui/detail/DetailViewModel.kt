package com.jmgo.jellylite.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.cache.DetailPrefetcher
import com.jmgo.jellylite.core.cache.SwrCache
import com.jmgo.jellylite.core.cache.SwrCacheKeys
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.ItemQuery
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.UserItemDataDto
import com.jmgo.jellylite.player.video.PlaybackReporter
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

data class DetailPlayTarget(
    val itemId: String,
    val resumeTicks: Long?,
    val item: BaseItemDto
)

data class DetailDataBundle(
    val item: BaseItemDto,
    val posterUrl: String?,
    val backdropUrl: String?,
    val logoUrl: String?,
    val badges: List<MediaBadge>,
    val seasons: List<SeasonUi>,
    val selectedSeasonIndex: Int,
    val episodes: List<EpisodeUi>,
    val rawEpisodes: List<BaseItemDto>,
    val anchorEpisode: BaseItemDto?,
    val targetEpisodeId: String?,
    val targetEpisodeIndex: Int,
    val people: List<PersonUi>,
    val similarItems: List<PosterItemUi>
)

data class DetailUiState(
    val loading: Boolean = false,
    val item: BaseItemDto? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val logoUrl: String? = null,
    val badges: List<MediaBadge> = emptyList(),
    val seasons: List<SeasonUi> = emptyList(),
    val selectedSeasonIndex: Int = -1,
    val episodes: List<EpisodeUi> = emptyList(),
    val rawEpisodes: List<BaseItemDto> = emptyList(),
    val targetEpisodeId: String? = null,
    val targetEpisodeIndex: Int = -1,
    val episodeListRevision: Int = 0,
    val people: List<PersonUi> = emptyList(),
    val similarItems: List<PosterItemUi> = emptyList(),
    val error: String? = null
)

/**
 * 电影/剧集详情状态管理（DESIGN §1.2, §2, §3.2-B/C）：
 * - 接入 SWR 双层缓存（详情单条 JSON 预取缓存 + 完整详情聚合缓存），焦点停留 250ms 预取命中后秒出详情头部；
 * - 收藏/已看操作按 itemId/seriesId 细粒度局部失效，不误伤无关缓存。
 */
class DetailViewModel(
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val swrCache: SwrCache<String, Any>,
    private val appScope: CoroutineScope,
    private val playbackReporter: PlaybackReporter? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(DetailUiState(loading = true))
    val uiState: StateFlow<DetailUiState> = _uiState.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    private var serverUrl: String = ""
    private var userId: String = ""
    private var seriesId: String = ""
    private var currentItemId: String = ""
    private var anchorEpisode: BaseItemDto? = null
    private var episodeListRevision: Int = 0
    private var selectSeasonJob: Job? = null

    fun loadDetail(itemId: String) {
        currentItemId = itemId
        viewModelScope.launch {
            try {
                val session = authStore.currentSession() ?: authStore.load()
                    ?: throw IllegalStateException("会话已失效")
                serverUrl = session.serverUrl
                userId = session.userId

                playbackReporter?.awaitPendingStop()

                val bundleKey = SwrCacheKeys.detailBundle(session.userId, itemId)
                val cachedBundle = swrCache.get(bundleKey)?.value as? DetailDataBundle
                if (cachedBundle != null) {
                    applyBundle(cachedBundle)
                    // 若聚合缓存已过期，后台静默 SWR 刷新
                    if (swrCache.isStaleOrMissing(bundleKey)) {
                        swrCache.getOrFetch(
                            key = bundleKey,
                            ttlMs = DETAIL_BUNDLE_TTL_MS,
                            scope = appScope,
                            fetch = { fetchFullDetailBundle(session.serverUrl, session.userId, itemId, forceFreshItem = true) },
                            onRefreshed = { fresh ->
                                if (currentItemId == itemId) {
                                    (fresh as? DetailDataBundle)?.let { applyBundle(it) }
                                }
                            }
                        )
                    }
                    return@launch
                }

                // 若焦点停留 250ms 投机预取已命中详情 JSON，立即先渲染头部元信息与角标，消除白屏等待
                val prefetchedItem = swrCache.get(SwrCacheKeys.itemDetail(session.userId, itemId))?.value as? BaseItemDto
                if (prefetchedItem != null) {
                    applyPreliminaryItem(prefetchedItem, session.serverUrl)
                } else {
                    _uiState.value = _uiState.value.copy(loading = true, error = null)
                }

                val bundle = fetchFullDetailBundle(
                    serverUrl = session.serverUrl,
                    userId = session.userId,
                    itemId = itemId,
                    forceFreshItem = false
                )
                swrCache.put(bundleKey, bundle, DETAIL_BUNDLE_TTL_MS)
                if (currentItemId == itemId) {
                    applyBundle(bundle)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val msg = t.message ?: "加载详情失败"
                _uiState.value = _uiState.value.copy(
                    loading = false,
                    error = msg
                )
                _toastEvents.tryEmit(msg)
            }
        }
    }

    private fun applyPreliminaryItem(detail: BaseItemDto, server: String) {
        val urls = resolveArtworkUrls(detail, server)
        val badges = detail.mediaSources?.firstOrNull()?.let { MediaBadgeResolver.resolve(it) } ?: emptyList()
        _uiState.value = _uiState.value.copy(
            loading = false,
            item = detail,
            posterUrl = urls.posterUrl,
            backdropUrl = urls.backdropUrl,
            logoUrl = urls.logoUrl,
            badges = badges,
            people = mapPeople(detail, server),
            error = null
        )
    }

    private fun applyBundle(bundle: DetailDataBundle) {
        if (bundle.item.type.equals("Series", ignoreCase = true)) {
            seriesId = bundle.item.id
            anchorEpisode = bundle.anchorEpisode
        } else {
            seriesId = ""
            anchorEpisode = null
        }
        val nextRev = if (bundle.episodes.isNotEmpty()) {
            episodeListRevision += 1
            episodeListRevision
        } else {
            episodeListRevision
        }
        _uiState.value = DetailUiState(
            loading = false,
            item = bundle.item,
            posterUrl = bundle.posterUrl,
            backdropUrl = bundle.backdropUrl,
            logoUrl = bundle.logoUrl,
            badges = bundle.badges,
            seasons = bundle.seasons,
            selectedSeasonIndex = bundle.selectedSeasonIndex,
            episodes = bundle.episodes,
            rawEpisodes = bundle.rawEpisodes,
            targetEpisodeId = bundle.targetEpisodeId,
            targetEpisodeIndex = bundle.targetEpisodeIndex,
            episodeListRevision = nextRev,
            people = bundle.people,
            similarItems = bundle.similarItems,
            error = null
        )
    }

    private suspend fun fetchFullDetailBundle(
        serverUrl: String,
        userId: String,
        itemId: String,
        forceFreshItem: Boolean
    ): DetailDataBundle = coroutineScope {
        val itemKey = SwrCacheKeys.itemDetail(userId, itemId)
        val detail = if (forceFreshItem) {
            apiClient.getItemDetail(userId, itemId).also {
                swrCache.put(itemKey, it, DetailPrefetcher.DETAIL_ITEM_TTL_MS)
            }
        } else {
            swrCache.getOrFetch(
                key = itemKey,
                ttlMs = DetailPrefetcher.DETAIL_ITEM_TTL_MS,
                scope = appScope,
                fetch = { apiClient.getItemDetail(userId, itemId) }
            ) as BaseItemDto
        }

        val urls = resolveArtworkUrls(detail, serverUrl)
        val people = mapPeople(detail, serverUrl)

        // 并行拉取类似推荐与剧集分季信息，压缩串行瀑布等待
        val similarDeferred = async {
            try {
                apiClient.getSimilarItems(itemId, userId, limit = 12)
                    .items.orEmpty()
                    .map { sim ->
                        PosterItemUi(
                            id = sim.id,
                            title = sim.name.orEmpty(),
                            year = sim.productionYear,
                            rating = sim.communityRating,
                            imageUrl = HomeImageResolver.resolveLandscapeImageUrl(serverUrl, sim),
                            isFavorite = sim.userData?.isFavorite == true,
                            played = sim.userData?.played == true,
                            progressPercent = sim.userData?.playedPercentage,
                            resolutionBadge = PosterItemUi.resolveResolutionBadge(sim)
                        )
                    }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyList()
            }
        }

        var seasonsUi = emptyList<SeasonUi>()
        var selectedSeasonIndex = -1
        var rawEps = emptyList<BaseItemDto>()
        var episodesUi = emptyList<EpisodeUi>()
        var anchor: BaseItemDto? = null
        var targetEpisodeId: String? = null
        var targetEpisodeIndex = -1

        if (detail.type.equals("Series", ignoreCase = true)) {
            val (seasonDtos, resumeEp, nextUpEp, latestPlayedEp) = coroutineScope {
                val seasonsDeferred = async {
                    apiClient.getSeasons(detail.id, userId).items.orEmpty()
                }
                val resumeDeferred = async {
                    try {
                        apiClient.getResumeItems(userId, limit = 1, parentId = detail.id)
                            .items?.firstOrNull()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        null
                    }
                }
                val nextUpDeferred = async {
                    try {
                        apiClient.getNextUp(
                            userId,
                            limit = 1,
                            seriesId = detail.id,
                            enableResumable = false
                        ).items?.firstOrNull()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        null
                    }
                }
                val latestPlayedDeferred = async {
                    try {
                        apiClient.getItems(
                            userId = userId,
                            query = ItemQuery(
                                parentId = detail.id,
                                includeItemTypes = listOf("Episode"),
                                filters = listOf("IsPlayed"),
                                sortBy = "DatePlayed",
                                sortOrder = "Descending",
                                limit = 1,
                                fields = listOf("BasicSyncInfo")
                            )
                        ).items?.firstOrNull()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        null
                    }
                }
                SeriesAnchorInputs(
                    seasons = seasonsDeferred.await(),
                    resumeEp = resumeDeferred.await(),
                    nextUpEp = nextUpDeferred.await(),
                    latestPlayedEp = latestPlayedDeferred.await()
                )
            }
            anchor = DetailEpisodeLocator.selectSeriesAnchor(
                resumeEpisode = resumeEp,
                nextUpEpisode = nextUpEp,
                latestPlayedEpisode = latestPlayedEp
            )
            val selectedSeason = DetailEpisodeLocator.selectInitialSeason(seasonDtos, anchor)
            if (selectedSeason != null) {
                selectedSeasonIndex = seasonDtos.indexOfFirst { it.id == selectedSeason.id }
                seasonsUi = seasonDtos.map { s ->
                    SeasonUi(
                        id = s.id,
                        title = s.name ?: "第${s.indexNumber ?: 1}季",
                        selected = s.id == selectedSeason.id
                    )
                }
                rawEps = apiClient.getEpisodes(detail.id, userId, selectedSeason.id).items.orEmpty()
                val targetEp = DetailEpisodeLocator.selectTargetEpisode(rawEps, anchor?.id)
                targetEpisodeId = targetEp?.id
                targetEpisodeIndex = if (targetEp != null) {
                    rawEps.indexOfFirst { it.id == targetEp.id }
                } else {
                    -1
                }
                episodesUi = rawEps.map { ep ->
                    ep.toEpisodeUi(
                        server = serverUrl,
                        isCurrentTarget = ep.id == targetEpisodeId
                    )
                }
            }
        }

        // Series 容器自身通常无 MediaSources，回退取当前季首集 MediaSource 解析 4K/DV/Atmos 角标
        val primarySource = detail.mediaSources?.firstOrNull()
            ?: rawEps.firstOrNull()?.mediaSources?.firstOrNull()
        val badges = primarySource?.let { MediaBadgeResolver.resolve(it) } ?: emptyList()

        DetailDataBundle(
            item = detail,
            posterUrl = urls.posterUrl,
            backdropUrl = urls.backdropUrl,
            logoUrl = urls.logoUrl,
            badges = badges,
            seasons = seasonsUi,
            selectedSeasonIndex = selectedSeasonIndex,
            episodes = episodesUi,
            rawEpisodes = rawEps,
            anchorEpisode = anchor,
            targetEpisodeId = targetEpisodeId,
            targetEpisodeIndex = targetEpisodeIndex,
            people = people,
            similarItems = similarDeferred.await()
        )
    }

    private fun resolveArtworkUrls(detail: BaseItemDto, server: String): ArtworkUrls {
        val posterUrl = detail.imageTags?.get("Primary")?.takeIf { it.isNotBlank() }?.let { tag ->
            ImageUrlBuilder.primary(server, detail.id, tag, fillWidth = 480, quality = 85)
        }
        val backdropUrl = detail.backdropImageTags?.firstOrNull()?.let { tag ->
            ImageUrlBuilder.backdrop(server, detail.id, tag, fillWidth = 1440, quality = 75)
        } ?: detail.parentBackdropImageTags?.firstOrNull()?.let { tag ->
            val parentId = detail.parentBackdropItemId ?: detail.seriesId
            parentId?.let {
                ImageUrlBuilder.backdrop(server, it, tag, fillWidth = 1440, quality = 75)
            }
        }
        val logoUrl = detail.imageTags?.get("Logo")?.takeIf { it.isNotBlank() }?.let { tag ->
            ImageUrlBuilder.logo(server, detail.id, tag)
        } ?: detail.parentLogoImageTag?.takeIf { it.isNotBlank() }?.let { tag ->
            val parentId = detail.parentLogoItemId?.takeIf { it.isNotBlank() } ?: detail.seriesId
            parentId?.let { ImageUrlBuilder.logo(server, it, tag) }
        }
        return ArtworkUrls(posterUrl = posterUrl, backdropUrl = backdropUrl, logoUrl = logoUrl)
    }

    fun selectSeason(seasonId: String) {
        if (seriesId.isBlank() || userId.isBlank()) return
        selectSeasonJob?.cancel()
        selectSeasonJob = viewModelScope.launch {
            try {
                val rawEps = apiClient.getEpisodes(seriesId, userId, seasonId).items.orEmpty()
                val updatedSeasons = _uiState.value.seasons.map { s ->
                    s.copy(selected = s.id == seasonId)
                }
                val selectedSeasonIndex = updatedSeasons.indexOfFirst { it.id == seasonId }
                val seasonAnchorId = anchorEpisode?.takeIf { it.seasonId == seasonId }?.id
                val targetEp = DetailEpisodeLocator.selectTargetEpisode(rawEps, seasonAnchorId)
                val targetEpisodeId = targetEp?.id
                val targetEpisodeIndex = if (targetEp != null) {
                    rawEps.indexOfFirst { it.id == targetEp.id }
                } else {
                    -1
                }
                episodeListRevision += 1
                _uiState.value = _uiState.value.copy(
                    seasons = updatedSeasons,
                    selectedSeasonIndex = selectedSeasonIndex,
                    rawEpisodes = rawEps,
                    episodes = rawEps.map { ep ->
                        ep.toEpisodeUi(
                            server = serverUrl,
                            isCurrentTarget = ep.id == targetEpisodeId
                        )
                    },
                    targetEpisodeId = targetEpisodeId,
                    targetEpisodeIndex = targetEpisodeIndex,
                    episodeListRevision = episodeListRevision
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _toastEvents.tryEmit("切换分季失败，请检查网络")
            }
        }
    }

    fun loadPeople(item: BaseItemDto): List<PersonUi> = mapPeople(item, serverUrl)

    private fun mapPeople(item: BaseItemDto, server: String): List<PersonUi> {
        return item.people.orEmpty()
            .filter { it.type.equals("Actor", ignoreCase = true) }
            .take(MAX_ACTORS)
            .map { person ->
                PersonUi(
                    id = person.id,
                    name = person.name.orEmpty(),
                    role = person.role,
                    imageUrl = person.primaryImageTag?.let { tag ->
                        ImageUrlBuilder.person(server, person.id, tag)
                    }
                )
            }
    }

    fun findEpisodeById(episodeId: String): BaseItemDto? =
        _uiState.value.rawEpisodes.firstOrNull { it.id == episodeId }

    fun resolvePlayTargetItem(restart: Boolean): DetailPlayTarget? {
        val state = _uiState.value
        val item = state.item ?: return null
        if (item.type.equals("Series", ignoreCase = true)) {
            val ep = state.targetEpisodeId?.let { id ->
                state.rawEpisodes.firstOrNull { it.id == id }
            } ?: DetailEpisodeLocator.selectTargetEpisode(state.rawEpisodes)
                ?: return null
            val ticks = if (restart) 0L else null
            return DetailPlayTarget(itemId = ep.id, resumeTicks = ticks, item = ep)
        }
        val ticks = if (restart) 0L else null
        return DetailPlayTarget(itemId = item.id, resumeTicks = ticks, item = item)
    }

    fun resolvePlayTarget(restart: Boolean): Pair<String, Long?>? {
        val target = resolvePlayTargetItem(restart) ?: return null
        return target.itemId to target.resumeTicks
    }

    fun toggleFavorite(itemId: String) {
        val currentItem = _uiState.value.item ?: return
        if (currentItem.id != itemId) return
        val oldData = currentItem.userData ?: UserItemDataDto()
        val nextFav = oldData.isFavorite != true

        _uiState.value = _uiState.value.copy(
            item = currentItem.copy(userData = oldData.copy(isFavorite = nextFav))
        )

        viewModelScope.launch {
            try {
                val updated = if (nextFav) apiClient.markFavorite(itemId) else apiClient.unmarkFavorite(itemId)
                SwrCacheKeys.invalidateForItemMutation(
                    swrCache = swrCache,
                    itemId = itemId,
                    seriesId = currentItem.seriesId
                )
                _uiState.value = _uiState.value.copy(
                    item = _uiState.value.item?.copy(userData = updated)
                )
                _toastEvents.tryEmit(if (updated.isFavorite == true) "已加入收藏" else "已取消收藏")
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.value = _uiState.value.copy(
                    item = _uiState.value.item?.copy(userData = oldData)
                )
                _toastEvents.tryEmit(t.message ?: "收藏操作失败")
            }
        }
    }

    fun togglePlayed(itemId: String) {
        val currentItem = _uiState.value.item ?: return
        if (currentItem.id != itemId) return
        val oldData = currentItem.userData ?: UserItemDataDto()
        val nextPlayed = oldData.played != true

        _uiState.value = _uiState.value.copy(
            item = currentItem.copy(userData = oldData.copy(played = nextPlayed))
        )

        viewModelScope.launch {
            try {
                val updated = if (nextPlayed) apiClient.markPlayed(itemId) else apiClient.unmarkPlayed(itemId)
                SwrCacheKeys.invalidateForItemMutation(
                    swrCache = swrCache,
                    itemId = itemId,
                    seriesId = currentItem.seriesId
                )
                _uiState.value = _uiState.value.copy(
                    item = _uiState.value.item?.copy(userData = updated)
                )
                _toastEvents.tryEmit(if (updated.played == true) "已标记为已看" else "已标记为未看")
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.value = _uiState.value.copy(
                    item = _uiState.value.item?.copy(userData = oldData)
                )
                _toastEvents.tryEmit(t.message ?: "标记已看失败")
            }
        }
    }

    private fun BaseItemDto.toEpisodeUi(server: String, isCurrentTarget: Boolean): EpisodeUi {
        val thumbTag = imageTags?.get("Primary")
        val url = thumbTag?.let { ImageUrlBuilder.primary(server, id, it, fillWidth = 320) }
        return EpisodeUi(
            id = id,
            indexNumber = indexNumber,
            title = name.orEmpty(),
            overview = overview,
            thumbUrl = url,
            playedPercentage = userData?.playedPercentage,
            isCurrentTarget = isCurrentTarget,
            isPlayed = userData?.played == true
        )
    }

    private data class ArtworkUrls(
        val posterUrl: String?,
        val backdropUrl: String?,
        val logoUrl: String?
    )

    private data class SeriesAnchorInputs(
        val seasons: List<BaseItemDto>,
        val resumeEp: BaseItemDto?,
        val nextUpEp: BaseItemDto?,
        val latestPlayedEp: BaseItemDto?
    )

    companion object {
        private const val MAX_ACTORS = 20
        private const val DETAIL_BUNDLE_TTL_MS = 3 * 60 * 1000L
    }
}
