package com.jmgo.jellylite.ui.common

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.viewbinding.ViewBinding

/**
 * ViewBinding 基础 Fragment（DESIGN §1.1），统一在 onDestroyView 释放视图引用。
 */
abstract class BaseBindingFragment<VB : ViewBinding> : Fragment() {

    private var _binding: VB? = null
    protected val bindingOrNull: VB?
        get() = _binding
    protected val binding: VB
        get() = checkNotNull(_binding) { "ViewBinding 仅在 onCreateView 至 onDestroyView 之间可用" }

    protected abstract fun inflateBinding(inflater: LayoutInflater, container: ViewGroup?): VB

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val vb = inflateBinding(inflater, container)
        _binding = vb
        return vb.root
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
