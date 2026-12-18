package com.jmgo.jellylite.player.music

import android.content.Context
import android.media.AudioAttributes
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.JellyfinUrls
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.player.PlaybackCoordinator
import com.jmgo.jellylite.player.audio.AudioFocusController
import com.jmgo.jellylite.player.engine.EngineEvent
import com.jmgo.jellylite.player.engine.EngineState
import com.jmgo.jellylite.player.engine.PlaybackMode
import com.jmgo.jellylite.player.mpv.MpvEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 音乐播放器（DESIGN §1.2, §2, §4.2）。
 * 复用 MpvEngine(vid=no) 无损直放，退回浏览页保持运行并由底部迷你栏控制。
 */
class MusicPlayer(
    private val context: Context,
    private val mpvEngine: MpvEngine,
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val coordinator: PlaybackCoordinator,
    private val scope: CoroutineScope
) {

    val queue: MusicQueue = MusicQueue()

    private val _nowPlaying = MutableStateFlow<BaseItemDto?>(null)
    val nowPlaying: StateFlow<BaseItemDto?> = _nowPlaying.asStateFlow()

    val engineState: StateFlow<EngineState> = mpvEngine.state

    private val audioFocus = AudioFocusController(
        context = context,
        contentType = AudioAttributes.CONTENT_TYPE_MUSIC,
        onPauseRequested = {
            if (_nowPlaying.value != null && !mpvEngine.state.value.paused) {
                mpvEngine.setPaused(true)
            }
        },
        onResumeRequested = {
            if (_nowPlaying.value != null && mpvEngine.state.value.paused) {
                mpvEngine.setPaused(false)
            }
        }
    )

    init {
        coordinator.onStopMusic = { stopInternal() }
        scope.launch {
            mpvEngine.events.collect { event ->
                if (mpvEngine.state.value.mode == PlaybackMode.MUSIC &&
                    event is EngineEvent.EndFile &&
                    event.reason == 0 &&
                    _nowPlaying.value != null
                ) {
                    next()
                }
            }
        }
    }

    suspend fun playQueue(tracks: List<BaseItemDto>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        coordinator.prepareForMusic()
        mpvEngine.ensureInitialized(context)
        mpvEngine.setMode(PlaybackMode.MUSIC)
        audioFocus.requestFocus()
        queue.replace(tracks, startIndex)
        loadCurrent()
    }

    fun togglePause() {
        if (_nowPlaying.value == null) return
        if (mpvEngine.state.value.paused) {
            audioFocus.requestFocus()
        }
        mpvEngine.togglePause()
    }

    fun seekAbsolute(seconds: Double) {
        if (_nowPlaying.value == null) return
        mpvEngine.seekAbsolute(seconds)
    }

    fun seekRelative(seconds: Double) {
        if (_nowPlaying.value == null) return
        mpvEngine.seekRelative(seconds)
    }

    suspend fun next() {
        val track = queue.next()
        if (track == null) {
            stop()
        } else {
            loadCurrent()
        }
    }

    suspend fun prev() {
        val track = queue.prev() ?: return
        loadCurrent()
    }

    suspend fun jump(index: Int) {
        queue.jump(index) ?: return
        loadCurrent()
    }

    fun cycleRepeatMode(): RepeatMode {
        val nextMode = when (queue.repeatMode) {
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
            RepeatMode.OFF -> RepeatMode.ALL
        }
        queue.repeatMode = nextMode
        return nextMode
    }

    fun toggleShuffle(): Boolean {
        queue.shuffle = !queue.shuffle
        return queue.shuffle
    }

    fun stop() {
        stopInternal()
    }

    private fun stopInternal() {
        audioFocus.abandonFocus()
        val wasMusic = _nowPlaying.value != null || mpvEngine.state.value.mode == PlaybackMode.MUSIC
        queue.clear()
        _nowPlaying.value = null
        if (wasMusic && mpvEngine.state.value.mode == PlaybackMode.MUSIC) {
            mpvEngine.stop()
        }
    }

    private suspend fun loadCurrent() {
        val track = queue.current() ?: return
        val session = authStore.currentSession() ?: authStore.load() ?: return
        val url = apiClient.audioStreamUrl(session.serverUrl, track.id)
        val headers = if (JellyfinUrls.isSameOrigin(url, session.serverUrl)) {
            mapOf("X-Emby-Token" to session.accessToken)
        } else {
            emptyMap()
        }
        _nowPlaying.value = track
        mpvEngine.loadFile(
            url = url,
            startSec = null,
            headers = headers
        )
    }
}
