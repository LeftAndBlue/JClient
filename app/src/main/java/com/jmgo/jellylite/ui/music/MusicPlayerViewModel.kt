package com.jmgo.jellylite.ui.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.LyricLine
import com.jmgo.jellylite.player.music.MusicPlayer
import com.jmgo.jellylite.player.music.RepeatMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class MusicPlayerUiState(
    val track: BaseItemDto? = null,
    val coverUrl: String? = null,
    val queueIndex: Int = -1,
    val queueSize: Int = 0,
    val paused: Boolean = false,
    val positionSec: Double = 0.0,
    val durationSec: Double = 0.0,
    val repeatMode: RepeatMode = RepeatMode.ALL,
    val shuffle: Boolean = false,
    val lyrics: List<LyricLine> = emptyList(),
    val activeLyricIndex: Int = -1
)

/**
 * 音乐歌词与封面播放页状态管理（DESIGN §1.2 & §3.2-E）。
 */
class MusicPlayerViewModel(
    private val musicPlayer: MusicPlayer,
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val appScope: CoroutineScope
) : ViewModel() {

    private val _uiState = MutableStateFlow(MusicPlayerUiState())
    val uiState: StateFlow<MusicPlayerUiState> = _uiState.asStateFlow()

    private var lyricsJob: Job? = null
    private var loadedTrackId: String? = null

    init {
        viewModelScope.launch {
            musicPlayer.nowPlaying.collect { track ->
                onTrackChanged(track)
            }
        }
        viewModelScope.launch {
            musicPlayer.engineState.collect { engine ->
                val cur = _uiState.value
                val posTicks = (engine.positionSec * TICKS_PER_SECOND).toLong().coerceAtLeast(0L)
                val activeIdx = findActiveLyricIndex(cur.lyrics, posTicks)
                _uiState.value = cur.copy(
                    paused = engine.paused,
                    positionSec = engine.positionSec,
                    durationSec = engine.durationSec,
                    activeLyricIndex = activeIdx,
                    queueIndex = musicPlayer.queue.currentIndex,
                    queueSize = musicPlayer.queue.items.size,
                    repeatMode = musicPlayer.queue.repeatMode,
                    shuffle = musicPlayer.queue.shuffle
                )
            }
        }
    }

    private fun onTrackChanged(track: BaseItemDto?) {
        if (track == null) {
            loadedTrackId = null
            lyricsJob?.cancel()
            _uiState.value = MusicPlayerUiState(
                repeatMode = musicPlayer.queue.repeatMode,
                shuffle = musicPlayer.queue.shuffle
            )
            return
        }

        val session = authStore.currentSession()
        val cover = session?.let { s ->
            ImageUrlBuilder.primary(
                serverUrl = s.serverUrl,
                itemId = track.id,
                tag = track.imageTags?.get("Primary"),
                fillWidth = 480
            )
        }
        val engine = musicPlayer.engineState.value
        _uiState.value = _uiState.value.copy(
            track = track,
            coverUrl = cover,
            queueIndex = musicPlayer.queue.currentIndex,
            queueSize = musicPlayer.queue.items.size,
            paused = engine.paused,
            positionSec = engine.positionSec,
            durationSec = engine.durationSec,
            repeatMode = musicPlayer.queue.repeatMode,
            shuffle = musicPlayer.queue.shuffle,
            lyrics = if (loadedTrackId == track.id) _uiState.value.lyrics else emptyList(),
            activeLyricIndex = if (loadedTrackId == track.id) _uiState.value.activeLyricIndex else -1
        )
        if (loadedTrackId != track.id) {
            loadedTrackId = track.id
            loadLyrics(track.id)
        }
    }

    fun loadLyrics(itemId: String) {
        lyricsJob?.cancel()
        lyricsJob = viewModelScope.launch {
            val loaded = try {
                apiClient.getLyrics(itemId).lyrics.orEmpty()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyList()
            }
            if (_uiState.value.track?.id == itemId) {
                val posTicks = (_uiState.value.positionSec * TICKS_PER_SECOND).toLong().coerceAtLeast(0L)
                _uiState.value = _uiState.value.copy(
                    lyrics = loaded,
                    activeLyricIndex = findActiveLyricIndex(loaded, posTicks)
                )
            }
        }
    }

    fun togglePause() {
        musicPlayer.togglePause()
    }

    fun next() {
        appScope.launch { musicPlayer.next() }
    }

    fun prev() {
        appScope.launch { musicPlayer.prev() }
    }

    fun seekAbsolute(seconds: Double) {
        musicPlayer.seekAbsolute(seconds)
    }

    fun cycleRepeatMode() {
        val next = musicPlayer.cycleRepeatMode()
        _uiState.value = _uiState.value.copy(repeatMode = next)
    }

    fun toggleShuffle() {
        val next = musicPlayer.toggleShuffle()
        _uiState.value = _uiState.value.copy(shuffle = next)
    }

    companion object {
        private const val TICKS_PER_SECOND = 10_000_000.0

        /**
         * 返回小于等于当前播放 ticks 的最后一条时间戳歌词索引；无时间戳或未到首句返回 -1。
         */
        fun findActiveLyricIndex(lines: List<LyricLine>, positionTicks: Long): Int {
            var active = -1
            for (i in lines.indices) {
                val start = lines[i].start ?: continue
                if (start <= positionTicks) {
                    active = i
                }
            }
            return active
        }
    }
}
