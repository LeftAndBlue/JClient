package com.jmgo.jellylite.ui.home

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.FragmentHomeBinding
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.PosterAdapter
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
import com.jmgo.jellylite.ui.detail.DetailFragment
import com.jmgo.jellylite.ui.library.LibraryFragment
import com.jmgo.jellylite.ui.livetv.LiveTvFragment
import com.jmgo.jellylite.ui.login.LoginFragment
import com.jmgo.jellylite.ui.music.MusicFragment
import com.jmgo.jellylite.ui.music.MusicPlayerFragment
import com.jmgo.jellylite.ui.player.PlayerFragment
import com.jmgo.jellylite.ui.search.SearchFragment
import com.jmgo.jellylite.ui.settings.SettingsFragment
import kotlinx.coroutines.launch

/**
 * 首页（左侧极简导航 rail + 右侧「继续观看」「下一集」与媒体库海报行，DESIGN §1.2 & §5）。
 */
class HomeFragment : BaseBindingFragment<FragmentHomeBinding>() {

    private val viewModel: HomeViewModel by viewModels {
        ViewModelFactories.home(appContainer())
    }

    private var resumeCards: List<HomeCardUi> = emptyList()
    private var nextUpCards: List<HomeCardUi> = emptyList()
    private var viewCards: List<HomeCardUi> = emptyList()

    private lateinit var resumeAdapter: PosterAdapter
    private lateinit var nextUpAdapter: PosterAdapter
    private lateinit var viewsAdapter: PosterAdapter

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentHomeBinding = FragmentHomeBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        resumeAdapter = PosterAdapter { poster ->
            val card = resumeCards.firstOrNull { it.poster.id == poster.id } ?: return@PosterAdapter
            openPlayableOrDetail(card)
        }
        nextUpAdapter = PosterAdapter { poster ->
            val card = nextUpCards.firstOrNull { it.poster.id == poster.id } ?: return@PosterAdapter
            openPlayableOrDetail(card)
        }
        viewsAdapter = PosterAdapter { poster ->
            val card = viewCards.firstOrNull { it.poster.id == poster.id } ?: return@PosterAdapter
            openLibrary(card)
        }

        setupHorizontalRow(binding.rvResume, resumeAdapter)
        setupHorizontalRow(binding.rvNextUp, nextUpAdapter)
        setupHorizontalRow(binding.rvViews, viewsAdapter)

        binding.navHome.setOnClickListener { viewModel.loadHome() }
        binding.navSearch.setOnClickListener {
            Navigator.push(parentFragmentManager, SearchFragment())
        }
        binding.navNowPlaying.setOnClickListener {
            Navigator.push(parentFragmentManager, MusicPlayerFragment())
        }
        binding.navSettings.setOnClickListener {
            Navigator.push(parentFragmentManager, SettingsFragment())
        }
        binding.navLogout.setOnClickListener {
            viewModel.logout {
                Navigator.replaceRoot(parentFragmentManager, LoginFragment())
            }
        }

