package com.jmgo.jellylite.ui.home

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.jmgo.jellylite.databinding.ItemLibraryChipBinding

/**
 * 手机窄屏模式首页顶部横向媒体库快捷胶囊适配器。
 */
class LibraryChipAdapter(
    private val onClick: (HomeCardUi) -> Unit
) : RecyclerView.Adapter<LibraryChipAdapter.Holder>() {

    private var items: List<HomeCardUi> = emptyList()

    fun submitList(newItems: List<HomeCardUi>) {
        val oldItems = items
        if (oldItems === newItems) return
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldItems.size
            override fun getNewListSize(): Int = newItems.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition].item.id == newItems[newItemPosition].item.id

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition].poster.title == newItems[newItemPosition].poster.title &&
                    oldItems[oldItemPosition].item.collectionType == newItems[newItemPosition].item.collectionType
        })
        items = newItems
        diff.dispatchUpdatesTo(this)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemLibraryChipBinding.inflate(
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
        private val binding: ItemLibraryChipBinding,
        private val onClick: (HomeCardUi) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        init {
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                binding.root,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.PILL
            )
        }

        fun bind(card: HomeCardUi) {
            binding.tvChip.text = card.poster.title
            binding.root.setOnClickListener { onClick(card) }
        }
    }
}
