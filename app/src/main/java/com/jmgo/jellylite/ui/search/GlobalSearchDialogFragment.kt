package com.jmgo.jellylite.ui.search

import android.content.Context
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.DialogGlobalSearchBinding
import com.jmgo.jellylite.ui.common.DeviceFormFactor
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.common.ViewModelFactories
import com.jmgo.jellylite.ui.common.appContainer
import com.jmgo.jellylite.ui.detail.DetailFragment
import com.jmgo.jellylite.ui.music.MusicFragment
import com.jmgo.jellylite.ui.music.MusicPlayerFragment
import com.jmgo.jellylite.ui.person.PersonFragment
import com.jmgo.jellylite.ui.player.PlayerFragment
import kotlinx.coroutines.launch

/**
 * Spotlight 风格全局搜索悬浮下拉框。
 */
class GlobalSearchDialogFragment : DialogFragment() {

    private var _binding: DialogGlobalSearchBinding? = null
    private val binding get() = _binding!!

    private val viewModel: SearchViewModel by viewModels {
        ViewModelFactories.search(appContainer())
    }

    private lateinit var adapter: GlobalSearchAdapter
    private val keyThrottle = com.jmgo.jellylite.tvremote.RemoteKeyThrottle.eased()
    private var pressedConfirmView: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NO_FRAME, R.style.Theme_JellyLite_GlobalSearchDialog)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogGlobalSearchBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        applyCardSizing()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        dialog?.setOnKeyListener { _, keyCode, event ->
            val isConfirm = keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
            if (isConfirm) {
                val focused = dialog?.currentFocus
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && focused != null && focused !is android.widget.EditText) {
                    pressedConfirmView = focused
                    com.jmgo.jellylite.ui.common.UiAnimations.onRemoteConfirmKeyDown(focused)
                } else if (event.action == KeyEvent.ACTION_UP) {
                    com.jmgo.jellylite.ui.common.UiAnimations.onRemoteConfirmKeyUp(pressedConfirmView)
                    pressedConfirmView = null
                }
            }

            val isDpadDir = keyCode == KeyEvent.KEYCODE_DPAD_UP ||
                keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
                keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
            if (isDpadDir && event.action == KeyEvent.ACTION_UP) {
                keyThrottle.reset()
                return@setOnKeyListener false
            }
            if (isDpadDir && event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0 && dialog?.currentFocus !is android.widget.EditText) {
                if (!keyThrottle.shouldAccept(keyCode)) {
                    return@setOnKeyListener true
                }
            }

            if (keyCode == KeyEvent.KEYCODE_ESCAPE && event.action == KeyEvent.ACTION_DOWN) {
                dismissAllowingStateLoss()
                true
            } else {
                false
            }
        }

        adapter = GlobalSearchAdapter { hit ->
            val activityFm = activity?.supportFragmentManager ?: return@GlobalSearchAdapter
            hideKeyboard()
            dismissAllowingStateLoss()
            openSearchResult(activityFm, hit)
        }
        binding.rvResults.layoutManager = LinearLayoutManager(requireContext())
        binding.rvResults.adapter = adapter
        binding.rvResults.itemAnimator = null

        binding.rootScrim.setOnClickListener {
            hideKeyboard()
            dismissAllowingStateLoss()
        }
        binding.cardGlobalSearch.outlineProvider = ViewOutlineProvider.BACKGROUND
        binding.cardGlobalSearch.clipToOutline = true
        binding.cardGlobalSearch.setOnClickListener { /* 消费卡片内部点击，防止误关 */ }
        binding.btnEsc.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playPillBounce(it)
            hideKeyboard()
            dismissAllowingStateLoss()
        }
        binding.btnClear.setOnClickListener {
            com.jmgo.jellylite.ui.common.UiAnimations.playSpinTick(it, degrees = 30f)
            binding.etSearch.setText("")
            binding.etSearch.requestFocus()
        }
        binding.etSearch.setTag(R.id.tag_liquid_glass_delegate, binding.layoutSearchInput)
        binding.layoutSearchInput.setOnClickListener {
            binding.etSearch.requestFocus()
        }
        binding.etSearch.setOnFocusChangeListener { _, hasFocus ->
            binding.layoutSearchInput.isSelected = hasFocus
            if (hasFocus) {
                binding.glassFocusGlide.glideTo(binding.layoutSearchInput)
            }
            val scale = if (hasFocus) 1.012f else 1.0f
            binding.layoutSearchInput.animate().cancel()
            binding.layoutSearchInput.animate()
                .scaleX(scale)
                .scaleY(scale)
                .setDuration(150L)
                .start()
        }
        com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
            binding.layoutSearchInput,
            style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.SEARCH_BOX
        )
        com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
            binding.btnClear,
            style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.ICON_BUTTON
        )
        com.jmgo.jellylite.ui.common.UiAnimations.attachInteractiveMotion(
            binding.btnEsc,
            style = com.jmgo.jellylite.ui.common.UiAnimations.MotionStyle.PILL
        )
        binding.glassFocusGlide.attachTo(binding.rootScrim, binding.cardGlobalSearch)
        com.jmgo.jellylite.ui.common.UiAnimations.slideFadeIn(
            binding.cardGlobalSearch,
            fromTranslationYDp = -12f,
            durationMs = 200L
        )

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val raw = s?.toString().orEmpty()
                binding.btnClear.visibility = if (raw.isEmpty()) View.GONE else View.VISIBLE
                viewModel.search(raw)
            }
        })

        binding.etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                if (adapter.currentList.isNotEmpty()) {
                    hideKeyboard()
                    binding.rvResults.post {
                        binding.rvResults.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                    }
                }
                true
            } else {
                false
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state -> render(state) }
            }
        }

        viewModel.loadSuggestions()

        binding.etSearch.post {
            binding.etSearch.requestFocus()
            if (!DeviceFormFactor.isTv(requireContext())) {
                val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(binding.etSearch, 0)
            }
        }
    }

    private fun applyCardSizing() {
        val metrics = resources.displayMetrics
        val cardWidth = minOf(metrics.widthPixels - dp(32), dp(560))
        binding.cardGlobalSearch.layoutParams = binding.cardGlobalSearch.layoutParams.apply {
            width = cardWidth
        }
    }

    private fun render(state: SearchUiState) {
        adapter.submitList(state.results)

        val metrics = resources.displayMetrics
        val maxDropdownHeight = minOf(dp(360), (metrics.heightPixels * 0.52f).toInt())
        val estimatedHeight = state.results.size * dp(66) + dp(16)
        binding.rvResults.layoutParams = binding.rvResults.layoutParams.apply {
            height = if (state.results.isNotEmpty() && estimatedHeight > maxDropdownHeight) {
                maxDropdownHeight
            } else {
                ViewGroup.LayoutParams.WRAP_CONTENT
            }
        }

        when {
            state.error != null -> {
                binding.rvResults.visibility = View.GONE
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.text = state.error
            }
            state.loading && state.results.isEmpty() -> {
                binding.rvResults.visibility = View.GONE
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.setText(R.string.search_loading)
            }
            state.results.isEmpty() -> {
                binding.rvResults.visibility = View.GONE
                binding.tvStatus.visibility = View.VISIBLE
                binding.tvStatus.setText(
                    if (state.query.isEmpty()) R.string.global_search_suggestions_empty
                    else R.string.search_no_results
                )
            }
            else -> {
                binding.tvStatus.visibility = View.GONE
                binding.rvResults.visibility = View.VISIBLE
            }
        }
    }

    private fun openSearchResult(fm: FragmentManager, result: SearchResultUi) {
        val type = result.item.type
        when {
            type.equals("Movie", true) || type.equals("Series", true) -> {
                Navigator.push(fm, DetailFragment.newInstance(result.item.id))
            }
            type.equals("Episode", true) -> {
                Navigator.push(
                    fm,
                    PlayerFragment.newInstance(
                        itemId = result.item.id,
                        resumeTicks = null,
                        preloadedItem = result.item
                    )
                )
            }
            type.equals("MusicAlbum", true) -> {
                Navigator.push(
                    fm,
                    MusicFragment.newInstance(
                        libraryId = "",
                        title = result.item.name.orEmpty(),
                        initialAlbumId = result.item.id
                    )
                )
            }
            type.equals("Audio", true) -> {
                val container = appContainer()
                container.appScope.launch {
                    container.musicPlayer.playQueue(listOf(result.item), 0)
                }
                Navigator.push(fm, MusicPlayerFragment())
            }
            type.equals("Person", true) -> {
                Navigator.push(
                    fm,
                    PersonFragment.newInstance(
                        personId = result.item.id,
                        name = result.item.name.orEmpty(),
                        role = result.item.type,
                        avatarUrl = result.poster.imageUrl
                    )
                )
            }
            else -> {
                Toast.makeText(
                    requireContext(),
                    R.string.home_feature_coming_soon,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun hideKeyboard() {
        val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.etSearch.windowToken, 0)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        _binding?.glassFocusGlide?.detach()
        _binding = null
        super.onDestroyView()
    }

    companion object {
        private const val TAG = "global_search_dialog"

        fun show(fragmentManager: FragmentManager) {
            if (fragmentManager.isDestroyed || fragmentManager.isStateSaved) return
            if (fragmentManager.findFragmentByTag(TAG) != null) return
            GlobalSearchDialogFragment().show(fragmentManager, TAG)
        }
    }
}
