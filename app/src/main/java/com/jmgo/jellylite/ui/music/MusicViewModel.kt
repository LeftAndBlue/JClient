package com.jmgo.jellylite.ui.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.ItemQuery
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.player.music.MusicPlayer
import com.jmgo.jellylite.ui.common.PosterItemUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

enum class MusicBrowseMode {
    ALBUMS,
    ALL_TRACKS,
    ALBUM_TRACKS
}

data class TrackItemUi(
    val indexLabel: String,
    val title: String,
    val subtitle: String,
    val durationText: String,
    val item: BaseItemDto
)

data class MusicUiState(
    val mode: MusicBrowseMode = MusicBrowseMode.ALBUMS,
    val albumTitle: String = "",
    val loading: Boolean = false,
    val albums: List<PosterItemUi> = emptyList(),
    val albumItems: List<BaseItemDto> = emptyList(),
    val tracks: List<TrackItemUi> = emptyList(),
    val rawTracks: List<BaseItemDto> = emptyList(),
    val hasMore: Boolean = false,
    val error: String? = null
)

/**
 * 音乐库浏览状态管理（DESIGN §1.2, §2, §3.2-E）。
 */
class MusicViewModel(
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val musicPlayer: MusicPlayer,
    private val appScope: CoroutineScope
) : ViewModel() {

    private val _uiState = MutableStateFlow(MusicUiState(loading = true))
    val uiState: StateFlow<MusicUiState> = _uiState.asStateFlow()

    val nowPlaying: StateFlow<BaseItemDto?> = musicPlayer.nowPlaying

    private var loadJob: Job? = null
    private var isPaging = false
    private var currentLibraryId: String = ""

    fun loadAlbums(libraryId: String) {
        currentLibraryId = libraryId
        loadJob?.cancel()
        isPaging = true
        loadJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                mode = MusicBrowseMode.ALBUMS,
                albumTitle = "",
                loading = true,
                error = null
            )
            try {
                val session = authStore.currentSession() ?: authStore.load()
                    ?: throw IllegalStateException("未登录")
                val result = apiClient.getItems(
                    userId = session.userId,
                    query = ItemQuery(
                        parentId = libraryId.ifBlank { null },
                        includeItemTypes = listOf("MusicAlbum"),
                        sortBy = "SortName",
                        sortOrder = "Ascending",
                        startIndex = 0,
                        limit = PAGE_SIZE
                    )
                )
                val items = result.items.orEmpty()
                val posters = items.map { it.toAlbumPoster(session.serverUrl) }
                val total = result.totalRecordCount ?: items.size
                _uiState.value = MusicUiState(
                    mode = MusicBrowseMode.ALBUMS,
                    loading = false,
                    albums = posters,
                    albumItems = items,
                    hasMore = items.isNotEmpty() && items.size < total
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.value = MusicUiState(
                    mode = MusicBrowseMode.ALBUMS,
                    loading = false,
                    error = t.message ?: "音乐专辑加载失败"
                )
            } finally {
                isPaging = false
            }
        }
    }

    fun loadAllTracks(libraryId: String) {
        currentLibraryId = libraryId
        loadJob?.cancel()
        isPaging = true
        loadJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                mode = MusicBrowseMode.ALL_TRACKS,
                albumTitle = "",
                loading = true,
                error = null
            )
            try {
                val session = authStore.currentSession() ?: authStore.load()
                    ?: throw IllegalStateException("未登录")
                val result = apiClient.getItems(
                    userId = session.userId,
                    query = ItemQuery(
                        parentId = libraryId.ifBlank { null },
                        includeItemTypes = listOf("Audio"),
                        sortBy = "SortName",
                        sortOrder = "Ascending",
                        startIndex = 0,
                        limit = PAGE_SIZE
                    )
                )
                val items = result.items.orEmpty()
                val total = result.totalRecordCount ?: items.size
                _uiState.value = MusicUiState(
                    mode = MusicBrowseMode.ALL_TRACKS,
                    loading = false,
                    tracks = mapTracks(items, useListIndex = true),
                    rawTracks = items,
                    hasMore = items.isNotEmpty() && items.size < total
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.value = MusicUiState(
                    mode = MusicBrowseMode.ALL_TRACKS,
                    loading = false,
                    error = t.message ?: "曲目加载失败"
                )
            } finally {
                isPaging = false
            }
        }
    }

    fun loadNextPage() {
        val state = _uiState.value
        if (isPaging || state.loading || !state.hasMore) return
        if (state.mode != MusicBrowseMode.ALBUMS && state.mode != MusicBrowseMode.ALL_TRACKS) return

        isPaging = true
        val targetMode = state.mode
        val startIndex = if (targetMode == MusicBrowseMode.ALBUMS) state.albumItems.size else state.rawTracks.size

        loadJob = viewModelScope.launch {
            try {
                val session = authStore.currentSession() ?: authStore.load() ?: return@launch
                val includeType = if (targetMode == MusicBrowseMode.ALBUMS) "MusicAlbum" else "Audio"
                val result = apiClient.getItems(
                    userId = session.userId,
                    query = ItemQuery(
                        parentId = currentLibraryId.ifBlank { null },
                        includeItemTypes = listOf(includeType),
                        sortBy = "SortName",
                        sortOrder = "Ascending",
                        startIndex = startIndex,
                        limit = PAGE_SIZE
                    )
                )
                val cur = _uiState.value
                if (cur.mode != targetMode) return@launch
                val newItems = result.items.orEmpty()
                if (targetMode == MusicBrowseMode.ALBUMS) {
                    val mergedRaw = cur.albumItems + newItems
                    val mergedPosters = cur.albums + newItems.map { it.toAlbumPoster(session.serverUrl) }
                    val total = result.totalRecordCount ?: mergedRaw.size
                    _uiState.value = cur.copy(
                        albums = mergedPosters,
                        albumItems = mergedRaw,
                        hasMore = newItems.isNotEmpty() && mergedRaw.size < total
                    )
                } else {
                    val mergedRaw = cur.rawTracks + newItems
                    val total = result.totalRecordCount ?: mergedRaw.size
                    _uiState.value = cur.copy(
                        tracks = mapTracks(mergedRaw, useListIndex = true),
                        rawTracks = mergedRaw,
                        hasMore = newItems.isNotEmpty() && mergedRaw.size < total
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // 分页失败保留已加载条目
            } finally {
                isPaging = false
            }
        }
    }

    fun loadAlbumTracks(albumId: String, albumName: String = "") {
        loadJob?.cancel()
        isPaging = false
        loadJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                mode = MusicBrowseMode.ALBUM_TRACKS,
                albumTitle = albumName,
                loading = true,
                hasMore = false,
                error = null
            )
            try {
                val session = authStore.currentSession() ?: authStore.load()
                    ?: throw IllegalStateException("未登录")
                val result = apiClient.getAlbumTracks(
                    userId = session.userId,
                    albumId = albumId
                )
                val items = result.items.orEmpty()
                _uiState.value = MusicUiState(
                    mode = MusicBrowseMode.ALBUM_TRACKS,
                    albumTitle = albumName,
                    loading = false,
                    tracks = mapTracks(items, useListIndex = true),
                    rawTracks = items,
                    hasMore = false
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.value = MusicUiState(
                    mode = MusicBrowseMode.ALBUM_TRACKS,
                    albumTitle = albumName,
                    loading = false,
                    error = t.message ?: "专辑曲目加载失败"
                )
            }
        }
    }

    private fun BaseItemDto.toAlbumPoster(serverUrl: String): PosterItemUi {
        val tag = imageTags?.get("Primary")?.takeIf { it.isNotBlank() }
        val url = tag?.let {
            ImageUrlBuilder.primary(serverUrl = serverUrl, itemId = id, tag = it)
        }
        return PosterItemUi(
            id = id,
            title = name.orEmpty(),
            year = productionYear,
            rating = communityRating,
            imageUrl = url,
            isFavorite = userData?.isFavorite == true,
            played = userData?.played == true,
            showUnwatchedBadge = false
        )
    }

    fun playTracks(tracks: List<BaseItemDto>, startIndex: Int) {
        if (tracks.isEmpty()) return
        appScope.launch {
            musicPlayer.playQueue(tracks, startIndex)
        }
    }

    private fun mapTracks(
        items: List<BaseItemDto>,
        useListIndex: Boolean = false
    ): List<TrackItemUi> {
        return items.mapIndexed { idx, item ->
            val trackNo = if (useListIndex) (idx + 1) else (item.indexNumber ?: (idx + 1))
            val artist = item.albumArtist?.takeIf { it.isNotBlank() }
            val album = item.album?.takeIf { it.isNotBlank() }
            val subtitle = when {
                artist != null && album != null -> "$artist · $album"
                artist != null -> artist
                album != null -> album
                else -> ""
            }
            val durationSec = ((item.runTimeTicks ?: 0L) / 10_000_000L).coerceAtLeast(0L)
            val mins = durationSec / 60L
            val secs = durationSec % 60L
            TrackItemUi(
                indexLabel = String.format(Locale.US, "%02d", trackNo),
                title = item.name.orEmpty(),
                subtitle = subtitle,
                durationText = if (durationSec > 0L) {
                    String.format(Locale.US, "%02d:%02d", mins, secs)
                } else {
                    "--:--"
                },
                item = item
            )
        }
    }

    companion object {
        private const val PAGE_SIZE = 60
    }
}
