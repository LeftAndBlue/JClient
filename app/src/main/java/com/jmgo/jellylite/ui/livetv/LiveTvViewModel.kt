package com.jmgo.jellylite.ui.livetv

import android.view.Surface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.player.livetv.LiveTvSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

data class ChannelUi(
    val channel: BaseItemDto,
    val numberLabel: String,
    val name: String,
    val currentProgramTitle: String?,
    val nextProgramTitle: String?
)

data class LiveTvUiState(
    val loading: Boolean = false,
    val streamLoading: Boolean = false,
    val channels: List<ChannelUi> = emptyList(),
    val currentChannel: ChannelUi? = null,
    val error: String? = null
)

/**
 * Live TV 频道列表与 6 小时 EPG 状态管理（DESIGN §1.2 & §3.2-F）。
 */
class LiveTvViewModel(
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val liveTvSession: LiveTvSession,
    private val appScope: CoroutineScope
) : ViewModel() {

    private val _uiState = MutableStateFlow(LiveTvUiState(loading = true))
    val uiState: StateFlow<LiveTvUiState> = _uiState.asStateFlow()

    val errorEvents: SharedFlow<String> = liveTvSession.errorEvents

    private var rawChannels: List<BaseItemDto> = emptyList()
    private var openJob: Job? = null

    init {
        viewModelScope.launch {
            liveTvSession.currentChannelState.collect { activeChannel ->
                val cur = _uiState.value
                val matched = activeChannel?.let { ch ->
                    cur.channels.firstOrNull { it.channel.id == ch.id }
                        ?: mapChannelEpg(listOf(ch), emptyList(), Instant.now().toString()).firstOrNull()
                }
                _uiState.value = cur.copy(currentChannel = matched)
            }
        }
        viewModelScope.launch {
            liveTvSession.isLoading.collect { loading ->
                _uiState.value = _uiState.value.copy(streamLoading = loading)
            }
        }
    }

    fun loadChannelsAndEpg() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loading = true, error = null)
            try {
                val session = authStore.currentSession() ?: authStore.load()
                    ?: throw IllegalStateException("未登录")
                val channelsResult = apiClient.getLiveTvChannels(session.userId)
                val channels = channelsResult.items.orEmpty()
                rawChannels = channels

                val now = Instant.now()
                val end = now.plus(6, ChronoUnit.HOURS)
                // 当 IPTV 频道数量较多（>80）时省略 ChannelIds 查询串，防止 GET URL 超出 8KB 触发 HTTP 414 导致 EPG 全量丢失
                val filterIds = if (channels.size <= 80) channels.map { it.id } else emptyList()
                val programs = if (channels.isNotEmpty()) {
                    try {
                        apiClient.getLiveTvPrograms(
                            userId = session.userId,
                            channelIds = filterIds,
                            minStartDateIso = now.toString(),
                            maxEndDateIso = end.toString()
                        ).items.orEmpty()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        emptyList()
                    }
                } else {
                    emptyList()
                }

                val mapped = mapChannelEpg(channels, programs, now.toString())
                val activeId = liveTvSession.currentChannel?.id
                val currentUi = activeId?.let { id -> mapped.firstOrNull { it.channel.id == id } }
                _uiState.value = _uiState.value.copy(
                    loading = false,
                    channels = mapped,
                    currentChannel = currentUi,
                    error = null
                )

                if (channels.isNotEmpty() && liveTvSession.currentChannel == null) {
                    selectChannel(channels.first())
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.value = _uiState.value.copy(
                    loading = false,
                    error = t.message ?: "频道加载失败"
                )
            }
        }
    }

    fun selectChannel(channel: BaseItemDto) {
        openJob?.cancel()
        openJob = viewModelScope.launch {
            liveTvSession.openChannel(channel)
        }
    }

    fun zap(delta: Int) {
        if (rawChannels.isEmpty()) return
        openJob?.cancel()
        openJob = viewModelScope.launch {
            liveTvSession.zap(rawChannels, delta)
        }
    }

    fun attachSurface(surface: Surface, width: Int, height: Int) {
        liveTvSession.attachSurface(surface, width, height)
    }

    fun updateSurfaceSize(width: Int, height: Int) {
        liveTvSession.updateSurfaceSize(width, height)
    }

    fun detachSurface() {
        liveTvSession.detachSurface()
    }

    fun closeSession() {
        openJob?.cancel()
        appScope.launch {
            liveTvSession.closeCurrent()
        }
    }

    companion object {
        private val HH_MM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        fun mapChannelEpg(
            channels: List<BaseItemDto>,
            programs: List<BaseItemDto>,
            nowIso: String
        ): List<ChannelUi> {
            val byChannel = programs.groupBy { it.channelId }
            val nowInstant = parseInstantOrNull(nowIso)

            return channels.map { ch ->
                val list = byChannel[ch.id].orEmpty().sortedBy { it.startDate.orEmpty() }
                val current = list.firstOrNull { p ->
                    isProgramLiveAt(p, nowInstant, nowIso)
                } ?: ch.currentProgram

                val anchorStart = current?.startDate ?: nowIso
                val next = list.firstOrNull { p ->
                    p.id != current?.id && (p.startDate.orEmpty() > anchorStart)
                }

                ChannelUi(
                    channel = ch,
                    numberLabel = ch.number?.takeIf { it.isNotBlank() } ?: "-",
                    name = ch.name.orEmpty(),
                    currentProgramTitle = formatProgramTitle(current),
                    nextProgramTitle = formatProgramTitle(next)
                )
            }
        }

        private fun isProgramLiveAt(
            program: BaseItemDto,
            nowInstant: Instant?,
            nowIso: String
        ): Boolean {
            val s = program.startDate
            val e = program.endDate
            val startInstant = parseInstantOrNull(s)
            val endInstant = parseInstantOrNull(e)
            if (nowInstant != null && startInstant != null && endInstant != null) {
                return !startInstant.isAfter(nowInstant) && endInstant.isAfter(nowInstant)
            }
            val startOk = s == null || s <= nowIso
            val endOk = e == null || e > nowIso
            return startOk && endOk
        }

        private fun parseInstantOrNull(iso: String?): Instant? {
            if (iso.isNullOrBlank()) return null
            return runCatching { Instant.parse(iso) }.getOrNull()
        }

        private fun formatProgramTitle(program: BaseItemDto?): String? {
            val name = program?.name?.takeIf { it.isNotBlank() } ?: return null
            val instant = parseInstantOrNull(program.startDate) ?: return name
            val timeStr = instant.atZone(ZoneId.systemDefault()).format(HH_MM)
            return "$timeStr $name"
        }
    }
}
