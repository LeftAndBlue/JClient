package com.jmgo.jellylite.player.exo

import android.content.Context
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.SubtitleView
import com.jmgo.jellylite.player.engine.EngineEvent
import com.jmgo.jellylite.player.engine.EngineKind
import com.jmgo.jellylite.player.engine.EngineState
import com.jmgo.jellylite.player.engine.PlaybackEngine
import com.jmgo.jellylite.player.engine.PlaybackRequest
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient

/**
 * 杜比视界专用 Media3 ExoPlayer 内核（DESIGN §1.1, §4.3, §4.4）。
 *
 * - 仅用于 Profile 5 / Profile 8 杜比视界直放输出（使用 `OkHttpDataSource` 复用认证头与连接池）；
 * - 字幕通过 `androidx.media3.ui.SubtitleView` 渲染（支持 PGS/SRT，ASS 无特效排版为已知限制）；
 * - 音频直通在强制解码（DECODE）模式下需通过 `DefaultAudioSink` 禁用直通（DESIGN §4.4）。
 */
@OptIn(markerClass = [UnstableApi::class])
class ExoEngine(
    private val okHttpClient: OkHttpClient
) : PlaybackEngine {

    private var player: ExoPlayer? = null

    override val kind: EngineKind = EngineKind.EXO

    private val _state = MutableStateFlow(EngineState())
    override val state: StateFlow<EngineState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 16)
    override val events: SharedFlow<EngineEvent> = _events.asSharedFlow()

    override fun ensureInitialized(context: Context) {
        TODO("M1: 构建基于 OkHttpDataSource.Factory 与 DefaultAudioSink 的 ExoPlayer 实例 (DESIGN §4.3 & §4.4)")
    }

    override fun attachSurface(surface: Surface) {
        TODO("M1: 调用 player?.setVideoSurface(surface) (DESIGN §4.3)")
    }

    override fun detachSurface() {
        TODO("M1: 调用 player?.clearVideoSurface() 确保双内核互斥绑定 (DESIGN §4.3)")
    }

    fun attachSubtitleView(view: SubtitleView) {
        TODO("M1: 将 ExoPlayer Cue 事件绑定到 Media3 SubtitleView (DESIGN §4.3)")
    }

    override fun load(request: PlaybackRequest) {
        TODO("M1: 构造 MediaItem（含外挂字幕）并 prepare/play，支持 startSec 起播 (DESIGN §4.3)")
    }

    override fun togglePause() {
        TODO("M1: 切换 ExoPlayer playWhenReady (DESIGN §4.3)")
    }

    override fun setPaused(paused: Boolean) {
        TODO("M1: 设置 ExoPlayer playWhenReady = !paused (DESIGN §4.3)")
    }

    override fun seekRelative(seconds: Double) {
        TODO("M1: 相对跳转 seekTo (DESIGN §4.3)")
    }

    override fun seekAbsolute(seconds: Double) {
        TODO("M1: 绝对跳转 seekTo (DESIGN §4.3)")
    }

    override fun setAudioTrack(trackId: Int) {
        TODO("M1: 通过 TrackSelectionParameters 切换音轨 (DESIGN §4.3)")
    }

    override fun setSubtitleTrack(trackId: Int) {
        TODO("M1: 通过 TrackSelectionParameters 切换内嵌/外挂字幕 (DESIGN §4.3)")
    }

    override fun setSpeed(speed: Double) {
        TODO("M1: 设置 PlaybackParameters 倍速 (DESIGN §4.3)")
    }

    override fun stop() {
        TODO("M1: 停止 ExoPlayer 当前播放但保留可复用实例 (DESIGN §4.3)")
    }

    override fun release() {
        TODO("M1: 释放 ExoPlayer 实例 player?.release() (DESIGN §4.3)")
    }

    @Suppress("unused")
    private fun newDataSourceFactory(): OkHttpDataSource.Factory =
        OkHttpDataSource.Factory(okHttpClient)
}
