package com.jmgo.jellylite.ui.detail

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import com.jmgo.jellylite.databinding.FragmentDetailBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment

/**
 * 电影/剧集详情页 + 季/集横向快选 + 收藏/已看按钮（DESIGN §1.2）。
 */
class DetailFragment : BaseBindingFragment<FragmentDetailBinding>() {

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentDetailBinding = FragmentDetailBinding.inflate(inflater, container, false)

    companion object {
        const val ARG_ITEM_ID: String = "arg_item_id"

        fun newInstance(itemId: String): DetailFragment {
            return DetailFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_ITEM_ID, itemId)
                }
            }
        }
    }
}
