package com.jmgo.jellylite.ui.home

import android.content.res.Configuration
import android.os.Bundle
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.view.KeyEvent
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
import com.jmgo.jellylite.ui.common.DeviceFormFactor
import com.jmgo.jellylite.ui.common.KeyHandler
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
import com.jmgo.jellylite.ui.posterwall.PosterWallFragment
import com.jmgo.jellylite.ui.search.GlobalSearchDialogFragment
import com.jmgo.jellylite.ui.settings.SettingsFragment
import kotlinx.coroutines.launch

/**
 * Plex 风格首页（顶部搜索与用户栏 + 左侧媒体库导航 + 右侧多排海报墙，DESIGN §1.2 & §5）。
 */
class HomeFragment : BaseBindingFragment<FragmentHomeBinding>(), KeyHandler {

    private val viewModel: HomeViewModel by viewModels {
        ViewModelFactories.home(appContainer())
    }

    private var resumeCards: List<HomeCardUi> = emptyList()
    private var nextUpCards: List<HomeCardUi> = emptyList()
    private var recentCards: List<HomeCardUi> = emptyList()
    private var topRatedCards: List<HomeCardUi> = emptyList()

    private lateinit var resumeAdapter: PosterAdapter
    private lateinit var nextUpAdapter: PosterAdapter
    private lateinit var recentAdapter: PosterAdapter
    private lateinit var topRatedAdapter: PosterAdapter
    private lateinit var sidebarAdapter: SidebarLibraryAdapter
    private lateinit var libraryChipAdapter: LibraryChipAdapter
    private var hasLibraries: Boolean = false
    private var pendingFocusRestore: Boolean = false
    private var lastCompact: Boolean = false

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentHomeBinding = FragmentHomeBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.navHome.isSelected = true
        binding.tvHomeTabRecommended.isSelected = true

        resumeAdapter = PosterAdapter { poster ->
            val card = resumeCards.firstOrNull { it.poster.id == poster.id } ?: return@PosterAdapter
            openPlayableOrDetail(card)
        }
        nextUpAdapter = PosterAdapter { poster ->
            val card = nextUpCards.firstOrNull { it.poster.id == poster.id } ?: return@PosterAdapter
            openPlayableOrDetail(card)
        }
        recentAdapter = PosterAdapter { poster ->
            val card = recentCards.firstOrNull { it.poster.id == poster.id } ?: return@PosterAdapter
            openPlayableOrDetail(card)
        }
        topRatedAdapter = PosterAdapter { poster ->
            val card = topRatedCards.firstOrNull { it.poster.id == poster.id } ?: return@PosterAdapter
            openPlayableOrDetail(card)
        }
        sidebarAdapter = SidebarLibraryAdapter { card -> openLibrary(card) }
        libraryChipAdapter = LibraryChipAdapter { card -> openLibrary(card) }

        setupHorizontalRow(binding.rvResume, resumeAdapter)
        setupHorizontalRow(binding.rvNextUp, nextUpAdapter)
        setupHorizontalRow(binding.rvRecentlyAdded, recentAdapter)
        setupHorizontalRow(binding.rvTopRated, topRatedAdapter)
        binding.rvSidebarViews.layoutManager = LinearLayoutManager(requireContext())
        binding.rvSidebarViews.adapter = sidebarAdapter
        binding.rvTopLibraries.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvTopLibraries.adapter = libraryChipAdapter

