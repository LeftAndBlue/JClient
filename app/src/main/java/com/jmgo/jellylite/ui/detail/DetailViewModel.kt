package com.jmgo.jellylite.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.cache.SwrCache
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.UserItemDataDto
import kotlinx.coroutines.CancellationException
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
    val badges: List<MediaBadge> = emptyList(),
    val seasons: List<SeasonUi> = emptyList(),
    val episodes: List<EpisodeUi> = emptyList(),
    val rawEpisodes: List<BaseItemDto> = emptyList(),
    val people: List<PersonUi> = emptyList(),
    val error: String? = null
)

/**
 * 电影/剧集详情状态管理（DESIGN §1.2, §2, §3.2-B/C）。
 */
class DetailViewModel(
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val swrCache: SwrCache<String, Any>
) : ViewModel() {

    private val _uiState = MutableStateFlow(DetailUiState(loading = true))
    val uiState: StateFlow<DetailUiState> = _uiState.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    private var serverUrl: String = ""
    private var userId: String = ""
    private var seriesId: String = ""

    fun loadDetail(itemId: String) {
        viewModelScope.launch {
            _uiState.value = DetailUiState(loading = true)
            try {
                val session = authStore.currentSession() ?: authStore.load()
                    ?: throw IllegalStateException("会话已失效")
                serverUrl = session.serverUrl
                userId = session.userId

                val detail = apiClient.getItemDetail(session.userId, itemId)
                val posterUrl = detail.imageTags?.get("Primary")?.let { tag ->
                    ImageUrlBuilder.primary(session.serverUrl, detail.id, tag)
                }
                val backdropUrl = detail.backdropImageTags?.firstOrNull()?.let { tag ->
                    ImageUrlBuilder.backdrop(session.serverUrl, detail.id, tag)
                } ?: detail.parentBackdropImageTags?.firstOrNull()?.let { tag ->
                    val parentId = detail.parentBackdropItemId ?: detail.seriesId
                    parentId?.let { ImageUrlBuilder.backdrop(session.serverUrl, it, tag) }
                }

                val badges = detail.mediaSources?.firstOrNull()?.let {
                    MediaBadgeResolver.resolve(it)
                } ?: emptyList()

                val people = mapPeople(detail, session.serverUrl)

                var seasonsUi = emptyList<SeasonUi>()
                var rawEps = emptyList<BaseItemDto>()
                var episodesUi = emptyList<EpisodeUi>()

                if (detail.type.equals("Series", ignoreCase = true)) {
                    seriesId = detail.id
                    val seasonDtos = apiClient.getSeasons(detail.id, session.userId).items.orEmpty()
                    val selectedSeason = seasonDtos.firstOrNull { it.userData?.played != true }
                        ?: seasonDtos.firstOrNull()
                    if (selectedSeason != null) {
                        seasonsUi = seasonDtos.map { s ->
                            SeasonUi(
                                id = s.id,
                                title = s.name ?: "第${s.indexNumber ?: 1}季",
                                selected = s.id == selectedSeason.id
                            )
                        }
                        rawEps = apiClient.getEpisodes(detail.id, session.userId, selectedSeason.id).items.orEmpty()
                        episodesUi = rawEps.map { it.toEpisodeUi(session.serverUrl) }
                    }
                }

                _uiState.value = DetailUiState(
                    loading = false,
                    item = detail,
                    posterUrl = posterUrl,
                    backdropUrl = backdropUrl,
                    badges = badges,
                    seasons = seasonsUi,
                    episodes = episodesUi,
                    rawEpisodes = rawEps,
                    people = people,
                    error = null
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.value = DetailUiState(
                    loading = false,
                    error = t.message ?: "加载详情失败"
                )
            }
        }
    }

    fun selectSeason(seasonId: String) {
        if (seriesId.isBlank() || userId.isBlank()) return
        viewModelScope.launch {
            try {
                val rawEps = apiClient.getEpisodes(seriesId, userId, seasonId).items.orEmpty()
                val updatedSeasons = _uiState.value.seasons.map { s ->
                    s.copy(selected = s.id == seasonId)
                }
                _uiState.value = _uiState.value.copy(
                    seasons = updatedSeasons,
                    rawEpisodes = rawEps,
                    episodes = rawEps.map { it.toEpisodeUi(serverUrl) }
                )
            } catch (_: Throwable) {
                // 切季网络失败保留当前季列表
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
            val ep = state.rawEpisodes.firstOrNull { it.userData?.played != true }
                ?: state.rawEpisodes.firstOrNull()
                ?: return null
            val ticks = if (restart) 0L else ep.userData?.playbackPositionTicks
            return ep.id to ticks
        }
        val ticks = if (restart) 0L else item.userData?.playbackPositionTicks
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

    private fun BaseItemDto.toEpisodeUi(server: String): EpisodeUi {
        val thumbTag = imageTags?.get("Primary")
        val url = thumbTag?.let { ImageUrlBuilder.primary(server, id, it, fillWidth = 320) }
        return EpisodeUi(
            id = id,
            indexNumber = indexNumber,
            title = name.orEmpty(),
            overview = overview,
            thumbUrl = url,
            playedPercentage = userData?.playedPercentage
        )
    }

    companion object {
        private const val MAX_ACTORS = 20
    }
}
