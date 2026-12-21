package com.jmgo.jellylite.ui.detail

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.crossfade
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.ItemEpisodeBinding
import com.jmgo.jellylite.ui.common.MediaTitleFormatter
import com.jmgo.jellylite.ui.common.UiAnimations
import kotlin.math.roundToInt

/**
 * 剧集单集展示模型（DESIGN §1.2 & §3.2-B）。
 */
data class EpisodeUi(
    val id: String,
    val indexNumber: Int? = null,
    val title: String,
    val overview: String? = null,
    val thumbUrl: String? = null,
    val playedPercentage: Double? = null,
    val isCurrentTarget: Boolean = false,
    val isPlayed: Boolean = false
)

/**
 * 详情页单集横向快选适配器（DESIGN §1.2）。
 */
class EpisodeAdapter(
    private val onClick: (EpisodeUi) -> Unit = {}
) : RecyclerView.Adapter<EpisodeAdapter.Holder>() {

    private var items: List<EpisodeUi> = emptyList()

    fun submitList(newItems: List<EpisodeUi>) {
        if (items === newItems) return
        val oldItems = items
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldItems.size
            override fun getNewListSize(): Int = newItems.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition].id == newItems[newItemPosition].id

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition] == newItems[newItemPosition]
        })
        items = newItems
        diff.dispatchUpdatesTo(this)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemEpisodeBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return Holder(binding, onClick)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    class Holder(
        private val binding: ItemEpisodeBinding,
        private val onClick: (EpisodeUi) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        init {
            binding.thumbContainer.outlineProvider = ViewOutlineProvider.BACKGROUND
            binding.thumbContainer.clipToOutline = true
            UiAnimations.attachFocusScale(binding.root, focusedScale = 1.03f)
        }

        fun bind(item: EpisodeUi) {
            val ctx = binding.root.context
            binding.root.isSelected = item.isCurrentTarget
            val baseBadge = item.indexNumber?.takeIf { it > 0 }?.let { "第${it}集" }
            val epBadge = if (item.isCurrentTarget) {
                if (baseBadge != null) "▶ $baseBadge" else "▶ 当前"
            } else {
                baseBadge
            }
            if (epBadge != null) {
                binding.tvEpisodeBadge.text = epBadge
                binding.tvEpisodeBadge.setBackgroundResource(
                    if (item.isCurrentTarget) R.drawable.bg_player_card_badge_active else R.drawable.bg_player_card_badge
                )
                binding.tvEpisodeBadge.setTextColor(
                    ContextCompat.getColor(
                        ctx,
                        if (item.isCurrentTarget) R.color.on_accent else R.color.media_text_primary
                    )
                )
                binding.tvEpisodeBadge.visibility = View.VISIBLE
            } else {
                binding.tvEpisodeBadge.visibility = View.GONE
            }
            val cleanTitle = MediaTitleFormatter.cleanEpisodeTitle(item.title, item.indexNumber)
            binding.tvEpisodeTitle.text = cleanTitle.ifBlank {
                baseBadge ?: MediaTitleFormatter.cleanDisplayTitle(item.title)
            }
            binding.tvEpisodeOverview.text = item.overview.orEmpty()
            val pct = item.playedPercentage
            if (pct != null && pct > 0.0) {
                binding.progressPlayed.visibility = View.VISIBLE
                binding.progressPlayed.progress = pct.roundToInt().coerceIn(0, 100)
            } else {
                binding.progressPlayed.visibility = View.GONE
            }
            val url = item.thumbUrl
            if (url.isNullOrBlank()) {
                binding.ivThumb.setImageDrawable(null)
            } else {
                binding.ivThumb.load(url) {
                    crossfade(false)
                }
            }
            binding.root.setOnClickListener { onClick(item) }
        }
    }
}
