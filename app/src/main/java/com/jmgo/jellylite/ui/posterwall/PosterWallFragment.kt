package com.jmgo.jellylite.ui.posterwall

import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import com.jmgo.jellylite.ui.common.GlassDialogs
import androidx.core.content.ContextCompat
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.FragmentPosterWallBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.DeviceFormFactor
import com.jmgo.jellylite.ui.common.KeyHandler
import com.jmgo.jellylite.ui.common.KeyThrottle
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
import com.jmgo.jellylite.ui.detail.DetailFragment
import com.jmgo.jellylite.ui.music.MusicFragment
import com.jmgo.jellylite.ui.search.GlobalSearchDialogFragment
import kotlinx.coroutines.launch

/**
 * 无侧边栏全屏纯海报墙页：全屏铺满资源海报，支持轻量化顶部分类与全局搜索。
 */
class PosterWallFragment : BaseBindingFragment<FragmentPosterWallBinding>(), KeyHandler {

    private val viewModel: PosterWallViewModel by viewModels {
        ViewModelFactories.posterWall(appContainer())
    }

    private lateinit var adapter: PosterWallAdapter
    private lateinit var gridLayoutManager: GridLayoutManager
    // 垂直 2:3 海报网格单行高度较大，限制连按最低间隔 95ms 确保布局与滚动严密跟手
    private val keyThrottle = KeyThrottle.eased(
        maxIntervalMs = 175L,
        minIntervalMs = 95L,
        rampDurationMs = 900L
    )
    private var requestedInitialFocus = false
    private var consumedBackDown = false

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentPosterWallBinding = FragmentPosterWallBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (!returnFocusToTopMenuIfNeeded()) {
                        isEnabled = false
                        requireActivity().onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        )

        val isTv = DeviceFormFactor.isTv(requireContext())
        binding.btnBack.visibility = if (isTv) View.GONE else View.VISIBLE
        binding.btnBack.setOnClickListener { Navigator.pop(parentFragmentManager) }
        binding.btnSearch.setOnClickListener {
            GlobalSearchDialogFragment.show(parentFragmentManager)
        }

        binding.btnFilterAll.setOnClickListener { viewModel.selectFilter(PosterWallFilter.ALL) }
        binding.btnFilterMovies.setOnClickListener { viewModel.selectFilter(PosterWallFilter.MOVIES) }
        binding.btnFilterSeries.setOnClickListener { viewModel.selectFilter(PosterWallFilter.SERIES) }
        binding.btnFilterMusic.setOnClickListener { viewModel.selectFilter(PosterWallFilter.MUSIC) }

