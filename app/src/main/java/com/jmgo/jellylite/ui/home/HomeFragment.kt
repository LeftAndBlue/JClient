package com.jmgo.jellylite.ui.home

import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import com.jmgo.jellylite.ui.common.GlassDialogs
import androidx.core.content.ContextCompat
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.crossfade
import com.jmgo.jellylite.R
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.databinding.FragmentHomeBinding
import com.jmgo.jellylite.databinding.ItemHomeLibraryShelfBinding
import com.jmgo.jellylite.tvremote.RemoteBackCoordinator
import com.jmgo.jellylite.tvremote.RemoteKey
import com.jmgo.jellylite.tvremote.RemoteKeyEvent
import com.jmgo.jellylite.tvremote.RemoteKeyHandler
import com.jmgo.jellylite.tvremote.RemoteKeyThrottle
import com.jmgo.jellylite.tvremote.TvDpadShelfView
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.DeviceFormFactor
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
import com.jmgo.jellylite.ui.detail.DetailFragment
import com.jmgo.jellylite.ui.library.LibraryFragment
import com.jmgo.jellylite.ui.music.MusicFragment
import com.jmgo.jellylite.ui.music.MusicPlayerFragment
import com.jmgo.jellylite.ui.music.MusicUiState
import com.jmgo.jellylite.ui.music.MusicViewModel
import com.jmgo.jellylite.ui.music.TrackAdapter
import com.jmgo.jellylite.ui.player.PlayerFragment
import com.jmgo.jellylite.ui.posterwall.PosterWallAdapter
import com.jmgo.jellylite.ui.posterwall.PosterWallFilter
import com.jmgo.jellylite.ui.posterwall.PosterWallFragment
import com.jmgo.jellylite.ui.posterwall.PosterWallItemUi
import com.jmgo.jellylite.ui.posterwall.PosterWallUiState
import com.jmgo.jellylite.ui.posterwall.PosterWallViewModel
import com.jmgo.jellylite.ui.search.GlobalSearchDialogFragment
import com.jmgo.jellylite.ui.settings.SettingsFragment
import kotlinx.coroutines.launch

/**
 * Jellyfin 影院级首页：静态氛围底图 + 单行极简顶栏 + 横竖混排货架与按媒体库拆行。
 * 其余 Tab（电影 / 剧集 / 音乐）展示全宽分类海报网格与歌曲列表。
 */
class HomeFragment : BaseBindingFragment<FragmentHomeBinding>(), RemoteKeyHandler {

    private val viewModel: HomeViewModel by viewModels {
        ViewModelFactories.home(appContainer())
    }

    private val categoryViewModel: PosterWallViewModel by viewModels {
        ViewModelFactories.posterWall(appContainer())
    }

    private val musicViewModel: MusicViewModel by viewModels {
        ViewModelFactories.music(appContainer())
    }

    private var currentHero: HomeHeroUi? = null
    private var resumeCards: List<HomeCardUi> = emptyList()
    private var nextUpCards: List<HomeCardUi> = emptyList()
    private var recentCards: List<HomeCardUi> = emptyList()
    private var topRatedCards: List<HomeCardUi> = emptyList()
    private var libraryShelvesMap: Map<String, HomeLibraryShelfUi> = emptyMap()
    private var musicRawTracks: List<BaseItemDto> = emptyList()
    private var renderedAvatarUrl: String? = null
    private var renderedBackdropUrl: String? = null
    private var renderedHeroBackdropUrl: String? = null
    private var renderedHeroLogoUrl: String? = null
    private var savedLibraryShelfId: String? = null

    private lateinit var resumeAdapter: HomeMediaCardAdapter
    private lateinit var nextUpAdapter: HomeMediaCardAdapter
    private lateinit var recentAdapter: HomeMediaCardAdapter
    private lateinit var topRatedAdapter: HomeMediaCardAdapter
    private val sharedShelfViewPool: RecyclerView.RecycledViewPool by lazy {
        RecyclerView.RecycledViewPool().apply {
            setMaxRecycledViews(HomeMediaCardAdapter.VIEW_TYPE_LANDSCAPE, 24)
            setMaxRecycledViews(HomeMediaCardAdapter.VIEW_TYPE_POSTER, 12)
        }
    }
    private val shelfHolders: LinkedHashMap<String, LibraryShelfViewHolder> = LinkedHashMap()
    private lateinit var categoryAdapter: PosterWallAdapter
    private lateinit var musicTrackAdapter: TrackAdapter
    private lateinit var musicTrackLayoutManager: LinearLayoutManager
    private val categoryKeyThrottle = RemoteKeyThrottle.eased(
        maxIntervalMs = 175L,
        minIntervalMs = 95L,
        rampDurationMs = 900L
    )
    private var pendingFocusRestore: Boolean = false
    private val backCoordinator = RemoteBackCoordinator(
        reenableAfterPassthrough = true,
        onInterceptBack = ::returnFocusToTopMenuIfNeeded
    )
    private val topBarGlobalFocusListener = ViewTreeObserver.OnGlobalFocusChangeListener { _, newFocus ->
        if (!isResumed || isHidden) return@OnGlobalFocusChangeListener
        if (newFocus != null && isTopMenuView(newFocus)) {
            showTopBarImmediate()
            val cur = bindingOrNull
            if (cur != null && viewModel.selectedTab == 0 && cur.scrollRecommended.scrollY > 0) {
                cur.scrollRecommended.smoothScrollTo(0, 0)
            }
        }
    }

    private class LibraryShelfViewHolder(
        val libraryId: String,
        val binding: ItemHomeLibraryShelfBinding,
        val adapter: HomeMediaCardAdapter
    )

    private val tabViews: List<TextView>
        get() = listOf(binding.tabRecommended, binding.tabMovies, binding.tabSeries, binding.tabMusic)

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentHomeBinding = FragmentHomeBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        backCoordinator.attach(requireActivity().onBackPressedDispatcher, viewLifecycleOwner)

