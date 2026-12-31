package com.jmgo.jellylite.ui.common

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.jmgo.jellylite.R
import com.jmgo.jellylite.databinding.DialogGlassSheetBinding

/**
 * 全应用统一半透明雾面玻璃弹窗工具，替代系统原生黑底 AlertDialog，兼顾 TV 遥控器焦点与触屏操作。
 */
object GlassDialogs {

    fun showList(
        context: Context,
        @StringRes titleRes: Int,
        items: List<String>,
        selectedIndex: Int = -1,
        onSelect: (Int) -> Unit
    ): Dialog = showList(
        context = context,
        title = context.getString(titleRes),
        items = items,
        selectedIndex = selectedIndex,
        onSelect = onSelect
    )

    fun showList(
        context: Context,
        title: String,
        items: List<String>,
        selectedIndex: Int = -1,
        onSelect: (Int) -> Unit
    ): Dialog {
        val binding = DialogGlassSheetBinding.inflate(LayoutInflater.from(context))
        val dialog = createBaseDialog(context, binding, title, cancelable = true)

        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        var focusTarget: View? = null
        items.forEachIndexed { idx, label ->
            val isSelected = idx == selectedIndex
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_player_option_item)
                setPadding(dp(14), dp(11), dp(14), dp(11))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(8)
                }
                this.isSelected = isSelected
                isClickable = true
                isFocusable = true
                UiAnimations.attachInteractiveMotion(this, style = UiAnimations.MotionStyle.ROW)
                setOnClickListener {
                    UiAnimations.playPillBounce(this)
                    dialog.dismiss()
                    onSelect(idx)
                }
            }
            val tv = TextView(context).apply {
                text = label
                textSize = 14f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                isDuplicateParentStateEnabled = true
                setTextColor(ContextCompat.getColorStateList(context, R.color.selector_player_pill_text))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(tv)
            if (isSelected) {
                val check = ImageView(context).apply {
                    isDuplicateParentStateEnabled = true
                    setImageResource(R.drawable.ic_player_check)
                    ImageViewCompat.setImageTintList(
                        this,
                        ContextCompat.getColorStateList(context, R.color.selector_player_check_tint)
                    )
                    layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                        marginStart = dp(8)
                    }
                }
                row.addView(check)
                focusTarget = row
            } else if (focusTarget == null) {
                focusTarget = row
            }
            binding.containerDialogBody.addView(row)
        }

        limitBodyHeight(context, binding)
        dialog.show()
        applyWindowWidth(context, dialog)
        focusTarget?.let { target ->
            target.requestFocus()
            binding.glassFocusGlide.post {
                binding.glassFocusGlide.glideTo(target, animate = false)
            }
        }
        return dialog
    }

    fun showMessage(
        context: Context,
        title: String,
        message: String,
        @StringRes positiveTextRes: Int,
        onPositive: () -> Unit,
        @StringRes neutralTextRes: Int? = null,
        onNeutral: (() -> Unit)? = null,
        @StringRes negativeTextRes: Int? = null,
        onNegative: (() -> Unit)? = null,
        focusNegativeByDefault: Boolean = false
    ): Dialog {
        val binding = DialogGlassSheetBinding.inflate(LayoutInflater.from(context))
        val dialog = createBaseDialog(context, binding, title, cancelable = true)

        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val msgView = TextView(context).apply {
            text = message
            textSize = 14f
            setLineSpacing(dp(4).toFloat(), 1f)
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
        }
        binding.containerDialogBody.addView(msgView)

        binding.layoutDialogActions.visibility = View.VISIBLE
        var negativeBtn: TextView? = null
        if (negativeTextRes != null) {
            negativeBtn = buildActionPill(context, context.getString(negativeTextRes), primary = false) {
                dialog.dismiss()
                onNegative?.invoke()
            }
            binding.layoutDialogActions.addView(negativeBtn)
        }
        if (neutralTextRes != null) {
            binding.layoutDialogActions.addView(
                buildActionPill(context, context.getString(neutralTextRes), primary = false) {
                    dialog.dismiss()
                    onNeutral?.invoke()
                }
            )
        }
        val primaryBtn = buildActionPill(context, context.getString(positiveTextRes), primary = true) {
            dialog.dismiss()
            onPositive()
        }
        binding.layoutDialogActions.addView(primaryBtn)

        limitBodyHeight(context, binding)
        dialog.show()
        applyWindowWidth(context, dialog)
        val defaultBtn = if (focusNegativeByDefault && negativeBtn != null) negativeBtn else primaryBtn
        defaultBtn.requestFocus()
        binding.glassFocusGlide.post {
            binding.glassFocusGlide.glideTo(defaultBtn, animate = false)
        }
        return dialog
    }

    fun showCustomView(
        context: Context,
        @StringRes titleRes: Int,
        contentView: View,
        @StringRes negativeTextRes: Int,
        cancelable: Boolean = true,
        onCancel: () -> Unit
    ): Dialog {
        val binding = DialogGlassSheetBinding.inflate(LayoutInflater.from(context))
        val dialog = createBaseDialog(context, binding, context.getString(titleRes), cancelable = cancelable)
        binding.btnDialogClose.setOnClickListener {
            dialog.cancel()
        }
        binding.containerDialogBody.addView(contentView)

        binding.layoutDialogActions.visibility = View.VISIBLE
        val cancelBtn = buildActionPill(context, context.getString(negativeTextRes), primary = false) {
            dialog.cancel()
        }
        binding.layoutDialogActions.addView(cancelBtn)
        dialog.setOnCancelListener { onCancel() }

        dialog.show()
        applyWindowWidth(context, dialog)
        cancelBtn.requestFocus()
        binding.glassFocusGlide.post {
            binding.glassFocusGlide.glideTo(cancelBtn, animate = false)
        }
        return dialog
    }

    private fun createBaseDialog(
        context: Context,
        binding: DialogGlassSheetBinding,
        title: String,
        cancelable: Boolean
    ): Dialog {
        binding.tvDialogTitle.text = title
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(binding.root)
        dialog.setCancelable(cancelable)
        dialog.setCanceledOnTouchOutside(cancelable)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.55f)
        }
        UiAnimations.attachInteractiveMotion(
            binding.btnDialogClose,
            style = UiAnimations.MotionStyle.ICON_BUTTON
        )
        binding.btnDialogClose.setOnClickListener { dialog.dismiss() }
        binding.glassFocusGlide.attachTo(binding.root, binding.cardDialogSheet)
        return dialog
    }

    private fun buildActionPill(
        context: Context,
        label: String,
        primary: Boolean,
        onClick: () -> Unit
    ): TextView {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()
        return TextView(context).apply {
            text = label
            textSize = 13f
            if (primary) {
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
            setTextColor(
                ContextCompat.getColor(
                    context,
                    if (primary) R.color.on_accent else R.color.text_primary
                )
            )
            setBackgroundResource(
                if (primary) R.drawable.bg_btn_primary_pill else R.drawable.bg_btn_outlined
            )
            setPadding(dp(16), dp(9), dp(16), dp(9))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(8)
            }
            UiAnimations.attachInteractiveMotion(this, style = UiAnimations.MotionStyle.BUTTON)
            setOnClickListener {
                UiAnimations.playPillBounce(this)
                onClick()
            }
        }
    }

    private fun limitBodyHeight(context: Context, binding: DialogGlassSheetBinding) {
        val maxBodyPx = (context.resources.displayMetrics.heightPixels * 0.56f).toInt()
        binding.scrollDialogBody.viewTreeObserver.addOnGlobalLayoutListener {
            val h = binding.scrollDialogBody.height
            if (h > maxBodyPx && binding.scrollDialogBody.layoutParams.height != maxBodyPx) {
                binding.scrollDialogBody.layoutParams = binding.scrollDialogBody.layoutParams.apply {
                    height = maxBodyPx
                }
            }
        }
    }

    private fun applyWindowWidth(context: Context, dialog: Dialog) {
        val dm = context.resources.displayMetrics
        val targetWidth = ((dm.widthPixels * 0.86f).toInt()).coerceAtMost((420 * dm.density).toInt())
        dialog.window?.setLayout(targetWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
}
