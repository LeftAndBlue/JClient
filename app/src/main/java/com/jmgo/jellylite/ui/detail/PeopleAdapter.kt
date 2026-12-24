package com.jmgo.jellylite.ui.detail

import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.crossfade
import com.jmgo.jellylite.databinding.ItemPersonBinding

/**
 * 演员展示模型（DESIGN §2 详情与演员 & §3.2-G）。
 */
data class PersonUi(
    val id: String,
    val name: String,
    val role: String? = null,
    val imageUrl: String? = null
)

/**
 * 详情页演员横向列表适配器（DESIGN §1.2 & §5）。
 */
class PeopleAdapter(
    private val onClick: (PersonUi) -> Unit = {}
) : RecyclerView.Adapter<PeopleAdapter.Holder>() {

    private var items: List<PersonUi> = emptyList()

    fun submitList(newItems: List<PersonUi>) {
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
        val binding = ItemPersonBinding.inflate(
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
        private val binding: ItemPersonBinding,
        private val onClick: (PersonUi) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        init {
            binding.ivAvatar.outlineProvider = ViewOutlineProvider.BACKGROUND
            binding.ivAvatar.clipToOutline = true
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                binding.root,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.CARD
            )
        }

        fun bind(item: PersonUi) {
            binding.tvName.text = item.name
            binding.tvRole.text = item.role.orEmpty()
            val url = item.imageUrl
            if (url.isNullOrBlank()) {
                binding.ivAvatar.setImageDrawable(null)
            } else {
                binding.ivAvatar.load(url) {
                    crossfade(false)
                }
            }
            binding.root.setOnClickListener { onClick(item) }
        }
    }
}
