package com.jmgo.jellylite.ui.detail

import android.view.LayoutInflater
import android.view.ViewGroup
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
        items = newItems
        notifyDataSetChanged()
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
