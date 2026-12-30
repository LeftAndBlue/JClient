package com.jmgo.jellylite.ui.music

import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.jmgo.jellylite.R
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.databinding.FragmentMusicBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.DeviceFormFactor
import com.jmgo.jellylite.ui.common.KeyHandler
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.PosterAdapter
import com.jmgo.jellylite.ui.common.PosterCardStyle
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
import kotlinx.coroutines.launch

/**
 * 专辑 / 歌曲列表页（DESIGN §1.2 & §6 M3）。
 */
class MusicFragment : BaseBindingFragment<FragmentMusicBinding>(), KeyHandler {

    private val viewModel: MusicViewModel by viewModels {
        ViewModelFactories.music(appContainer())
    }

    private lateinit var albumAdapter: PosterAdapter
    private lateinit var albumGridManager: GridLayoutManager
    private lateinit var trackAdapter: TrackAdapter

    private var libraryId: String = ""
    private var baseTitle: String = ""
    private var initialAlbumId: String? = null
    private var rawTracks: List<BaseItemDto> = emptyList()
    private var consumedBackDown: Boolean = false

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentMusicBinding = FragmentMusicBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (!handleMusicBackStep()) {
                        isEnabled = false
                        requireActivity().onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        )
        libraryId = arguments?.getString(ARG_LIBRARY_ID).orEmpty()
        baseTitle = arguments?.getString(ARG_TITLE).orEmpty().ifBlank { getString(R.string.music_mode_albums) }
        initialAlbumId = arguments?.getString(ARG_ALBUM_ID)

        albumAdapter = PosterAdapter(cardStyle = PosterCardStyle.SQUARE_GRID) { poster ->
            viewModel.loadAlbumTracks(poster.id, poster.title)
        }
        trackAdapter = TrackAdapter { index, _ ->
            if (rawTracks.isNotEmpty()) {
                viewModel.playTracks(rawTracks, index)
                Navigator.push(parentFragmentManager, MusicPlayerFragment())
            }
        }

        val isTv = DeviceFormFactor.isTv(requireContext())
        binding.btnBack.visibility = if (isTv) View.GONE else View.VISIBLE
        binding.btnBack.setOnClickListener { Navigator.pop(parentFragmentManager) }

