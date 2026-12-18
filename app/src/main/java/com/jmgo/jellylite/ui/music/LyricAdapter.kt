package com.jmgo.jellylite.ui.music

import android.graphics.Typeface
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.jmgo.jellylite.R
import com.jmgo.jellylite.core.network.dto.LyricLine
import com.jmgo.jellylite.databinding.ItemLyricBinding

/**
 * 歌词滚动高亮适配器（DESIGN §2 & §5）。
 */
class LyricAdapter : RecyclerView.Adapter<LyricAdapter.Holder>() {

    private var lines: List<LyricLine> = emptyList()
    private var activeIndex: Int = -1

    fun submitLyrics(newLines: List<LyricLine>, active: Int = -1) {
        lines = newLines
        activeIndex = active
        notifyDataSetChanged()
    }

    fun setActiveIndex(newIndex: Int) {
        if (newIndex == activeIndex) return
        val old = activeIndex
        activeIndex = newIndex
        if (old in lines.indices) notifyItemChanged(old)
        if (newIndex in lines.indices) notifyItemChanged(newIndex)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemLyricBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(lines[position], position == activeIndex)
    }

    override fun getItemCount(): Int = lines.size

    class Holder(private val binding: ItemLyricBinding) : RecyclerView.ViewHolder(binding.root) {

        fun bind(line: LyricLine, isActive: Boolean) {
            binding.tvLyricLine.text = line.text.orEmpty()
            val ctx = binding.root.context
            if (isActive) {
                binding.tvLyricLine.setTextColor(ContextCompat.getColor(ctx, R.color.accent_primary))
                binding.tvLyricLine.setTypeface(null, Typeface.BOLD)
                binding.tvLyricLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            } else {
                binding.tvLyricLine.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                binding.tvLyricLine.setTypeface(null, Typeface.NORMAL)
                binding.tvLyricLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            }
        }
    }
}
