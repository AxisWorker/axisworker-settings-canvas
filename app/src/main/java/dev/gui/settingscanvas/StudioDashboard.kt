package dev.gui.settingscanvas

import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.*
import android.text.Editable
import android.text.TextWatcher
import com.google.android.material.button.MaterialButton

class StudioColors(c: Context) {
    val dark = c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val background = if (dark) 0xFF111113.toInt() else 0xFFF4F4F8.toInt()
    val surface = if (dark) 0xFF252529.toInt() else Color.WHITE
    val raised = if (dark) 0xFF323238.toInt() else 0xFFE9E9F1.toInt()
    val text = if (dark) 0xFFF1F0F8.toInt() else 0xFF19191F.toInt()
    val secondary = if (dark) 0xFFB9B7C4.toInt() else 0xFF686672.toInt()
}

class StudioGlyph(private val kind: String, private val ink: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; style = Paint.Style.STROKE; strokeWidth = 1.8f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    override fun draw(canvas: Canvas) {
        canvas.save(); canvas.translate(bounds.left.toFloat(), bounds.top.toFloat()); canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
        when (kind) {
            "home" -> { val p = Path().apply { moveTo(3f, 11f); lineTo(12f, 3f); lineTo(21f, 11f); moveTo(6f, 10f); lineTo(6f, 21f); lineTo(18f, 21f); lineTo(18f, 10f); moveTo(10f, 21f); lineTo(10f, 15f); lineTo(14f, 15f); lineTo(14f, 21f) }; canvas.drawPath(p, paint) }
            "image" -> { canvas.drawRoundRect(3f, 4f, 21f, 20f, 3f, 3f, paint); canvas.drawCircle(8f, 9f, 1.4f, paint); val p = Path().apply { moveTo(4f, 18f); lineTo(10f, 12f); lineTo(14f, 16f); lineTo(17f, 12f); lineTo(21f, 17f) }; canvas.drawPath(p, paint) }
            "palette" -> { canvas.drawCircle(12f, 12f, 9f, paint); paint.style = Paint.Style.FILL; listOf(8f to 8f, 15f to 7f, 18f to 13f, 9f to 17f).forEach { canvas.drawCircle(it.first, it.second, 1.6f, paint) }; paint.style = Paint.Style.STROKE }
            "motion" -> { canvas.drawLine(3f, 7f, 11f, 7f, paint); canvas.drawLine(2f, 12f, 9f, 12f, paint); canvas.drawLine(4f, 17f, 12f, 17f, paint); val p = Path().apply { moveTo(14f, 5f); lineTo(21f, 12f); lineTo(14f, 19f) }; canvas.drawPath(p, paint) }
            "text" -> { canvas.drawLine(4f, 5f, 20f, 5f, paint); canvas.drawLine(12f, 5f, 12f, 20f, paint); canvas.drawLine(8f, 20f, 16f, 20f, paint) }
            "backup" -> { canvas.drawArc(4f, 4f, 20f, 20f, -120f, 290f, false, paint); canvas.drawLine(4f, 4f, 4f, 10f, paint); canvas.drawLine(4f, 10f, 10f, 10f, paint); canvas.drawLine(12f, 9f, 12f, 14f, paint); canvas.drawLine(12f, 14f, 16f, 14f, paint) }
            "sliders" -> { for (i in 0..2) { val x = 6f + i * 6f; canvas.drawLine(x, 3f, x, 21f, paint); canvas.drawCircle(x, if (i % 2 == 0) 9f else 15f, 2f, paint) } }
            "avatar" -> { canvas.drawCircle(12f, 8f, 4f, paint); canvas.drawArc(4f, 13f, 20f, 25f, 190f, 160f, false, paint) }
            "info" -> { canvas.drawCircle(12f, 12f, 9f, paint); canvas.drawPoint(12f, 7f, paint); canvas.drawLine(12f, 11f, 12f, 17f, paint) }
            else -> { for (x in listOf(4f, 14f)) for (y in listOf(4f, 14f)) canvas.drawRoundRect(x, y, x + 6f, y + 6f, 1.8f, 1.8f, paint) }
        }
        canvas.restore()
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

class DeviceSketch(c: Context) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val left = w * 0.08f; val right = w * 0.92f
        paint.color = 0xFF777A8A.toInt(); canvas.drawRoundRect(left, 0f, right, h, 25f, 25f, paint)
        paint.color = 0xFF17191F.toInt(); canvas.drawRoundRect(left + 3f, 3f, right - 3f, h - 3f, 22f, 22f, paint)
        paint.color = 0xFFCECEED.toInt(); canvas.drawRoundRect(left + w * 0.1f, h * 0.17f, right - w * 0.1f, h * 0.22f, 5f, 5f, paint)
        paint.color = 0xFF9898AD.toInt(); canvas.drawRoundRect(left + w * 0.1f, h * 0.27f, right - w * 0.25f, h * 0.3f, 5f, 5f, paint)
        paint.shader = LinearGradient(left, h * 0.38f, right, h * 0.55f, 0xFF7E82D4.toInt(), 0xFF8DBDE0.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(left + w * 0.07f, h * 0.37f, right - w * 0.07f, h * 0.55f, 12f, 12f, paint); paint.shader = null
        repeat(3) { i ->
            val y = h * (0.61f + i * 0.1f)
            paint.color = 0xFF373A46.toInt(); canvas.drawRoundRect(left + w * 0.07f, y, right - w * 0.07f, y + h * 0.08f, 9f, 9f, paint)
            paint.color = intArrayOf(0xFFFF4775.toInt(), 0xFF00B89B.toInt(), 0xFFFFA91C.toInt())[i]
            canvas.drawCircle(left + w * 0.17f, y + h * 0.04f, h * 0.022f, paint)
            paint.color = 0xFFC4C5D2.toInt(); canvas.drawRoundRect(left + w * 0.28f, y + h * 0.027f, right - w * 0.17f, y + h * 0.045f, 3f, 3f, paint)
        }
        paint.color = 0xFF4B4F61.toInt(); canvas.drawCircle(w / 2, h * 0.06f, h * 0.016f, paint)
    }
}

class StudioDashboard(private val c: Context, private val open: (String) -> Unit, private val restart: (View) -> Unit) {
    private val colors = StudioColors(c)
    val animated = mutableListOf<View>()
    private fun label(value: String, size: Int, ink: Int) = TextView(c).apply { text = value; textSize = size.toFloat(); setTextColor(ink); includeFontPadding = false }
    fun render(parent: LinearLayout) {
        val hero = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(c.dp(22), c.dp(22), c.dp(18), c.dp(22)); background = shape(colors.surface, c.dp(32).toFloat()) }
        val info = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        info.addView(label("Settings", 30, colors.text))
        info.addView(label("${Build.MODEL}\nAndroid ${Build.VERSION.RELEASE}", 14, colors.secondary).apply { setPadding(0, c.dp(8), 0, c.dp(14)) })
        info.addView(MaterialButton(c).apply {
            text = "Restart Settings"; isAllCaps = false; cornerRadius = c.dp(24)
            backgroundTintList = android.content.res.ColorStateList.valueOf(colors.raised)
            setTextColor(colors.text); setOnClickListener { restart(this) }
        })
        hero.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        hero.addView(DeviceSketch(c).apply { contentDescription = "Settings layout illustration" }, LinearLayout.LayoutParams(c.dp(96), c.dp(174)))
        parent.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = c.dp(16) }); animated.add(hero)
        val search = EditText(c).apply {
            hint = "Search customization"; textSize = 17f; setSingleLine(); setTextColor(colors.text); setHintTextColor(colors.secondary)
            background = shape(colors.surface, c.dp(30).toFloat()); setPadding(c.dp(22), 0, c.dp(18), 0)
            val icon = SearchGlyph(colors.secondary).apply { setBounds(0, 0, c.dp(22), c.dp(22)) }
            setCompoundDrawablesRelative(icon, null, null, null); compoundDrawablePadding = c.dp(14)
        }
        parent.addView(search, LinearLayout.LayoutParams(-1, c.dp(60)).apply { bottomMargin = c.dp(18) })
        data class Tile(val view: View, val keywords: String)
        val tiles = mutableListOf<Tile>()
        val rows = mutableListOf<LinearLayout>()
        fun tile(title: String, detail: String, target: String, icon: String, large: Boolean, tone: Int = colors.surface, ink: Int = colors.text): LinearLayout {
            val card = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM
                setPadding(c.dp(20), c.dp(18), c.dp(20), c.dp(20)); touchBackground(shape(tone, c.dp(30).toFloat()))
                contentDescription = "$title. $detail"; isFocusable = true
                setOnClickListener { open(target) }
                setOnTouchListener { v, e -> Motion.press(v, e, Config.snapshot(c)); false }
            }
            val badge = FrameLayout(c).apply { background = shape(if (tone == colors.surface) colors.raised else 0x55FFFFFF, c.dp(20).toFloat()) }
            badge.addView(ImageView(c).apply { setImageDrawable(StudioGlyph(icon, ink)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, FrameLayout.LayoutParams(c.dp(25), c.dp(25), Gravity.CENTER))
            card.addView(badge, LinearLayout.LayoutParams(c.dp(46), c.dp(46)).apply { bottomMargin = c.dp(if (large) 28 else 12) })
            card.addView(label(title, if (large) 25 else 19, ink))
            card.addView(label(detail, 13, if (tone == colors.surface) colors.secondary else 0xCC20212B.toInt()).apply { setPadding(0, c.dp(7), 0, 0) })
            tiles.add(Tile(card, "$title $detail $target".lowercase()))
            animated.add(card)
            return card
        }
        val home = tile("Homepage", "Greeting, subtitle, search and your device banner", "Homepage and greeting", "home", true, 0xFFD9DCF2.toInt(), 0xFF141520.toInt())
        parent.addView(home, LinearLayout.LayoutParams(-1, c.dp(196)).apply { bottomMargin = c.dp(12) })
        fun pair(first: View, second: View) {
            val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
            row.addView(first, LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = c.dp(6) })
            row.addView(second, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = c.dp(6) })
            parent.addView(row, LinearLayout.LayoutParams(-1, c.dp(184)).apply { bottomMargin = c.dp(12) }); rows.add(row)
        }
        pair(tile("Icons & type", "Shapes, sizing and fonts", "Icons and typography", "text", false, 0xFFBFC8D9.toInt(), 0xFF171B25.toInt()), tile("Banner & GIF", "Original images and animation", "Banner and image quality", "image", false))
        pair(tile("Presets", "iOS 26, HyperOS and more", "Presets", "grid", false), tile("Colors", "Visual picker and palettes", "Colors", "palette", false))
        pair(tile("Cards", "Groups, spacing and glass", "Cards and layout", "grid", false), tile("Motion", "Scrolling, presses and pages", "Motion and playback", "motion", false))
        pair(tile("Search & avatar", "Personal photo and search", "Search and avatar", "avatar", false), tile("Live preview", "Check your layout", "Live preview", "home", false))
        pair(tile("Category names", "Custom homepage labels", "Rename categories", "sliders", false), tile("Backup", "Save, import and export presets", "Saved presets", "backup", false))
        pair(tile("Advanced", "Module and display options", "Advanced", "sliders", false), tile("About", "Version and compatibility", "About", "info", false))
        val empty = label("No matching category", 16, colors.secondary).apply { visibility = View.GONE; setPadding(0, c.dp(16), 0, 0) }
        parent.addView(empty)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun afterTextChanged(s: Editable?) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s.toString().trim().lowercase()
                tiles.forEach { it.view.visibility = if (query.isEmpty() || it.keywords.contains(query)) View.VISIBLE else View.GONE }
                rows.forEach { row -> row.visibility = if ((0 until row.childCount).any { row.getChildAt(it).visibility == View.VISIBLE }) View.VISIBLE else View.GONE }
                empty.visibility = if (tiles.none { it.view.visibility == View.VISIBLE }) View.VISIBLE else View.GONE
            }
        })
    }
}