        val musicPlayer = appContainer().musicPlayer
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect { state -> render(state) } }
                launch {
                    musicPlayer.nowPlaying.collect { track ->
                        binding.navNowPlaying.visibility =
                            if (track != null) View.VISIBLE else View.GONE
                    }
                }
            }
        }

        viewModel.loadHome()
    }

    private fun setupHorizontalRow(rv: RecyclerView, adapter: PosterAdapter) {
        rv.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        rv.adapter = adapter
        rv.setHasFixedSize(false)
    }

    private fun render(state: HomeUiState) {
        resumeCards = state.resume
        nextUpCards = state.nextUp
        viewCards = state.views

        resumeAdapter.submitList(state.resume.map { it.poster })
        nextUpAdapter.submitList(state.nextUp.map { it.poster })
        viewsAdapter.submitList(state.views.map { it.poster })

        val hasResume = state.resume.isNotEmpty()
        binding.tvResumeTitle.visibility = if (hasResume) View.VISIBLE else View.GONE
        binding.rvResume.visibility = if (hasResume) View.VISIBLE else View.GONE

        val hasNextUp = state.nextUp.isNotEmpty()
        binding.tvNextUpTitle.visibility = if (hasNextUp) View.VISIBLE else View.GONE
        binding.rvNextUp.visibility = if (hasNextUp) View.VISIBLE else View.GONE

        val hasViews = state.views.isNotEmpty()
        binding.tvViewsTitle.visibility = if (hasViews) View.VISIBLE else View.GONE
        binding.rvViews.visibility = if (hasViews) View.VISIBLE else View.GONE

        when {
            state.error != null -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.text = state.error
            }
            state.loading && !hasResume && !hasNextUp && !hasViews -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.setText(R.string.player_loading)
            }
            !state.loading && !hasResume && !hasNextUp && !hasViews -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.setText(R.string.home_empty_hint)
            }
            else -> binding.tvStatus.visibility = View.GONE
        }
    }

    private fun openPlayableOrDetail(card: HomeCardUi) {
        val type = card.item.type
        if (type.equals("Movie", true) || type.equals("Episode", true)) {
            Navigator.push(
                parentFragmentManager,
                PlayerFragment.newInstance(
                    itemId = card.item.id,
                    resumeTicks = card.item.userData?.playbackPositionTicks
                )
            )
        } else {
            Navigator.push(parentFragmentManager, DetailFragment.newInstance(card.item.id))
        }
    }

    private fun openLibrary(card: HomeCardUi) {
        val ct = card.item.collectionType?.lowercase()
        when (ct) {
            null, "movies", "tvshows", "mixed" -> {
                Navigator.push(
                    parentFragmentManager,
                    LibraryFragment.newInstance(
                        libraryId = card.item.id,
                        title = card.item.name.orEmpty(),
                        collectionType = card.item.collectionType
                    )
                )
            }
            "music" -> {
                Navigator.push(
                    parentFragmentManager,
                    MusicFragment.newInstance(
                        libraryId = card.item.id,
                        title = card.item.name.orEmpty()
                    )
                )
            }
            "livetv" -> {
                Navigator.push(parentFragmentManager, LiveTvFragment())
            }
            else -> {
                Toast.makeText(requireContext(), R.string.home_feature_coming_soon, Toast.LENGTH_SHORT)
                    .show()
            }
        }
    }

    override fun onPause() {
        val focused = view?.findFocus()
        if (focused != null) {
            when (focused.id) {
                R.id.nav_home, R.id.nav_search, R.id.nav_now_playing, R.id.nav_settings, R.id.nav_logout -> {
                    viewModel.focusMemory.save(SCOPE_TARGET, FOCUS_RAIL)
                    viewModel.focusMemory.save(SCOPE_RAIL_ID, focused.id)
                }
                else -> {
                    val saved = saveRowFocus(focused, binding.rvResume, FOCUS_RESUME) ||
                        saveRowFocus(focused, binding.rvNextUp, FOCUS_NEXT_UP) ||
                        saveRowFocus(focused, binding.rvViews, FOCUS_VIEWS)
                    if (!saved) {
                        viewModel.focusMemory.clear(SCOPE_TARGET)
                    }
                }
            }
        }
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        val target = viewModel.focusMemory.restore(SCOPE_TARGET)
        view?.post {
            val root = view ?: return@post
            when (target) {
                FOCUS_RESUME -> restoreRowFocus(binding.rvResume, FOCUS_RESUME)
                FOCUS_NEXT_UP -> restoreRowFocus(binding.rvNextUp, FOCUS_NEXT_UP)
                FOCUS_VIEWS -> restoreRowFocus(binding.rvViews, FOCUS_VIEWS)
                FOCUS_RAIL -> {
                    val railId = viewModel.focusMemory.restore(SCOPE_RAIL_ID) ?: R.id.nav_home
                    root.findViewById<View>(railId)?.requestFocus()
                }
                else -> binding.navHome.requestFocus()
            }
        }
    }

    private fun saveRowFocus(focused: View, rv: RecyclerView, rowId: Int): Boolean {
        val holder = rv.findContainingViewHolder(focused) ?: return false
        val pos = holder.bindingAdapterPosition
        if (pos == RecyclerView.NO_POSITION) return false
        viewModel.focusMemory.save(SCOPE_TARGET, rowId)
        viewModel.focusMemory.save("row_$rowId", pos)
        return true
    }

    private fun restoreRowFocus(rv: RecyclerView, rowId: Int) {
        val pos = viewModel.focusMemory.restore("row_$rowId") ?: 0
        rv.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus()
            ?: binding.navHome.requestFocus()
    }

    companion object {
        private const val SCOPE_TARGET = "home_target"
        private const val SCOPE_RAIL_ID = "home_rail_id"
        private const val FOCUS_RAIL = 1
        private const val FOCUS_RESUME = 2
        private const val FOCUS_NEXT_UP = 3
        private const val FOCUS_VIEWS = 4
    }
}
