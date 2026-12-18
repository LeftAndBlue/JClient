package com.jmgo.jellylite.ui.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import com.jmgo.jellylite.player.trickplay.TrickplayFrame

/**
 * 进度条上方 Trickplay 拼图单帧预览视图（DESIGN §3.2-H & §5）。
 * 从拼图 Bitmap 中按 srcRect 裁剪单帧绘制，避免二次生成 Bitmap 产生内存抖动。
 */
class TrickplayPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var currentBitmap: Bitmap? = null
    private var srcRect: Rect? = null
    private val dstRect = Rect()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    fun show(bitmap: Bitmap, frame: TrickplayFrame) {
        if (bitmap.isRecycled) return
        currentBitmap = bitmap
        srcRect = Rect(
            frame.cropX,
            frame.cropY,
            frame.cropX + frame.width,
            frame.cropY + frame.height
        )
        visibility = VISIBLE
        invalidate()
    }

    fun hide() {
        visibility = GONE
        currentBitmap = null
        srcRect = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = currentBitmap ?: return
        val src = srcRect ?: return
        if (bmp.isRecycled || width <= 0 || height <= 0) return

        dstRect.set(0, 0, width, height)
        canvas.drawBitmap(bmp, src, dstRect, paint)
    }
}
