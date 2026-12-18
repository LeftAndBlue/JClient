package com.jmgo.jellylite.ui.player

import android.graphics.Bitmap
import android.view.Surface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.player.engine.EngineEvent
import com.jmgo.jellylite.player.engine.EngineState
import com.jmgo.jellylite.player.engine.PlaybackEngine
import com.jmgo.jellylite.player.trickplay.TrickplayFrame
import com.jmgo.jellylite.player.trickplay.TrickplayFrameLocator
import com.jmgo.jellylite.player.trickplay.TrickplayRepository
import com.jmgo.jellylite.player.video.VideoPlaybackController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TrickplayPreviewUi(
    val bitmap: Bitmap,
    val frame: TrickplayFrame
)

sealed class PlayerUiEvent {
    data class ShowToast(val message: String) : PlayerUiEvent()
    data object ExitPlayer : PlayerUiEvent()
}

/**
 * 全屏视频播放页状态管理（DESIGN §1.2, §3.2-H, §4.2, §5）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModel(
    private val controller: VideoPlaybackController,
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val trickplayRepository: TrickplayRepository
) : ViewModel() {

    val activeEngine: StateFlow<PlaybackEngine?> = controller.activeEngine

    val engineState: StateFlow<EngineState> = controller.activeEngine
        .flatMapLatest { engine -> engine?.state ?: emptyFlow() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EngineState())

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _previewState = MutableStateFlow<TrickplayPreviewUi?>(null)
    val previewState: StateFlow<TrickplayPreviewUi?> = _previewState.asStateFlow()

    private val _uiEvents = MutableSharedFlow<PlayerUiEvent>(extraBufferCapacity = 16)
    val uiEvents: SharedFlow<PlayerUiEvent> = _uiEvents.asSharedFlow()

    private var pendingItem: BaseItemDto? = null
    private var pendingResumeTicks: Long? = null
    private var surfaceReady = false
    private var playbackStarted = false
    private var currentServerUrl: String = ""

    init {
        bindPlayback()
    }

    fun bindPlayback() {
        viewModelScope.launch {
            controller.activeEngine
                .flatMapLatest { engine -> engine?.events ?: emptyFlow() }
                .collect { event ->
                    when (event) {
                        is EngineEvent.FileLoaded -> {
                            _isLoading.value = false
                        }
                        is EngineEvent.EndFile -> {
                            if (event.reason == 0) {
                                val hasNext = runCatching { controller.playNext() }.getOrDefault(false)
                                if (!hasNext) {
                                    _uiEvents.tryEmit(PlayerUiEvent.ExitPlayer)
                                }
                            }
                        }
                        is EngineEvent.Error -> {
                            _isLoading.value = false
                            _uiEvents.tryEmit(
                                PlayerUiEvent.ShowToast(event.message ?: "播放失败")
                            )
                        }
                        is EngineEvent.PlaybackRestart -> Unit
                    }
                }
        }
    }

    fun prepare(itemId: String, resumeTicks: Long?) {
        if (pendingItem?.id == itemId) return
        pendingResumeTicks = resumeTicks
        _isLoading.value = true

        viewModelScope.launch {
            try {
                val session = authStore.currentSession() ?: authStore.load()
                    ?: throw IllegalStateException("会话已失效")
                currentServerUrl = session.serverUrl
                pendingItem = apiClient.getItemDetail(session.userId, itemId)
                tryStartIfReady()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _isLoading.value = false
                _uiEvents.tryEmit(PlayerUiEvent.ShowToast(t.message ?: "加载媒体信息失败"))
            }
        }
    }

    fun onSurfaceReady(surface: Surface, width: Int, height: Int) {
        surfaceReady = true
        controller.attachSurface(surface, width, height)
        tryStartIfReady()
    }

    fun onSurfaceSizeChanged(width: Int, height: Int) {
        controller.updateSurfaceSize(width, height)
    }

    fun onSurfaceDestroyed() {
        surfaceReady = false
        controller.detachSurface()
    }

    private fun tryStartIfReady() {
        val item = pendingItem ?: return
        if (!surfaceReady || playbackStarted) return
        playbackStarted = true

        viewModelScope.launch {
            try {
                val choice = controller.play(item, resumeTicks = pendingResumeTicks)
                choice.warning?.let { warn ->
                    _uiEvents.tryEmit(PlayerUiEvent.ShowToast(warn))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                playbackStarted = false
                _isLoading.value = false
                _uiEvents.tryEmit(PlayerUiEvent.ShowToast(t.message ?: "起播失败"))
            }
        }
    }

    fun onSeekPreview(positionMs: Long) {
        val item = controller.currentItem.value ?: pendingItem ?: return
        if (currentServerUrl.isBlank()) return
        val mediaSourceId = item.mediaSources?.firstOrNull()?.id
        val info = trickplayRepository.selectInfo(item, mediaSourceId) ?: run {
            _previewState.value = null
            return
        }
        val frame = TrickplayFrameLocator.locate(info, positionMs) ?: run {
            _previewState.value = null
            return
        }
        val width = info.width ?: return

        viewModelScope.launch {
            val bitmap = trickplayRepository.loadTile(
                serverUrl = currentServerUrl,
                itemId = item.id,
                width = width,
                tileIndex = frame.tileIndex,
                mediaSourceId = mediaSourceId
            )
            if (bitmap != null) {
                _previewState.value = TrickplayPreviewUi(bitmap = bitmap, frame = frame)
                trickplayRepository.prefetchAround(
                    serverUrl = currentServerUrl,
                    itemId = item.id,
                    info = info,
                    centerTileIndex = frame.tileIndex,
                    mediaSourceId = mediaSourceId
                )
            }
        }
    }

    fun commitSeek(positionSec: Double) {
        _previewState.value = null
        controller.activeEngine.value?.seekAbsolute(positionSec)
    }

    fun clearPreview() {
        _previewState.value = null
    }

    fun togglePause() {
        controller.activeEngine.value?.togglePause()
    }

    fun switchAudio(trackId: Int) {
        controller.switchAudio(trackId)
    }

    fun switchSubtitle(trackId: Int) {
        controller.switchSubtitle(trackId)
    }

    fun setSpeed(speed: Double) {
        controller.setSpeed(speed)
    }

    fun episodes(): List<BaseItemDto> = controller.episodes

    fun playEpisode(episode: BaseItemDto) {
        _isLoading.value = true
        viewModelScope.launch {
            runCatching {
                val choice = controller.play(episode, resumeTicks = 0L)
                choice.warning?.let { _uiEvents.tryEmit(PlayerUiEvent.ShowToast(it)) }
            }.onFailure { t ->
                _isLoading.value = false
                _uiEvents.tryEmit(PlayerUiEvent.ShowToast(t.message ?: "切换剧集失败"))
            }
        }
    }

    fun stopPlayback() {
        playbackStarted = false
        controller.stop()
        trickplayRepository.clear()
    }
}
