package com.jmgo.jellylite.ui.livetv

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
        items = newItems
        activeChannelId = activeId
        notifyDataSetChanged()
    }

    fun setActiveChannelId(activeId: String?) {
        if (activeId == activeChannelId) return
        activeChannelId = activeId
        notifyDataSetChanged()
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
