package com.jmgo.jellylite.ui.common

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.crossfade
import com.jmgo.jellylite.databinding.ItemPosterBinding
import java.util.Locale

/**
 * 媒体库海报墙与首页媒体行复用适配器（DESIGN §1.2 & §2）。
 */
class PosterAdapter(
    private val onClick: (PosterItemUi) -> Unit = {}
) : RecyclerView.Adapter<PosterAdapter.Holder>() {

    private var items: List<PosterItemUi> = emptyList()

    fun submitList(newItems: List<PosterItemUi>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemPosterBinding.inflate(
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
        private val binding: ItemPosterBinding,
        private val onClick: (PosterItemUi) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: PosterItemUi) {
            binding.tvTitle.text = item.title
            if (item.year != null) {
                binding.tvYear.visibility = View.VISIBLE
                binding.tvYear.text = item.year.toString()
            } else {
                binding.tvYear.visibility = View.GONE
            }
            if (item.rating != null) {
                binding.tvRating.visibility = View.VISIBLE
                binding.tvRating.text = String.format(Locale.US, "%.1f", item.rating)
            } else {
                binding.tvRating.visibility = View.GONE
            }
            val url = item.imageUrl
            if (url.isNullOrBlank()) {
                binding.ivPoster.setImageDrawable(null)
            } else {
                binding.ivPoster.load(url) {
                    crossfade(false)
                }
            }
            binding.root.setOnClickListener { onClick(item) }
        }
    }
}
