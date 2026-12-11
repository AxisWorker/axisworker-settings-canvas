package dev.gui.settingscanvas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.view.View
import kotlin.math.roundToInt

internal object FrostedBackdrop {
    fun generate(source: Bitmap): Bitmap? = runCatching {
        val scale = minOf(1.0, 220.0 / maxOf(source.width, source.height))
        val w = (source.width * scale).roundToInt().coerceAtLeast(1)
        val h = (source.height * scale).roundToInt().coerceAtLeast(1)
        val low = Bitmap.createScaledBitmap(source, w, h, true)
        val data = IntArray(w * h)
        val tmp = IntArray(data.size)
        low.getPixels(data, 0, w, 0, 0, w, h)
        if (low !== source) low.recycle()

        fun pass(a: IntArray, b: IntArray, horizontal: Boolean) {
            val major = if (horizontal) w else h
            val minor = if (horizontal) h else w
            fun index(x: Int, y: Int) = if (horizontal) y * w + x else x * w + y
            val radius = 6
            val span = radius * 2 + 1
            for (y in 0 until minor) {
                var r = 0
                var g = 0
                var blue = 0
                fun move(x: Int, sign: Int) {
                    val v = a[index(x.coerceIn(0, major - 1), y)]
                    r += sign * Color.red(v)
                    g += sign * Color.green(v)
                    blue += sign * Color.blue(v)
                }
                for (k in -radius..radius) move(k, 1)
                for (x in 0 until major) {
                    b[index(x, y)] = Color.rgb(r / span, g / span, blue / span)
                    move(x - radius, -1)
                    move(x + radius + 1, 1)
                }
            }
        }
        pass(data, tmp, true)
        pass(tmp, data, false)
        Bitmap.createBitmap(data, w, h, Bitmap.Config.ARGB_8888)
    }.getOrNull()
}

internal class FrostedSurface(
    private val row: View,
    private val host: View,
    private val bitmap: Bitmap,
    private val tint: Int,
    private val fit: Int,
    private val geometry: GradientDrawable
) : DrawableWrapper(geometry) {
    private val item = IntArray(2)
    private val surface = IntArray(2)
    private val clip = Path()
    private val destination = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val corners = geometry.cornerRadii

    override fun draw(canvas: Canvas) {
        if (host.width <= 0 || host.height <= 0 || bounds.isEmpty) { super.draw(canvas); return }
        row.getLocationOnScreen(item)
        host.getLocationOnScreen(surface)
        val x = (surface[0] - item[0]).toFloat()
        val y = (surface[1] - item[1]).toFloat()
        val sx = host.width.toFloat() / bitmap.width
        val sy = host.height.toFloat() / bitmap.height
        val scale = if (fit == 1) minOf(sx, sy) else maxOf(sx, sy)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        val left = x + (host.width - w) / 2f
        val top = y + if (fit == 2) 0f else (host.height - h) / 2f
        destination.set(left, top, left + w, top + h)
        clip.rewind()
        val rectangle = RectF(bounds)
        if (corners != null) clip.addRoundRect(rectangle, corners, Path.Direction.CW)
        else clip.addRoundRect(rectangle, geometry.cornerRadius, geometry.cornerRadius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)
        paint.color = tint or Color.BLACK
        canvas.drawRect(bounds, paint)
        paint.alpha = 255
        canvas.drawBitmap(bitmap, null, destination, paint)
        paint.color = tint
        canvas.drawRect(bounds, paint)
        canvas.restore()
    }
}
