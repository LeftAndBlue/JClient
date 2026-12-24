package com.jmgo.jellylite.ui.music

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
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
        if (items === newItems) return
        val oldItems = items
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldItems.size
            override fun getNewListSize(): Int = newItems.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition].item.id == newItems[newItemPosition].item.id

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItemPosition == newItemPosition &&
                    oldItems[oldItemPosition].indexLabel == newItems[newItemPosition].indexLabel &&
                    oldItems[oldItemPosition].title == newItems[newItemPosition].title &&
                    oldItems[oldItemPosition].subtitle == newItems[newItemPosition].subtitle &&
                    oldItems[oldItemPosition].durationText == newItems[newItemPosition].durationText
        })
        items = newItems
        diff.dispatchUpdatesTo(this)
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

        init {
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                binding.root,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.ROW
            )
        }

        fun bind(position: Int, item: TrackItemUi) {
            binding.tvTrackIndex.text = item.indexLabel
            binding.tvTrackTitle.text = item.title
            binding.tvTrackSubtitle.text = item.subtitle
            binding.tvTrackDuration.text = item.durationText
            binding.root.setOnClickListener { onClick(position, item) }
        }
    }
}
