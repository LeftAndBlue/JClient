package com.jmgo.jellylite.ui.common

import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jmgo.jellylite.AppContainer
import com.jmgo.jellylite.JellyLiteApp
import com.jmgo.jellylite.ui.detail.DetailViewModel
import com.jmgo.jellylite.ui.home.HomeViewModel
import com.jmgo.jellylite.ui.library.LibraryViewModel
import com.jmgo.jellylite.ui.livetv.LiveTvViewModel
import com.jmgo.jellylite.ui.login.LoginViewModel
import com.jmgo.jellylite.ui.music.MusicPlayerViewModel
import com.jmgo.jellylite.ui.music.MusicViewModel
import com.jmgo.jellylite.ui.person.PersonViewModel
import com.jmgo.jellylite.ui.player.PlayerViewModel
import com.jmgo.jellylite.ui.posterwall.PosterWallViewModel
import com.jmgo.jellylite.ui.search.SearchViewModel
import com.jmgo.jellylite.ui.settings.SettingsViewModel

/**
 * 统一 ViewModel 工厂集合，通过 AppContainer 为各页面注入依赖（DESIGN §1.2）。
 */
fun Fragment.appContainer(): AppContainer =
    (requireActivity().application as JellyLiteApp).container

object ViewModelFactories {

    fun login(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            LoginViewModel(
                authRepository = container.authRepository,
                authStore = container.authStore
            )
        }
    }

    fun home(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            HomeViewModel(
                apiClient = container.apiClient,
                authStore = container.authStore,
                swrCache = container.swrCache,
                appScope = container.appScope,
                playbackReporter = container.playbackReporter
            )
        }
    }

    fun library(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            LibraryViewModel(
                apiClient = container.apiClient,
                authStore = container.authStore,
                swrCache = container.swrCache,
                filterDictionaryCache = container.filterDictionaryCache,
                appScope = container.appScope
            )
        }
    }

    fun detail(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            DetailViewModel(
                apiClient = container.apiClient,
                authStore = container.authStore,
                swrCache = container.swrCache,
                appScope = container.appScope,
                playbackReporter = container.playbackReporter
            )
        }
    }

    fun search(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            SearchViewModel(
                apiClient = container.apiClient,
                authStore = container.authStore
            )
        }
    }

    fun player(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            PlayerViewModel(
                controller = container.videoPlaybackController,
                apiClient = container.apiClient,
                authStore = container.authStore,
                trickplayRepository = container.trickplayRepository,
                playbackSettings = container.playbackSettings,
                swrCache = container.swrCache,
                directPlayPreloader = container.directPlayPreloader,
                ttffTracker = container.ttffTracker
            )
        }
    }

    fun settings(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            SettingsViewModel(
                playbackSettings = container.playbackSettings,
                capabilities = container.deviceMediaCapabilities,
                authStore = container.authStore,
                authRepository = container.authRepository,
                apiClient = container.apiClient,
                swrCache = container.swrCache,
                filterDictionaryCache = container.filterDictionaryCache,
                trickplayRepository = container.trickplayRepository,
                playbackCoordinator = container.playbackCoordinator,
                safetyGuard = container.playbackSafetyGuard,
                directPlayPreloader = container.directPlayPreloader
            )
        }
    }

    fun music(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            MusicViewModel(
                apiClient = container.apiClient,
                authStore = container.authStore,
                musicPlayer = container.musicPlayer,
                appScope = container.appScope
            )
        }
    }

    fun musicPlayer(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            MusicPlayerViewModel(
                musicPlayer = container.musicPlayer,
                apiClient = container.apiClient,
                authStore = container.authStore,
                appScope = container.appScope
            )
        }
    }

    fun liveTv(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            LiveTvViewModel(
                apiClient = container.apiClient,
                authStore = container.authStore,
                liveTvSession = container.liveTvSession,
                appScope = container.appScope
            )
        }
    }

    fun person(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            PersonViewModel(
                apiClient = container.apiClient,
                authStore = container.authStore
            )
        }
    }

    fun posterWall(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            PosterWallViewModel(
                apiClient = container.apiClient,
                authStore = container.authStore,
                swrCache = container.swrCache,
                appScope = container.appScope
            )
        }
    }
}
