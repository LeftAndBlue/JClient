package com.jmgo.jellylite.ui.detail

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.crossfade
import com.jmgo.jellylite.databinding.ItemEpisodeBinding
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
    val playedPercentage: Double? = null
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

        fun bind(item: EpisodeUi) {
            binding.tvEpisodeTitle.text = if (item.indexNumber != null) {
                "第${item.indexNumber}集 ${item.title}"
            } else {
                item.title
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
