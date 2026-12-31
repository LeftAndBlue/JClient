package com.jmgo.jellylite.ui.detail

import android.content.res.Configuration
import android.graphics.Rect
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import coil3.load
import coil3.request.allowRgb565
import coil3.request.crossfade
import com.jmgo.jellylite.R
import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.databinding.FragmentDetailBinding
import com.jmgo.jellylite.tvremote.TvScrollMath
import com.jmgo.jellylite.ui.common.BaseBindingFragment
import com.jmgo.jellylite.ui.common.DeviceFormFactor
import com.jmgo.jellylite.ui.common.MediaTitleFormatter
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.PosterAdapter
import com.jmgo.jellylite.ui.common.PosterCardStyle
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
import com.jmgo.jellylite.ui.person.PersonFragment
import com.jmgo.jellylite.ui.player.PlayerFragment
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 电影/剧集详情页 + 季/集横向快选 + 媒体角标 + 演员照片行（DESIGN §1.2, §2, §5）。
 */
class DetailFragment : BaseBindingFragment<FragmentDetailBinding>() {

    private val viewModel: DetailViewModel by viewModels {
        ViewModelFactories.detail(appContainer())
    }

    private lateinit var seasonAdapter: SeasonAdapter
    private lateinit var episodeAdapter: EpisodeAdapter
    private lateinit var peopleAdapter: PeopleAdapter
    private lateinit var similarAdapter: PosterAdapter
    private var backdropLoaded = false
    private var renderedPosterUrl: String? = null
    private var renderedLogoUrl: String? = null
    private var overviewExpanded = false
    private var renderedBadges: List<MediaBadge>? = null
    private var lastScrolledEpisodeRevision: Int = -1
    private var pendingSectionScrollRunnable: Runnable? = null
    private val focusRect = Rect()
    private val globalFocusListener = ViewTreeObserver.OnGlobalFocusChangeListener { _, newFocus ->
        if (!isResumed || isHidden) return@OnGlobalFocusChangeListener
        if (newFocus != null) {
            ensureFocusedSectionVisible(newFocus)
        }
    }

