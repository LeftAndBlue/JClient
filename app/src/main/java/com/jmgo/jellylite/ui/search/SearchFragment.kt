package com.jmgo.jellylite.ui.search

import android.content.res.Configuration
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.FragmentSearchBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.DeviceFormFactor
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.PosterAdapter
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
import com.jmgo.jellylite.ui.detail.DetailFragment
import com.jmgo.jellylite.ui.music.MusicFragment
import com.jmgo.jellylite.ui.music.MusicPlayerFragment
import com.jmgo.jellylite.ui.player.PlayerFragment
import kotlinx.coroutines.launch

/**
 * 遥控器友好搜索页（DESIGN §1.2 & §6 M2）。
 */
class SearchFragment : BaseBindingFragment<FragmentSearchBinding>() {

    private val viewModel: SearchViewModel by viewModels {
        ViewModelFactories.search(appContainer())
    }

    private lateinit var adapter: PosterAdapter
    private lateinit var gridLayoutManager: GridLayoutManager
    private var currentResults: List<SearchResultUi> = emptyList()

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentSearchBinding = FragmentSearchBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = PosterAdapter { poster ->
            val hit = currentResults.firstOrNull { it.poster.id == poster.id } ?: return@PosterAdapter
            openSearchResult(hit)
        }
        val isTv = DeviceFormFactor.isTv(requireContext())
        binding.btnBack.visibility = if (isTv) View.GONE else View.VISIBLE
        binding.btnBack.setOnClickListener { Navigator.pop(parentFragmentManager) }

        gridLayoutManager = GridLayoutManager(requireContext(), DeviceFormFactor.landscapeGridSpan(requireContext()))
        binding.rvResults.layoutManager = gridLayoutManager
        binding.rvResults.adapter = adapter

        binding.btnClear.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playPillBounce(it)
            binding.etSearch.setText("")
            binding.etSearch.requestFocus()
        }
        com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
            binding.etSearch,
            style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.SEARCH_BOX
        )
        com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
            binding.btnClear,
            style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.BUTTON
        )
        com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
            binding.btnBack,
            style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.ICON_BUTTON
        )

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                viewModel.search(s?.toString().orEmpty())
            }
        })

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state -> render(state) }
            }
        }

        if (isTv) {
            binding.etSearch.requestFocus()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        gridLayoutManager.spanCount = DeviceFormFactor.landscapeGridSpan(requireContext())
    }

    private fun render(state: SearchUiState) {
        currentResults = state.results
        adapter.submitList(state.results.map { it.poster })

        when {
            state.error != null -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.text = state.error
            }
            state.query.isEmpty() -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.setText(R.string.search_empty_prompt)
            }
            state.loading -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.setText(R.string.search_loading)
            }
            state.results.isEmpty() -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.setText(R.string.search_no_results)
            }
            else -> {
                binding.tvStatus.visibility = View.GONE
            }
        }
    }

    private fun openSearchResult(result: SearchResultUi) {
        val type = result.item.type
        when {
            type.equals("Movie", true) || type.equals("Series", true) -> {
                Navigator.push(parentFragmentManager, DetailFragment.newInstance(result.item.id))
            }
            type.equals("Episode", true) -> {
                Navigator.push(
                    parentFragmentManager,
                    PlayerFragment.newInstance(
                        itemId = result.item.id,
                        resumeTicks = null,
                        preloadedItem = result.item
                    )
                )
            }
            type.equals("MusicAlbum", true) -> {
                Navigator.push(
                    parentFragmentManager,
                    MusicFragment.newInstance(
                        libraryId = "",
                        title = result.item.name.orEmpty(),
                        initialAlbumId = result.item.id
                    )
                )
            }
            type.equals("Audio", true) -> {
                val container = appContainer()
                container.appScope.launch {
                    container.musicPlayer.playQueue(listOf(result.item), 0)
                }
                Navigator.push(parentFragmentManager, MusicPlayerFragment())
            }
            else -> {
                Toast.makeText(
                    requireContext(),
                    R.string.home_feature_coming_soon,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    companion object {
        private const val RESERVED_UNUSED = 0
    }
}
