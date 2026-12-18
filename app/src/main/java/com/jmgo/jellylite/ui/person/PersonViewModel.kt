package com.jmgo.jellylite.ui.person

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.ItemQuery
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.ui.common.PosterItemUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PersonUiState(
    val loading: Boolean = false,
    val bio: String? = null,
    val works: List<PosterItemUi> = emptyList(),
    val error: String? = null
)

/**
 * 演职员个人简介与参演作品墙状态管理（`PersonIds` 查询）。
 */
class PersonViewModel(
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(PersonUiState(loading = true))
    val uiState: StateFlow<PersonUiState> = _uiState.asStateFlow()

    fun loadPerson(personId: String) {
        viewModelScope.launch {
            _uiState.value = PersonUiState(loading = true)
            try {
                val session = authStore.currentSession() ?: authStore.load()
                    ?: throw IllegalStateException("会话已失效")

                coroutineScope {
                    val detailDeferred = async {
                        runCatching { apiClient.getItemDetail(session.userId, personId) }.getOrNull()
                    }
                    val worksDeferred = async {
                        apiClient.getItems(
                            userId = session.userId,
                            query = ItemQuery(
                                personIds = listOf(personId),
                                includeItemTypes = listOf("Movie", "Series"),
                                sortBy = "PremiereDate",
                                sortOrder = "Descending",
                                limit = 60
                            )
                        )
                    }

                    val personDetail = detailDeferred.await()
                    val works = worksDeferred.await().items.orEmpty().map { item ->
                        val tag = item.imageTags?.get("Primary")
                        PosterItemUi(
                            id = item.id,
                            title = item.name.orEmpty(),
                            year = item.productionYear,
                            rating = item.communityRating,
                            imageUrl = if (tag != null || !item.imageTags.isNullOrEmpty()) {
                                ImageUrlBuilder.primary(session.serverUrl, item.id, tag)
                            } else {
                                null
                            },
                            isFavorite = item.userData?.isFavorite == true,
                            played = item.userData?.played == true,
                            progressPercent = item.userData?.playedPercentage,
                            resolutionBadge = PosterItemUi.resolveResolutionBadge(item)
                        )
                    }
                    _uiState.value = PersonUiState(
                        loading = false,
                        bio = personDetail?.overview?.takeIf { it.isNotBlank() },
                        works = works,
                        error = null
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.value = PersonUiState(
                    loading = false,
                    error = t.message ?: "演员作品加载失败"
                )
            }
        }
    }
}
