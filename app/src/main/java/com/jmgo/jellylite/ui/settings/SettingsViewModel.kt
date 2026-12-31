package com.jmgo.jellylite.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthRepository
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.cache.FilterDictionaryCache
import com.jmgo.jellylite.core.cache.SwrCache
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.settings.AudioPassthroughMode
import com.jmgo.jellylite.core.settings.DolbyVisionEngineMode
import com.jmgo.jellylite.core.settings.PlaybackSettings
import com.jmgo.jellylite.core.settings.SeekStepOption
import com.jmgo.jellylite.core.settings.ServerTranscodeMode
import com.jmgo.jellylite.core.settings.SubtitleBackgroundStyle
import com.jmgo.jellylite.core.settings.SubtitleLanguagePreference
import com.jmgo.jellylite.core.settings.SubtitleSizeOption
import com.jmgo.jellylite.core.settings.SubtitleStyleConfig
import com.jmgo.jellylite.core.settings.SubtitleTextColor
import com.jmgo.jellylite.player.PlaybackCoordinator
import com.jmgo.jellylite.player.capability.DeviceMediaCapabilities
import com.jmgo.jellylite.player.trickplay.TrickplayRepository
import com.jmgo.jellylite.player.video.DirectPlayPreloader
import com.jmgo.jellylite.player.video.PlaybackItemHandoff
import com.jmgo.jellylite.player.video.PlaybackSafetyGuard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 设置页展示的当前账号信息。
 */
data class SettingsAccountUi(
    val loggedIn: Boolean = false,
    val userName: String = "",
    val serverUrl: String = "",
    val avatarUrl: String? = null
)

/**
 * 播放设置与能力诊断状态管理（DESIGN §1.2, §4.3, §4.4, §5）。
 */
