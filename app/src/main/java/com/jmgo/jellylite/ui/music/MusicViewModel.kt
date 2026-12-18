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

    fun loadAlbums(libraryId: String) {
        loadJob?.cancel()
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
                        limit = 100
                    )
                )
                val items = result.items.orEmpty()
                val posters = items.map { item ->
                    PosterItemUi(
                        id = item.id,
                        title = item.name.orEmpty(),
                        year = item.productionYear,
                        rating = item.communityRating,
                        imageUrl = ImageUrlBuilder.primary(
                            serverUrl = session.serverUrl,
                            itemId = item.id,
                            tag = item.imageTags?.get("Primary")
                        ),
                        isFavorite = item.userData?.isFavorite == true,
                        played = item.userData?.played == true
                    )
                }
                _uiState.value = MusicUiState(
                    mode = MusicBrowseMode.ALBUMS,
                    loading = false,
                    albums = posters,
                    albumItems = items
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.value = MusicUiState(
                    mode = MusicBrowseMode.ALBUMS,
                    loading = false,
                    error = t.message ?: "音乐专辑加载失败"
                )
            }
        }
    }

    fun loadAllTracks(libraryId: String) {
        loadJob?.cancel()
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
                        limit = 150
                    )
                )
                val items = result.items.orEmpty()
                _uiState.value = MusicUiState(
                    mode = MusicBrowseMode.ALL_TRACKS,
                    loading = false,
                    tracks = mapTracks(items),
                    rawTracks = items
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.value = MusicUiState(
                    mode = MusicBrowseMode.ALL_TRACKS,
                    loading = false,
                    error = t.message ?: "曲目加载失败"
                )
            }
        }
    }

    fun loadAlbumTracks(albumId: String, albumName: String = "") {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                mode = MusicBrowseMode.ALBUM_TRACKS,
                albumTitle = albumName,
                loading = true,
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
                    tracks = mapTracks(items),
                    rawTracks = items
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

    fun playTracks(tracks: List<BaseItemDto>, startIndex: Int) {
        if (tracks.isEmpty()) return
        appScope.launch {
            musicPlayer.playQueue(tracks, startIndex)
        }
    }

    private fun mapTracks(items: List<BaseItemDto>): List<TrackItemUi> {
        return items.mapIndexed { idx, item ->
            val trackNo = item.indexNumber ?: (idx + 1)
            val artist = item.albumArtist ?: item.album ?: ""
            val durationSec = ((item.runTimeTicks ?: 0L) / 10_000_000L).coerceAtLeast(0L)
            val mins = durationSec / 60L
            val secs = durationSec % 60L
            TrackItemUi(
                indexLabel = String.format(Locale.US, "%02d", trackNo),
                title = item.name.orEmpty(),
                subtitle = artist,
                durationText = if (durationSec > 0L) {
                    String.format(Locale.US, "%02d:%02d", mins, secs)
                } else {
                    "--:--"
                },
                item = item
            )
        }
    }
}
