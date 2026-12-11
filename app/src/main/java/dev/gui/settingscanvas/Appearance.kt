package dev.gui.settingscanvas

import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View

fun Context.dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
fun Bundle.number(key: String) = getInt(key, Config.numbers[key]?.default ?: 0)
fun Bundle.flag(key: String) = getBoolean(key, Config.flags[key] ?: false)
fun Bundle.value(key: String) = getString(key, Config.strings[key] ?: "").orEmpty()
fun Bundle.font(c: Context): Typeface {
    if (number("font") == 4) StudioFonts.get(c, getLong("fontVersion"))?.let { return it }
    return Typeface.create(when (number("font")) {
    1 -> "sans-serif-rounded"
    2 -> "sans-serif-medium"
    3 -> "sans-serif-condensed"
    else -> "sans-serif"
}, Typeface.NORMAL)
}

class Palette(private val c: Context, private val b: Bundle) {
    private val light = when (b.number("paletteSchedule")) {
        1 -> {
            val hour = java.time.LocalTime.now().hour
            val a = b.number("paletteStart")
            val z = b.number("paletteEnd")
            val dark = if (a == z) false else if (a < z) hour in a until z else hour >= a || hour < z
            !dark
        }
        2 -> VisualExtras.sunlight(b.value("sunsetCity")) ?: (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_YES)
        else -> b.flag("followSystem") && c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_YES
    }
    private fun color(key: String, fallback: Int): Int {
        val value = runCatching { Color.parseColor(b.value(key)) }.getOrDefault(fallback)
        if (!b.flag("grayscale")) return value
        val channel = ((Color.red(value) * 299 + Color.green(value) * 587 + Color.blue(value) * 114) / 1000)
        return Color.argb(Color.alpha(value), channel, channel, channel)
    }
    private fun system(attr: Int, fallback: Int): Int {
        val v = android.util.TypedValue()
        return if (c.theme.resolveAttribute(attr, v, true)) runCatching { if (v.resourceId != 0) c.getColor(v.resourceId) else v.data }.getOrDefault(fallback) else fallback
    }
    private val contrast = b.flag("highContrast")
    val page = if (contrast) Color.BLACK else if (!b.flag("useCustomColors")) system(android.R.attr.colorBackground, Color.BLACK) else if (light) 0xFFF5F5FA.toInt() else color("pageColor", Color.BLACK)
    val card = if (contrast) 0xFF111111.toInt() else if (!b.flag("useCustomColors")) system(android.R.attr.colorBackgroundFloating, 0xFF202024.toInt()) else if (light) Color.WHITE else color("cardColor", 0xFF171717.toInt())
    val title = if (contrast) Color.WHITE else if (!b.flag("useCustomColors")) system(android.R.attr.textColorPrimary, Color.WHITE) else if (light) 0xFF181823.toInt() else color("titleColor", Color.WHITE)
    val summary = if (contrast) 0xFFE0E0E0.toInt() else if (!b.flag("useCustomColors")) system(android.R.attr.textColorSecondary, Color.LTGRAY) else if (light) 0xFF61616D.toInt() else color("summaryColor", Color.LTGRAY)
    val search = if (contrast) Color.BLACK else if (light) Color.WHITE else color("searchColor", page)
    val accent = if (b.flag("useCustomColors")) color("accentColor", 0xFF377DFF.toInt()) else system(android.R.attr.colorAccent, 0xFF377DFF.toInt())
    val border = color("borderColor", 0xFFDCE2FF.toInt())
    val bannerText = if (contrast) Color.WHITE else color("bannerTextColor", Color.WHITE)
    val outline = if (light) 0x44585868 else 0x55888898
}

fun shape(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = Color.TRANSPARENT) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radius
    if (stroke > 0) setStroke(stroke, strokeColor)
}

fun View.touchBackground(drawable: Drawable) {
    background = RippleDrawable(ColorStateList.valueOf(0x33888888), drawable, null)
}

class Waves(private val accent: Int, private val waveTint: Int = 0xFF4DCEFF.toInt(), private val waveOpacity: Int = 14, private val start: Int = 0xFF082660.toInt(), private val end: Int = 0xFF052354.toInt()) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        paint.shader = LinearGradient(0f, 0f, w, h, intArrayOf(start, accent, end), null, Shader.TileMode.CLAMP)
        canvas.drawRect(bounds, paint)
        paint.shader = null
        for (i in 0..5) {
            val y = h * (i * 0.24f - 0.2f)
            val path = Path().apply {
                moveTo(0f, y + h * 0.7f)
                cubicTo(w * 0.35f, y - h * 0.3f, w * 0.6f, y + h, w, y - h * 0.1f)
                lineTo(w, y + h * 0.16f)
                cubicTo(w * 0.6f, y + h * 1.25f, w * 0.35f, y, 0f, y + h)
                close()
            }
            paint.color = ((waveOpacity * 255 / 100) shl 24) or (if (i % 2 == 0) waveTint and 0xFFFFFF else 0x000040)
            canvas.drawPath(path, paint)
        }
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    override fun getOpacity() = PixelFormat.OPAQUE
}

class SearchGlyph(private val color: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.2f; strokeCap = Paint.Cap.ROUND; this.color = this@SearchGlyph.color }
    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
        canvas.drawCircle(10f, 10f, 6.5f, paint)
        canvas.drawLine(15f, 15f, 21f, 21f, paint)
        canvas.restore()
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
