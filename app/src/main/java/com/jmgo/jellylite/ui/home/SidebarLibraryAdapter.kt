package com.jmgo.jellylite.ui.home

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.jmgo.jellylite.databinding.ItemSidebarLibraryBinding

/**
 * Plex 风格左侧边栏媒体库列表适配器。
 */
class SidebarLibraryAdapter(
    private val onClick: (HomeCardUi) -> Unit
) : RecyclerView.Adapter<SidebarLibraryAdapter.Holder>() {

    private var items: List<HomeCardUi> = emptyList()

    fun submitList(newItems: List<HomeCardUi>, @Suppress("UNUSED_PARAMETER") serverName: String = "") {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemSidebarLibraryBinding.inflate(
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
        private val binding: ItemSidebarLibraryBinding,
        private val onClick: (HomeCardUi) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(card: HomeCardUi) {
            binding.tvLibName.text = card.poster.title
            binding.root.setOnClickListener { onClick(card) }
        }
    }
}
