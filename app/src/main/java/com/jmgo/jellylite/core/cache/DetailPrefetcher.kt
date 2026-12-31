package com.jmgo.jellylite.core.cache

import com.jmgo.jellylite.core.auth.AuthStore
import com.jmgo.jellylite.core.network.JellyfinApiClient
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 详情 JSON 焦点停留投机预取器（默认 250ms 防抖）：
 * 当用户在首页货架、海报墙或媒体库网格上停留焦点满 250ms 时，静默拉取目标条目的详情 JSON 写入 [SwrCache]，
 * 点击进入详情页或直接起播时可零等待命中内存缓存。
 */
class DetailPrefetcher(
    private val apiClient: JellyfinApiClient,
    private val authStore: AuthStore,
    private val swrCache: SwrCache<String, Any>,
    private val scope: CoroutineScope
) {

    private var pendingJob: Job? = null
    private var pendingItemId: String? = null

    fun schedulePrefetch(itemId: String?, dwellDelayMs: Long = DEFAULT_DWELL_MS) {
        val targetId = itemId?.takeIf { it.isNotBlank() } ?: return
        if (pendingItemId == targetId && pendingJob?.isActive == true) return

        val session = authStore.currentSession()
        if (session != null) {
            val key = SwrCacheKeys.itemDetail(session.userId, targetId)
            if (swrCache.isFresh(key)) {
                pendingJob?.cancel()
                pendingJob = null
                pendingItemId = null
                return
            }
        }

        pendingJob?.cancel()
        pendingItemId = targetId
        pendingJob = scope.launch {
            try {
                if (dwellDelayMs > 0L) {
                    delay(dwellDelayMs)
                }
                val activeSession = authStore.currentSession() ?: authStore.load() ?: return@launch
                val key = SwrCacheKeys.itemDetail(activeSession.userId, targetId)
                swrCache.prefetch(
                    key = key,
                    ttlMs = DETAIL_ITEM_TTL_MS,
                    scope = scope,
                    fetch = { apiClient.getItemDetail(activeSession.userId, targetId) }
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // 预取异常静默忽略
            } finally {
                if (pendingItemId == targetId) {
                    pendingItemId = null
                }
            }
        }
    }

    fun cancelPending() {
        pendingJob?.cancel()
        pendingJob = null
        pendingItemId = null
    }

    fun getCachedItem(userId: String, itemId: String): BaseItemDto? {
        return swrCache.get(SwrCacheKeys.itemDetail(userId, itemId))?.value as? BaseItemDto
    }

    companion object {
        const val DEFAULT_DWELL_MS: Long = 250L
        const val DETAIL_ITEM_TTL_MS: Long = 5 * 60 * 1000L
    }
}