        val detailPrefetcher = appContainer().detailPrefetcher
        resumeAdapter = HomeMediaCardAdapter(
            style = HomeCardStyle.LANDSCAPE,
            onItemFocused = { poster ->
                val card = resumeCards.firstOrNull { it.poster.id == poster.id }
                detailPrefetcher.schedulePrefetch(card?.item?.id ?: poster.id)
            }
        ) { poster ->
            val card = resumeCards.firstOrNull { it.poster.id == poster.id } ?: return@HomeMediaCardAdapter
            openPlayableOrDetail(card)
        }
        nextUpAdapter = HomeMediaCardAdapter(
            style = HomeCardStyle.LANDSCAPE,
            onItemFocused = { poster ->
                val card = nextUpCards.firstOrNull { it.poster.id == poster.id }
                detailPrefetcher.schedulePrefetch(card?.item?.id ?: poster.id)
            }
        ) { poster ->
            val card = nextUpCards.firstOrNull { it.poster.id == poster.id } ?: return@HomeMediaCardAdapter
            openPlayableOrDetail(card)
        }
        recentAdapter = HomeMediaCardAdapter(
            style = HomeCardStyle.LANDSCAPE,
            onItemFocused = { poster -> detailPrefetcher.schedulePrefetch(poster.id) }
        ) { poster ->
            val card = recentCards.firstOrNull { it.poster.id == poster.id } ?: return@HomeMediaCardAdapter
            openPlayableOrDetail(card)
        }
        topRatedAdapter = HomeMediaCardAdapter(
            style = HomeCardStyle.LANDSCAPE,
            onItemFocused = { poster -> detailPrefetcher.schedulePrefetch(poster.id) }
        ) { poster ->
            val card = topRatedCards.firstOrNull { it.poster.id == poster.id } ?: return@HomeMediaCardAdapter
            openPlayableOrDetail(card)
        }
        categoryAdapter = PosterWallAdapter(
            onLongClick = { entry -> showCategoryContextDialog(entry) },
            onItemFocused = { entry ->
                if (!entry.itemType.equals("MusicAlbum", ignoreCase = true)) {
                    detailPrefetcher.schedulePrefetch(entry.poster.id)
                }
            },
            onClick = { entry -> openCategoryItem(entry) }
        )
        musicTrackAdapter = TrackAdapter { index, _ ->
            if (musicRawTracks.isNotEmpty()) {
                musicViewModel.playTracks(musicRawTracks, index)
                Navigator.push(parentFragmentManager, MusicPlayerFragment())
            }
        }

        setupHorizontalRow(binding.rvResume, resumeAdapter)
        setupHorizontalRow(binding.rvNextUp, nextUpAdapter)
        setupHorizontalRow(binding.rvRecentlyAdded, recentAdapter)
        setupHorizontalRow(binding.rvTopRated, topRatedAdapter)

        binding.rvCategory.configureGrid(
            spanCount = categorySpan(),
            prefetchThreshold = PREFETCH_THRESHOLD,
            onNearEnd = { categoryViewModel.loadNextPage() }
        )
        binding.rvCategory.adapter = categoryAdapter

