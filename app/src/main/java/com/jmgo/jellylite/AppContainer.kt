package com.jmgo.jellylite

import android.content.Context
import com.jmgo.jellylite.core.auth.AuthRepository
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.cache.DetailPrefetcher
import com.jmgo.jellylite.core.cache.FilterDictionaryCache
import com.jmgo.jellylite.core.cache.SwrCache
import com.jmgo.jellylite.core.network.AuthInterceptor
import com.jmgo.jellylite.core.network.HttpClientProvider
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.JsonProvider
import com.jmgo.jellylite.core.settings.PlaybackSettings
import com.jmgo.jellylite.core.telemetry.PlaybackTtffTracker
import com.jmgo.jellylite.core.update.ApkDownloader
import com.jmgo.jellylite.core.update.ApkInstaller
import com.jmgo.jellylite.core.update.UpdateChecker
import com.jmgo.jellylite.core.update.UpdatePreferences
import com.jmgo.jellylite.player.PlaybackCoordinator
import com.jmgo.jellylite.player.audio.AudioOutputPolicy
import com.jmgo.jellylite.player.capability.DeviceMediaCapabilities
import com.jmgo.jellylite.player.engine.EngineSelector
import com.jmgo.jellylite.player.exo.ExoEngine
import com.jmgo.jellylite.player.livetv.LiveTvSession
import com.jmgo.jellylite.player.mpv.MpvEngine
import com.jmgo.jellylite.player.music.MusicPlayer
import com.jmgo.jellylite.player.subtitle.SubtitleRepository
import com.jmgo.jellylite.player.subtitle.SubtitleSessionController
import com.jmgo.jellylite.player.trickplay.TrickplayRepository
import com.jmgo.jellylite.player.video.DirectPlayPreloader
import com.jmgo.jellylite.player.video.PlaybackReporter
import com.jmgo.jellylite.player.video.PlaybackSafetyGuard
import com.jmgo.jellylite.player.video.VideoPlaybackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * 轻量手写依赖容器（DESIGN §1.2），所有依赖均为懒加载，避免冷启动阻塞。
 */
class AppContainer(context: Context) {

    private val appContext: Context = context.applicationContext

    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val authStore: AuthStore by lazy { AuthStore(appContext) }

    val playbackSettings: PlaybackSettings by lazy { PlaybackSettings(appContext) }

    // 更新模块独立构造，不依赖含 AuthInterceptor 的 okHttpClient 与 authStore
    val updatePreferences: UpdatePreferences by lazy { UpdatePreferences(appContext) }

    val updateChecker: UpdateChecker by lazy {
        UpdateChecker(
            prefs = updatePreferences,
            json = json
        )
    }

    val apkDownloader: ApkDownloader by lazy { ApkDownloader(appContext) }

    val apkInstaller: ApkInstaller by lazy { ApkInstaller(appContext) }

    val authInterceptor: AuthInterceptor by lazy { AuthInterceptor(authStore) }

    val okHttpClient by lazy { HttpClientProvider.create(authInterceptor) }

    val json by lazy { JsonProvider.json }

    val apiClient: JellyfinApiClient by lazy {
        JellyfinApiClient(
            okHttpClient = okHttpClient,
            json = json,
            authStore = authStore
        )
    }

    val authRepository: AuthRepository by lazy {
        AuthRepository(
            authStore = authStore,
            apiClient = apiClient
        )
    }

    val filterDictionaryCache: FilterDictionaryCache by lazy { FilterDictionaryCache() }

    val swrCache: SwrCache<String, Any> by lazy { SwrCache(maxEntries = 128) }

    val detailPrefetcher: DetailPrefetcher by lazy {
        DetailPrefetcher(
            apiClient = apiClient,
            authStore = authStore,
            swrCache = swrCache,
            scope = appScope
        )
    }

    val deviceMediaCapabilities: DeviceMediaCapabilities by lazy {
        DeviceMediaCapabilities(appContext)
    }

    val audioOutputPolicy: AudioOutputPolicy by lazy {
        AudioOutputPolicy(
            capabilities = deviceMediaCapabilities,
            playbackSettings = playbackSettings
        )
    }

    val ttffTracker: PlaybackTtffTracker by lazy { PlaybackTtffTracker() }

    val mpvEngine: MpvEngine by lazy { MpvEngine() }

    val exoEngine: ExoEngine by lazy {
        ExoEngine(
            okHttpClient = okHttpClient,
            preloadedHeadProvider = { url -> directPlayPreloader.getCachedHead(url) }
        )
    }

    val playbackSafetyGuard: PlaybackSafetyGuard by lazy {
        PlaybackSafetyGuard(appContext)
    }

    val engineSelector: EngineSelector by lazy {
        EngineSelector(
            mpvEngine = mpvEngine,
            exoEngine = exoEngine,
            capabilities = deviceMediaCapabilities,
            playbackSettings = playbackSettings,
            safetyGuard = playbackSafetyGuard
        )
    }

    val directPlayPreloader: DirectPlayPreloader by lazy {
        DirectPlayPreloader(
            okHttpClient = okHttpClient,
            apiClient = apiClient,
            authStore = authStore,
            engineSelector = engineSelector,
            audioOutputPolicy = audioOutputPolicy,
            playbackSettings = playbackSettings,
            scope = appScope
        )
    }

    val trickplayRepository: TrickplayRepository by lazy {
        TrickplayRepository(
            apiClient = apiClient,
            okHttpClient = okHttpClient,
            scope = appScope
        )
    }

    val playbackReporter: PlaybackReporter by lazy {
        PlaybackReporter(
            apiClient = apiClient,
            scope = appScope
        )
    }

    val playbackCoordinator: PlaybackCoordinator by lazy {
        PlaybackCoordinator(
            mpvEngine = mpvEngine,
            exoEngine = exoEngine
        )
    }

    val subtitleRepository: SubtitleRepository by lazy {
        SubtitleRepository(baseOkHttpClient = okHttpClient)
    }

    val subtitleSessionController: SubtitleSessionController by lazy {
        SubtitleSessionController(
            apiClient = apiClient,
            subtitleRepository = subtitleRepository,
            playbackSettings = playbackSettings,
            scope = appScope
        )
    }

    val videoPlaybackController: VideoPlaybackController by lazy {
        VideoPlaybackController(
            context = appContext,
            engineSelector = engineSelector,
            exoEngine = exoEngine,
            safetyGuard = playbackSafetyGuard,
            apiClient = apiClient,
            authStore = authStore,
            reporter = playbackReporter,
            coordinator = playbackCoordinator,
            audioOutputPolicy = audioOutputPolicy,
            playbackSettings = playbackSettings,
            subtitleController = subtitleSessionController,
            swrCache = swrCache,
            scope = appScope,
            directPlayPreloader = directPlayPreloader,
            ttffTracker = ttffTracker
        )
    }

    val musicPlayer: MusicPlayer by lazy {
        MusicPlayer(
            context = appContext,
            mpvEngine = mpvEngine,
            apiClient = apiClient,
            authStore = authStore,
            coordinator = playbackCoordinator,
            scope = appScope
        )
    }

    val liveTvSession: LiveTvSession by lazy {
        LiveTvSession(
            context = appContext,
            mpvEngine = mpvEngine,
            apiClient = apiClient,
            authStore = authStore,
            coordinator = playbackCoordinator,
            scope = appScope
        )
    }
}
