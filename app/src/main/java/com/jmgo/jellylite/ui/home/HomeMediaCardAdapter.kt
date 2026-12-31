package com.jmgo.jellylite.ui.home

import android.graphics.Outline
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.crossfade
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.ItemHomeLandscapeBinding
import com.jmgo.jellylite.databinding.ItemHomePosterBinding
import com.jmgo.jellylite.ui.common.MediaTitleFormatter
import com.jmgo.jellylite.ui.common.PosterItemUi
import com.jmgo.jellylite.ui.common.UiAnimations

enum class HomeCardStyle {
    LANDSCAPE,
    POSTER
}

/**
 * 首页专用影院风格卡片适配器（净版无角标贴片、单行居中文字、冷蓝细进度条）。
 */
class HomeMediaCardAdapter(
    private val style: HomeCardStyle,
    private val onItemFocused: ((PosterItemUi) -> Unit)? = null,
    private val onClick: (PosterItemUi) -> Unit
) : RecyclerView.Adapter<HomeMediaCardAdapter.Holder>() {

    private var items: List<PosterItemUi> = emptyList()

    override fun getItemViewType(position: Int): Int = when (style) {
        HomeCardStyle.LANDSCAPE -> VIEW_TYPE_LANDSCAPE
        HomeCardStyle.POSTER -> VIEW_TYPE_POSTER
    }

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
                    old.imageUrl == cur.imageUrl &&
                    old.subtitleOverride == cur.subtitleOverride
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
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_POSTER -> {
                val b = ItemHomePosterBinding.inflate(inflater, parent, false)
                Holder(
                    root = b.root,
                    posterContainer = b.posterContainer,
                    ivPoster = b.ivPoster,
                    layoutProgress = b.layoutProgress,
                    viewProgressFill = b.viewProgressFill,
                    tvTitle = b.tvTitle,
                    tvSubtitle = b.tvSubtitle,
                    onItemFocused = onItemFocused,
                    onClick = onClick
                )
            }
            else -> {
                val b = ItemHomeLandscapeBinding.inflate(inflater, parent, false)
                Holder(
                    root = b.root,
                    posterContainer = b.posterContainer,
                    ivPoster = b.ivPoster,
                    layoutProgress = b.layoutProgress,
                    viewProgressFill = b.viewProgressFill,
                    tvTitle = b.tvTitle,
                    tvSubtitle = b.tvSubtitle,
                    onItemFocused = onItemFocused,
                    onClick = onClick
                )
            }
        }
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
        private val root: View,
        private val posterContainer: FrameLayout,
        private val ivPoster: ImageView,
        private val layoutProgress: FrameLayout,
        private val viewProgressFill: View,
        private val tvTitle: TextView,
        private val tvSubtitle: TextView,
        private val onItemFocused: ((PosterItemUi) -> Unit)?,
        private val onClick: (PosterItemUi) -> Unit
    ) : RecyclerView.ViewHolder(root) {

        private var boundItem: PosterItemUi? = null

        init {
            val radiusPx = root.resources.getDimension(R.dimen.card_corner_radius)
            posterContainer.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
                }
            }
            posterContainer.clipToOutline = true
            UiAnimations.attachFocusScale(root, focusedScale = 1.04f) { focused ->
                if (focused) {
                    boundItem?.let { onItemFocused?.invoke(it) }
                }
            }
        }

        fun bind(item: PosterItemUi) {
            boundItem = item
            tvTitle.text = MediaTitleFormatter.cleanDisplayTitle(item.title)

            val subtitleText = item.subtitleOverride?.takeIf { it.isNotBlank() }
                ?: item.year?.takeIf { it > 0 }?.toString()
            if (subtitleText.isNullOrBlank()) {
                tvSubtitle.visibility = View.GONE
            } else {
                tvSubtitle.visibility = View.VISIBLE
                tvSubtitle.text = subtitleText
            }

            val url = item.imageUrl
            if (url.isNullOrBlank()) {
                ivPoster.setImageDrawable(null)
            } else {
                ivPoster.load(url) {
                    crossfade(false)
                }
            }
            bindStatusAndActions(item)
        }

        fun bindStatusAndActions(item: PosterItemUi) {
            boundItem = item
            val pct = item.progressPercent
            if (pct != null && pct > 0.5 && !item.played) {
                layoutProgress.visibility = View.VISIBLE
                val totalWidth = posterContainer.layoutParams.width
                val fillLp = viewProgressFill.layoutParams
                fillLp.width = (totalWidth * pct.coerceIn(0.0, 100.0) / 100.0).toInt().coerceAtLeast(1)
                viewProgressFill.layoutParams = fillLp
            } else {
                layoutProgress.visibility = View.GONE
            }
            root.setOnClickListener { onClick(item) }
        }
    }

    companion object {
        const val VIEW_TYPE_LANDSCAPE = 1
        const val VIEW_TYPE_POSTER = 2
        private const val PAYLOAD_STATUS_ONLY = "status_only"
    }
}
