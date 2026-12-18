package com.jmgo.jellylite.ui.music

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.jmgo.jellylite.databinding.ItemTrackBinding

/**
 * 曲目列表适配器（DESIGN §2 音乐列表）。
 */
class TrackAdapter(
    private val onClick: (index: Int, item: TrackItemUi) -> Unit
) : RecyclerView.Adapter<TrackAdapter.Holder>() {

    private var items: List<TrackItemUi> = emptyList()

    fun submitList(newItems: List<TrackItemUi>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemTrackBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return Holder(binding, onClick)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(position, items[position])
    }

    override fun getItemCount(): Int = items.size

    class Holder(
        private val binding: ItemTrackBinding,
        private val onClick: (index: Int, item: TrackItemUi) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(position: Int, item: TrackItemUi) {
            binding.tvTrackIndex.text = item.indexLabel
            binding.tvTrackTitle.text = item.title
            binding.tvTrackSubtitle.text = item.subtitle
            binding.tvTrackDuration.text = item.durationText
            binding.root.setOnClickListener { onClick(position, item) }
        }
    }
}
