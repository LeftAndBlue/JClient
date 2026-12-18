package com.jmgo.jellylite.ui.common

import android.graphics.Outline
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.crossfade
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.ItemPosterBinding

/**
 * Plex 风格媒体库海报墙与首页媒体行复用适配器（DESIGN §1.2 & §2）。
 * 支持短按进入详情/播放与长按快捷收藏/已看操作（DESIGN §5），通过 DiffUtil + payload 增量刷新避免 TV 焦点丢失。
 */
class PosterAdapter(
    private val onLongClick: ((PosterItemUi) -> Unit)? = null,
    private val onClick: (PosterItemUi) -> Unit = {}
) : RecyclerView.Adapter<PosterAdapter.Holder>() {

    private var items: List<PosterItemUi> = emptyList()

    fun submitList(newItems: List<PosterItemUi>) {
        if (items === newItems) return
        val oldItems = items
        if (oldItems.isEmpty() && newItems.isEmpty()) return
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldItems.size
            override fun getNewListSize(): Int = newItems.size

            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition].id == newItems[newItemPosition].id

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition] == newItems[newItemPosition]

            override fun getChangePayload(oldItemPosition: Int, newItemPosition: Int): Any? {
                val old = oldItems[oldItemPosition]
                val cur = newItems[newItemPosition]
                return if (old.title == cur.title &&
                    old.year == cur.year &&
                    old.rating == cur.rating &&
                    old.imageUrl == cur.imageUrl &&
                    old.resolutionBadge == cur.resolutionBadge &&
                    old.subtitleOverride == cur.subtitleOverride &&
                    old.episodeBadge == cur.episodeBadge
                ) {
                    PAYLOAD_STATUS_ONLY
                } else {
                    null
                }
            }
        })
        items = newItems
        diff.dispatchUpdatesTo(this)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemPosterBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return Holder(binding, onLongClick, onClick)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position])
    }

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        if (payloads.contains(PAYLOAD_STATUS_ONLY)) {
            holder.bindStatusAndActions(items[position])
        } else {
            holder.bind(items[position])
        }
    }

    override fun getItemCount(): Int = items.size

    class Holder(
        private val binding: ItemPosterBinding,
        private val onLongClick: ((PosterItemUi) -> Unit)?,
        private val onClick: (PosterItemUi) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        init {
            val radiusPx = binding.root.resources.getDimension(R.dimen.card_corner_radius)
            binding.posterContainer.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
                }
            }
            binding.posterContainer.clipToOutline = true
            UiAnimations.attachFocusScale(binding.root, focusedScale = 1.04f)
        }

        fun bind(item: PosterItemUi) {
            binding.tvTitle.text = MediaTitleFormatter.cleanDisplayTitle(item.title)

            val subtitleText = item.subtitleOverride?.takeIf { it.isNotBlank() }
                ?: MediaTitleFormatter.formatPosterMeta(item.year, item.rating)

            if (subtitleText.isNullOrBlank()) {
                binding.tvSubtitle.visibility = View.GONE
            } else {
                binding.tvSubtitle.visibility = View.VISIBLE
                binding.tvSubtitle.text = highlightRatingSpan(binding.root.context, subtitleText)
            }

            if (item.episodeBadge.isNullOrBlank()) {
                binding.tvEpisodeBadge.visibility = View.GONE
            } else {
                binding.tvEpisodeBadge.visibility = View.VISIBLE
                binding.tvEpisodeBadge.text = item.episodeBadge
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
            bindStatusAndActions(item)
        }

        fun bindStatusAndActions(item: PosterItemUi) {
            binding.tvFavorite.visibility = if (item.isFavorite) View.VISIBLE else View.GONE

            val pct = item.progressPercent
            if (pct != null && pct > 0.5 && !item.played) {
                binding.layoutProgress.visibility = View.VISIBLE
                val totalWidth = binding.posterContainer.layoutParams.width
                val fillLp = binding.viewProgressFill.layoutParams
                fillLp.width = (totalWidth * pct.coerceIn(0.0, 100.0) / 100.0).toInt().coerceAtLeast(1)
                binding.viewProgressFill.layoutParams = fillLp
            } else {
                binding.layoutProgress.visibility = View.GONE
            }

            binding.root.setOnClickListener { onClick(item) }
            if (onLongClick != null) {
                binding.root.setOnLongClickListener {
                    onLongClick.invoke(item)
                    true
                }
            } else {
                binding.root.setOnLongClickListener(null)
            }
        }
    }

    companion object {
        private const val PAYLOAD_STATUS_ONLY = "status_only"
    }
}

internal fun highlightRatingSpan(context: android.content.Context, text: String): CharSequence {
    val starIdx = text.indexOf('★')
    if (starIdx < 0) return text
    return SpannableString(text).apply {
        setSpan(
            ForegroundColorSpan(ContextCompat.getColor(context, R.color.accent_primary)),
            starIdx,
            text.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
    }
}

internal fun TextView.bindResolutionBadge(badge: String?) {
    if (badge.isNullOrBlank()) {
        visibility = View.GONE
        return
    }
    visibility = View.VISIBLE
    text = badge
    val colorRes = if (badge == "4K" || badge == "8K") {
        R.color.accent_primary
    } else {
        R.color.media_text_primary
    }
    setTextColor(ContextCompat.getColor(context, colorRes))
}
