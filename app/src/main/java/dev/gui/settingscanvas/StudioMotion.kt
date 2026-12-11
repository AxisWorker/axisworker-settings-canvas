package dev.gui.settingscanvas

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.ScrollView
import kotlin.math.abs

object StudioMotion {
    private val bounds = Rect()

    fun enter(views: List<View>, config: Bundle, reverse: Boolean) {
        val style = config.number("studioTransition")
        if (style == 0 || views.isEmpty() || !Motion.allowed(views.first().context, config)) return
        val direction = if (reverse) -1f else 1f
        views.forEachIndexed { index, view ->
            view.animate().cancel()
            view.cameraDistance = view.context.dp(1400).toFloat()
            view.translationX = direction * view.context.dp(if (style == 2) 42 else 16)
            view.translationY = view.context.dp(if (style == 3) 40 else 22).toFloat()
            view.rotationY = if (style == 2) 22f * direction else 0f
            val scale = if (style == 3) 0.87f else 0.94f
            view.scaleX = scale
            view.scaleY = scale
            view.alpha = 0.78f
            view.animate().translationX(0f).translationY(0f).rotationY(0f)
                .scaleX(1f).scaleY(1f).alpha(1f)
                .setStartDelay((index * 24L).coerceAtMost(120))
                .setDuration((config.number("motionDuration") + 110L).coerceAtMost(650))
                .setInterpolator(PathInterpolator(0.18f, 0.9f, 0.24f, if (style == 1) 1.08f else 1f))
                .start()
        }
    }

    fun scroll(scroll: ScrollView, heading: View?, artwork: View?, cards: List<View>, config: Bundle) {
        val style = config.number("studioScroll")
        val enabled = style != 0 && config.flag("scrollMotion") && Motion.allowed(scroll.context, config)
        val distance = scroll.context.dp(160).toFloat()
        val progress = if (enabled) (scroll.scrollY / distance).coerceIn(0f, 1f) else 0f
        heading?.let { it.alpha = 1f - progress * 0.8f }
        (artwork as? StudioArtwork)?.progress = progress * if (style == 2) 1f else 0.52f
        if (scroll.height <= 0 || !scroll.getGlobalVisibleRect(bounds)) return
        val edge = scroll.context.dp(90).toFloat()
        val viewportTop = bounds.top
        val viewportBottom = bounds.bottom
        val location = IntArray(2)
        for (card in cards) {
            card.getLocationOnScreen(location)
            val proximity = if (enabled) ((location[1] + card.height / 2f - (viewportBottom - edge)) / edge).coerceIn(0f, 1f) else 0f
            val visible = location[1] + card.height >= viewportTop && location[1] <= viewportBottom
            card.rotationX = if (visible && style == 2) -9f * proximity else 0f
        }
    }
}

class StudioArtwork(context: Context, private val page: String) : View(context) {
    private val colors = StudioColors(context)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val glyphs = when (page) {
        "Motion and playback" -> listOf("motion", "play", "next")
        "Icons and typography" -> listOf("wifi", "text", "bluetooth")
        "Colors" -> listOf("palette", "sliders", "image")
        "Search and avatar" -> listOf("search", "avatar", "sliders")
        "Banner and image quality" -> listOf("image", "play", "home")
        "Presets", "Saved presets" -> listOf("sliders", "backup", "grid")
        else -> listOf("home", "grid", "sliders")
    }.map { studioIcon(context, it, colors.text) }

    var progress = 0f
        set(value) {
            if (abs(field - value) < 0.003f) return
            field = value
            invalidate()
        }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onDraw(canvas: Canvas) {
        val radius = height * 0.24f
        val spacing = minOf(width / 3.5f, radius * 2.65f)
        val center = width / 2f
        val cardY = height / 2f
        paint.color = colors.surface
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(rect, context.dp(26).toFloat(), context.dp(26).toFloat(), paint)
        glyphs.forEachIndexed { i, icon ->
            val side = i - 1
            val x = center + side * spacing * (1f - progress * 0.24f)
            val y = cardY + abs(side) * radius * 0.22f * (1f - progress)
            val r = radius * (1f - progress * 0.16f)
            canvas.save()
            canvas.rotate(side * 13f * (1f - progress), x, y)
            paint.color = colors.raised
            rect.set(x - r, y - r, x + r, y + r)
            canvas.drawRoundRect(rect, r * 0.58f, r * 0.58f, paint)
            val size = r * 0.48f
            icon.setBounds((x - size).toInt(), (y - size).toInt(), (x + size).toInt(), (y + size).toInt())
            icon.draw(canvas)
            canvas.restore()
        }
    }
}
