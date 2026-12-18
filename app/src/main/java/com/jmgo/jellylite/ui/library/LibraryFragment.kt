package com.jmgo.jellylite.ui.library

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.jmgo.jellylite.databinding.FragmentLibraryBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.PosterAdapter
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
import com.jmgo.jellylite.ui.detail.DetailFragment
import kotlinx.coroutines.launch

/**
 * 影视海报墙网格（5 列，距末尾 10 项触发下一页，DESIGN §1.2, §2, §5）。
 */
class LibraryFragment : BaseBindingFragment<FragmentLibraryBinding>() {

    private val viewModel: LibraryViewModel by viewModels {
        ViewModelFactories.library(appContainer())
    }

    private lateinit var adapter: PosterAdapter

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

        adapter = PosterAdapter { poster ->
            Navigator.push(parentFragmentManager, DetailFragment.newInstance(poster.id))
        }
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

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    adapter.submitList(state.items)
                    binding.tvCount.text = if (state.totalCount > 0) "${state.items.size} / ${state.totalCount}" else ""
                    state.error?.let { err ->
                        Toast.makeText(requireContext(), err, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        viewModel.initAndLoad(libraryId, collectionType)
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
