package com.jmgo.jellylite.ui.posterwall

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
import com.jmgo.jellylite.databinding.ItemPosterWallBinding
import com.jmgo.jellylite.ui.common.MediaTitleFormatter
import com.jmgo.jellylite.ui.common.UiAnimations
import com.jmgo.jellylite.ui.common.bindResolutionBadge
import com.jmgo.jellylite.ui.common.highlightRatingSpan

/**
 * 全宽自适应海报墙适配器：影视条目采用 16:9 横版海报，音乐专辑保持 1:1 方形封面。
 */
class PosterWallAdapter(
    private val onLongClick: (PosterWallItemUi) -> Unit,
    private val onItemFocused: ((PosterWallItemUi) -> Unit)? = null,
    private val onClick: (PosterWallItemUi) -> Unit
) : ListAdapter<PosterWallItemUi, PosterWallAdapter.Holder>(DIFF_CALLBACK) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemPosterWallBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return Holder(binding, onLongClick, onItemFocused, onClick)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position))
    }

    class Holder(
        private val binding: ItemPosterWallBinding,
        private val onLongClick: (PosterWallItemUi) -> Unit,
        private val onItemFocused: ((PosterWallItemUi) -> Unit)?,
        private val onClick: (PosterWallItemUi) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundId: String? = null
        private var boundEntry: PosterWallItemUi? = null

        init {
            val radiusPx = binding.root.resources.getDimension(com.jmgo.jellylite.R.dimen.card_corner_radius)
            binding.posterContainer.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
                }
            }
            binding.posterContainer.clipToOutline = true
            binding.root.setTag(com.jmgo.jellylite.R.id.tag_liquid_glass_delegate, binding.framePosterCard)
            UiAnimations.attachFocusScale(binding.root, focusedScale = 1.035f) { focused ->
                if (focused) {
                    boundEntry?.let { onItemFocused?.invoke(it) }
                }
            }
        }

        fun bind(entry: PosterWallItemUi) {
            val item = entry.poster
            boundId = item.id
            boundEntry = entry
            binding.posterContainer.heightRatio =
                if (entry.itemType.equals("MusicAlbum", ignoreCase = true)) {
                    PosterAspectFrameLayout.RATIO_SQUARE
                } else {
                    PosterAspectFrameLayout.RATIO_LANDSCAPE_16_9
                }

            binding.tvTitle.text = MediaTitleFormatter.cleanDisplayTitle(item.title)
            val subtitleText = item.subtitleOverride?.takeIf { it.isNotBlank() }
                ?: MediaTitleFormatter.formatInlinePosterMeta(item.year, item.rating)
            if (subtitleText.isNullOrBlank()) {
                binding.tvSubtitle.visibility = View.GONE
            } else {
                binding.tvSubtitle.visibility = View.VISIBLE
                binding.tvSubtitle.text = highlightRatingSpan(binding.root.context, subtitleText)
            }

            val url = item.imageUrl
            if (url.isNullOrBlank()) {
                binding.ivPoster.setImageDrawable(null)
            } else {
                binding.ivPoster.load(url) {
                    crossfade(false)
                }
            }

            binding.tvResolution.bindResolutionBadge(item.resolutionBadge)
            binding.tvFavorite.visibility = if (item.isFavorite) View.VISIBLE else View.GONE

            val pct = item.progressPercent
            if (pct != null && pct > 0.5 && !item.played) {
                binding.layoutProgress.visibility = View.VISIBLE
                applyProgressWidth(item.id, pct)
            } else {
                binding.layoutProgress.visibility = View.GONE
            }

            binding.root.setOnClickListener { onClick(entry) }
            binding.root.setOnLongClickListener {
                onLongClick(entry)
                true
            }
        }

        private fun applyProgressWidth(itemId: String, pct: Double) {
            val containerWidth = binding.posterContainer.width
            if (containerWidth > 0) {
                val fillLp = binding.viewProgressFill.layoutParams
                fillLp.width = (containerWidth * pct.coerceIn(0.0, 100.0) / 100.0)
                    .toInt()
                    .coerceAtLeast(1)
                binding.viewProgressFill.layoutParams = fillLp
            } else {
                binding.posterContainer.post {
                    if (boundId == itemId && binding.posterContainer.width > 0) {
                        applyProgressWidth(itemId, pct)
                    }
                }
            }
        }
    }

    companion object {
        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<PosterWallItemUi>() {
            override fun areItemsTheSame(oldItem: PosterWallItemUi, newItem: PosterWallItemUi): Boolean =
                oldItem.poster.id == newItem.poster.id

            override fun areContentsTheSame(oldItem: PosterWallItemUi, newItem: PosterWallItemUi): Boolean =
                oldItem == newItem
        }
    }
}