        musicTrackLayoutManager = LinearLayoutManager(requireContext())
        binding.rvMusicTracks.layoutManager = musicTrackLayoutManager
        binding.rvMusicTracks.adapter = musicTrackAdapter
        binding.rvMusicTracks.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val lastVisible = musicTrackLayoutManager.findLastVisibleItemPosition()
                val total = musicTrackAdapter.itemCount
                if (total > 0 && lastVisible >= total - PREFETCH_THRESHOLD) {
                    musicViewModel.loadNextPage()
                }
            }
        })

        tabViews.forEachIndexed { index, tab ->
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                tab,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.PILL
            )
            tab.setOnClickListener {
                com.jmgo.jellylite.ui.common.UiAnimations.playPillBounce(it)
                selectTab(index)
            }
        }
        listOf(binding.btnHomeMusicAlbums, binding.btnHomeMusicTracks).forEach { btn ->
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                btn,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.PILL
            )
        }
        binding.btnHomeMusicAlbums.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playPillBounce(it)
            selectMusicSubTab(showAllTracks = false)
            (activity as? com.jmgo.jellylite.ui.MainActivity)?.glideLiquidGlassTo(it, persist = true, animate = true)
        }
        binding.btnHomeMusicTracks.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playPillBounce(it)
            selectMusicSubTab(showAllTracks = true)
            (activity as? com.jmgo.jellylite.ui.MainActivity)?.glideLiquidGlassTo(it, persist = true, animate = true)
        }

        listOf(
            binding.navSearch,
            binding.btnHomePosterWall,
            binding.navNowPlayingTop,
            binding.btnUserAvatar
        ).forEach { btn ->
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                btn,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.ICON_BUTTON
            )
        }
        binding.navSearch.setOnClickListener {
            GlobalSearchDialogFragment.show(parentFragmentManager)
        }
        binding.btnHomePosterWall.setOnClickListener {
            Navigator.push(parentFragmentManager, PosterWallFragment())
        }
        binding.navNowPlayingTop.setOnClickListener {
            Navigator.push(parentFragmentManager, MusicPlayerFragment())
        }
        binding.btnUserAvatar.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playPillBounce(it)
            Navigator.push(parentFragmentManager, SettingsFragment())
        }
        binding.btnUserAvatar.outlineProvider = ViewOutlineProvider.BACKGROUND
        binding.btnUserAvatar.clipToOutline = true
        binding.cardHomeHero.outlineProvider = ViewOutlineProvider.BACKGROUND
        binding.cardHomeHero.clipToOutline = true

        listOf(binding.btnHeroPlay, binding.btnHeroDetail).forEach { btn ->
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                btn,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.BUTTON
            )
        }
        binding.btnHeroPlay.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playPillBounce(it)
            val hero = currentHero ?: return@setOnClickListener
            openHeroPlay(hero)
        }
        binding.btnHeroDetail.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playPillBounce(it)
            val hero = currentHero ?: return@setOnClickListener
            openHeroDetail(hero)
        }

        applyTopbarResponsive()
        setupRecommendedTopBarScrollBehavior()
        selectTab(viewModel.selectedTab, initial = true)

        val musicPlayer = appContainer().musicPlayer
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect { state -> render(state) } }
                launch { categoryViewModel.uiState.collect { state -> renderCategory(state) } }
                launch { musicViewModel.uiState.collect { state -> renderMusicTracks(state) } }
                launch {
                    categoryViewModel.toastEvents.collect { msg ->
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                    }
                }
                launch {
                    musicPlayer.nowPlaying.collect { track ->
                        binding.navNowPlayingTop.visibility =
                            if (track != null) View.VISIBLE else View.GONE
                    }
                }
            }
        }

        viewModel.loadHome()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        binding.rvCategory.updateSpanCount(categorySpan())
        applyTopbarResponsive()
    }

    private fun applyTopbarResponsive() {
        val b = bindingOrNull ?: return
        val res = resources
        val compact = DeviceFormFactor.isCompactWidth(requireContext())
        b.tvBrandName.visibility = if (compact) View.GONE else View.VISIBLE

        val topbarPaddingH = res.getDimensionPixelSize(R.dimen.home_topbar_padding_horizontal)
        if (b.layoutHomeTopbar.paddingLeft != topbarPaddingH || b.layoutHomeTopbar.paddingRight != topbarPaddingH) {
            b.layoutHomeTopbar.setPadding(
                topbarPaddingH,
                b.layoutHomeTopbar.paddingTop,
                topbarPaddingH,
                b.layoutHomeTopbar.paddingBottom
            )
        }

        val viewportMarginH = res.getDimensionPixelSize(R.dimen.home_tabs_viewport_margin_horizontal)
        (b.layoutHomeTabsViewport.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
            if (lp.marginStart != viewportMarginH || lp.marginEnd != viewportMarginH) {
                lp.marginStart = viewportMarginH
                lp.marginEnd = viewportMarginH
                b.layoutHomeTabsViewport.layoutParams = lp
            }
        }

        val tabsPaddingH = res.getDimensionPixelSize(R.dimen.home_tabs_padding_horizontal)
        if (b.layoutHomeTabs.paddingLeft != tabsPaddingH || b.layoutHomeTabs.paddingRight != tabsPaddingH) {
            b.layoutHomeTabs.setPadding(
                tabsPaddingH,
                b.layoutHomeTabs.paddingTop,
                tabsPaddingH,
                b.layoutHomeTabs.paddingBottom
            )
        }

        val tabMinWidth = res.getDimensionPixelSize(R.dimen.home_tab_min_width)
        val tabPaddingH = res.getDimensionPixelSize(R.dimen.home_tab_padding_horizontal)
        val tabMarginH = res.getDimensionPixelSize(R.dimen.home_tab_margin_horizontal)
        tabViews.forEach { tab ->
            if (tab.minimumWidth != tabMinWidth) {
                tab.minimumWidth = tabMinWidth
            }
            if (tab.paddingLeft != tabPaddingH || tab.paddingRight != tabPaddingH) {
                tab.setPadding(tabPaddingH, tab.paddingTop, tabPaddingH, tab.paddingBottom)
            }
            (tab.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                if (lp.marginStart != tabMarginH || lp.marginEnd != tabMarginH) {
                    lp.marginStart = tabMarginH
                    lp.marginEnd = tabMarginH
                    tab.layoutParams = lp
                }
            }
        }

        val iconSize = res.getDimensionPixelSize(R.dimen.home_topbar_icon_size)
        val iconGap = res.getDimensionPixelSize(R.dimen.home_topbar_icon_gap)
        val iconButtons = listOf(
            b.navNowPlayingTop,
            b.navSearch,
            b.btnHomePosterWall,
            b.btnUserAvatar
        )
        iconButtons.forEachIndexed { idx, btn ->
            val lp = btn.layoutParams
            var changed = false
            if (lp.width != iconSize || lp.height != iconSize) {
                lp.width = iconSize
                lp.height = iconSize
                changed = true
            }
            if (idx > 0 && lp is ViewGroup.MarginLayoutParams && lp.marginStart != iconGap) {
                lp.marginStart = iconGap
                changed = true
            }
            if (changed) {
                btn.layoutParams = lp
            }
        }

        applyTabTextAppearance(viewModel.selectedTab)
        updateTabsGravity()

        val density = res.displayMetrics.density
        val heroContentLp = b.layoutHeroContent.layoutParams
        val targetHeroWidth = if (compact) {
            ViewGroup.LayoutParams.MATCH_PARENT
        } else {
            (560 * density).toInt()
        }
        if (heroContentLp.width != targetHeroWidth) {
            heroContentLp.width = targetHeroWidth
            b.layoutHeroContent.layoutParams = heroContentLp
        }
    }

    private fun applyTabTextAppearance(safeIndex: Int) {
        val selectedColor = ContextCompat.getColor(requireContext(), R.color.text_primary)
        val normalColor = ContextCompat.getColor(requireContext(), R.color.text_secondary)
        val compact = DeviceFormFactor.isCompactWidth(requireContext())
        tabViews.forEachIndexed { i, tab ->
            val selected = i == safeIndex
            tab.isSelected = selected
            tab.setTextColor(if (selected) selectedColor else normalColor)
            tab.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            tab.textSize = when {
                compact && selected -> 14f
                compact -> 13.5f
                selected -> 16f
                else -> 15f
            }
        }
    }

    private fun updateTabsGravity() {
        val b = bindingOrNull ?: return
        val lp = b.layoutHomeTabs.layoutParams as? FrameLayout.LayoutParams ?: return
        val alignment = resolveTabsAlignment(
            compact = DeviceFormFactor.isCompactWidth(requireContext()),
            tabsContentWidth = b.layoutHomeTabs.width,
            viewportWidth = b.scrollHomeTabs.width
        )
        val targetGravity = when (alignment) {
            TopBarTabsAlignment.START -> Gravity.START or Gravity.CENTER_VERTICAL
            TopBarTabsAlignment.CENTER -> Gravity.CENTER
        }
        if (lp.gravity != targetGravity) {
            lp.gravity = targetGravity
            b.layoutHomeTabs.layoutParams = lp
        }
    }

    private fun scrollTabIntoView(tab: TextView) {
        val b = bindingOrNull ?: return
        val scroll = b.scrollHomeTabs
        scroll.post {
            if (!isAdded || bindingOrNull == null) return@post
            if (b.layoutHomeTabs.width <= scroll.width || scroll.width <= 0) return@post
            val targetX = (tab.left + tab.width / 2 - scroll.width / 2)
                .coerceIn(0, (b.layoutHomeTabs.width - scroll.width).coerceAtLeast(0))
            scroll.smoothScrollTo(targetX, 0)
        }
    }

    private fun categorySpan(): Int =
        PosterWallViewModel.calculateWallSpan(resources.configuration.screenWidthDp)

    private fun selectTab(index: Int, initial: Boolean = false) {
        val safeIndex = index.coerceIn(0, TAB_FILTERS.size)
        viewModel.selectedTab = safeIndex
        applyTabTextAppearance(safeIndex)
        if (!initial) {
            tabViews.getOrNull(safeIndex)?.let { tab ->
                scrollTabIntoView(tab)
                (activity as? com.jmgo.jellylite.ui.MainActivity)?.glideLiquidGlassTo(tab, persist = true, animate = true)
            }
        } else {
            tabViews.getOrNull(safeIndex)?.let { tab ->
                tab.post {
                    if (!isAdded || bindingOrNull == null) return@post
                    (activity as? com.jmgo.jellylite.ui.MainActivity)?.glideLiquidGlassTo(tab, persist = true, animate = false)
                }
            }
        }

        val isRecommended = safeIndex == 0
        val isMusicTab = safeIndex == MUSIC_TAB_INDEX
        binding.scrollRecommended.visibility = if (isRecommended) View.VISIBLE else View.GONE
        binding.layoutCategory.visibility = if (isRecommended) View.GONE else View.VISIBLE
        binding.layoutMusicSubtabs.visibility = if (isMusicTab) View.VISIBLE else View.GONE
        if (isRecommended) {
            updateRecommendedTopBarForScroll(binding.scrollRecommended.scrollY)
        } else {
            showTopBarImmediate()
        }
        if (!isRecommended) {
            if (isMusicTab) {
                selectMusicSubTab(showAllTracks = viewModel.musicShowAllTracks, initial = initial)
            } else {
                binding.rvCategory.visibility = View.VISIBLE
                binding.rvMusicTracks.visibility = View.GONE
                val filter = TAB_FILTERS[safeIndex - 1]
                if (!initial || categoryViewModel.uiState.value.filter != filter ||
                    categoryViewModel.uiState.value.items.isEmpty()
                ) {
                    categoryViewModel.selectFilter(filter)
                } else {
                    renderCategory(categoryViewModel.uiState.value)
                }
            }
        }
    }

    private fun selectMusicSubTab(showAllTracks: Boolean, initial: Boolean = false) {
        viewModel.musicShowAllTracks = showAllTracks
        val selectedColor = ContextCompat.getColor(requireContext(), R.color.accent_primary)
        val normalColor = ContextCompat.getColor(requireContext(), R.color.text_secondary)

        binding.btnHomeMusicAlbums.isSelected = !showAllTracks
        binding.btnHomeMusicTracks.isSelected = showAllTracks
        binding.btnHomeMusicAlbums.setTextColor(if (!showAllTracks) selectedColor else normalColor)
        binding.btnHomeMusicTracks.setTextColor(if (showAllTracks) selectedColor else normalColor)
        binding.btnHomeMusicAlbums.setTypeface(null, if (!showAllTracks) Typeface.BOLD else Typeface.NORMAL)
        binding.btnHomeMusicTracks.setTypeface(null, if (showAllTracks) Typeface.BOLD else Typeface.NORMAL)

        binding.rvCategory.visibility = if (showAllTracks) View.GONE else View.VISIBLE
        binding.rvMusicTracks.visibility = if (showAllTracks) View.VISIBLE else View.GONE

        if (showAllTracks) {
            val cur = musicViewModel.uiState.value
            if (!initial || cur.rawTracks.isEmpty()) {
                if (cur.rawTracks.isEmpty()) {
                    musicViewModel.loadAllTracks("")
                } else {
                    renderMusicTracks(cur)
                }
            } else {
                renderMusicTracks(cur)
            }
        } else {
            val filter = PosterWallFilter.MUSIC
            if (!initial || categoryViewModel.uiState.value.filter != filter ||
                categoryViewModel.uiState.value.items.isEmpty()
            ) {
                categoryViewModel.selectFilter(filter)
            } else {
                renderCategory(categoryViewModel.uiState.value)
            }
        }
    }

    private fun setupHorizontalRow(rv: TvDpadShelfView, adapter: RecyclerView.Adapter<*>) {
        rv.attachSharedPool(
            pool = sharedShelfViewPool,
            initialPrefetchCount = TvDpadShelfView.DEFAULT_INITIAL_PREFETCH_COUNT
        )
        rv.adapter = adapter
        rv.setHasFixedSize(true)
    }

    private fun render(state: HomeUiState) {
        currentHero = state.hero
        resumeCards = state.resume
        nextUpCards = state.nextUp
        recentCards = state.recentlyAdded
        topRatedCards = state.topRated
        libraryShelvesMap = state.libraryShelves.associateBy { it.libraryId }

        val initial = state.userName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "J"
        binding.tvUserAvatar.text = initial
        renderUserAvatar(state.avatarUrl)
        renderAmbientBackdrop(state.ambientBackdropUrl)
        renderHero(state.hero)

        resumeAdapter.submitList(state.resume.map { it.poster })
        nextUpAdapter.submitList(state.nextUp.map { it.poster })
        renderLibraryShelves(state.libraryShelves)
        recentAdapter.submitList(state.recentlyAdded.map { it.poster })
        topRatedAdapter.submitList(state.topRated.map { it.poster })

        val hasHero = state.hero != null
        val hasResume = state.resume.isNotEmpty()
        binding.tvResumeTitle.visibility = if (hasResume) View.VISIBLE else View.GONE
        binding.rvResume.visibility = if (hasResume) View.VISIBLE else View.GONE

        val hasNextUp = state.nextUp.isNotEmpty()
        binding.tvNextUpTitle.visibility = if (hasNextUp) View.VISIBLE else View.GONE
        binding.rvNextUp.visibility = if (hasNextUp) View.VISIBLE else View.GONE

        val hasLibraryShelves = state.libraryShelves.isNotEmpty()
        binding.layoutLibraryShelves.visibility = if (hasLibraryShelves) View.VISIBLE else View.GONE

        val hasRecent = !hasLibraryShelves && state.recentlyAdded.isNotEmpty()
        binding.tvRecentTitle.visibility = if (hasRecent) View.VISIBLE else View.GONE
        binding.rvRecentlyAdded.visibility = if (hasRecent) View.VISIBLE else View.GONE

        val hasTop = state.topRated.isNotEmpty()
        binding.tvTopRatedTitle.visibility = if (hasTop) View.VISIBLE else View.GONE
        binding.rvTopRated.visibility = if (hasTop) View.VISIBLE else View.GONE

        val hasAnyShelf = hasHero || hasResume || hasNextUp || hasLibraryShelves || hasRecent || hasTop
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

    private fun renderHero(hero: HomeHeroUi?) {
        if (hero == null) {
            binding.cardHomeHero.visibility = View.GONE
            return
        }
        binding.cardHomeHero.visibility = View.VISIBLE
        binding.tvHeroEyebrow.setText(
            when (hero.source) {
                HeroSource.RESUME -> R.string.home_hero_badge_resume
                HeroSource.NEXT_UP -> R.string.home_hero_badge_next_up
                HeroSource.FEATURED -> R.string.home_hero_badge_featured
                HeroSource.LATEST -> R.string.home_hero_badge_latest
            }
        )
        binding.tvHeroTitle.text = com.jmgo.jellylite.ui.common.MediaTitleFormatter.cleanDisplayTitle(hero.title)
        binding.tvHeroMeta.text = hero.meta
        binding.tvHeroMeta.visibility = if (hero.meta.isBlank()) View.GONE else View.VISIBLE
        binding.btnHeroPlay.setText(if (hero.isResumable) R.string.detail_resume else R.string.detail_play)

        val backdropUrl = hero.backdropUrl
        if (backdropUrl != renderedHeroBackdropUrl) {
            renderedHeroBackdropUrl = backdropUrl
            if (backdropUrl.isNullOrBlank()) {
                binding.ivHeroBackdrop.setImageDrawable(null)
            } else {
                binding.ivHeroBackdrop.load(backdropUrl) {
                    crossfade(240)
                }
            }
        }

        val logoUrl = hero.logoUrl
        if (logoUrl != renderedHeroLogoUrl) {
            renderedHeroLogoUrl = logoUrl
            if (logoUrl.isNullOrBlank()) {
                binding.ivHeroLogo.setImageDrawable(null)
                binding.ivHeroLogo.visibility = View.GONE
                binding.tvHeroTitle.visibility = View.VISIBLE
            } else {
                binding.ivHeroLogo.visibility = View.VISIBLE
                binding.ivHeroLogo.load(logoUrl) {
                    crossfade(180)
                    listener(
                        onSuccess = { _, _ ->
                            val b = bindingOrNull ?: return@listener
                            b.ivHeroLogo.visibility = View.VISIBLE
                            b.tvHeroTitle.visibility = View.GONE
                        },
                        onError = { _, _ ->
                            val b = bindingOrNull ?: return@listener
                            b.ivHeroLogo.visibility = View.GONE
                            b.tvHeroTitle.visibility = View.VISIBLE
                        }
                    )
                }
            }
        }

        val pct = hero.progressPercent
        if (pct != null && pct > 0.5) {
            binding.layoutHeroProgress.visibility = View.VISIBLE
            val updateProgress = {
                val totalWidth = binding.cardHomeHero.width
                if (totalWidth > 0) {
                    val fillLp = binding.viewHeroProgressFill.layoutParams
                    fillLp.width = (totalWidth * pct.coerceIn(0.0, 100.0) / 100.0).toInt().coerceAtLeast(1)
                    binding.viewHeroProgressFill.layoutParams = fillLp
                }
            }
            if (binding.cardHomeHero.width > 0) {
                updateProgress()
            } else {
                binding.cardHomeHero.post {
                    if (bindingOrNull != null && currentHero?.item?.id == hero.item.id) {
                        updateProgress()
                    }
                }
            }
        } else {
            binding.layoutHeroProgress.visibility = View.GONE
        }
    }

    private fun openHeroPlay(hero: HomeHeroUi) {
        val type = hero.item.type
        if (type.equals("Movie", true) || type.equals("Episode", true)) {
            Navigator.push(
                parentFragmentManager,
                PlayerFragment.newInstance(
                    itemId = hero.item.id,
                    resumeTicks = null,
                    preloadedItem = hero.item
                )
            )
        } else {
            Navigator.push(parentFragmentManager, DetailFragment.newInstance(hero.item.id))
        }
    }

    private fun openHeroDetail(hero: HomeHeroUi) {
        val targetId = if (hero.item.type.equals("Episode", true) && !hero.item.seriesId.isNullOrBlank()) {
            hero.item.seriesId
        } else {
            hero.item.id
        }
        Navigator.push(parentFragmentManager, DetailFragment.newInstance(targetId))
    }

    private fun renderAmbientBackdrop(url: String?) {
        if (url == renderedBackdropUrl) return
        renderedBackdropUrl = url
        if (url.isNullOrBlank()) {
            binding.ivHomeBackdrop.setImageDrawable(null)
            binding.ivHomeBackdrop.visibility = View.GONE
            return
        }
        binding.ivHomeBackdrop.visibility = View.VISIBLE
        binding.ivHomeBackdrop.load(url) {
            crossfade(300)
        }
    }

    private fun renderLibraryShelves(shelves: List<HomeLibraryShelfUi>) {
        val container = binding.layoutLibraryShelves
        val desiredIds = shelves.map { it.libraryId }
        val currentIds = shelfHolders.keys.toList()

        if (desiredIds != currentIds) {
            container.removeAllViews()
            shelfHolders.clear()
            val inflater = LayoutInflater.from(requireContext())
            for (shelf in shelves) {
                val shelfBinding = ItemHomeLibraryShelfBinding.inflate(inflater, container, false)
                val libId = shelf.libraryId
                val isMusicShelf = shelf.collectionType.equals("music", ignoreCase = true)
                val detailPrefetcher = appContainer().detailPrefetcher
                val adapter = HomeMediaCardAdapter(
                    style = if (isMusicShelf) HomeCardStyle.POSTER else HomeCardStyle.LANDSCAPE,
                    onItemFocused = if (isMusicShelf) {
                        null
                    } else {
                        { poster -> detailPrefetcher.schedulePrefetch(poster.id) }
                    }
                ) { poster ->
                    val currentShelf = libraryShelvesMap[libId] ?: return@HomeMediaCardAdapter
                    val card = currentShelf.items.firstOrNull { it.poster.id == poster.id }
                        ?: return@HomeMediaCardAdapter
                    openLibraryShelfItem(currentShelf, card)
                }
                setupHorizontalRow(shelfBinding.rvShelfItems, adapter)
                shelfBinding.tvShelfTitle.setOnClickListener {
                    val currentShelf = libraryShelvesMap[libId] ?: return@setOnClickListener
                    openLibraryPage(currentShelf)
                }
                shelfHolders[libId] = LibraryShelfViewHolder(libId, shelfBinding, adapter)
                container.addView(shelfBinding.root)
            }
        }

        for (shelf in shelves) {
            val holder = shelfHolders[shelf.libraryId] ?: continue
            holder.binding.tvShelfTitle.text =
                getString(R.string.home_section_latest_library_fmt, shelf.libraryName) + "  ›"
            holder.adapter.submitList(shelf.items.map { it.poster })
        }
    }

    private fun openLibraryPage(shelf: HomeLibraryShelfUi) {
        if (shelf.collectionType.equals("music", ignoreCase = true)) {
            Navigator.push(
                parentFragmentManager,
                MusicFragment.newInstance(libraryId = shelf.libraryId, title = shelf.libraryName)
            )
        } else {
            Navigator.push(
                parentFragmentManager,
                LibraryFragment.newInstance(
                    libraryId = shelf.libraryId,
                    title = shelf.libraryName,
                    collectionType = shelf.collectionType
                )
            )
        }
    }

    private fun openLibraryShelfItem(shelf: HomeLibraryShelfUi, card: HomeCardUi) {
        if (card.item.type.equals("MusicAlbum", ignoreCase = true)) {
            Navigator.push(
                parentFragmentManager,
                MusicFragment.newInstance(
                    libraryId = shelf.libraryId,
                    title = card.poster.title,
                    initialAlbumId = card.item.id
                )
            )
        } else {
            Navigator.push(parentFragmentManager, DetailFragment.newInstance(card.item.id))
        }
    }

    private fun renderUserAvatar(avatarUrl: String?) {
        if (avatarUrl == renderedAvatarUrl) return
        renderedAvatarUrl = avatarUrl
        if (avatarUrl.isNullOrBlank()) {
            binding.ivUserAvatar.setImageDrawable(null)
            binding.ivUserAvatar.visibility = View.GONE
            binding.tvUserAvatar.visibility = View.VISIBLE
            return
        }
        binding.ivUserAvatar.visibility = View.VISIBLE
        binding.ivUserAvatar.load(avatarUrl) {
            listener(
                onSuccess = { _, _ ->
                    val b = bindingOrNull ?: return@listener
                    b.ivUserAvatar.visibility = View.VISIBLE
                    b.tvUserAvatar.visibility = View.GONE
                },
                onError = { _, _ ->
                    val b = bindingOrNull ?: return@listener
                    b.ivUserAvatar.visibility = View.GONE
                    b.tvUserAvatar.visibility = View.VISIBLE
                }
            )
        }
    }

    private fun renderCategory(state: PosterWallUiState) {
        categoryAdapter.submitList(state.items)
        if (viewModel.selectedTab == MUSIC_TAB_INDEX && viewModel.musicShowAllTracks) {
            return
        }
        when {
            state.loading && state.items.isEmpty() -> {
                binding.tvCategoryStatus.visibility = View.VISIBLE
                binding.tvCategoryStatus.setText(R.string.player_loading)
            }
            state.error != null && state.items.isEmpty() -> {
                binding.tvCategoryStatus.visibility = View.VISIBLE
                binding.tvCategoryStatus.text = state.error
            }
            !state.loading && state.items.isEmpty() -> {
                binding.tvCategoryStatus.visibility = View.VISIBLE
                binding.tvCategoryStatus.setText(R.string.poster_wall_empty)
            }
            else -> binding.tvCategoryStatus.visibility = View.GONE
        }
    }

    private fun renderMusicTracks(state: MusicUiState) {
        musicRawTracks = state.rawTracks
        musicTrackAdapter.submitList(state.tracks)
        if (viewModel.selectedTab != MUSIC_TAB_INDEX || !viewModel.musicShowAllTracks) {
            return
        }
        when {
            state.loading && state.tracks.isEmpty() -> {
                binding.tvCategoryStatus.visibility = View.VISIBLE
                binding.tvCategoryStatus.setText(R.string.music_loading)
            }
            state.error != null && state.tracks.isEmpty() -> {
                binding.tvCategoryStatus.visibility = View.VISIBLE
                binding.tvCategoryStatus.text = state.error
            }
            !state.loading && state.tracks.isEmpty() -> {
                binding.tvCategoryStatus.visibility = View.VISIBLE
                binding.tvCategoryStatus.setText(R.string.music_empty_tracks)
            }
            else -> binding.tvCategoryStatus.visibility = View.GONE
        }
    }

    private fun openPlayableOrDetail(card: HomeCardUi) {
        val type = card.item.type
        if (type.equals("Movie", true) || type.equals("Episode", true)) {
            Navigator.push(
                parentFragmentManager,
                PlayerFragment.newInstance(
                    itemId = card.item.id,
                    resumeTicks = null,
                    preloadedItem = card.item
                )
            )
        } else {
            Navigator.push(parentFragmentManager, DetailFragment.newInstance(card.item.id))
        }
    }

    private fun openCategoryItem(entry: PosterWallItemUi) {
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

    private fun showCategoryContextDialog(entry: PosterWallItemUi) {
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
                0 -> categoryViewModel.toggleFavorite(poster.id)
                1 -> categoryViewModel.togglePlayed(poster.id)
            }
        }
    }

    override fun onRemoteKey(event: RemoteKeyEvent): Boolean {
        if (backCoordinator.onRemoteKey(event)) return true
        if (event.isActionUp && event.key.isDirectional) {
            categoryKeyThrottle.reset()
            return false
        }
        if (!event.isActionDown) return false
        if (event.key.isDirectional && event.isRepeatDown && viewModel.selectedTab != 0) {
            if (!categoryKeyThrottle.shouldAccept(event.keyCode)) {
                return true
            }
        }
        if (event.key == RemoteKey.MENU) {
            val b = bindingOrNull ?: return false
            showTopBarImmediate()
            if (viewModel.selectedTab == 0 && b.scrollRecommended.scrollY > 0) {
                b.scrollRecommended.smoothScrollTo(0, 0)
            }
            return tabViews.getOrNull(viewModel.selectedTab)?.requestFocus() ?: b.tabRecommended.requestFocus()
        }
        return false
    }

    private fun setupRecommendedTopBarScrollBehavior() {
        val b = bindingOrNull ?: return
        b.layoutHomeTopbar.addOnLayoutChangeListener { v, _, top, _, bottom, _, _, _, _ ->
            val cur = bindingOrNull ?: return@addOnLayoutChangeListener
            val h = bottom - top
            if (h > 0) {
                if (cur.scrollRecommended.paddingTop != h) {
                    cur.scrollRecommended.setPadding(
                        cur.scrollRecommended.paddingLeft,
                        h,
                        cur.scrollRecommended.paddingRight,
                        cur.scrollRecommended.paddingBottom
                    )
                }
                if (cur.layoutCategory.paddingTop != h) {
                    cur.layoutCategory.setPadding(
                        cur.layoutCategory.paddingLeft,
                        h,
                        cur.layoutCategory.paddingRight,
                        cur.layoutCategory.paddingBottom
                    )
                }
                if (viewModel.selectedTab == 0) {
                    updateRecommendedTopBarForScroll(cur.scrollRecommended.scrollY)
                }
            }
        }
        val tabsLayoutChangeListener = View.OnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) {
                updateTabsGravity()
            }
        }
        b.scrollHomeTabs.addOnLayoutChangeListener(tabsLayoutChangeListener)
        b.layoutHomeTabs.addOnLayoutChangeListener(tabsLayoutChangeListener)
        b.scrollRecommended.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            if (viewModel.selectedTab == 0) {
                updateRecommendedTopBarForScroll(scrollY)
            }
        }
        b.root.viewTreeObserver.addOnGlobalFocusChangeListener(topBarGlobalFocusListener)
    }

    private fun updateRecommendedTopBarForScroll(scrollY: Int) {
        val b = bindingOrNull ?: return
        val topbar = b.layoutHomeTopbar
        val barHeight = topbar.height.takeIf { it > 0 } ?: return
        val focused = view?.findFocus()
        val state = computeTopBarScrollState(
            scrollY = scrollY,
            barHeight = barHeight,
            isTopMenuFocused = focused != null && isTopMenuView(focused)
        )
        topbar.translationY = state.translationY
        topbar.alpha = state.alpha
        topbar.visibility = if (state.visible) View.VISIBLE else View.INVISIBLE
    }

    private fun showTopBarImmediate() {
        val topbar = bindingOrNull?.layoutHomeTopbar ?: return
        topbar.visibility = View.VISIBLE
        topbar.translationY = 0f
        topbar.alpha = 1f
    }

    private fun isTopMenuView(target: View): Boolean {
        val b = bindingOrNull ?: return false
        return target === b.tabRecommended ||
            target === b.tabMovies ||
            target === b.tabSeries ||
            target === b.tabMusic ||
            target === b.navNowPlayingTop ||
            target === b.navSearch ||
            target === b.btnHomePosterWall ||
            target === b.btnUserAvatar
    }

    /**
     * 遥控器按返回键时：若当前焦点位于下方内容区而非顶栏菜单，则先回到顶部当前分类 Tab，
     * 再次按返回才弹出退出确认对话框。
     */
    private fun returnFocusToTopMenuIfNeeded(): Boolean {
        val b = bindingOrNull ?: return false
        val focused = view?.findFocus()
        if (focused != null && isTopMenuView(focused)) {
            return false
        }
        if (focused == null && !DeviceFormFactor.isTv(requireContext())) {
            return false
        }
        showTopBarImmediate()
        if (viewModel.selectedTab == 0 && b.scrollRecommended.scrollY > 0) {
            b.scrollRecommended.smoothScrollTo(0, 0)
        }
        val target = tabViews.getOrNull(viewModel.selectedTab) ?: b.tabRecommended
        return target.requestFocus() || target.requestFocusFromTouch()
    }

    override fun onPause() {
        backCoordinator.setActive(false)
        appContainer().detailPrefetcher.cancelPending()
        val b = bindingOrNull
        val focused = view?.findFocus()
        if (b != null && focused != null) {
            val saved = saveRowFocus(focused, b.rvResume, FOCUS_RESUME) ||
                saveRowFocus(focused, b.rvNextUp, FOCUS_NEXT_UP) ||
                saveLibraryShelfFocus(focused) ||
                saveRowFocus(focused, b.rvRecentlyAdded, FOCUS_RECENT) ||
                saveRowFocus(focused, b.rvTopRated, FOCUS_TOP) ||
                saveRowFocus(focused, b.rvCategory, FOCUS_CATEGORY) ||
                saveRowFocus(focused, b.rvMusicTracks, FOCUS_MUSIC_TRACKS)
            if (!saved) {
                viewModel.focusMemory.save(SCOPE_TARGET, FOCUS_TOPBAR)
                viewModel.focusMemory.save(SCOPE_TOPBAR_ID, focused.id)
            }
        }
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        backCoordinator.setActive(true)
        viewModel.refreshIfStale()
        if (viewModel.selectedTab != 0 && viewModel.selectedTab != MUSIC_TAB_INDEX) {
            categoryViewModel.refreshIfStale()
        }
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
                FOCUS_RESUME -> restoreRowFocus(b.rvResume, FOCUS_RESUME)
                FOCUS_NEXT_UP -> restoreRowFocus(b.rvNextUp, FOCUS_NEXT_UP)
                FOCUS_LIBRARY_SHELF -> restoreLibraryShelfFocus()
                FOCUS_RECENT -> restoreRowFocus(b.rvRecentlyAdded, FOCUS_RECENT)
                FOCUS_TOP -> restoreRowFocus(b.rvTopRated, FOCUS_TOP)
                FOCUS_CATEGORY -> restoreRowFocus(b.rvCategory, FOCUS_CATEGORY)
                FOCUS_MUSIC_TRACKS -> restoreRowFocus(b.rvMusicTracks, FOCUS_MUSIC_TRACKS)
                FOCUS_TOPBAR -> {
                    val id = viewModel.focusMemory.restore(SCOPE_TOPBAR_ID) ?: View.NO_ID
                    root.findViewById<View>(id)?.takeIf { it.visibility == View.VISIBLE && it.isFocusable }?.requestFocus()
                        ?: requestFallbackFocus()
                }
                else -> requestFallbackFocus()
            }
        }
    }

    private fun requestFallbackFocus() {
        val b = bindingOrNull ?: return
        tabViews.getOrNull(viewModel.selectedTab)?.requestFocus() ?: b.tabRecommended.requestFocus()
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
        val count = rv.adapter?.itemCount ?: 0
        if (count <= 0 || rv.visibility != View.VISIBLE) {
            pendingFocusRestore = true
            requestFallbackFocus()
            return
        }
        val pos = (viewModel.focusMemory.restore("row_$rowId") ?: 0).coerceIn(0, count - 1)
        rv.scrollToPosition(pos)
        rv.post {
            if (!isAdded || view == null) return@post
            rv.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus()
                ?: requestFallbackFocus()
        }
    }

    private fun saveLibraryShelfFocus(focused: View): Boolean {
        for ((libId, holder) in shelfHolders) {
            if (focused === holder.binding.tvShelfTitle) {
                viewModel.focusMemory.save(SCOPE_TARGET, FOCUS_LIBRARY_SHELF)
                savedLibraryShelfId = libId
                viewModel.focusMemory.save("lib_row_header_$libId", 1)
                return true
            }
            val rv = holder.binding.rvShelfItems
            val vh = rv.findContainingViewHolder(focused) ?: continue
            val pos = vh.bindingAdapterPosition
            if (pos == RecyclerView.NO_POSITION) continue
            viewModel.focusMemory.save(SCOPE_TARGET, FOCUS_LIBRARY_SHELF)
            savedLibraryShelfId = libId
            viewModel.focusMemory.save("lib_row_header_$libId", 0)
            viewModel.focusMemory.save("lib_row_$libId", pos)
            return true
        }
        return false
    }

    private fun restoreLibraryShelfFocus() {
        val libId = savedLibraryShelfId ?: return requestFallbackFocus()
        val holder = shelfHolders[libId]
        if (holder == null) {
            pendingFocusRestore = true
            requestFallbackFocus()
            return
        }
        if (viewModel.focusMemory.restore("lib_row_header_$libId") == 1) {
            holder.binding.tvShelfTitle.requestFocus()
            return
        }
        val rv = holder.binding.rvShelfItems
        val count = rv.adapter?.itemCount ?: 0
        if (count <= 0) {
            pendingFocusRestore = true
            requestFallbackFocus()
            return
        }
        val pos = (viewModel.focusMemory.restore("lib_row_$libId") ?: 0).coerceIn(0, count - 1)
        rv.scrollToPosition(pos)
        rv.post {
            if (!isAdded || view == null) return@post
            rv.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus()
                ?: requestFallbackFocus()
        }
    }

    override fun onDestroyView() {
        appContainer().detailPrefetcher.cancelPending()
        bindingOrNull?.root?.viewTreeObserver?.removeOnGlobalFocusChangeListener(topBarGlobalFocusListener)
        backCoordinator.reset()
        renderedAvatarUrl = null
        renderedBackdropUrl = null
        renderedHeroBackdropUrl = null
        renderedHeroLogoUrl = null
        shelfHolders.clear()
        super.onDestroyView()
    }

    internal enum class TopBarTabsAlignment {
        START,
        CENTER
    }

    internal data class TopBarScrollState(
        val translationY: Float,
        val alpha: Float,
        val visible: Boolean
    )

    companion object {
        internal fun resolveTabsAlignment(
            compact: Boolean,
            tabsContentWidth: Int,
            viewportWidth: Int
        ): TopBarTabsAlignment {
            if (compact || (viewportWidth > 0 && tabsContentWidth > viewportWidth)) {
                return TopBarTabsAlignment.START
            }
            return TopBarTabsAlignment.CENTER
        }

        internal fun computeTopBarScrollState(
            scrollY: Int,
            barHeight: Int,
            isTopMenuFocused: Boolean
        ): TopBarScrollState {
            if (isTopMenuFocused || barHeight <= 0) {
                return TopBarScrollState(translationY = 0f, alpha = 1f, visible = true)
            }
            val clamped = scrollY.coerceIn(0, barHeight).toFloat()
            val fadeDist = (barHeight * 0.8f).coerceAtLeast(1f)
            val alpha = (1f - clamped / fadeDist).coerceIn(0f, 1f)
            val visible = clamped < barHeight - 1f
            return TopBarScrollState(
                translationY = -clamped,
                alpha = alpha,
                visible = visible
            )
        }

        private const val MUSIC_TAB_INDEX = 3
        private val TAB_FILTERS = listOf(
            PosterWallFilter.MOVIES,
            PosterWallFilter.SERIES,
            PosterWallFilter.MUSIC
        )
        private const val PREFETCH_THRESHOLD = 12
        private const val SCOPE_TARGET = "home_target"
        private const val SCOPE_TOPBAR_ID = "home_topbar_id"
        private const val FOCUS_TOPBAR = 1
        private const val FOCUS_RESUME = 2
        private const val FOCUS_NEXT_UP = 3
        private const val FOCUS_RECENT = 4
        private const val FOCUS_TOP = 5
        private const val FOCUS_CATEGORY = 7
        private const val FOCUS_MUSIC_TRACKS = 8
        private const val FOCUS_LIBRARY_SHELF = 9
    }
}