class PresetSketch(c: Context, private val name: String) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(canvas: Canvas) {
        val bg = when (name) { "Ocean" -> 0xFF06131F.toInt(); "iOS 26" -> 0xFF0E1018.toInt(); "AMOLED Violet" -> 0xFF100B19.toInt(); else -> 0xFF111114.toInt() }
        val accent = when (name) { "AMOLED Violet" -> 0xFFA477FF.toInt(); "Ocean" -> 0xFF31B6FF.toInt(); "Nothing" -> 0xFFFF3131.toInt(); "One UI" -> 0xFF829BFF.toInt(); else -> 0xFF5699FF.toInt() }
        val w = width.toFloat(); val h = height.toFloat()
        paint.color = bg; canvas.drawRoundRect(0f, 0f, w, h, 20f, 20f, paint)
        paint.color = 0xFFE7E6F4.toInt(); canvas.drawRoundRect(w * 0.05f, h * 0.12f, w * 0.38f, h * 0.18f, 5f, 5f, paint)
        paint.shader = LinearGradient(0f, 0f, w, h, accent, 0xFF373749.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(w * 0.05f, h * 0.28f, w * 0.95f, h * 0.48f, if (name == "Nothing") 6f else 16f, 16f, paint); paint.shader = null
        for (i in 0..1) {
            val y = h * (0.59f + i * 0.17f)
            paint.color = if (name == "iOS 26") 0xFF343846.toInt() else 0xFF27272F.toInt()
            canvas.drawRoundRect(w * 0.05f, y, w * 0.95f, y + h * 0.14f, 12f, 12f, paint)
            paint.color = if (name == "Nothing") Color.WHITE else if (i == 0) accent else 0xFF00B99A.toInt()
            canvas.drawCircle(w * 0.1f, y + h * 0.07f, h * 0.04f, paint)
            paint.color = 0xFFCAC9D7.toInt(); canvas.drawRoundRect(w * 0.15f, y + h * 0.04f, w * 0.55f, y + h * 0.065f, 4f, 4f, paint)
        }
    }
}
