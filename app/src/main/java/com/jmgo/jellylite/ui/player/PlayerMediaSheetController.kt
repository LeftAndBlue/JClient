package com.jmgo.jellylite.ui.player

import android.content.Context
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.jmgo.jellylite.R
import com.jmgo.jellylite.core.image.ImageUrlBuilder
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.ChapterInfoDto
import com.jmgo.jellylite.tvremote.TvDpadShelfView
import com.jmgo.jellylite.ui.common.DeviceFormFactor
import com.jmgo.jellylite.ui.common.MediaTitleFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 播放器底部半透明选集 / 章节横向卡片浮层控制器，负责数据组装、滚动定位与焦点恢复。
 */
class PlayerMediaSheetController(
    private val context: Context,
    private val recyclerView: RecyclerView,
    private val adapter: PlayerMediaCardAdapter
) {

    private var pendingFocusRunnable: Runnable? = null
    private var pendingLayoutListener: View.OnLayoutChangeListener? = null

    fun buildEpisodeCards(
        episodes: List<BaseItemDto>,
        currentItemId: String?,
        serverUrl: String
    ): Pair<List<PlayerMediaCardItem>, Int> {
        var activeIdx = -1
        val cards = episodes.mapIndexed { idx, ep ->
            val isActive = ep.id == currentItemId
            if (isActive) activeIdx = idx
            val badge = PlayerViewModel.formatEpisodeIndexBadge(ep.indexNumber, idx)
            val epNum = ep.indexNumber?.takeIf { it > 0 } ?: (idx + 1)
            val thumbUrl = if (serverUrl.isNotBlank()) {
                val primaryTag = ep.imageTags?.get("Primary")
                if (!primaryTag.isNullOrBlank()) {
                    ImageUrlBuilder.primary(serverUrl, ep.id, primaryTag, fillWidth = 360, quality = 75)
                } else {
                    null
                }
            } else {
                null
            }
            val durationMs = ((ep.runTimeTicks ?: 0L) / 10_000L).coerceAtLeast(0L)
            val timeBadge = if (durationMs > 0L) PlayerViewModel.formatDurationBadge(durationMs) else ""
            val cleanEpName = MediaTitleFormatter.cleanEpisodeTitle(ep.name, ep.indexNumber)
            val title = cleanEpName.ifBlank { badge }
            val subtitle = ep.overview?.trim()?.takeIf { it.isNotBlank() }
                ?: ep.parentIndexNumber?.let { "第${it}季 · $badge" }
                ?: if (cleanEpName.isNotBlank()) badge else ""
            PlayerMediaCardItem(
                id = "ep:${ep.id}",
                indexBadge = badge,
                activeIndexBadge = "▶ $badge",
                title = title,
                subtitle = subtitle,
                timeBadge = timeBadge,
                imageUrl = thumbUrl,
                fallbackPlaceholder = String.format(Locale.US, "EP %02d", epNum),
                isActive = isActive,
                isPlayed = ep.userData?.played == true,
                playedPercent = (ep.userData?.playedPercentage ?: 0.0).roundToInt().coerceIn(0, 100)
            )
        }
        return cards to activeIdx.coerceAtLeast(0)
    }

    fun buildChapterCards(
        chapters: List<ChapterInfoDto>,
        itemId: String,
        serverUrl: String,
        currentPositionTicks: Long,
        totalDurationMs: Long
    ): Pair<List<PlayerMediaCardItem>, Int> {
        val activeIdx = PlayerViewModel.findActiveChapterIndex(chapters, currentPositionTicks)
        val cards = chapters.mapIndexed { idx, ch ->
            val startMs = ((ch.startPositionTicks ?: 0L) / 10_000L).coerceAtLeast(0L)
            val nextStartMs = chapters.getOrNull(idx + 1)?.startPositionTicks
                ?.let { (it / 10_000L).coerceAtLeast(0L) }
                ?: totalDurationMs.takeIf { it > startMs }
            val badge = PlayerViewModel.formatChapterIndexBadge(idx)
            val chapterImgUrl = if (serverUrl.isNotBlank() && itemId.isNotBlank() && !ch.imageTag.isNullOrBlank()) {
                ImageUrlBuilder.chapter(serverUrl, itemId, idx, ch.imageTag, fillWidth = 360, quality = 75)
            } else {
                null
            }
            val title = MediaTitleFormatter.cleanDisplayTitle(ch.name).ifBlank { badge }
            PlayerMediaCardItem(
                id = "ch:$itemId:$idx",
                indexBadge = badge,
                activeIndexBadge = "▶ $badge",
                title = title,
                subtitle = PlayerViewModel.formatChapterTimeRange(startMs, nextStartMs),
                timeBadge = PlayerViewModel.formatDurationBadge(startMs),
                imageUrl = chapterImgUrl,
                fallbackPlaceholder = String.format(Locale.US, "CH %02d", idx + 1),
                trickplayPositionMs = if (chapterImgUrl == null) startMs else null,
                isActive = idx == activeIdx
            )
        }
        return cards to activeIdx.coerceAtLeast(0)
    }

    fun scrollAndFocus(targetIndex: Int, isSheetStillOpen: () -> Boolean) {
        val count = adapter.itemCount
        if (count <= 0) return

        cancelPendingScrollAndFocus()

        val safeIdx = targetIndex.coerceIn(0, count - 1)
        val shelf = recyclerView as? TvDpadShelfView
        if (shelf != null) {
            shelf.setSelectedPosition(safeIdx)
            val focusRunnable = Runnable {
                pendingFocusRunnable = null
                if (!isSheetStillOpen()) return@Runnable
                if (DeviceFormFactor.isTv(context)) {
                    shelf.findViewHolderForAdapterPosition(safeIdx)?.itemView?.requestFocus()
                        ?: shelf.scrollToAndFocus(safeIdx, requestFocus = true)
                }
            }
            pendingFocusRunnable = focusRunnable
            shelf.post(focusRunnable)
            return
        }

        val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return
        val offsetPx = (20 * context.resources.displayMetrics.density).toInt()
        lm.scrollToPositionWithOffset(safeIdx, offsetPx)

        val focusRunnable = object : Runnable {
            override fun run() {
                pendingFocusRunnable = null
                if (!isSheetStillOpen()) return
                val holder = recyclerView.findViewHolderForAdapterPosition(safeIdx)
                if (recyclerView.width == 0 || recyclerView.childCount == 0 || holder == null) {
                    lm.scrollToPositionWithOffset(safeIdx, offsetPx)
                    attachOneShotLayoutListener(safeIdx, offsetPx, isSheetStillOpen)
                    return
                }
                if (DeviceFormFactor.isTv(context)) {
                    holder.itemView.requestFocus()
                }
            }
        }
        pendingFocusRunnable = focusRunnable
        recyclerView.post(focusRunnable)
    }

    private fun attachOneShotLayoutListener(
        safeIdx: Int,
        offsetPx: Int,
        isSheetStillOpen: () -> Boolean
    ) {
        val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return
        val listener = object : View.OnLayoutChangeListener {
            override fun onLayoutChange(
                v: View,
                left: Int,
                top: Int,
                right: Int,
                bottom: Int,
                oldLeft: Int,
                oldTop: Int,
                oldRight: Int,
                oldBottom: Int
            ) {
                recyclerView.removeOnLayoutChangeListener(this)
                if (pendingLayoutListener === this) {
                    pendingLayoutListener = null
                }
                if (!isSheetStillOpen()) return
                lm.scrollToPositionWithOffset(safeIdx, offsetPx)
                if (DeviceFormFactor.isTv(context)) {
                    val retryRunnable = Runnable {
                        pendingFocusRunnable = null
                        if (!isSheetStillOpen()) return@Runnable
                        recyclerView.findViewHolderForAdapterPosition(safeIdx)?.itemView?.requestFocus()
                    }
                    pendingFocusRunnable = retryRunnable
                    recyclerView.post(retryRunnable)
                }
            }
        }
        pendingLayoutListener = listener
        recyclerView.addOnLayoutChangeListener(listener)
    }

    private fun cancelPendingScrollAndFocus() {
        pendingFocusRunnable?.let { recyclerView.removeCallbacks(it) }
        pendingFocusRunnable = null
        pendingLayoutListener?.let { recyclerView.removeOnLayoutChangeListener(it) }
        pendingLayoutListener = null
    }

    fun episodesCountLabel(count: Int): String =
        context.getString(R.string.player_episodes_count_fmt, count)

    fun chaptersCountLabel(count: Int): String =
        context.getString(R.string.player_chapters_count_fmt, count)
}
