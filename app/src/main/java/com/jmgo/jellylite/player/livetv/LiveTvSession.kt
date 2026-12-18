package com.jmgo.jellylite.player.livetv

import android.content.Context
import android.util.Log
import android.view.Surface
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.JellyfinUrls
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaSourceInfo
import com.jmgo.jellylite.core.network.dto.PlaybackInfoRequest
import com.jmgo.jellylite.player.PlaybackCoordinator
import com.jmgo.jellylite.player.engine.EngineState
import com.jmgo.jellylite.player.engine.PlaybackMode
import com.jmgo.jellylite.player.mpv.MpvEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 直播电视会话管理（DESIGN §1.2, §2, §3.2-F, §4.2）。
 *
 * 切台或退出直播播放页时，必先异步调用 `POST /LiveTv/LiveStreams/Close?liveStreamId={lsId}`
 * 释放服务端 Tuner 连接数，避免后续黑屏。
 */
class LiveTvSession(
    private val context: Context,
    private val mpvEngine: MpvEngine,
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val coordinator: PlaybackCoordinator,
    private val scope: CoroutineScope
) {

    var currentChannel: BaseItemDto? = null
        private set

    var activeLiveStreamId: String? = null
        private set

    private var currentSurface: Surface? = null
    private var surfaceWidth: Int = 0
    private var surfaceHeight: Int = 0
    private var surfaceAttached: Boolean = false

    private val _currentChannelState = MutableStateFlow<BaseItemDto?>(null)
    val currentChannelState: StateFlow<BaseItemDto?> = _currentChannelState.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val errorEvents: SharedFlow<String> = _errorEvents.asSharedFlow()

    val engineState: StateFlow<EngineState> = mpvEngine.state

    init {
        coordinator.onCloseLiveTv = { closeCurrentInternal() }
    }

    fun attachSurface(surface: Surface, width: Int, height: Int) {
        currentSurface = surface
        surfaceWidth = width
        surfaceHeight = height
        if (mpvEngine.state.value.mode == PlaybackMode.LIVE_TV && !surfaceAttached) {
            mpvEngine.attachSurface(surface)
            mpvEngine.setSurfaceSize(width, height)
            surfaceAttached = true
        }
    }

    fun updateSurfaceSize(width: Int, height: Int) {
        surfaceWidth = width
        surfaceHeight = height
        if (surfaceAttached) {
            mpvEngine.setSurfaceSize(width, height)
        }
    }

    fun detachSurface() {
        currentSurface = null
        if (surfaceAttached) {
            mpvEngine.detachSurface()
            surfaceAttached = false
        }
    }

    suspend fun openChannel(channel: BaseItemDto) {
        // 先立即切频道与节目展示状态，再异步释放旧流并起新流（DESIGN §5）
        currentChannel = channel
        _currentChannelState.value = channel
        _isLoading.value = true

        val oldStreamId = activeLiveStreamId
        activeLiveStreamId = null
        if (!oldStreamId.isNullOrBlank()) {
            scope.launch {
                runCatching { apiClient.closeLiveStream(oldStreamId) }
                    .onFailure { Log.w(TAG, "关闭旧直播流失败: ${it.message}") }
            }
        }

        try {
            val session = authStore.currentSession() ?: authStore.load()
                ?: throw IllegalStateException("会话已失效")

            coordinator.prepareForLiveTv()

            val info = apiClient.getLivePlaybackInfo(
                channelId = channel.id,
                request = PlaybackInfoRequest(
                    userId = session.userId,
                    autoOpenLiveStream = true
                )
            )
            val source = info.mediaSources?.firstOrNull()
                ?: throw IllegalStateException("频道未返回可用的直播流")

            activeLiveStreamId = source.liveStreamId
            val streamUrl = resolveStreamUrl(session.serverUrl, channel.id, source)

            mpvEngine.ensureInitialized(context)
            mpvEngine.setMode(PlaybackMode.LIVE_TV)
            currentSurface?.let { s ->
                if (!surfaceAttached) {
                    mpvEngine.attachSurface(s)
                    mpvEngine.setSurfaceSize(surfaceWidth, surfaceHeight)
                    surfaceAttached = true
                }
            }
            mpvEngine.loadFile(
                url = streamUrl,
                startSec = null,
                headers = mapOf("X-Emby-Token" to session.accessToken)
            )
            _isLoading.value = false
        } catch (ce: CancellationException) {
            _isLoading.value = false
            throw ce
        } catch (t: Throwable) {
            _isLoading.value = false
            _errorEvents.tryEmit(t.message ?: "频道起播失败")
        }
    }

    suspend fun zap(channels: List<BaseItemDto>, delta: Int) {
        if (channels.isEmpty()) return
        val curIdx = channels.indexOfFirst { it.id == currentChannel?.id }
        val nextIdx = if (curIdx < 0) {
            0
        } else {
            ((curIdx + delta) % channels.size + channels.size) % channels.size
        }
        openChannel(channels[nextIdx])
    }

    suspend fun closeCurrent() {
        closeCurrentInternal()
    }

    private fun closeCurrentInternal() {
        val oldStreamId = activeLiveStreamId
        activeLiveStreamId = null
        currentChannel = null
        _currentChannelState.value = null
        _isLoading.value = false

        if (mpvEngine.state.value.mode == PlaybackMode.LIVE_TV) {
            mpvEngine.stop()
        }
        if (surfaceAttached) {
            mpvEngine.detachSurface()
            surfaceAttached = false
        }
        if (!oldStreamId.isNullOrBlank()) {
            scope.launch {
                runCatching { apiClient.closeLiveStream(oldStreamId) }
                    .onFailure { Log.w(TAG, "关闭直播流失败: ${it.message}") }
            }
        }
    }

    companion object {
        private const val TAG = "LiveTvSession"

        fun resolveStreamUrl(
            serverUrl: String,
            channelId: String,
            source: MediaSourceInfo
        ): String {
            val path = source.path
            if (!path.isNullOrBlank() &&
                (path.startsWith("http://", ignoreCase = true) ||
                    path.startsWith("https://", ignoreCase = true)) &&
                source.supportsDirectPlay != false &&
                source.liveStreamId.isNullOrBlank()
            ) {
                return path
            }
            return JellyfinUrls.liveStream(
                serverUrl = serverUrl,
                channelId = channelId,
                liveStreamId = source.liveStreamId.orEmpty(),
                mediaSourceId = source.id
            )
        }
    }
}