        listOf(binding.btnBack, binding.btnSearch).forEach { btn ->
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                btn,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.ICON_BUTTON
            )
        }
        listOf(
            binding.btnFilterAll,
            binding.btnFilterMovies,
            binding.btnFilterSeries,
            binding.btnFilterMusic
        ).forEach { pill ->
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                pill,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.PILL
            )
        }

        adapter = PosterWallAdapter(
            onLongClick = { entry -> showContextDialog(entry) },
            onClick = { entry -> openItem(entry) }
        )
        gridLayoutManager = GridLayoutManager(
            requireContext(),
            PosterWallViewModel.calculateWallSpan(resources.configuration.screenWidthDp)
        )
        binding.rvPosterWall.layoutManager = gridLayoutManager
        binding.rvPosterWall.adapter = adapter
        binding.rvPosterWall.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val lastVisible = gridLayoutManager.findLastVisibleItemPosition()
                val total = adapter.itemCount
                if (total > 0 && lastVisible >= total - PREFETCH_THRESHOLD) {
                    viewModel.loadNextPage()
                }
            }
        })

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state -> render(state) }
                }
                launch {
                    viewModel.toastEvents.collect { msg ->
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        viewModel.loadInitial()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        gridLayoutManager.spanCount = PosterWallViewModel.calculateWallSpan(newConfig.screenWidthDp)
    }

    override fun onKey(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) {
                if (consumedBackDown) {
                    consumedBackDown = false
                    return true
                }
                return false
            }
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (event.repeatCount > 0 && consumedBackDown) {
                    return true
                }
                if (returnFocusToTopMenuIfNeeded()) {
                    consumedBackDown = true
                    return true
                }
                consumedBackDown = false
                return false
            }
        }
        val isDpadDir = code == KeyEvent.KEYCODE_DPAD_UP ||
            code == KeyEvent.KEYCODE_DPAD_DOWN ||
            code == KeyEvent.KEYCODE_DPAD_LEFT ||
            code == KeyEvent.KEYCODE_DPAD_RIGHT

        if (event.action == KeyEvent.ACTION_UP && isDpadDir) {
            keyThrottle.reset()
            return false
        }
        if (event.action != KeyEvent.ACTION_DOWN) return false
        if (isDpadDir && event.repeatCount > 0 && !keyThrottle.shouldAccept(code)) {
            return true
        }
        return false
    }

    private fun isTopMenuView(target: View): Boolean {
        val b = bindingOrNull ?: return false
        return target === b.btnBack ||
            target === b.btnFilterAll ||
            target === b.btnFilterMovies ||
            target === b.btnFilterSeries ||
            target === b.btnFilterMusic ||
            target === b.btnSearch
    }

    private fun returnFocusToTopMenuIfNeeded(): Boolean {
        val b = bindingOrNull ?: return false
        val focused = view?.findFocus()
        if (focused != null && isTopMenuView(focused)) {
            return false
        }
        if (focused == null && !DeviceFormFactor.isTv(requireContext())) {
            return false
        }
        val target = when (viewModel.uiState.value.filter) {
            PosterWallFilter.ALL -> b.btnFilterAll
            PosterWallFilter.MOVIES -> b.btnFilterMovies
            PosterWallFilter.SERIES -> b.btnFilterSeries
            PosterWallFilter.MUSIC -> b.btnFilterMusic
        }
        return target.requestFocus() || target.requestFocusFromTouch()
    }

    override fun onDestroyView() {
        consumedBackDown = false
        super.onDestroyView()
    }

    private fun render(state: PosterWallUiState) {
        renderFilterPills(state.filter)
        adapter.submitList(state.items)
        binding.tvCount.text = if (state.totalCount > 0) {
            getString(R.string.poster_wall_count_fmt, state.totalCount)
        } else {
            ""
        }

        when {
            state.loading && state.items.isEmpty() -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.setText(R.string.player_loading)
            }
            state.error != null && state.items.isEmpty() -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.text = state.error
            }
            !state.loading && state.items.isEmpty() -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.setText(R.string.poster_wall_empty)
            }
            else -> {
                binding.tvStatus.visibility = View.GONE
            }
        }

        if (!requestedInitialFocus &&
            DeviceFormFactor.isTv(requireContext()) &&
            !state.loading &&
            state.items.isNotEmpty()
        ) {
            requestedInitialFocus = true
            binding.rvPosterWall.post {
                binding.rvPosterWall.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
            }
        }
    }

    private fun renderFilterPills(active: PosterWallFilter) {
        val accent = ContextCompat.getColor(requireContext(), R.color.accent_primary)
        val primary = ContextCompat.getColor(requireContext(), R.color.text_primary)
        val mapping = listOf(
            binding.btnFilterAll to PosterWallFilter.ALL,
            binding.btnFilterMovies to PosterWallFilter.MOVIES,
            binding.btnFilterSeries to PosterWallFilter.SERIES,
            binding.btnFilterMusic to PosterWallFilter.MUSIC
        )
        for ((view, filter) in mapping) {
            val selected = filter == active
            view.isSelected = selected
            view.setTextColor(if (selected) accent else primary)
        }
    }

    private fun openItem(entry: PosterWallItemUi) {
        if (entry.itemType.equals("MusicAlbum", ignoreCase = true)) {
            Navigator.push(
                parentFragmentManager,
                MusicFragment.newInstance(
                    libraryId = "",
                    title = entry.poster.title,
                    initialAlbumId = entry.poster.id
                )
            )
        } else {
            Navigator.push(parentFragmentManager, DetailFragment.newInstance(entry.poster.id))
        }
    }

    private fun showContextDialog(entry: PosterWallItemUi) {
        val poster = entry.poster
        val favLabel = getString(
            if (poster.isFavorite) R.string.action_unfavorite else R.string.action_favorite
        )
        val playedLabel = getString(
            if (poster.played) R.string.action_mark_unplayed else R.string.action_mark_played
        )
        GlassDialogs.showList(
            context = requireContext(),
            title = poster.title,
            items = listOf(favLabel, playedLabel)
        ) { which ->
            when (which) {
                0 -> viewModel.toggleFavorite(poster.id)
                1 -> viewModel.togglePlayed(poster.id)
            }
        }
    }

    companion object {
        private const val PREFETCH_THRESHOLD = 12
    }
}
