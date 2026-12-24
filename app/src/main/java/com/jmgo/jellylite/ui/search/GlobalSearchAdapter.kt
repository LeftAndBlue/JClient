package com.jmgo.jellylite.ui.search

import android.graphics.Outline
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.crossfade
import com.jmgo.jellylite.databinding.ItemGlobalSearchResultBinding
import com.jmgo.jellylite.ui.common.MediaTitleFormatter

/**
 * 全局搜索下拉列表适配器：圆角缩略图 + 标题 + 年份/类型/规格 + 金色评分。
 */
class GlobalSearchAdapter(
    private val onClick: (SearchResultUi) -> Unit
) : ListAdapter<SearchResultUi, GlobalSearchAdapter.Holder>(DIFF_CALLBACK) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemGlobalSearchResultBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return Holder(binding, onClick)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position))
    }

    class Holder(
        private val binding: ItemGlobalSearchResultBinding,
        private val onClick: (SearchResultUi) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        init {
            val radiusPx = 8f * binding.root.resources.displayMetrics.density
            binding.ivThumb.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
                }
            }
            binding.ivThumb.clipToOutline = true
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                binding.root,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.ROW
            )
        }

        fun bind(entry: SearchResultUi) {
            binding.tvTitle.text = MediaTitleFormatter.cleanDisplayTitle(entry.poster.title)

            if (entry.metaLine.isBlank()) {
                binding.tvMeta.visibility = View.GONE
            } else {
                binding.tvMeta.visibility = View.VISIBLE
                binding.tvMeta.text = entry.metaLine
            }

            if (entry.ratingText.isNullOrBlank()) {
                binding.tvRating.visibility = View.GONE
            } else {
                binding.tvRating.visibility = View.VISIBLE
                binding.tvRating.text = entry.ratingText
            }

            val url = entry.poster.imageUrl
            if (url.isNullOrBlank()) {
                binding.ivThumb.setImageDrawable(null)
            } else {
                binding.ivThumb.load(url) {
                    crossfade(false)
                }
            }

            binding.root.setOnClickListener { onClick(entry) }
        }
    }

    companion object {
        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<SearchResultUi>() {
            override fun areItemsTheSame(oldItem: SearchResultUi, newItem: SearchResultUi): Boolean =
                oldItem.item.id == newItem.item.id

            override fun areContentsTheSame(oldItem: SearchResultUi, newItem: SearchResultUi): Boolean =
                oldItem == newItem
        }
    }
}
