package com.jmgo.jellylite.ui.person

import android.content.res.Configuration
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import coil3.load
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.FragmentPersonBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.DeviceFormFactor
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.PosterAdapter
import com.jmgo.jellylite.ui.common.PosterCardStyle
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
import com.jmgo.jellylite.ui.detail.DetailFragment
import kotlinx.coroutines.launch

/**
 * 演职员作品海报墙页（点击详情页演员进入）。
 */
class PersonFragment : BaseBindingFragment<FragmentPersonBinding>() {

    private val viewModel: PersonViewModel by viewModels {
        ViewModelFactories.person(appContainer())
    }

    private lateinit var adapter: PosterAdapter
    private lateinit var gridLayoutManager: GridLayoutManager

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentPersonBinding = FragmentPersonBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val personId = arguments?.getString(ARG_PERSON_ID).orEmpty()
        val name = arguments?.getString(ARG_NAME).orEmpty()
        val role = arguments?.getString(ARG_ROLE).orEmpty()
        val avatarUrl = arguments?.getString(ARG_AVATAR_URL)

        val isTv = DeviceFormFactor.isTv(requireContext())
        binding.btnBack.visibility = if (isTv) View.GONE else View.VISIBLE
        binding.btnBack.setOnClickListener { Navigator.pop(parentFragmentManager) }

        binding.ivPersonAvatar.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        binding.ivPersonAvatar.clipToOutline = true
        binding.tvPersonName.text = name
        if (role.isNotBlank()) {
            binding.tvPersonRole.visibility = View.VISIBLE
            binding.tvPersonRole.text = role
        }
        if (!avatarUrl.isNullOrBlank()) {
            binding.ivPersonAvatar.load(avatarUrl)
        }

        adapter = PosterAdapter { poster ->
            Navigator.push(parentFragmentManager, DetailFragment.newInstance(poster.id))
        }
        gridLayoutManager = GridLayoutManager(requireContext(), DeviceFormFactor.landscapeGridSpan(requireContext()))
        binding.rvPersonWorks.layoutManager = gridLayoutManager
        binding.rvPersonWorks.adapter = adapter

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { render(it) }
            }
        }

        if (personId.isNotBlank()) {
            viewModel.loadPerson(personId)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        gridLayoutManager.spanCount = DeviceFormFactor.landscapeGridSpan(requireContext())
    }

    private fun render(state: PersonUiState) {
        adapter.submitList(state.works)
        binding.tvPersonCount.text =
            if (!state.loading && state.error == null) {
                getString(R.string.person_works_count_fmt, state.works.size)
            } else {
                ""
            }

        if (!state.bio.isNullOrBlank()) {
            binding.tvPersonBio.visibility = View.VISIBLE
            binding.tvPersonBio.text = state.bio
        } else {
            binding.tvPersonBio.visibility = View.GONE
        }

        when {
            state.loading -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.setText(R.string.player_loading)
            }
            state.error != null -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.text = state.error
            }
            state.works.isEmpty() -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.setText(R.string.person_empty_works)
            }
            else -> binding.tvStatus.visibility = View.GONE
        }

        if (DeviceFormFactor.isTv(requireContext()) && !state.loading && state.works.isNotEmpty()) {
            binding.rvPersonWorks.post {
                binding.rvPersonWorks.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
            }
        }
    }

    companion object {
        private const val ARG_PERSON_ID = "arg_person_id"
        private const val ARG_NAME = "arg_name"
        private const val ARG_ROLE = "arg_role"
        private const val ARG_AVATAR_URL = "arg_avatar_url"

        fun newInstance(
            personId: String,
            name: String,
            role: String? = null,
            avatarUrl: String? = null
        ): PersonFragment {
            return PersonFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_PERSON_ID, personId)
                    putString(ARG_NAME, name)
                    if (!role.isNullOrBlank()) putString(ARG_ROLE, role)
                    if (!avatarUrl.isNullOrBlank()) putString(ARG_AVATAR_URL, avatarUrl)
                }
            }
        }
    }
}