        albumGridManager = GridLayoutManager(requireContext(), DeviceFormFactor.albumGridSpan(requireContext()))
        binding.rvAlbums.layoutManager = albumGridManager
        binding.rvAlbums.adapter = albumAdapter
        binding.rvAlbums.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val lastVisible = albumGridManager.findLastVisibleItemPosition()
                val total = albumAdapter.itemCount
                if (total > 0 && lastVisible >= total - PREFETCH_THRESHOLD) {
                    viewModel.loadNextPage()
                }
            }
        })

        val trackLayoutManager = LinearLayoutManager(requireContext())
        binding.rvTracks.layoutManager = trackLayoutManager
        binding.rvTracks.adapter = trackAdapter
        binding.rvTracks.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val lastVisible = trackLayoutManager.findLastVisibleItemPosition()
                val total = trackAdapter.itemCount
                if (total > 0 && lastVisible >= total - PREFETCH_THRESHOLD) {
                    viewModel.loadNextPage()
                }
            }
        })

        val isSingleAlbumEntry = !initialAlbumId.isNullOrBlank()
        binding.btnModeAlbums.visibility = if (isSingleAlbumEntry) View.GONE else View.VISIBLE
        binding.btnModeTracks.visibility = if (isSingleAlbumEntry) View.GONE else View.VISIBLE

        binding.btnModeAlbums.setOnClickListener {
            viewModel.loadAlbums(libraryId)
        }
        binding.btnModeTracks.setOnClickListener {
            viewModel.loadAllTracks(libraryId)
        }
        binding.btnBackAlbums.setOnClickListener {
            viewModel.loadAlbums(libraryId)
        }
        binding.btnNowPlaying.setOnClickListener {
            Navigator.push(parentFragmentManager, MusicPlayerFragment())
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect { render(it) } }
                launch {
                    viewModel.nowPlaying.collect { track ->
                        binding.btnNowPlaying.visibility = if (track != null) View.VISIBLE else View.GONE
                    }
                }
            }
        }

        val albumId = initialAlbumId
        if (!albumId.isNullOrBlank()) {
            viewModel.loadAlbumTracks(albumId, baseTitle)
        } else {
            viewModel.loadAlbums(libraryId)
            if (isTv) {
                binding.btnModeAlbums.requestFocus()
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        albumGridManager.spanCount = DeviceFormFactor.albumGridSpan(requireContext())
    }

    private fun render(state: MusicUiState) {
        rawTracks = state.rawTracks
        val isAlbums = state.mode == MusicBrowseMode.ALBUMS
        val isAlbumTracks = state.mode == MusicBrowseMode.ALBUM_TRACKS

        binding.tvTitle.text = if (isAlbumTracks &&
            state.albumTitle.isNotBlank() &&
            state.albumTitle != baseTitle
        ) {
            "$baseTitle · ${state.albumTitle}"
        } else {
            baseTitle
        }
        binding.btnBackAlbums.visibility =
            if (isAlbumTracks && initialAlbumId.isNullOrBlank()) View.VISIBLE else View.GONE

        val tracksActive = state.mode == MusicBrowseMode.ALL_TRACKS
        val accent = ContextCompat.getColor(requireContext(), R.color.accent_primary)
        val secondary = ContextCompat.getColor(requireContext(), R.color.text_secondary)
        binding.btnModeAlbums.isSelected = !tracksActive
        binding.btnModeTracks.isSelected = tracksActive
        binding.btnModeAlbums.setTextColor(if (!tracksActive) accent else secondary)
        binding.btnModeTracks.setTextColor(if (tracksActive) accent else secondary)
        binding.btnModeAlbums.setTypeface(null, if (!tracksActive) Typeface.BOLD else Typeface.NORMAL)
        binding.btnModeTracks.setTypeface(null, if (tracksActive) Typeface.BOLD else Typeface.NORMAL)

        binding.rvAlbums.visibility = if (isAlbums) View.VISIBLE else View.GONE
        binding.rvTracks.visibility = if (!isAlbums) View.VISIBLE else View.GONE

        albumAdapter.submitList(state.albums)
        trackAdapter.submitList(state.tracks)

        when {
            state.loading -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.setText(R.string.music_loading)
            }
            state.error != null -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.text = state.error
            }
            isAlbums && state.albums.isEmpty() -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.setText(R.string.music_empty_albums)
            }
            !isAlbums && state.tracks.isEmpty() -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.setText(R.string.music_empty_tracks)
            }
            else -> {
                binding.tvStatus.visibility = View.GONE
            }
        }

        if (DeviceFormFactor.isTv(requireContext()) && !state.loading && state.error == null) {
            if (!isAlbums && state.tracks.isNotEmpty() && view?.findFocus() == null) {
                binding.rvTracks.post {
                    val b = bindingOrNull ?: return@post
                    if (!isAdded || view == null) return@post
                    b.rvTracks.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                }
            } else if (isAlbums && state.albums.isNotEmpty() && view?.findFocus() == null) {
                binding.rvAlbums.post {
                    val b = bindingOrNull ?: return@post
                    if (!isAdded || view == null) return@post
                    b.rvAlbums.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                }
            }
        }
    }

    override fun onKey(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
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
                if (handleMusicBackStep()) {
                    consumedBackDown = true
                    return true
                }
                consumedBackDown = false
                return false
            }
        }
        return false
    }

    private fun isTopMenuView(target: View): Boolean {
        val b = bindingOrNull ?: return false
        return target === b.btnBack ||
            target === b.btnModeAlbums ||
            target === b.btnModeTracks ||
            target === b.btnBackAlbums ||
            target === b.btnNowPlaying
    }

    private fun handleMusicBackStep(): Boolean {
        val b = bindingOrNull ?: return false
        val state = viewModel.uiState.value
        if (initialAlbumId.isNullOrBlank() && state.mode == MusicBrowseMode.ALBUM_TRACKS) {
            viewModel.loadAlbums(libraryId)
            return true
        }
        val focused = view?.findFocus()
        if (focused != null && isTopMenuView(focused)) {
            return false
        }
        if (focused == null && !DeviceFormFactor.isTv(requireContext())) {
            return false
        }
        val preferredTarget = when (state.mode) {
            MusicBrowseMode.ALL_TRACKS -> b.btnModeTracks
            else -> b.btnModeAlbums
        }
        val target = listOf(preferredTarget, b.btnModeAlbums, b.btnModeTracks, b.btnNowPlaying)
            .firstOrNull { it.visibility == View.VISIBLE && it.isFocusable }
            ?: return false
        return target.requestFocus() || target.requestFocusFromTouch()
    }

    override fun onDestroyView() {
        consumedBackDown = false
        super.onDestroyView()
    }

    companion object {
        private const val ARG_LIBRARY_ID = "arg_library_id"
        private const val ARG_TITLE = "arg_title"
        private const val ARG_ALBUM_ID = "arg_album_id"
        private const val PREFETCH_THRESHOLD = 12

        fun newInstance(
            libraryId: String,
            title: String,
            initialAlbumId: String? = null
        ): MusicFragment {
            return MusicFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_LIBRARY_ID, libraryId)
                    putString(ARG_TITLE, title)
                    if (!initialAlbumId.isNullOrBlank()) {
                        putString(ARG_ALBUM_ID, initialAlbumId)
                    }
                }
            }
        }
    }
}
