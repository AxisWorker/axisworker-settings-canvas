package dev.gui.settingscanvas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

class HomepageWallpaper(
    private val image: Bitmap,
    private val base: Int,
    private val dim: Int,
    private val fit: Int,
    private val filter: ColorFilter? = null,
    private val blur: android.graphics.RenderEffect? = null
) : Drawable() {
    private val destination = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var node: android.graphics.RenderNode? = null

    override fun draw(canvas: Canvas) {
        val x = bounds.width().toFloat() / image.width
        val y = bounds.height().toFloat() / image.height
        val scale = if (fit == 1) minOf(x, y) else maxOf(x, y)
        val width = image.width * scale
        val height = image.height * scale
        val left = bounds.exactCenterX() - width / 2f
        val top = if (fit == 2) bounds.top.toFloat() else bounds.exactCenterY() - height / 2f
        destination.set(left, top, left + width, top + height)
        canvas.save()
        canvas.clipRect(bounds)
        paint.color = base
        canvas.drawRect(bounds, paint)
        paint.alpha = 255
        paint.colorFilter = filter
        if (blur != null && canvas.isHardwareAccelerated && !bounds.isEmpty) {
            val layer = node ?: android.graphics.RenderNode("Canvas wallpaper").also { node = it }
            if (!layer.hasDisplayList()) {
                layer.setPosition(bounds.left, bounds.top, bounds.right, bounds.bottom)
                layer.setRenderEffect(blur)
                val recorder = layer.beginRecording()
                try {
                    recorder.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
                    recorder.drawBitmap(image, null, destination, paint)
                } finally { layer.endRecording() }
            }
            canvas.drawRenderNode(layer)
        } else canvas.drawBitmap(image, null, destination, paint)
        paint.colorFilter = null
        paint.color = (dim * 255 / 100) shl 24
        canvas.drawRect(bounds, paint)
        canvas.restore()
    }

    override fun onBoundsChange(bounds: android.graphics.Rect) { node?.discardDisplayList() }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(filter: ColorFilter?) {}
    override fun getOpacity() = PixelFormat.OPAQUE
}
