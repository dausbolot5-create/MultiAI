package com.musefid.app

import android.graphics.*
import android.graphics.drawable.Drawable
import android.webkit.WebView
import java.io.File
import kotlin.math.max

/** Foto yang memenuhi bidang tanpa gepeng, digelapkan supaya teks terbaca. */
class CropDrawable(private val bitmap: Bitmap, private val radius: Float) : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    override fun draw(canvas: Canvas) {
        val b = bounds
        val scale = max(b.width().toFloat() / bitmap.width, b.height().toFloat() / bitmap.height)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        val x = b.left + (b.width() - w) / 2
        val y = b.top + (b.height() - h) / 2
        canvas.save()
        canvas.clipRect(b)
        canvas.drawBitmap(bitmap, null, RectF(x, y, x + w, y + h), paint)
        canvas.drawColor(0x80000000.toInt())
        canvas.restore()
    }

    // Hanya sudut atas yang membulat
    override fun getOutline(outline: Outline) =
        outline.setRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom + radius.toInt(), radius)

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}
