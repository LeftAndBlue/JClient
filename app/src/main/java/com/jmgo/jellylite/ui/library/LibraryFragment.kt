package com.jmgo.jellylite.ui.library

import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.FragmentLibraryBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.KeyHandler
import com.jmgo.jellylite.ui.common.KeyThrottle
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.PosterAdapter
import com.jmgo.jellylite.ui.common.PosterItemUi
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
import com.jmgo.jellylite.ui.detail.DetailFragment
import kotlinx.coroutines.launch

/**
 * 影视海报墙网格（5 列、顶部筛选排序栏、60ms 方向键节流与长按快捷操作，DESIGN §1.2, §2, §5）。
 */
class LibraryFragment : BaseBindingFragment<FragmentLibraryBinding>(), KeyHandler {

    private val viewModel: LibraryViewModel by viewModels {
        ViewModelFactories.library(appContainer())
    }

    private lateinit var adapter: PosterAdapter
    private val keyThrottle = KeyThrottle(intervalMs = 60L)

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
            onLongClick = { poster -> showPosterContextDialog(poster) },
            onClick = { poster ->
                Navigator.push(parentFragmentManager, DetailFragment.newInstance(poster.id))
            }
        )
        val layoutManager = GridLayoutManager(requireContext(), GRID_SPAN)
        binding.rvPosters.layoutManager = layoutManager
        binding.rvPosters.adapter = adapter
        binding.rvPosters.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val lastVisible = layoutManager.findLastVisibleItemPosition()
                val total = adapter.itemCount
                if (total > 0 && lastVisible >= total - PREFETCH_THRESHOLD) {
                    viewModel.loadNextPage()
                }
            }
        })

        binding.btnFilterGenre.setOnClickListener { showGenreDialog() }
        binding.btnFilterYear.setOnClickListener { showYearDialog() }
        binding.btnFilterRating.setOnClickListener { showRatingDialog() }
        binding.btnFilterStatus.setOnClickListener { showStatusDialog() }
        binding.btnSortBy.setOnClickListener { showSortByDialog() }
        binding.btnSortOrder.setOnClickListener {
            viewModel.updateFilter { it.copy(descending = !it.descending) }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        adapter.submitList(state.items)
                        binding.tvCount.text =
                            if (state.totalCount > 0) "${state.items.size} / ${state.totalCount}" else ""
                        state.error?.let { err ->
                            Toast.makeText(requireContext(), err, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                launch {
                    viewModel.filterState.collect { fs -> renderFilterBar(fs) }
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
                binding.rvPosters.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus()
                    ?: binding.rvPosters.requestFocus()
            } else {
                binding.btnFilterGenre.requestFocus()
            }
            return true
        }
        return false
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
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.filter_dialog_genre)
            .setItems(labels.toTypedArray()) { _, which ->
                val selected = if (which == 0) null else genres[which - 1]
                viewModel.updateFilter { it.copy(genre = selected) }
            }
            .show()
    }

    private fun showYearDialog() {
        val years = viewModel.filters.value?.years.orEmpty().sortedDescending()
        val labels = listOf(getString(R.string.filter_all)) + years.map { it.toString() }
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.filter_dialog_year)
            .setItems(labels.toTypedArray()) { _, which ->
                val selected = if (which == 0) null else years[which - 1]
                viewModel.updateFilter { it.copy(year = selected) }
            }
            .show()
    }

    private fun showRatingDialog() {
        val ratings = listOf<Double?>(null, 7.0, 8.0, 8.5)
        val labels = arrayOf(
            getString(R.string.filter_unlimited),
            "7.0+",
            "8.0+",
            "8.5+"
        )
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.filter_dialog_rating)
            .setItems(labels) { _, which ->
                viewModel.updateFilter { it.copy(minRating = ratings[which]) }
            }
            .show()
    }

    private fun showStatusDialog() {
        val entries = LibraryStatusFilter.entries
        val labels = entries.map { it.label }.toTypedArray()
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.filter_dialog_status)
            .setItems(labels) { _, which ->
                viewModel.updateFilter { it.copy(status = entries[which]) }
            }
            .show()
    }

    private fun showSortByDialog() {
        val entries = LibrarySortBy.entries
        val labels = entries.map { it.label }.toTypedArray()
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.sort_dialog_title)
            .setItems(labels) { _, which ->
                viewModel.updateFilter { it.copy(sortBy = entries[which]) }
            }
            .show()
    }

    private fun showPosterContextDialog(poster: PosterItemUi) {
        val favLabel = getString(
            if (poster.isFavorite) R.string.action_unfavorite else R.string.action_favorite
        )
        val playedLabel = getString(
            if (poster.played) R.string.action_mark_unplayed else R.string.action_mark_played
        )
        AlertDialog.Builder(requireContext())
            .setTitle(poster.title)
            .setItems(arrayOf(favLabel, playedLabel)) { _, which ->
                when (which) {
                    0 -> viewModel.toggleFavorite(poster.id)
                    1 -> viewModel.togglePlayed(poster.id)
                }
            }
            .show()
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

    override fun onResume() {
        super.onResume()
        val pos = viewModel.focusMemory.restore(SCOPE_GRID) ?: 0
        binding.rvPosters.post {
            binding.rvPosters.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus()
        }
    }

    companion object {
        private const val ARG_LIBRARY_ID = "arg_library_id"
        private const val ARG_TITLE = "arg_title"
        private const val ARG_COLLECTION_TYPE = "arg_collection_type"
        private const val GRID_SPAN = 5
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
