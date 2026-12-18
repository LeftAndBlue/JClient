package com.jmgo.jellylite.ui.detail

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.jmgo.jellylite.databinding.ItemSeasonBinding

data class SeasonUi(
    val id: String,
    val title: String,
    val selected: Boolean = false
)

/**
 * 详情页季横向快选适配器（DESIGN §1.2 & §5）。
 */
class SeasonAdapter(
    private val onClick: (SeasonUi) -> Unit = {}
) : RecyclerView.Adapter<SeasonAdapter.Holder>() {

    private var items: List<SeasonUi> = emptyList()

    fun submitList(newItems: List<SeasonUi>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemSeasonBinding.inflate(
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
        private val binding: ItemSeasonBinding,
        private val onClick: (SeasonUi) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: SeasonUi) {
            binding.tvSeason.text = item.title
            binding.tvSeason.isSelected = item.selected
            binding.root.setOnClickListener { onClick(item) }
        }
    }
}
