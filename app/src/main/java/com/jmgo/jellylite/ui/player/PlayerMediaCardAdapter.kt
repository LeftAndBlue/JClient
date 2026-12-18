package com.jmgo.jellylite.ui.player

import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import coil3.dispose
import coil3.load
import coil3.request.crossfade
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.ItemPlayerMediaCardBinding
import com.jmgo.jellylite.ui.common.UiAnimations

/**
 * 播放器选集 / 章节横向预览卡片数据模型。
 */
data class PlayerMediaCardItem(
    val id: String,
    val indexBadge: String,
    val activeIndexBadge: String,
    val title: String,
    val subtitle: String,
    val timeBadge: String,
    val imageUrl: String?,
    val fallbackPlaceholder: String,
    val trickplayPositionMs: Long? = null,
    val isActive: Boolean = false,
    val isPlayed: Boolean = false,
    val playedPercent: Int = 0
)

/**
 * 播放器内嵌半透明选集 / 章节横向卡片列表适配器，同时支持触控与 TV 遥控器焦点导航。
 */
class PlayerMediaCardAdapter(
    private val onRequestTrickplayFrame: ((positionMs: Long, onLoaded: (Bitmap?) -> Unit) -> Unit)? = null,
    private val onItemClick: (position: Int, item: PlayerMediaCardItem) -> Unit
) : RecyclerView.Adapter<PlayerMediaCardAdapter.Holder>() {

    private var items: List<PlayerMediaCardItem> = emptyList()

    fun submitList(newItems: List<PlayerMediaCardItem>) {
        if (items === newItems) return
        val oldItems = items
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldItems.size
            override fun getNewListSize(): Int = newItems.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition].id == newItems[newItemPosition].id

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition] == newItems[newItemPosition]
        })
        items = newItems
        diff.dispatchUpdatesTo(this)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemPlayerMediaCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return Holder(binding, onRequestTrickplayFrame, onItemClick)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    class Holder(
        private val binding: ItemPlayerMediaCardBinding,
        private val onRequestTrickplayFrame: ((positionMs: Long, onLoaded: (Bitmap?) -> Unit) -> Unit)?,
        private val onItemClick: (position: Int, item: PlayerMediaCardItem) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundId: String? = null

        init {
            binding.thumbContainer.outlineProvider = ViewOutlineProvider.BACKGROUND
            binding.thumbContainer.clipToOutline = true
            UiAnimations.attachFocusScale(binding.root, focusedScale = 1.04f)
        }

        fun bind(item: PlayerMediaCardItem) {
            boundId = item.id
            val ctx = binding.root.context

            binding.root.isSelected = item.isActive
            binding.tvIndexBadge.text = if (item.isActive) item.activeIndexBadge else item.indexBadge
            binding.tvIndexBadge.setBackgroundResource(
                if (item.isActive) R.drawable.bg_player_card_badge_active else R.drawable.bg_player_card_badge
            )
            binding.tvIndexBadge.setTextColor(
                ContextCompat.getColor(
                    ctx,
                    if (item.isActive) R.color.on_accent else R.color.media_text_primary
                )
            )

            binding.ivPlayedBadge.visibility = if (item.isPlayed && !item.isActive) View.VISIBLE else View.GONE

            if (item.timeBadge.isNotBlank()) {
                binding.tvTimeBadge.text = item.timeBadge
                binding.tvTimeBadge.visibility = View.VISIBLE
            } else {
                binding.tvTimeBadge.visibility = View.GONE
            }

            if (item.playedPercent in 1..99) {
                binding.progressPlayed.progress = item.playedPercent
                binding.progressPlayed.visibility = View.VISIBLE
            } else {
                binding.progressPlayed.visibility = View.GONE
            }

            binding.tvCardTitle.text = item.title
            binding.tvCardTitle.setTextColor(
                ContextCompat.getColor(
                    ctx,
                    if (item.isActive) R.color.accent_primary else R.color.media_text_primary
                )
            )
            if (item.subtitle.isNotBlank()) {
                binding.tvCardSubtitle.text = item.subtitle
                binding.tvCardSubtitle.visibility = View.VISIBLE
            } else {
                binding.tvCardSubtitle.visibility = View.GONE
            }

            binding.ivThumb.dispose()
            binding.ivThumb.setImageDrawable(null)
            binding.tvPlaceholderLabel.text = item.fallbackPlaceholder

            val url = item.imageUrl
            if (!url.isNullOrBlank()) {
                binding.tvPlaceholderLabel.visibility = View.GONE
                binding.ivThumb.load(url) {
                    crossfade(false)
                    listener(
                        onError = { _, _ ->
                            if (boundId == item.id) {
                                binding.tvPlaceholderLabel.visibility = View.VISIBLE
                            }
                        }
                    )
                }
            } else if (item.trickplayPositionMs != null && onRequestTrickplayFrame != null) {
                binding.tvPlaceholderLabel.visibility = View.VISIBLE
                val expectedId = item.id
                onRequestTrickplayFrame.invoke(item.trickplayPositionMs) { bmp ->
                    if (boundId == expectedId && bmp != null && !bmp.isRecycled) {
                        binding.ivThumb.setImageBitmap(bmp)
                        binding.tvPlaceholderLabel.visibility = View.GONE
                    }
                }
            } else {
                binding.tvPlaceholderLabel.visibility = View.VISIBLE
            }

            binding.root.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onItemClick(pos, item)
                }
            }
        }
    }
}
