package com.jmgo.jellylite.ui.livetv

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.ItemChannelBinding

/**
 * 直播频道 + 当前/下一档 EPG 列表适配器（DESIGN §2 & §5）。
 */
class ChannelAdapter(
    private val onClick: (ChannelUi) -> Unit
) : RecyclerView.Adapter<ChannelAdapter.Holder>() {

    private var items: List<ChannelUi> = emptyList()
    private var activeChannelId: String? = null

    fun submitList(newItems: List<ChannelUi>, activeId: String?) {
        val oldItems = items
        val oldActiveId = activeChannelId
        if (oldItems === newItems && oldActiveId == activeId) return
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldItems.size
            override fun getNewListSize(): Int = newItems.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition].channel.id == newItems[newItemPosition].channel.id

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                val old = oldItems[oldItemPosition]
                val cur = newItems[newItemPosition]
                val wasActive = old.channel.id == oldActiveId
                val isActive = cur.channel.id == activeId
                return wasActive == isActive &&
                    old.numberLabel == cur.numberLabel &&
                    old.name == cur.name &&
                    old.currentProgramTitle == cur.currentProgramTitle &&
                    old.nextProgramTitle == cur.nextProgramTitle
            }
        })
        items = newItems
        activeChannelId = activeId
        diff.dispatchUpdatesTo(this)
    }

    fun setActiveChannelId(activeId: String?) {
        if (activeId == activeChannelId) return
        val prevId = activeChannelId
        activeChannelId = activeId
        items.forEachIndexed { index, ch ->
            if (ch.channel.id == prevId || ch.channel.id == activeId) {
                notifyItemChanged(index)
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemChannelBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return Holder(binding, onClick)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        holder.bind(item, item.channel.id == activeChannelId)
    }

    override fun getItemCount(): Int = items.size

    class Holder(
        private val binding: ItemChannelBinding,
        private val onClick: (ChannelUi) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        init {
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                binding.root,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.ROW
            )
        }

        fun bind(item: ChannelUi, isActive: Boolean) {
            val ctx = binding.root.context
            binding.tvChannelNumber.text = item.numberLabel
            binding.tvChannelName.text = item.name
            binding.tvChannelLiveDot.visibility = if (isActive) View.VISIBLE else View.GONE
            binding.tvChannelCurrent.text =
                item.currentProgramTitle ?: ctx.getString(R.string.livetv_no_program)
            if (!item.nextProgramTitle.isNullOrBlank()) {
                binding.tvChannelNext.visibility = View.VISIBLE
                binding.tvChannelNext.text =
                    ctx.getString(R.string.livetv_next_program_fmt, item.nextProgramTitle)
            } else {
                binding.tvChannelNext.visibility = View.GONE
            }
            binding.root.setOnClickListener { onClick(item) }
        }
    }
}
