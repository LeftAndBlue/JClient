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
class LyricAdapter(
    private val onLineClick: ((LyricLine) -> Unit)? = null
) : RecyclerView.Adapter<LyricAdapter.Holder>() {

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
        val dirty = mutableSetOf<Int>()
        for (d in -1..1) {
            if (old + d in lines.indices) dirty += old + d
            if (newIndex + d in lines.indices) dirty += newIndex + d
        }
        dirty.forEach { notifyItemChanged(it) }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemLyricBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return Holder(binding, onLineClick)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val distance = if (activeIndex >= 0) kotlin.math.abs(position - activeIndex) else Int.MAX_VALUE
        holder.bind(lines[position], distance)
    }

    override fun getItemCount(): Int = lines.size

    class Holder(
        private val binding: ItemLyricBinding,
        private val onLineClick: ((LyricLine) -> Unit)?
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(line: LyricLine, distanceFromActive: Int) {
            binding.tvLyricLine.text = line.text.orEmpty()
            val listener = onLineClick
            val canSeek = listener != null && line.start != null
            binding.tvLyricLine.isClickable = canSeek
            if (canSeek) {
                binding.tvLyricLine.setOnClickListener { listener.invoke(line) }
            } else {
                binding.tvLyricLine.setOnClickListener(null)
            }
            val ctx = binding.root.context
            when (distanceFromActive) {
                0 -> {
                    binding.tvLyricLine.setTextColor(ContextCompat.getColor(ctx, R.color.accent_primary))
                    binding.tvLyricLine.setTypeface(null, Typeface.BOLD)
                    binding.tvLyricLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                    binding.tvLyricLine.alpha = 1.0f
                }
                1 -> {
                    binding.tvLyricLine.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                    binding.tvLyricLine.setTypeface(null, Typeface.NORMAL)
                    binding.tvLyricLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                    binding.tvLyricLine.alpha = 0.65f
                }
                else -> {
                    binding.tvLyricLine.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                    binding.tvLyricLine.setTypeface(null, Typeface.NORMAL)
                    binding.tvLyricLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                    binding.tvLyricLine.alpha = 0.38f
                }
            }
        }
    }
}
