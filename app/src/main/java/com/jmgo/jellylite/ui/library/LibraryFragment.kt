package com.jmgo.jellylite.ui.library

import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import com.jmgo.jellylite.ui.common.GlassDialogs
import androidx.core.content.ContextCompat
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.FragmentLibraryBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.DeviceFormFactor
import com.jmgo.jellylite.ui.common.KeyHandler
import com.jmgo.jellylite.ui.common.KeyThrottle
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.PosterAdapter
import com.jmgo.jellylite.ui.common.PosterCardStyle
import com.jmgo.jellylite.ui.common.PosterItemUi
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
import com.jmgo.jellylite.ui.detail.DetailFragment
import com.jmgo.jellylite.ui.search.GlobalSearchDialogFragment
import kotlinx.coroutines.launch

/**
 * 影视海报墙网格（5 列、顶部筛选排序栏、60ms 方向键节流与长按快捷操作，DESIGN §1.2, §2, §5）。
 */
class LibraryFragment : BaseBindingFragment<FragmentLibraryBinding>(), KeyHandler {

    private val viewModel: LibraryViewModel by viewModels {
        ViewModelFactories.library(appContainer())
    }

    private lateinit var adapter: PosterAdapter
    private lateinit var gridLayoutManager: GridLayoutManager
    private lateinit var recentAdapter: PosterAdapter
    private lateinit var topRatedAdapter: PosterAdapter
    private val keyThrottle = KeyThrottle.eased(
        maxIntervalMs = 175L,
        minIntervalMs = 95L,
        rampDurationMs = 900L
    )
    private var showingRecommended = false
    private var pendingGridFocusRestore = false

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentLibraryBinding = FragmentLibraryBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val libraryId = arguments?.getString(ARG_LIBRARY_ID).orEmpty()
        val title = arguments?.getString(ARG_TITLE).orEmpty()
        val collectionType = arguments?.getString(ARG_COLLECTION_TYPE)
        if (title.isNotBlank()) {
            binding.tvTitle.text = title
        }

        adapter = PosterAdapter(
            cardStyle = PosterCardStyle.LANDSCAPE_GRID,
            onLongClick = { poster -> showPosterContextDialog(poster) },
            onClick = { poster ->
                Navigator.push(parentFragmentManager, DetailFragment.newInstance(poster.id))
            }
        )
        val isTv = DeviceFormFactor.isTv(requireContext())
        binding.btnBack.visibility = if (isTv) View.GONE else View.VISIBLE
        binding.btnBack.setOnClickListener { Navigator.pop(parentFragmentManager) }