        binding.navHome.setOnClickListener { viewModel.loadHome() }
        binding.btnToggleSidebar.setOnClickListener {
            setSidebarExpanded(!isSidebarExpanded(), animate = true)
        }
        val openPosterWall = View.OnClickListener {
            Navigator.push(parentFragmentManager, PosterWallFragment())
        }
        binding.navPosterWall.setOnClickListener(openPosterWall)
        binding.btnHomePosterWall.setOnClickListener(openPosterWall)
        binding.navSearch.setOnClickListener {
            GlobalSearchDialogFragment.show(parentFragmentManager)
        }
        binding.navNowPlaying.setOnClickListener {
            Navigator.push(parentFragmentManager, MusicPlayerFragment())
        }
        binding.navNowPlayingTop.setOnClickListener {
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

        lastCompact = DeviceFormFactor.isCompactWidth(requireContext())
        applyResponsiveLayout()

        val musicPlayer = appContainer().musicPlayer
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect { state -> render(state) } }
                launch {
                    musicPlayer.nowPlaying.collect {
                        applyResponsiveLayout()
                    }
                }
            }
        }

        viewModel.loadHome()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val compact = DeviceFormFactor.isCompactWidth(requireContext())
        if (compact != lastCompact) {
            lastCompact = compact
            viewModel.userSidebarExpanded = null
        }
        applyResponsiveLayout()
    }

    private fun isSidebarExpanded(): Boolean =
        viewModel.userSidebarExpanded ?: !DeviceFormFactor.isCompactWidth(requireContext())

    private fun setSidebarExpanded(expanded: Boolean, animate: Boolean = true) {
        viewModel.userSidebarExpanded = expanded
        if (animate && view != null) {
            TransitionManager.beginDelayedTransition(
                binding.layoutHomeBody,
                AutoTransition().setDuration(160L)
            )
        }
        applyResponsiveLayout()
        if (!expanded) {
            val focused = view?.findFocus()
            if (focused != null && isInsideView(focused, binding.layoutRail)) {
                binding.btnToggleSidebar.requestFocus()
            }
        }
    }

    private fun applyResponsiveLayout() {
        val compact = DeviceFormFactor.isCompactWidth(requireContext())
        val expanded = isSidebarExpanded()
        val railWidth = dp(if (compact) 176 else 210)
        if (binding.layoutRail.layoutParams.width != railWidth) {
            binding.layoutRail.layoutParams = binding.layoutRail.layoutParams.apply {
                width = railWidth
            }
        }
        binding.layoutRail.visibility = if (expanded) View.VISIBLE else View.GONE
        binding.btnToggleSidebar.isSelected = expanded
        binding.rvTopLibraries.visibility =
            if (!expanded && compact && hasLibraries) View.VISIBLE else View.GONE
        val track = appContainer().musicPlayer.nowPlaying.value
        binding.navNowPlaying.visibility =
            if (track != null && expanded) View.VISIBLE else View.GONE
        binding.navNowPlayingTop.visibility =
            if (track != null && !expanded) View.VISIBLE else View.GONE
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun setupHorizontalRow(rv: RecyclerView, adapter: PosterAdapter) {
        rv.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        rv.adapter = adapter
        rv.setHasFixedSize(false)
    }

    private fun render(state: HomeUiState) {
        resumeCards = state.resume
        nextUpCards = state.nextUp
        recentCards = state.recentlyAdded
        topRatedCards = state.topRated

        val initial = state.userName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "J"
        binding.tvUserAvatar.text = initial

        hasLibraries = state.views.isNotEmpty()
        sidebarAdapter.submitList(state.views)
        libraryChipAdapter.submitList(state.views)
        applyResponsiveLayout()
        resumeAdapter.submitList(state.resume.map { it.poster })
        nextUpAdapter.submitList(state.nextUp.map { it.poster })
        recentAdapter.submitList(state.recentlyAdded.map { it.poster })
        topRatedAdapter.submitList(state.topRated.map { it.poster })

        val hasResume = state.resume.isNotEmpty()
        binding.tvResumeTitle.visibility = if (hasResume) View.VISIBLE else View.GONE
        binding.rvResume.visibility = if (hasResume) View.VISIBLE else View.GONE

        val hasNextUp = state.nextUp.isNotEmpty()
        binding.tvNextUpTitle.visibility = if (hasNextUp) View.VISIBLE else View.GONE
        binding.rvNextUp.visibility = if (hasNextUp) View.VISIBLE else View.GONE

        val hasRecent = state.recentlyAdded.isNotEmpty()
        binding.tvRecentTitle.visibility = if (hasRecent) View.VISIBLE else View.GONE
        binding.rvRecentlyAdded.visibility = if (hasRecent) View.VISIBLE else View.GONE

        val hasTop = state.topRated.isNotEmpty()
        binding.tvTopRatedTitle.visibility = if (hasTop) View.VISIBLE else View.GONE
        binding.rvTopRated.visibility = if (hasTop) View.VISIBLE else View.GONE

        val hasAnyShelf = hasResume || hasNextUp || hasRecent || hasTop || state.views.isNotEmpty()
        when {
            state.error != null -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.text = state.error
            }
            state.loading && !hasAnyShelf -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.setText(R.string.player_loading)
            }
            !state.loading && !hasAnyShelf -> {
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.setText(R.string.home_empty_hint)
            }
            else -> binding.tvStatus.visibility = View.GONE
        }

        if (pendingFocusRestore && !state.loading && hasAnyShelf && DeviceFormFactor.isTv(requireContext())) {
            pendingFocusRestore = false
            dispatchFocusRestore()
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

    override fun onKey(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        val b = bindingOrNull ?: return false
        val focused = view?.findFocus() ?: return false

        // 遥控器左右键在左侧导航栏与右侧海报行之间切换时记忆各自最后焦点（DESIGN §5）
        if (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT &&
            b.layoutRail.visibility == View.VISIBLE &&
            isInsideView(focused, b.layoutRail)
        ) {
            if (focused.id == R.id.nav_home ||
                focused.id == R.id.nav_poster_wall ||
                focused.id == R.id.nav_now_playing
            ) {
                viewModel.focusMemory.save(SCOPE_RAIL_Area, FOCUS_RAIL)
                viewModel.focusMemory.save(SCOPE_RAIL_ID, focused.id)
            } else if (saveRowFocus(focused, b.rvSidebarViews, FOCUS_SIDEBAR)) {
                viewModel.focusMemory.save(SCOPE_RAIL_Area, FOCUS_SIDEBAR)
            }
            return focusLastContentShelf()
        }

        if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            val contentRows = listOf(
                b.rvResume to FOCUS_RESUME,
                b.rvNextUp to FOCUS_NEXT_UP,
                b.rvRecentlyAdded to FOCUS_RECENT,
                b.rvTopRated to FOCUS_TOP
            )
            for ((rv, rowId) in contentRows) {
                val holder = rv.findContainingViewHolder(focused) ?: continue
                if (holder.bindingAdapterPosition == 0) {
                    viewModel.focusMemory.save(SCOPE_CONTENT_ROW, rowId)
                    viewModel.focusMemory.save("row_$rowId", 0)
                    if (!isSidebarExpanded()) {
                        setSidebarExpanded(true, animate = true)
                        b.layoutRail.post { focusLastRailItem() }
                        return true
                    }
                    return focusLastRailItem()
                }
            }
        }
        return false
    }

    private fun isInsideView(target: View, container: View): Boolean {
        var cur: View? = target
        while (cur != null) {
            if (cur === container) return true
            cur = cur.parent as? View
        }
        return false
    }

    private fun focusLastRailItem(): Boolean {
        val b = bindingOrNull ?: return false
        val railArea = viewModel.focusMemory.restore(SCOPE_RAIL_Area)
        if (railArea == FOCUS_SIDEBAR && b.rvSidebarViews.adapter?.itemCount ?: 0 > 0) {
            val pos = viewModel.focusMemory.restore("row_$FOCUS_SIDEBAR") ?: 0
            b.rvSidebarViews.findViewHolderForAdapterPosition(pos)?.itemView?.let {
                return it.requestFocus()
            }
        }
        val railId = viewModel.focusMemory.restore(SCOPE_RAIL_ID) ?: R.id.nav_home
        val target = view?.findViewById<View>(railId)?.takeIf { it.visibility == View.VISIBLE }
            ?: b.navHome
        return target.requestFocus()
    }

    private fun focusLastContentShelf(): Boolean {
        val b = bindingOrNull ?: return false
        val rememberedRow = viewModel.focusMemory.restore(SCOPE_CONTENT_ROW)
        val candidates = listOf(
            FOCUS_RESUME to b.rvResume,
            FOCUS_NEXT_UP to b.rvNextUp,
            FOCUS_RECENT to b.rvRecentlyAdded,
            FOCUS_TOP to b.rvTopRated
        )
        if (rememberedRow != null) {
            val rv = candidates.firstOrNull { it.first == rememberedRow }?.second
            if (rv != null && rv.visibility == View.VISIBLE && (rv.adapter?.itemCount ?: 0) > 0) {
                restoreRowFocus(rv, rememberedRow)
                return true
            }
        }
        val firstVisible = candidates.firstOrNull { (_, rv) ->
            rv.visibility == View.VISIBLE && (rv.adapter?.itemCount ?: 0) > 0
        } ?: return false
        restoreRowFocus(firstVisible.second, firstVisible.first)
        return true
    }

    override fun onPause() {
        val b = bindingOrNull
        val focused = view?.findFocus()
        if (b != null && focused != null) {
            when (focused.id) {
                R.id.btn_toggle_sidebar,
                R.id.nav_home,
                R.id.nav_poster_wall,
                R.id.nav_search,
                R.id.nav_now_playing,
                R.id.nav_now_playing_top,
                R.id.nav_settings,
                R.id.nav_logout -> {
                    viewModel.focusMemory.save(SCOPE_TARGET, FOCUS_RAIL)
                    viewModel.focusMemory.save(SCOPE_RAIL_ID, focused.id)
                }
                else -> {
                    val saved = saveRowFocus(focused, b.rvSidebarViews, FOCUS_SIDEBAR) ||
                        saveRowFocus(focused, b.rvResume, FOCUS_RESUME) ||
                        saveRowFocus(focused, b.rvNextUp, FOCUS_NEXT_UP) ||
                        saveRowFocus(focused, b.rvRecentlyAdded, FOCUS_RECENT) ||
                        saveRowFocus(focused, b.rvTopRated, FOCUS_TOP)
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
        if (!DeviceFormFactor.isTv(requireContext())) return
        if (viewModel.uiState.value.loading) {
            pendingFocusRestore = true
        }
        dispatchFocusRestore()
    }

    private fun dispatchFocusRestore() {
        val target = viewModel.focusMemory.restore(SCOPE_TARGET)
        view?.post {
            val b = bindingOrNull ?: return@post
            val root = view ?: return@post
            when (target) {
                FOCUS_SIDEBAR -> restoreRowFocus(b.rvSidebarViews, FOCUS_SIDEBAR)
                FOCUS_RESUME -> restoreRowFocus(b.rvResume, FOCUS_RESUME)
                FOCUS_NEXT_UP -> restoreRowFocus(b.rvNextUp, FOCUS_NEXT_UP)
                FOCUS_RECENT -> restoreRowFocus(b.rvRecentlyAdded, FOCUS_RECENT)
                FOCUS_TOP -> restoreRowFocus(b.rvTopRated, FOCUS_TOP)
                FOCUS_RAIL -> {
                    val railId = viewModel.focusMemory.restore(SCOPE_RAIL_ID) ?: R.id.nav_home
                    root.findViewById<View>(railId)?.takeIf { it.visibility == View.VISIBLE }?.requestFocus()
                        ?: requestFallbackFocus()
                }
                else -> requestFallbackFocus()
            }
        }
    }

    private fun requestFallbackFocus() {
        val b = bindingOrNull ?: return
        if (isSidebarExpanded()) {
            b.navHome.requestFocus()
        } else if (!focusLastContentShelf()) {
            b.btnToggleSidebar.requestFocus()
        }
    }

    private fun saveRowFocus(focused: View, rv: RecyclerView, rowId: Int): Boolean {
        val holder = rv.findContainingViewHolder(focused) ?: return false
        val pos = holder.bindingAdapterPosition
        if (pos == RecyclerView.NO_POSITION) return false
        viewModel.focusMemory.save(SCOPE_TARGET, rowId)
        if (rowId != FOCUS_SIDEBAR) {
            viewModel.focusMemory.save(SCOPE_CONTENT_ROW, rowId)
        }
        viewModel.focusMemory.save("row_$rowId", pos)
        return true
    }

    private fun restoreRowFocus(rv: RecyclerView, rowId: Int) {
        val count = rv.adapter?.itemCount ?: 0
        if (count <= 0) {
            pendingFocusRestore = true
            requestFallbackFocus()
            return
        }
        val pos = (viewModel.focusMemory.restore("row_$rowId") ?: 0).coerceIn(0, count - 1)
        rv.scrollToPosition(pos)
        rv.post {
            val b = bindingOrNull ?: return@post
            if (!isAdded || view == null) return@post
            rv.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus()
                ?: if (isSidebarExpanded()) b.navHome.requestFocus() else b.btnToggleSidebar.requestFocus()
        }
    }

    companion object {
        private const val SCOPE_TARGET = "home_target"
        private const val SCOPE_RAIL_ID = "home_rail_id"
        private const val SCOPE_RAIL_Area = "home_rail_area"
        private const val SCOPE_CONTENT_ROW = "home_content_row"
        private const val FOCUS_RAIL = 1
        private const val FOCUS_RESUME = 2
        private const val FOCUS_NEXT_UP = 3
        private const val FOCUS_RECENT = 4
        private const val FOCUS_TOP = 5
        private const val FOCUS_SIDEBAR = 6
    }
}