class SettingsViewModel(
    private val playbackSettings: PlaybackSettings,
    private val capabilities: DeviceMediaCapabilities,
    private val authStore: AuthStore,
    private val authRepository: AuthRepository,
    private val apiClient: JellyfinApiClient,
    private val swrCache: SwrCache<String, Any>,
    private val filterDictionaryCache: FilterDictionaryCache,
    private val trickplayRepository: TrickplayRepository,
    private val playbackCoordinator: PlaybackCoordinator,
    private val safetyGuard: PlaybackSafetyGuard? = null,
    private val directPlayPreloader: DirectPlayPreloader? = null
) : ViewModel() {

    val audioMode: StateFlow<AudioPassthroughMode> = playbackSettings.audioPassthroughMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AudioPassthroughMode.AUTO)

    val serverTranscodeMode: StateFlow<ServerTranscodeMode> = playbackSettings.serverTranscodeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ServerTranscodeMode.DEFAULT)

    val dvMode: StateFlow<DolbyVisionEngineMode> = playbackSettings.dolbyVisionEngineMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DolbyVisionEngineMode.AUTO)

    val seekStep: StateFlow<SeekStepOption> = playbackSettings.seekStepOption
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SeekStepOption.DEFAULT)

    val subtitleLangPref: StateFlow<SubtitleLanguagePreference> =
        playbackSettings.subtitleLanguagePreference
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SubtitleLanguagePreference.DEFAULT)

    val subtitleStyle: StateFlow<SubtitleStyleConfig> = playbackSettings.subtitleStyle
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SubtitleStyleConfig.DEFAULT)

    private val _capabilitiesSummary = MutableStateFlow("")
    val capabilitiesSummary: StateFlow<String> = _capabilitiesSummary.asStateFlow()

    private val _account = MutableStateFlow(initialAccountState())
    val account: StateFlow<SettingsAccountUi> = _account.asStateFlow()

    init {
        refreshCapabilities()
        refreshAccount()
    }

    private fun initialAccountState(): SettingsAccountUi {
        val session = authStore.currentSession() ?: return SettingsAccountUi(loggedIn = false)
        return SettingsAccountUi(
            loggedIn = true,
            userName = session.userName,
            serverUrl = session.serverUrl
        )
    }

    fun refreshAccount() {
        viewModelScope.launch {
            val session = authStore.currentSession() ?: authStore.load()
            if (session == null) {
                _account.value = SettingsAccountUi(loggedIn = false)
                return@launch
            }
            val current = _account.value
            val sameSession = current.loggedIn && current.serverUrl == session.serverUrl &&
                current.userName == session.userName
            _account.value = SettingsAccountUi(
                loggedIn = true,
                userName = session.userName,
                serverUrl = session.serverUrl,
                avatarUrl = if (sameSession) current.avatarUrl else null
            )
            val user = try {
                apiClient.getUser(session.userId)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            val resolvedName = user?.name?.takeIf { it.isNotBlank() } ?: session.userName
            val avatarUrl = user?.primaryImageTag?.takeIf { it.isNotBlank() }?.let { tag ->
                ImageUrlBuilder.userAvatar(
                    serverUrl = session.serverUrl,
                    userId = session.userId,
                    tag = tag
                )
            } ?: if (sameSession) current.avatarUrl else null
            _account.value = SettingsAccountUi(
                loggedIn = true,
                userName = resolvedName,
                serverUrl = session.serverUrl,
                avatarUrl = avatarUrl
            )
        }
    }

    fun logout(onDone: () -> Unit) {
        viewModelScope.launch {
            playbackCoordinator.stopAll()
            authRepository.logout()
            swrCache.clear()
            filterDictionaryCache.clear()
            trickplayRepository.clear()
            directPlayPreloader?.clear()
            PlaybackItemHandoff.clear()
            _account.value = SettingsAccountUi(loggedIn = false)
            onDone()
        }
    }

    fun refreshCapabilities() {
        viewModelScope.launch {
            val summary = withContext(Dispatchers.IO) { capabilities.summary() }
            _capabilitiesSummary.value = summary
        }
    }

    fun setAudioPassthroughMode(mode: AudioPassthroughMode) {
        viewModelScope.launch {
            playbackSettings.setAudioPassthroughMode(mode)
        }
    }

    fun setDolbyVisionEngineMode(mode: DolbyVisionEngineMode) {
        safetyGuard?.resetMpvCircuitBreaker()
        viewModelScope.launch {
            playbackSettings.setDolbyVisionEngineMode(mode)
        }
    }

    fun cycleAudioPassthroughMode(delta: Int = 1) {
        val entries = AudioPassthroughMode.entries
        val curIdx = entries.indexOf(audioMode.value).coerceAtLeast(0)
        val nextIdx = ((curIdx + delta) % entries.size + entries.size) % entries.size
        setAudioPassthroughMode(entries[nextIdx])
    }

    fun cycleServerTranscodeMode(delta: Int = 1) {
        val next = serverTranscodeMode.value.next(delta)
        viewModelScope.launch {
            playbackSettings.setServerTranscodeMode(next)
        }
    }

    fun cycleDolbyVisionEngineMode(delta: Int = 1) {
        val entries = DolbyVisionEngineMode.entries
        val curIdx = entries.indexOf(dvMode.value).coerceAtLeast(0)
        val nextIdx = ((curIdx + delta) % entries.size + entries.size) % entries.size
        setDolbyVisionEngineMode(entries[nextIdx])
    }

    fun setSeekStepOption(option: SeekStepOption) {
        viewModelScope.launch {
            playbackSettings.setSeekStepOption(option)
        }
    }

    fun cycleSeekStepOption(delta: Int = 1) {
        setSeekStepOption(seekStep.value.next(delta))
    }

    fun cycleSubtitleLanguagePreference(delta: Int = 1) {
        val next = subtitleLangPref.value.next(delta)
        viewModelScope.launch {
            playbackSettings.setSubtitleLanguagePreference(next)
        }
    }

    fun cycleSubtitleSize(delta: Int = 1) {
        val next = subtitleStyle.value.size.next(delta)
        viewModelScope.launch {
            playbackSettings.setSubtitleSize(next)
        }
    }

    fun cycleSubtitlePosition(delta: Int = 1) {
        val next = SubtitleStyleConfig.cyclePosition(subtitleStyle.value.bottomPosition, delta)
        viewModelScope.launch {
            playbackSettings.setSubtitleBottomPosition(next)
        }
    }

    fun cycleSubtitleTextColor(delta: Int = 1) {
        val next = subtitleStyle.value.textColor.next(delta)
        viewModelScope.launch {
            playbackSettings.setSubtitleTextColor(next)
        }
    }

    fun cycleSubtitleBackgroundStyle(delta: Int = 1) {
        val next = subtitleStyle.value.backgroundStyle.next(delta)
        viewModelScope.launch {
            playbackSettings.setSubtitleBackgroundStyle(next)
        }
    }

    fun toggleSubtitleBold() {
        val next = !subtitleStyle.value.bold
        viewModelScope.launch {
            playbackSettings.setSubtitleBold(next)
        }
    }

    fun resetSubtitleStyle() {
        viewModelScope.launch {
            playbackSettings.resetSubtitleStyle()
        }
    }
}
