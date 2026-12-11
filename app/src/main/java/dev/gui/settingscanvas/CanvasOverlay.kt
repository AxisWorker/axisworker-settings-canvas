package dev.gui.settingscanvas

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup

internal class CanvasOverlay(private val root: View) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val position = IntArray(2)
    private val origin = IntArray(2)
    private var attached = false
    private var warm = 0
    private var debug = false
    private var label = ""
    private var gray = false
    private var active = false
    private var config = Bundle()

    fun update(b: Bundle) { config = b; refresh() }
    fun active(enabled: Boolean) { active = enabled; refresh() }

    private fun refresh() {
        val allowed = active && config.flag("master")
        warm = if (allowed) config.number("warmOverlay") else 0
        debug = allowed && config.flag("debugLayout")
        val grayscale = allowed && config.flag("grayscale")
        if (gray != grayscale) {
            gray = grayscale
            root.setRenderEffect(if (gray) android.graphics.RenderEffect.createColorFilterEffect(
                android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0f) })
            ) else null)
        }
        val needed = warm > 0 || debug
        if (needed != attached) {
            if (needed) root.overlay.add(this) else root.overlay.remove(this)
            attached = needed
        }
        updateBounds()
    }

    fun updateBounds() { if (attached) { setBounds(0, 0, root.width, root.height); invalidateSelf() } }

    fun touch(rawX: Float, rawY: Float) {
        if (!debug) return
        var inspected = 0
        fun find(view: View): View? {
            if (++inspected > 220 || !view.isShown) return null
            view.getLocationOnScreen(position)
            if (rawX < position[0] || rawY < position[1] || rawX >= position[0] + view.width || rawY >= position[1] + view.height) return null
            if (view is ViewGroup) for (index in view.childCount - 1 downTo 0) find(view.getChildAt(index))?.let { return it }
            return view
        }
        val view = find(root) ?: return
        val id = runCatching { view.resources.getResourceEntryName(view.id) }.getOrDefault("no ID")
        label = "${view.javaClass.simpleName} · $id"
        updateBounds()
    }

    override fun draw(canvas: Canvas) {
        if (warm > 0) {
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(warm * 2, 255, 122, 34)
            canvas.drawRect(bounds, paint)
        }
        if (!debug) return
        var inspected = 0
        root.getLocationOnScreen(origin)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = root.resources.displayMetrics.density
        paint.color = 0x9A50E3C2.toInt()
        fun trace(view: View) {
            if (++inspected > 90 || !view.isShown) return
            view.getLocationOnScreen(position)
            val x = (position[0] - origin[0]).toFloat()
            val y = (position[1] - origin[1]).toFloat()
            canvas.drawRect(x, y, x + view.width, y + view.height, paint)
            if (view is ViewGroup) for (index in 0 until view.childCount) trace(view.getChildAt(index))
        }
        trace(root)
        if (label.isNotEmpty()) {
            paint.style = Paint.Style.FILL
            paint.textSize = root.resources.displayMetrics.scaledDensity * 13
            val top = bounds.bottom - root.dp(50)
            paint.color = 0xEE000000.toInt()
            canvas.drawRect(0f, top.toFloat(), bounds.right.toFloat(), (top + root.context.dp(28)).toFloat(), paint)
            paint.color = Color.WHITE
            canvas.drawText(label.take(90), root.context.dp(8).toFloat(), (top + root.context.dp(19)).toFloat(), paint)
        }
    }

    private fun View.dp(n: Int) = context.dp(n)
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
