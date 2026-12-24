package com.jmgo.jellylite.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.cache.SwrCache
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.ItemQuery
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.UserItemDataDto
import com.jmgo.jellylite.player.video.PlaybackReporter
import com.jmgo.jellylite.ui.common.PosterItemUi
import kotlinx.coroutines.CancellationException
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
 * 电影/剧集详情状态管理（DESIGN §1.2, §2, §3.2-B/C）。
 */
class DetailViewModel(
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val swrCache: SwrCache<String, Any>,
    private val playbackReporter: PlaybackReporter? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(DetailUiState(loading = true))
    val uiState: StateFlow<DetailUiState> = _uiState.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    private var serverUrl: String = ""
    private var userId: String = ""
    private var seriesId: String = ""
    private var anchorEpisode: BaseItemDto? = null
    private var episodeListRevision: Int = 0
    private var selectSeasonJob: Job? = null

    fun loadDetail(itemId: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loading = true, error = null)
            try {
                val session = authStore.currentSession() ?: authStore.load()
                    ?: throw IllegalStateException("会话已失效")
                serverUrl = session.serverUrl
                userId = session.userId

                playbackReporter?.awaitPendingStop()
                val detail = apiClient.getItemDetail(session.userId, itemId)
                val posterUrl = detail.imageTags?.get("Primary")?.takeIf { it.isNotBlank() }?.let { tag ->
                    ImageUrlBuilder.primary(session.serverUrl, detail.id, tag, fillWidth = 480, quality = 85)
                }
                val backdropUrl = detail.backdropImageTags?.firstOrNull()?.let { tag ->
                    ImageUrlBuilder.backdrop(session.serverUrl, detail.id, tag, fillWidth = 1440, quality = 75)
                } ?: detail.parentBackdropImageTags?.firstOrNull()?.let { tag ->
                    val parentId = detail.parentBackdropItemId ?: detail.seriesId
                    parentId?.let {
                        ImageUrlBuilder.backdrop(session.serverUrl, it, tag, fillWidth = 1440, quality = 75)
                    }
                }
                val logoUrl = detail.imageTags?.get("Logo")?.takeIf { it.isNotBlank() }?.let { tag ->
                    ImageUrlBuilder.logo(session.serverUrl, detail.id, tag)
                } ?: detail.parentLogoImageTag?.takeIf { it.isNotBlank() }?.let { tag ->
                    val parentId = detail.parentLogoItemId?.takeIf { it.isNotBlank() } ?: detail.seriesId
                    parentId?.let { ImageUrlBuilder.logo(session.serverUrl, it, tag) }
                }

                val people = mapPeople(detail, session.serverUrl)

                var seasonsUi = emptyList<SeasonUi>()
                var selectedSeasonIndex = -1
                var rawEps = emptyList<BaseItemDto>()
                var episodesUi = emptyList<EpisodeUi>()
                var targetEpisodeId: String? = null
                var targetEpisodeIndex = -1
                var nextRevision = episodeListRevision

                if (detail.type.equals("Series", ignoreCase = true)) {
                    seriesId = detail.id
                    val (seasonDtos, resumeEp, nextUpEp, latestPlayedEp) = coroutineScope {
                        val seasonsDeferred = async {
                            apiClient.getSeasons(detail.id, session.userId).items.orEmpty()
                        }
                        val resumeDeferred = async {
                            try {
                                apiClient.getResumeItems(session.userId, limit = 1, parentId = detail.id)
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
                                    session.userId,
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
                                    userId = session.userId,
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
                    val anchor = DetailEpisodeLocator.selectSeriesAnchor(
                        resumeEpisode = resumeEp,
                        nextUpEpisode = nextUpEp,
                        latestPlayedEpisode = latestPlayedEp
                    )
                    anchorEpisode = anchor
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
                        rawEps = apiClient.getEpisodes(detail.id, session.userId, selectedSeason.id).items.orEmpty()
                        val targetEp = DetailEpisodeLocator.selectTargetEpisode(rawEps, anchor?.id)
                        targetEpisodeId = targetEp?.id
                        targetEpisodeIndex = if (targetEp != null) {
                            rawEps.indexOfFirst { it.id == targetEp.id }
                        } else {
                            -1
                        }
                        episodesUi = rawEps.map { ep ->
                            ep.toEpisodeUi(
                                server = session.serverUrl,
                                isCurrentTarget = ep.id == targetEpisodeId
                            )
                        }
                        episodeListRevision += 1
                        nextRevision = episodeListRevision
                    }
                } else {
                    seriesId = ""
                    anchorEpisode = null
                }

                // Series 容器自身通常无 MediaSources，回退取当前季首集 MediaSource 解析 4K/DV/Atmos 角标
                val primarySource = detail.mediaSources?.firstOrNull()
                    ?: rawEps.firstOrNull()?.mediaSources?.firstOrNull()
                val badges = primarySource?.let { MediaBadgeResolver.resolve(it) } ?: emptyList()

                val similarItems = try {
                    apiClient.getSimilarItems(itemId, session.userId, limit = 12)
                        .items.orEmpty()
                        .map { sim ->
                            val simTag = sim.imageTags?.get("Primary")
                            PosterItemUi(
                                id = sim.id,
                                title = sim.name.orEmpty(),
                                year = sim.productionYear,
                                rating = sim.communityRating,
                                imageUrl = if (simTag != null || !sim.imageTags.isNullOrEmpty()) {
                                    ImageUrlBuilder.primary(session.serverUrl, sim.id, simTag)
                                } else {
                                    null
                                },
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

                _uiState.value = DetailUiState(
                    loading = false,
                    item = detail,
                    posterUrl = posterUrl,
                    backdropUrl = backdropUrl,
                    logoUrl = logoUrl,
                    badges = badges,
                    seasons = seasonsUi,
                    selectedSeasonIndex = selectedSeasonIndex,
                    episodes = episodesUi,
                    rawEpisodes = rawEps,
                    targetEpisodeId = targetEpisodeId,
                    targetEpisodeIndex = targetEpisodeIndex,
                    episodeListRevision = nextRevision,
                    people = people,
                    similarItems = similarItems,
                    error = null
                )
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

    fun resolvePlayTarget(restart: Boolean): Pair<String, Long?>? {
        val state = _uiState.value
        val item = state.item ?: return null
        if (item.type.equals("Series", ignoreCase = true)) {
            val ep = state.targetEpisodeId?.let { id ->
                state.rawEpisodes.firstOrNull { it.id == id }
            } ?: DetailEpisodeLocator.selectTargetEpisode(state.rawEpisodes)
                ?: return null
            val ticks = if (restart) 0L else null
            return ep.id to ticks
        }
        val ticks = if (restart) 0L else null
        return item.id to ticks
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
                swrCache.clear()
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
                swrCache.clear()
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

    private data class SeriesAnchorInputs(
        val seasons: List<BaseItemDto>,
        val resumeEp: BaseItemDto?,
        val nextUpEp: BaseItemDto?,
        val latestPlayedEp: BaseItemDto?
    )

    companion object {
        private const val MAX_ACTORS = 20
    }
}
