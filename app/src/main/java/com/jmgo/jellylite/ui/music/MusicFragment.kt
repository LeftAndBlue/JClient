package com.jmgo.jellylite.ui.music

import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.jmgo.jellylite.R
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.databinding.FragmentMusicBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.KeyHandler
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.PosterAdapter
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
    private lateinit var trackAdapter: TrackAdapter

    private var libraryId: String = ""
    private var baseTitle: String = ""
    private var initialAlbumId: String? = null
    private var rawTracks: List<BaseItemDto> = emptyList()

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentMusicBinding = FragmentMusicBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        libraryId = arguments?.getString(ARG_LIBRARY_ID).orEmpty()
        baseTitle = arguments?.getString(ARG_TITLE).orEmpty().ifBlank { getString(R.string.music_mode_albums) }
        initialAlbumId = arguments?.getString(ARG_ALBUM_ID)

        albumAdapter = PosterAdapter { poster ->
            viewModel.loadAlbumTracks(poster.id, poster.title)
        }
        trackAdapter = TrackAdapter { index, _ ->
            if (rawTracks.isNotEmpty()) {
                viewModel.playTracks(rawTracks, index)
                Navigator.push(parentFragmentManager, MusicPlayerFragment())
            }
        }

        binding.rvAlbums.layoutManager = GridLayoutManager(requireContext(), GRID_SPAN)
        binding.rvAlbums.adapter = albumAdapter

        binding.rvTracks.layoutManager = LinearLayoutManager(requireContext())
        binding.rvTracks.adapter = trackAdapter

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
        }
        binding.btnModeAlbums.requestFocus()
    }

    private fun render(state: MusicUiState) {
        rawTracks = state.rawTracks
        val isAlbums = state.mode == MusicBrowseMode.ALBUMS
        val isAlbumTracks = state.mode == MusicBrowseMode.ALBUM_TRACKS

        binding.tvTitle.text = if (isAlbumTracks && state.albumTitle.isNotBlank()) {
            "$baseTitle · ${state.albumTitle}"
        } else {
            baseTitle
        }
        binding.btnBackAlbums.visibility =
            if (isAlbumTracks && initialAlbumId.isNullOrBlank()) View.VISIBLE else View.GONE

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

        if (!state.loading && state.error == null) {
            if (!isAlbums && state.tracks.isNotEmpty() && binding.rvTracks.findFocus() == null) {
                binding.rvTracks.post {
                    binding.rvTracks.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                }
            } else if (isAlbums && state.albums.isNotEmpty() && view?.findFocus() == null) {
                binding.rvAlbums.post {
                    binding.rvAlbums.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                }
            }
        }
    }

    override fun onKey(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP &&
            event.keyCode == KeyEvent.KEYCODE_BACK &&
            initialAlbumId.isNullOrBlank() &&
            viewModel.uiState.value.mode == MusicBrowseMode.ALBUM_TRACKS
        ) {
            viewModel.loadAlbums(libraryId)
            return true
        }
        return false
    }

    companion object {
        private const val ARG_LIBRARY_ID = "arg_library_id"
        private const val ARG_TITLE = "arg_title"
        private const val ARG_ALBUM_ID = "arg_album_id"
        private const val GRID_SPAN = 5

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
