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
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.FragmentPosterWallBinding
import com.jmgo.jellylite.tvremote.RemoteBackCoordinator
import com.jmgo.jellylite.tvremote.RemoteKeyEvent
import com.jmgo.jellylite.tvremote.RemoteKeyHandler
import com.jmgo.jellylite.tvremote.RemoteKeyThrottle
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.DeviceFormFactor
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
class PosterWallFragment : BaseBindingFragment<FragmentPosterWallBinding>(), RemoteKeyHandler {

    private val viewModel: PosterWallViewModel by viewModels {
        ViewModelFactories.posterWall(appContainer())
    }

    private lateinit var adapter: PosterWallAdapter
    private val keyThrottle = RemoteKeyThrottle.eased(
        maxIntervalMs = 175L,
        minIntervalMs = 95L,
        rampDurationMs = 900L
    )
    private var requestedInitialFocus = false
    private val backCoordinator = RemoteBackCoordinator(
        onInterceptBack = ::returnFocusToTopMenuIfNeeded
    )

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentPosterWallBinding = FragmentPosterWallBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        backCoordinator.attach(requireActivity().onBackPressedDispatcher, viewLifecycleOwner)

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

        val detailPrefetcher = appContainer().detailPrefetcher
        adapter = PosterWallAdapter(
            onLongClick = { entry -> showContextDialog(entry) },
            onItemFocused = { entry ->
                if (!entry.itemType.equals("MusicAlbum", ignoreCase = true)) {
                    detailPrefetcher.schedulePrefetch(entry.poster.id)
                }
            },
            onClick = { entry -> openItem(entry) }
        )
        binding.rvPosterWall.configureGrid(
            spanCount = PosterWallViewModel.calculateWallSpan(resources.configuration.screenWidthDp),
            prefetchThreshold = PREFETCH_THRESHOLD,
            onNearEnd = { viewModel.loadNextPage() }
        )
        binding.rvPosterWall.adapter = adapter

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
        binding.rvPosterWall.updateSpanCount(PosterWallViewModel.calculateWallSpan(newConfig.screenWidthDp))
    }

    override fun onRemoteKey(event: RemoteKeyEvent): Boolean {
        if (backCoordinator.onRemoteKey(event)) return true
        if (event.isActionUp && event.key.isDirectional) {
            keyThrottle.reset()
            return false
        }
        if (!event.isActionDown) return false
        if (event.key.isDirectional && event.isRepeatDown && !keyThrottle.shouldAccept(event.keyCode)) {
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

    override fun onPause() {
        backCoordinator.setActive(false)
        appContainer().detailPrefetcher.cancelPending()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        backCoordinator.setActive(true)
        viewModel.refreshIfStale()
    }

    override fun onDestroyView() {
        appContainer().detailPrefetcher.cancelPending()
        backCoordinator.reset()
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

    private var hasRenderedFilterOnce = false

    private fun renderFilterPills(active: PosterWallFilter) {
        val accent = ContextCompat.getColor(requireContext(), R.color.accent_primary)
        val primary = ContextCompat.getColor(requireContext(), R.color.text_primary)
        val mapping = listOf(
            binding.btnFilterAll to PosterWallFilter.ALL,
            binding.btnFilterMovies to PosterWallFilter.MOVIES,
            binding.btnFilterSeries to PosterWallFilter.SERIES,
            binding.btnFilterMusic to PosterWallFilter.MUSIC
        )
        var activeView: View? = null
        for ((view, filter) in mapping) {
            val selected = filter == active
            view.isSelected = selected
            view.setTextColor(if (selected) accent else primary)
            if (selected) activeView = view
        }
        val target = activeView ?: return
        val shouldAnimate = hasRenderedFilterOnce
        hasRenderedFilterOnce = true
        target.post {
            if (!isAdded || bindingOrNull == null) return@post
            (activity as? com.jmgo.jellylite.ui.MainActivity)
                ?.glideLiquidGlassTo(target, persist = true, animate = shouldAnimate)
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