        val span = DeviceFormFactor.landscapeGridSpan(requireContext())
        gridLayoutManager = GridLayoutManager(requireContext(), span)
        binding.rvPosters.layoutManager = gridLayoutManager
        binding.rvPosters.adapter = adapter
        binding.rvPosters.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val lastVisible = gridLayoutManager.findLastVisibleItemPosition()
                val total = adapter.itemCount
                if (total > 0 && lastVisible >= total - PREFETCH_THRESHOLD) {
                    viewModel.loadNextPage()
                }
            }
        })

        recentAdapter = PosterAdapter(
            cardStyle = PosterCardStyle.LANDSCAPE_SHELF,
            onLongClick = { poster -> showPosterContextDialog(poster) },
            onClick = { poster ->
                Navigator.push(parentFragmentManager, DetailFragment.newInstance(poster.id))
            }
        )
        topRatedAdapter = PosterAdapter(
            cardStyle = PosterCardStyle.LANDSCAPE_SHELF,
            onLongClick = { poster -> showPosterContextDialog(poster) },
            onClick = { poster ->
                Navigator.push(parentFragmentManager, DetailFragment.newInstance(poster.id))
            }
        )
        binding.rvLibRecent.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvLibRecent.adapter = recentAdapter
        binding.rvLibTopRated.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvLibTopRated.adapter = topRatedAdapter

        binding.btnTabRecommended.setOnClickListener { setRecommendedTab(true) }
        binding.btnTabLibrary.setOnClickListener { setRecommendedTab(false) }
        binding.btnLibrarySearch.setOnClickListener {
            GlobalSearchDialogFragment.show(parentFragmentManager)
        }
        setRecommendedTab(false)

        binding.btnFilterGenre.setOnClickListener { showGenreDialog() }
        binding.btnFilterYear.setOnClickListener { showYearDialog() }
        binding.btnFilterRating.setOnClickListener { showRatingDialog() }
        binding.btnFilterStatus.setOnClickListener { showStatusDialog() }
        binding.btnSortBy.setOnClickListener { showSortByDialog() }
        binding.btnSortOrder.setOnClickListener {
            viewModel.updateFilter { it.copy(descending = !it.descending) }
        }
        listOf(binding.btnBack, binding.btnLibrarySearch).forEach { btn ->
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                btn,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.ICON_BUTTON
            )
        }
        listOf(
            binding.btnTabRecommended,
            binding.btnTabLibrary,
            binding.btnFilterGenre,
            binding.btnFilterYear,
            binding.btnFilterRating,
            binding.btnFilterStatus,
            binding.btnSortBy,
            binding.btnSortOrder
        ).forEach { pill ->
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                pill,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.PILL
            )
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        adapter.submitList(state.items)
                        binding.tvCount.text =
                            if (state.totalCount > 0) "${state.items.size} / ${state.totalCount}" else ""
                        if (pendingGridFocusRestore &&
                            !showingRecommended &&
                            !state.loading &&
                            state.items.isNotEmpty() &&
                            DeviceFormFactor.isTv(requireContext())
                        ) {
                            pendingGridFocusRestore = false
                            val pos = viewModel.focusMemory.restore(SCOPE_GRID) ?: 0
                            restoreGridFocus(pos)
                        }
                    }
                }
                launch {
                    viewModel.filterState.collect { fs -> renderFilterBar(fs) }
                }
                launch {
                    viewModel.recommendedRecent.collect { list ->
                        recentAdapter.submitList(list)
                        val vis = if (list.isNotEmpty()) View.VISIBLE else View.GONE
                        binding.tvLibRecentTitle.visibility = vis
                        binding.rvLibRecent.visibility = vis
                    }
                }
                launch {
                    viewModel.recommendedTopRated.collect { list ->
                        topRatedAdapter.submitList(list)
                        val vis = if (list.isNotEmpty()) View.VISIBLE else View.GONE
                        binding.tvLibTopTitle.visibility = vis
                        binding.rvLibTopRated.visibility = vis
                    }
                }
                launch {
                    viewModel.toastEvents.collect { msg ->
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        viewModel.initAndLoad(libraryId, collectionType)
    }

    override fun onKey(event: KeyEvent): Boolean {
        val code = event.keyCode
        val isDpadDir = code == KeyEvent.KEYCODE_DPAD_UP ||
            code == KeyEvent.KEYCODE_DPAD_DOWN ||
            code == KeyEvent.KEYCODE_DPAD_LEFT ||
            code == KeyEvent.KEYCODE_DPAD_RIGHT

        if (event.action == KeyEvent.ACTION_UP && isDpadDir) {
            keyThrottle.reset()
            return false
        }

        if (event.action != KeyEvent.ACTION_DOWN) return false

        if (isDpadDir && event.repeatCount > 0) {
            if (!keyThrottle.shouldAccept(code)) {
                return true
            }
        }

        if (code == KeyEvent.KEYCODE_MENU) {
            val focused = view?.findFocus()
            val inFilterBar = focused != null && isViewInsideFilterBar(focused)
            if (inFilterBar) {
                val pos = viewModel.focusMemory.restore(SCOPE_GRID) ?: 0
                restoreGridFocus(pos)
            } else {
                // 跳往筛选栏前先记录当前网格焦点索引，确保再按 MENU 键能回到同一张海报
                if (focused != null) {
                    val holder = binding.rvPosters.findContainingViewHolder(focused)
                    val pos = holder?.bindingAdapterPosition ?: RecyclerView.NO_POSITION
                    if (pos != RecyclerView.NO_POSITION) {
                        viewModel.focusMemory.save(SCOPE_GRID, pos)
                    }
                }
                binding.btnFilterGenre.requestFocus()
            }
            return true
        }
        return false
    }

    private fun setRecommendedTab(recommended: Boolean) {
        showingRecommended = recommended
        binding.btnTabRecommended.isSelected = recommended
        binding.btnTabLibrary.isSelected = !recommended
        val accent = ContextCompat.getColor(requireContext(), R.color.accent_primary)
        val secondary = ContextCompat.getColor(requireContext(), R.color.text_secondary)
        binding.btnTabRecommended.setTextColor(if (recommended) accent else secondary)
        binding.btnTabLibrary.setTextColor(if (!recommended) accent else secondary)
        binding.layoutRecommended.visibility = if (recommended) View.VISIBLE else View.GONE
        binding.layoutLibraryGrid.visibility = if (recommended) View.GONE else View.VISIBLE
    }

    private fun isViewInsideFilterBar(target: View): Boolean {
        var cur: View? = target
        while (cur != null) {
            if (cur.id == R.id.layout_filter_bar) return true
            cur = cur.parent as? View
        }
        return false
    }

    private fun renderFilterBar(fs: LibraryFilterState) {
        binding.btnFilterGenre.text = getString(
            R.string.filter_genre_fmt,
            fs.genre ?: getString(R.string.filter_all)
        )
        binding.btnFilterYear.text = getString(
            R.string.filter_year_fmt,
            fs.year?.toString() ?: getString(R.string.filter_all)
        )
        binding.btnFilterRating.text = getString(
            R.string.filter_rating_fmt,
            fs.minRating?.let { "${it}+" } ?: getString(R.string.filter_unlimited)
        )
        binding.btnFilterStatus.text = getString(R.string.filter_status_fmt, fs.status.label)
        binding.btnSortBy.text = getString(R.string.sort_by_fmt, fs.sortBy.label)
        binding.btnSortOrder.text = getString(
            if (fs.descending) R.string.sort_order_desc else R.string.sort_order_asc
        )
    }

    private fun showGenreDialog() {
        val genres = viewModel.filters.value?.genres.orEmpty()
        val labels = listOf(getString(R.string.filter_all)) + genres
        val cur = viewModel.filterState.value.genre
        val selectedIdx = if (cur == null) 0 else (genres.indexOf(cur).takeIf { it >= 0 }?.plus(1) ?: 0)
        GlassDialogs.showList(requireContext(), R.string.filter_dialog_genre, labels, selectedIdx) { which ->
            val selected = if (which == 0) null else genres[which - 1]
            viewModel.updateFilter { it.copy(genre = selected) }
        }
    }

    private fun showYearDialog() {
        val years = viewModel.filters.value?.years.orEmpty().sortedDescending()
        val labels = listOf(getString(R.string.filter_all)) + years.map { it.toString() }
        val cur = viewModel.filterState.value.year
        val selectedIdx = if (cur == null) 0 else (years.indexOf(cur).takeIf { it >= 0 }?.plus(1) ?: 0)
        GlassDialogs.showList(requireContext(), R.string.filter_dialog_year, labels, selectedIdx) { which ->
            val selected = if (which == 0) null else years[which - 1]
            viewModel.updateFilter { it.copy(year = selected) }
        }
    }

    private fun showRatingDialog() {
        val ratings = listOf<Double?>(null, 7.0, 8.0, 8.5)
        val labels = listOf(
            getString(R.string.filter_unlimited),
            "7.0+",
            "8.0+",
            "8.5+"
        )
        val cur = viewModel.filterState.value.minRating
        val selectedIdx = ratings.indexOfFirst { it == cur }.coerceAtLeast(0)
        GlassDialogs.showList(requireContext(), R.string.filter_dialog_rating, labels, selectedIdx) { which ->
            viewModel.updateFilter { it.copy(minRating = ratings[which]) }
        }
    }

    private fun showStatusDialog() {
        val entries = LibraryStatusFilter.entries
        val labels = entries.map { it.label }
        val selectedIdx = entries.indexOf(viewModel.filterState.value.status).coerceAtLeast(0)
        GlassDialogs.showList(requireContext(), R.string.filter_dialog_status, labels, selectedIdx) { which ->
            viewModel.updateFilter { it.copy(status = entries[which]) }
        }
    }

    private fun showSortByDialog() {
        val entries = LibrarySortBy.entries
        val labels = entries.map { it.label }
        val selectedIdx = entries.indexOf(viewModel.filterState.value.sortBy).coerceAtLeast(0)
        GlassDialogs.showList(requireContext(), R.string.sort_dialog_title, labels, selectedIdx) { which ->
            viewModel.updateFilter { it.copy(sortBy = entries[which]) }
        }
    }

    private fun showPosterContextDialog(poster: PosterItemUi) {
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

    override fun onPause() {
        val focused = view?.findFocus()
        if (focused != null) {
            val holder = binding.rvPosters.findContainingViewHolder(focused)
            val pos = holder?.bindingAdapterPosition ?: RecyclerView.NO_POSITION
            if (pos != RecyclerView.NO_POSITION) {
                viewModel.focusMemory.save(SCOPE_GRID, pos)
            }
        }
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        gridLayoutManager.spanCount = DeviceFormFactor.landscapeGridSpan(requireContext())
    }

    override fun onResume() {
        super.onResume()
        if (!DeviceFormFactor.isTv(requireContext())) return
        val pos = viewModel.focusMemory.restore(SCOPE_GRID) ?: 0
        if (adapter.itemCount <= 0) {
            pendingGridFocusRestore = true
            return
        }
        restoreGridFocus(pos)
    }

    private fun restoreGridFocus(targetPos: Int) {
        val b = bindingOrNull ?: return
        val count = adapter.itemCount
        if (count <= 0) {
            pendingGridFocusRestore = true
            return
        }
        val safePos = targetPos.coerceIn(0, count - 1)
        b.rvPosters.scrollToPosition(safePos)
        b.rvPosters.post {
            val vb = bindingOrNull ?: return@post
            if (!isAdded || view == null) return@post
            vb.rvPosters.findViewHolderForAdapterPosition(safePos)?.itemView?.requestFocus()
                ?: vb.rvPosters.requestFocus()
        }
    }

    companion object {
        private const val ARG_LIBRARY_ID = "arg_library_id"
        private const val ARG_TITLE = "arg_title"
        private const val ARG_COLLECTION_TYPE = "arg_collection_type"
        private const val PREFETCH_THRESHOLD = 10
        private const val SCOPE_GRID = "library_grid"

        fun newInstance(libraryId: String, title: String, collectionType: String?): LibraryFragment {
            return LibraryFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_LIBRARY_ID, libraryId)
                    putString(ARG_TITLE, title)
                    putString(ARG_COLLECTION_TYPE, collectionType)
                }
            }
        }
    }
}