    override fun inflateBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): FragmentDetailBinding = FragmentDetailBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // 海报按 bg_card 圆角裁切
        binding.ivPoster.clipToOutline = true

        seasonAdapter = SeasonAdapter { season ->
            viewModel.selectSeason(season.id)
        }
        episodeAdapter = EpisodeAdapter { ep ->
            val cachedEp = viewModel.findEpisodeById(ep.id)
            Navigator.push(
                parentFragmentManager,
                PlayerFragment.newInstance(
                    itemId = ep.id,
                    resumeTicks = null,
                    preloadedItem = cachedEp
                )
            )
        }
        peopleAdapter = PeopleAdapter { person ->
            Navigator.push(
                parentFragmentManager,
                PersonFragment.newInstance(
                    personId = person.id,
                    name = person.name,
                    role = person.role,
                    avatarUrl = person.imageUrl
                )
            )
        }
        similarAdapter = PosterAdapter(cardStyle = PosterCardStyle.LANDSCAPE_SHELF) { poster ->
            Navigator.push(parentFragmentManager, DetailFragment.newInstance(poster.id))
        }

        binding.rvSeasons.adapter = seasonAdapter
        binding.rvSeasons.setShelfSpacingDp(10)
        binding.rvEpisodes.adapter = episodeAdapter
        binding.rvEpisodes.setShelfSpacingDp(16)
        binding.rvPeople.adapter = peopleAdapter
        binding.rvPeople.setShelfSpacingDp(10)
        binding.rvSimilar.adapter = similarAdapter
        binding.rvSimilar.setShelfSpacingDp(14)

        val isTv = DeviceFormFactor.isTv(requireContext())
        binding.btnBack.visibility = if (isTv) View.GONE else View.VISIBLE
        binding.btnBack.setOnClickListener { Navigator.pop(parentFragmentManager) }
        binding.tvOverview.setOnClickListener {
            overviewExpanded = !overviewExpanded
            binding.tvOverview.maxLines = if (overviewExpanded) Int.MAX_VALUE else OVERVIEW_COLLAPSED_LINES
        }
        applyResponsiveLayout()

        binding.btnPlay.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playPillBounce(it)
            launchPlay(restart = false)
        }
        binding.btnPlayRestart.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playPillBounce(it)
            launchPlay(restart = true)
        }
        binding.btnFavorite.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playPillBounce(it)
            val id = viewModel.uiState.value.item?.id ?: return@setOnClickListener
            viewModel.toggleFavorite(id)
        }
        binding.btnPlayed.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playPillBounce(it)
            val id = viewModel.uiState.value.item?.id ?: return@setOnClickListener
            viewModel.togglePlayed(id)
        }
        com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
            binding.btnBack,
            style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.ICON_BUTTON
        )
        listOf(
            binding.btnPlay,
            binding.btnPlayRestart,
            binding.btnFavorite,
            binding.btnPlayed
        ).forEach { btn ->
            val isPlayAction = btn === binding.btnPlay || btn === binding.btnPlayRestart
            com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
                btn,
                style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.BUTTON,
                onFocusChanged = if (isPlayAction) {
                    { hasFocus ->
                        if (hasFocus) {
                            scheduleSpeculativePlayPreload()
                        }
                    }
                } else {
                    null
                }
            )
        }

        val itemId = arguments?.getString(ARG_ITEM_ID).orEmpty()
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

        if (itemId.isNotBlank()) {
            viewModel.loadDetail(itemId)
        }
        binding.scrollDetail.viewTreeObserver.addOnGlobalFocusChangeListener(globalFocusListener)
        if (isTv) {
            binding.btnPlay.requestFocus()
        }
    }

    private fun ensureFocusedSectionVisible(focused: View) {
        val b = bindingOrNull ?: return
        val scroll = b.scrollDetail
        if (focused === b.btnPlay || focused === b.btnPlayRestart ||
            focused === b.btnFavorite || focused === b.btnPlayed || focused === b.btnBack
        ) {
            if (scroll.scrollY > 0) {
                scroll.post { bindingOrNull?.scrollDetail?.smoothScrollTo(0, 0) }
            }
            return
        }

        val sectionPair = when {
            isDescendantOf(focused, b.rvSeasons) -> b.tvSeasonsTitle to focused
            isDescendantOf(focused, b.rvEpisodes) -> b.tvEpisodesTitle to focused
            isDescendantOf(focused, b.rvPeople) -> b.tvPeopleTitle to focused
            isDescendantOf(focused, b.rvSimilar) -> b.tvSimilarTitle to focused
            else -> null
        } ?: return

        val (titleView, cardView) = sectionPair
        pendingSectionScrollRunnable?.let { scroll.removeCallbacks(it) }
        val scrollTask = Runnable {
            pendingSectionScrollRunnable = null
            val cur = bindingOrNull ?: return@Runnable
            val sv = cur.scrollDetail
            val viewportHeight = sv.height - sv.paddingTop - sv.paddingBottom
            if (viewportHeight <= 0) return@Runnable
            // 防止快速横向滑选集数时旧卡片已被 RecyclerView 回收脱树导致 offsetDescendantRectToMyCoords 抛 IllegalArgumentException 闪退
            if (!cardView.isAttachedToWindow || !isDescendantOf(cardView, sv)) return@Runnable

            val marginPx = (28 * resources.displayMetrics.density).toInt()
            val sectionTop = if (titleView.visibility == View.VISIBLE &&
                titleView.isAttachedToWindow &&
                isDescendantOf(titleView, sv)
            ) {
                titleView.getDrawingRect(focusRect)
                sv.offsetDescendantRectToMyCoords(titleView, focusRect)
                focusRect.top
            } else {
                cardView.getDrawingRect(focusRect)
                sv.offsetDescendantRectToMyCoords(cardView, focusRect)
                focusRect.top
            }
            cardView.getDrawingRect(focusRect)
            sv.offsetDescendantRectToMyCoords(cardView, focusRect)
            val cardBottom = focusRect.bottom

            val rawDelta = TvScrollMath.computeScrollDelta(
                scrollY = sv.scrollY,
                viewportHeight = viewportHeight,
                targetTop = sectionTop,
                targetBottom = cardBottom,
                marginPx = marginPx
            )
            if (rawDelta != 0 && sv.childCount > 0) {
                val maxScrollY = (sv.getChildAt(0).bottom - viewportHeight).coerceAtLeast(0)
                val targetY = (sv.scrollY + rawDelta).coerceIn(0, maxScrollY)
                if (targetY != sv.scrollY) {
                    sv.smoothScrollBy(0, targetY - sv.scrollY)
                }
            }
        }
        pendingSectionScrollRunnable = scrollTask
        scroll.post(scrollTask)
    }

    private fun isDescendantOf(view: View, ancestor: View): Boolean {
        var cur: View? = view
        while (cur != null) {
            if (cur === ancestor) return true
            cur = cur.parent as? View
        }
        return false
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyResponsiveLayout()
    }

    private fun applyResponsiveLayout() {
        val compact = DeviceFormFactor.isCompactWidth(requireContext())
        val density = resources.displayMetrics.density
        binding.layoutDetailHeader.orientation =
            if (compact) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL

        val posterLp = binding.ivPoster.layoutParams as LinearLayout.LayoutParams
        posterLp.gravity = if (compact) Gravity.CENTER_HORIZONTAL else Gravity.START
        binding.ivPoster.layoutParams = posterLp

        val infoLp = binding.layoutDetailInfo.layoutParams as LinearLayout.LayoutParams
        if (compact) {
            infoLp.width = ViewGroup.LayoutParams.MATCH_PARENT
            infoLp.weight = 0f
            infoLp.marginStart = 0
            infoLp.topMargin = (16 * density).toInt()
        } else {
            infoLp.width = 0
            infoLp.weight = 1f
            infoLp.marginStart = (28 * density).toInt()
            infoLp.topMargin = 0
        }
        binding.layoutDetailInfo.layoutParams = infoLp

        // 宽屏限制简介阅读行宽，留出右侧剧照呼吸感
        binding.tvOverview.maxWidth = if (compact) Int.MAX_VALUE else (620 * density).toInt()
    }

    private fun scheduleSpeculativePlayPreload() {
        val target = viewModel.resolvePlayTargetItem(restart = false) ?: return
        val container = appContainer()
        container.directPlayPreloader.schedulePreload(target.item)
        container.videoPlaybackController.prewarmExoEngineIfIdle()
    }

    private fun launchPlay(restart: Boolean) {
        val target = viewModel.resolvePlayTargetItem(restart)
        if (target == null) {
            Toast.makeText(requireContext(), R.string.detail_no_playable, Toast.LENGTH_SHORT).show()
            return
        }
        Navigator.push(
            parentFragmentManager,
            PlayerFragment.newInstance(
                itemId = target.itemId,
                resumeTicks = target.resumeTicks,
                preloadedItem = target.item
            )
        )
    }

    private fun render(state: DetailUiState) {
        val item = state.item ?: return

        binding.tvTitle.text = MediaTitleFormatter.cleanDisplayTitle(item.name)
        binding.tvMeta.text = buildMetaText(item)
        val tagline = item.taglines?.firstOrNull().orEmpty()
        binding.tvTagline.text = tagline
        binding.tvTagline.visibility = if (tagline.isNotEmpty()) View.VISIBLE else View.GONE
        binding.tvOverview.text = item.overview.orEmpty()

        val isSeries = item.type.equals("Series", ignoreCase = true)
        if (isSeries) {
            val targetEp = state.targetEpisodeId?.let { id ->
                state.rawEpisodes.firstOrNull { it.id == id }
            } ?: state.rawEpisodes.firstOrNull()
            val targetHasResume = (targetEp?.userData?.playbackPositionTicks ?: 0L) > 0L
            val hasProgressBeyondFirst = state.targetEpisodeIndex > 0
            val epNum = targetEp?.indexNumber?.takeIf { it > 0 }
            if (targetHasResume || hasProgressBeyondFirst) {
                binding.btnPlay.text = if (epNum != null) {
                    getString(R.string.detail_resume_episode_fmt, epNum)
                } else {
                    getString(R.string.detail_resume)
                }
            } else {
                binding.btnPlay.setText(R.string.detail_play)
            }
            binding.btnPlayRestart.visibility = if (targetHasResume) View.VISIBLE else View.GONE
        } else {
            val hasResume = (item.userData?.playbackPositionTicks ?: 0L) > 0L
            binding.btnPlay.setText(if (hasResume) R.string.detail_resume else R.string.detail_play)
            binding.btnPlayRestart.visibility = if (hasResume) View.VISIBLE else View.GONE
        }

        val isFav = item.userData?.isFavorite == true
        val isPlayed = item.userData?.played == true
        binding.btnFavorite.setText(
            if (isFav) R.string.detail_favorited else R.string.action_favorite
        )
        binding.btnFavorite.setCompoundDrawablesRelativeWithIntrinsicBounds(
            if (isFav) R.drawable.ic_heart_filled else R.drawable.ic_heart_outline,
            0,
            0,
            0
        )
        binding.btnPlayed.setText(
            if (isPlayed) R.string.detail_played else R.string.action_mark_played
        )
        binding.btnPlayed.setCompoundDrawablesRelativeWithIntrinsicBounds(
            if (isPlayed) R.drawable.ic_check_circle_filled else R.drawable.ic_check_circle,
            0,
            0,
            0
        )

        if (!backdropLoaded && !state.backdropUrl.isNullOrBlank()) {
            backdropLoaded = true
            binding.ivBackdrop.visibility = View.VISIBLE
            binding.ivBackdrop.load(state.backdropUrl) {
                crossfade(220)
                allowRgb565(false)
            }
        }
        if (state.logoUrl != renderedLogoUrl) {
            renderedLogoUrl = state.logoUrl
            if (state.logoUrl.isNullOrBlank()) {
                binding.ivLogo.setImageDrawable(null)
                binding.ivLogo.visibility = View.GONE
                binding.tvTitle.visibility = View.VISIBLE
            } else {
                binding.ivLogo.visibility = View.VISIBLE
                binding.ivLogo.load(state.logoUrl) {
                    crossfade(180)
                    listener(
                        onSuccess = { _, _ ->
                            val b = bindingOrNull ?: return@listener
                            b.ivLogo.visibility = View.VISIBLE
                            b.tvTitle.visibility = View.GONE
                        },
                        onError = { _, _ ->
                            val b = bindingOrNull ?: return@listener
                            b.ivLogo.visibility = View.GONE
                            b.tvTitle.visibility = View.VISIBLE
                        }
                    )
                }
            }
        }
        if (state.posterUrl != renderedPosterUrl) {
            renderedPosterUrl = state.posterUrl
            if (state.posterUrl.isNullOrBlank()) {
                binding.ivPoster.setImageDrawable(null)
            } else {
                binding.ivPoster.load(state.posterUrl) {
                    crossfade(180)
                    allowRgb565(false)
                }
            }
        }

        if (state.badges != renderedBadges) {
            renderedBadges = state.badges
            renderBadges(state.badges)
        }

        seasonAdapter.submitList(state.seasons)
        val hasSeasons = state.seasons.isNotEmpty()
        binding.tvSeasonsTitle.visibility = if (hasSeasons) View.VISIBLE else View.GONE
        binding.rvSeasons.visibility = if (hasSeasons) View.VISIBLE else View.GONE

        episodeAdapter.submitList(state.episodes)
        val hasEpisodes = state.episodes.isNotEmpty()
        binding.tvEpisodesTitle.visibility = if (hasEpisodes) View.VISIBLE else View.GONE
        binding.rvEpisodes.visibility = if (hasEpisodes) View.VISIBLE else View.GONE

        if (state.episodeListRevision != lastScrolledEpisodeRevision) {
            lastScrolledEpisodeRevision = state.episodeListRevision
            if (hasSeasons && state.selectedSeasonIndex >= 0) {
                val seasonIdx = state.selectedSeasonIndex
                binding.rvSeasons.post {
                    bindingOrNull?.rvSeasons?.scrollToAndFocus(seasonIdx, requestFocus = false)
                }
            }
            if (hasEpisodes && state.targetEpisodeIndex >= 0) {
                val epIdx = state.targetEpisodeIndex
                binding.rvEpisodes.post {
                    bindingOrNull?.rvEpisodes?.scrollToAndFocus(epIdx, requestFocus = false)
                }
            }
        }

        peopleAdapter.submitList(state.people)
        val hasPeople = state.people.isNotEmpty()
        binding.tvPeopleTitle.visibility = if (hasPeople) View.VISIBLE else View.GONE
        binding.rvPeople.visibility = if (hasPeople) View.VISIBLE else View.GONE

        similarAdapter.submitList(state.similarItems)
        val hasSimilar = state.similarItems.isNotEmpty()
        binding.tvSimilarTitle.visibility = if (hasSimilar) View.VISIBLE else View.GONE
        binding.rvSimilar.visibility = if (hasSimilar) View.VISIBLE else View.GONE

        // 详情元数据与分集就绪时若播放按钮正处于焦点（TV 端默认首焦），立即触发直放流投机预热
        if (binding.btnPlay.hasFocus() || binding.btnPlayRestart.hasFocus()) {
            scheduleSpeculativePlayPreload()
        }
    }

    private fun renderBadges(badges: List<MediaBadge>) {
        binding.llBadges.removeAllViews()
        if (badges.isEmpty()) {
            binding.llBadges.visibility = View.GONE
            return
        }
        binding.llBadges.visibility = View.VISIBLE
        val ctx = requireContext()
        val textColor = ContextCompat.getColor(ctx, R.color.accent_primary)
        val density = resources.displayMetrics.density
        val padH = (8 * density).toInt()
        val padV = (3 * density).toInt()
        for (badge in badges) {
            val tv = TextView(ctx).apply {
                text = badgeLabel(badge)
                textSize = 12f
                setTextColor(textColor)
                setBackgroundResource(R.drawable.bg_spec_badge)
                setPadding(padH, padV, padH, padV)
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = (6 * density).toInt()
            }
            binding.llBadges.addView(tv, lp)
        }
    }

    private fun badgeLabel(badge: MediaBadge): String = when (badge) {
        MediaBadge.UHD_4K -> "4K"
        MediaBadge.DOLBY_VISION -> "Dolby Vision"
        MediaBadge.HDR10 -> "HDR10"
        MediaBadge.HDR10_PLUS -> "HDR10+"
        MediaBadge.HLG -> "HLG"
        MediaBadge.DOLBY_ATMOS -> "Atmos"
        MediaBadge.DOLBY_TRUEHD -> "TrueHD"
        MediaBadge.DOLBY_DIGITAL_PLUS -> "DD+"
        MediaBadge.DOLBY_DIGITAL -> "DD"
        MediaBadge.DTS_X -> "DTS:X"
    }

    private fun buildMetaText(item: BaseItemDto): String {
        val parts = mutableListOf<String>()
        item.productionYear?.let { parts += it.toString() }
        item.communityRating?.let { parts += String.format(Locale.US, "★ %.1f", it) }
        item.runTimeTicks?.let { ticks ->
            val minutes = (ticks / 600_000_000L).toInt()
            if (minutes > 0) parts += "${minutes}分钟"
        }
        item.officialRating?.takeIf { it.isNotBlank() }?.let { parts += it }
        if (!item.genres.isNullOrEmpty()) {
            parts += item.genres.take(3).joinToString("/")
        }
        return parts.joinToString(" · ")
    }

    override fun onPause() {
        appContainer().directPlayPreloader.cancelPending()
        super.onPause()
    }

    override fun onDestroyView() {
        appContainer().directPlayPreloader.cancelPending()
        pendingSectionScrollRunnable?.let { bindingOrNull?.scrollDetail?.removeCallbacks(it) }
        pendingSectionScrollRunnable = null
        bindingOrNull?.scrollDetail?.viewTreeObserver?.let { observer ->
            if (observer.isAlive) {
                observer.removeOnGlobalFocusChangeListener(globalFocusListener)
            }
        }
        // 视图销毁时重置图片与角标渲染标记，确保从播放页返回重建视图时背景大图与封面正常恢复
        backdropLoaded = false
        renderedPosterUrl = null
        renderedLogoUrl = null
        overviewExpanded = false
        renderedBadges = null
        lastScrolledEpisodeRevision = -1
        super.onDestroyView()
    }

    companion object {
        const val ARG_ITEM_ID: String = "arg_item_id"
        private const val OVERVIEW_COLLAPSED_LINES: Int = 4

        fun newInstance(itemId: String): DetailFragment {
            return DetailFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_ITEM_ID, itemId)
                }
            }
        }
    }
}
