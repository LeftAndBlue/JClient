package com.jmgo.jellylite.ui.player

import android.content.Context
import android.graphics.Bitmap
import android.util.AttributeSet
import android.view.View
import com.jmgo.jellylite.player.trickplay.TrickplayFrame

/**
 * 进度条上方 Trickplay 拼图单帧预览视图（DESIGN §3.2-H & §5）。
 * 构造函数保持空载，避免布局 inflate 时触发 TODO。
 */
class TrickplayPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    fun show(bitmap: Bitmap, frame: TrickplayFrame) {
        TODO("M1: 在 onDraw 中裁剪 bitmap 的 [cropX, cropY, width, height] 区域并显示视图 (DESIGN §3.2-H)")
    }

    fun hide() {
        TODO("M1: 隐藏预览视图并清理当前帧引用 (DESIGN §5)")
    }
}
