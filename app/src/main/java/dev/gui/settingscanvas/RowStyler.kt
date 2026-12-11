package dev.gui.settingscanvas

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import org.json.JSONObject
import java.util.WeakHashMap

class RowStyler {
    private data class Saved(
        val background: Drawable?, val foreground: Drawable?, val padding: IntArray,
        val minimumHeight: Int, val clip: Boolean, val width: Int?, val height: Int?,
        val margins: IntArray?, val textSize: Float?, val colors: ColorStateList?,
        val typeface: Typeface?, val visibility: Int, val tint: ColorStateList?,
        val image: Drawable?, val scaleType: ImageView.ScaleType?, val text: CharSequence?,
        val tracking: Float?, val spacing: Float?, val spacingMultiplier: Float?, val elevation: Float
    )
    private val original = WeakHashMap<View, Saved>()
    private val signatures = WeakHashMap<View, String>()
    private data class IconOrder(val view: View, val index: Int)
    private val iconOrders = WeakHashMap<View, IconOrder>()
    private val modifiedTitles = WeakHashMap<TextView, String>()
    private fun remember(v: View) {
        if (original.containsKey(v)) return
        val lp = v.layoutParams
        original[v] = Saved(v.background, v.foreground, intArrayOf(v.paddingLeft, v.paddingTop, v.paddingRight, v.paddingBottom), v.minimumHeight, v.clipToOutline, lp?.width, lp?.height,
            (lp as? ViewGroup.MarginLayoutParams)?.let { intArrayOf(it.leftMargin, it.topMargin, it.rightMargin, it.bottomMargin) },
            (v as? TextView)?.textSize, (v as? TextView)?.textColors, (v as? TextView)?.typeface, v.visibility,
            (v as? ImageView)?.imageTintList, (v as? ImageView)?.drawable?.constantState?.newDrawable()?.mutate() ?: (v as? ImageView)?.drawable,
            (v as? ImageView)?.scaleType, (v as? TextView)?.text, (v as? TextView)?.letterSpacing,
            (v as? TextView)?.lineSpacingExtra, (v as? TextView)?.lineSpacingMultiplier, v.elevation)
    }
    private fun restore(v: View, restoreText: Boolean) {
        iconOrders.remove(v)?.let { order ->
            val group = v as? ViewGroup
            if (group != null && order.view.parent === group && group.indexOfChild(order.view) != order.index) {
                val params = order.view.layoutParams
                group.removeView(order.view)
                group.addView(order.view, order.index.coerceAtMost(group.childCount), params)
            }
        }
        original.remove(v)?.let { s ->
            v.background = s.background; v.foreground = s.foreground; v.elevation = s.elevation
            v.setPadding(s.padding[0], s.padding[1], s.padding[2], s.padding[3])
            v.minimumHeight = s.minimumHeight; v.clipToOutline = s.clip; v.visibility = s.visibility
            v.layoutParams?.let { lp ->
                if (s.width != null) lp.width = s.width
                if (s.height != null) lp.height = s.height
                if (lp is ViewGroup.MarginLayoutParams && s.margins != null) lp.setMargins(s.margins[0], s.margins[1], s.margins[2], s.margins[3])
                v.layoutParams = lp
            }
            if (v is TextView) {
                if (s.textSize != null) v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, s.textSize)
                if (s.colors != null) v.setTextColor(s.colors)
                v.typeface = s.typeface
                s.tracking?.let { v.letterSpacing = it }
                if (s.spacing != null && s.spacingMultiplier != null) v.setLineSpacing(s.spacing, s.spacingMultiplier)
                if (restoreText && modifiedTitles[v] == v.text.toString()) v.text = s.text
                modifiedTitles.remove(v)
            }
            if (v is ImageView) { v.setImageDrawable(s.image); v.imageTintList = s.tint; if (s.scaleType != null) v.scaleType = s.scaleType }
        }
    }
    fun invalidate(row: View) { signatures.remove(row) }
    fun restoreRow(row: View, text: Boolean = true) {
        fun visit(v: View) { restore(v, text); if (v is ViewGroup) for (i in 0 until v.childCount) visit(v.getChildAt(i)) }
        visit(row)
        signatures.remove(row)
    }
    fun clear() {
        original.keys.toList().forEach { restore(it, true) }
        signatures.clear(); modifiedTitles.clear()
    }
    fun collapse(row: View) {
        if (signatures[row] == "empty") return
        restoreRow(row)
        remember(row)
        row.background = null
        row.foreground = null
        row.minimumHeight = 0
        row.setPadding(0, 0, 0, 0)
        row.layoutParams?.let { lp ->
            lp.height = 0
            if (lp is ViewGroup.MarginLayoutParams) lp.setMargins(0, 0, 0, 0)
            row.layoutParams = lp
        }
        row.visibility = View.GONE
        signatures[row] = "empty"
    }
    fun apply(row: View, key: String, first: Boolean, last: Boolean, b: Bundle, revision: Int, leading: Boolean = false, blurredWallpaper: android.graphics.Bitmap? = null, wallpaperHost: View? = null) {
        val signature = "$revision:$key:$first:$last:$leading"
        if (signatures[row] == signature) return
        if (signatures.containsKey(row)) restoreRow(row, false)
        val c = row.context
        val p = Palette(c, b)
        remember(row)
        val cardStyle = ItemRules.json(b, "categoryCards").optInt(key)
        if ((b.flag("cards") || cardStyle != 0) && cardStyle != 4 && cardStyle != 7) {
            val radius = c.dp(b.number("cardRadius")).toFloat()
            val inner = if (b.flag("groupCards")) c.dp(3).toFloat() else radius
            val top = if (!b.flag("groupCards") || first) radius else inner
            val bottom = if (!b.flag("groupCards") || last) radius else inner
            val bg = GradientDrawable().apply {
                if ((cardStyle in setOf(2, 8) || cardStyle == 0 && b.flag("glassCards")) && !b.flag("highContrast")) {
                    orientation = GradientDrawable.Orientation.TL_BR
                    val alpha = (b.number("cardOpacity") * 2.55f).toInt().coerceIn(0, 255)
                    val base = (p.card and 0x00FFFFFF) or (alpha shl 24)
                    val sheen = if (Color.red(p.card) > 160) 0xEAFFFFFF.toInt() else 0xCC343841.toInt()
                    colors = intArrayOf(sheen, base)
                } else {
                    val opacity = if (b.flag("ghostCards") && !b.flag("highContrast")) 36 else if (!b.flag("highContrast") && b.flag("wallpaperEnabled") && b.getLong("wallpaperVersion") > 0) b.number("wallpaperCardOpacity") else 100
                    setColor((p.card and 0x00FFFFFF) or ((opacity * 255 / 100) shl 24))
                }
                cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
                if (cardStyle == 3) { setColor(Color.TRANSPARENT); setStroke(c.dp(maxOf(1, b.number("cardBorder"))), p.outline) }
                else if (b.flag("focusOutline")) setStroke(c.dp(maxOf(2, b.number("cardBorder"))),
                    ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(p.accent, if (b.number("cardBorder") > 0) p.outline else Color.TRANSPARENT)))
                else if (b.number("cardBorder") > 0) setStroke(c.dp(b.number("cardBorder")), p.outline)
            }
            val fill: Drawable = if (cardStyle == 8 && b.flag("wallpaperEnabled") && blurredWallpaper != null && wallpaperHost != null && !b.flag("highContrast")) {
                val brightness = (p.card and 0xFFFFFF) or ((b.number("wallpaperCardOpacity").coerceIn(36, 87) * 255 / 100) shl 24)
                FrostedSurface(row, wallpaperHost, blurredWallpaper, brightness, b.number("wallpaperFit"), bg)
            } else if (cardStyle == 5) {
                bg.setStroke(c.dp(1), p.outline)
                val inset = c.dp(4)
                val layer = GradientDrawable().apply {
                    setColor(Color.TRANSPARENT)
                    cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
                        .map { (it - inset).coerceAtLeast(0f) }.toFloatArray()
                    setStroke(c.dp(1), p.outline)
                }
                android.graphics.drawable.LayerDrawable(arrayOf(bg, layer)).apply {
                    paddingMode = android.graphics.drawable.LayerDrawable.PADDING_MODE_STACK
                    setLayerInset(1, inset, inset, inset, inset)
                }
            } else bg
            row.background = RippleDrawable(ColorStateList.valueOf(if (b.flag("ghostCards")) (p.accent and 0xFFFFFF) or 0x55000000 else 0x33888888), fill, null)
            if (b.flag("dynamicShadow") || cardStyle == 6) {
                row.elevation = c.dp(5).toFloat()
                row.outlineSpotShadowColor = p.accent
            }
            row.clipToOutline = true
            row.foreground = null
        } else if (cardStyle == 4 || cardStyle == 7) {
            row.touchBackground(shape(Color.TRANSPARENT, 0f))
            if (cardStyle == 7) row.foreground = android.graphics.drawable.LayerDrawable(
                arrayOf(android.graphics.drawable.ColorDrawable(p.outline))
            ).apply { setLayerHeight(0, c.dp(1)); setLayerGravity(0, android.view.Gravity.BOTTOM or android.view.Gravity.FILL_HORIZONTAL) }
            row.clipToOutline = false
        }
        row.minimumHeight = c.dp(b.number("rowHeight"))
        row.setPadding(c.dp(b.number("rowPadding")), c.dp(10), c.dp(b.number("rowPadding")), c.dp(10))
        row.layoutParams?.let { lp ->
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            if (lp is ViewGroup.MarginLayoutParams) {
                lp.topMargin = c.dp(if (leading) 0 else if (first) b.number("groupGap") else b.number("rowGap"))
                lp.bottomMargin = 0
            }
            row.layoutParams = lp
        }
        val textId = c.resources.getIdentifier("text_frame", "id", "com.android.settings")
        if (textId != 0) row.findViewById<View>(textId)?.let { frame ->
            remember(frame)
            frame.setPadding(0, c.dp(2), 0, c.dp(2))
        }
        (row.findViewById<View>(android.R.id.title) as? TextView)?.let { title ->
            remember(title)
            title.textSize = VisualExtras.textScale(b, b.number("titleSize"))
            if (b.number("letterTracking") != 0) title.letterSpacing = b.number("letterTracking") / 100f
            if (b.number("lineSpacing") != 0) title.setLineSpacing(c.dp(b.number("lineSpacing")).toFloat(), 1f)
            title.typeface = Typeface.create(b.font(c), if (b.flag("boldTitles")) Typeface.BOLD else Typeface.NORMAL)
            title.setTextColor(p.title)
            val override = runCatching { JSONObject(b.value("rowTitles")).optString(key) }.getOrDefault("")
            val text = override.ifBlank { title.text.toString() }
            val changed = when (b.number("titleCase")) {
                1 -> text.uppercase(c.resources.configuration.locales[0])
                2 -> text.replaceFirstChar { it.titlecase(c.resources.configuration.locales[0]) }
                else -> text
            }
            if (override.isNotBlank() || changed != text) { title.text = changed; modifiedTitles[title] = changed }
        }
        (row.findViewById<View>(android.R.id.summary) as? TextView)?.let { summary ->
            remember(summary)
            summary.textSize = VisualExtras.textScale(b, b.number("summarySize"))
            if (b.number("letterTracking") != 0) summary.letterSpacing = b.number("letterTracking") / 100f
            if (b.number("lineSpacing") != 0) summary.setLineSpacing(c.dp(b.number("lineSpacing")).toFloat(), 1f)
            summary.typeface = b.font(c)
            summary.setTextColor(p.summary)
            if (b.flag("hideSummaries")) summary.visibility = View.GONE
        }
        (row.findViewById<View>(android.R.id.icon) as? ImageView)?.let { icon ->
            remember(icon)
            val custom = if (b.flag("customIconPack")) CategoryIcons.icon(c, key, b.getLong("iconsVersion")) else null
            val iconMode = b.number("iconPalette")
            if (custom != null || iconMode != 0 || b.flag("coloredIcons")) {
                val size = c.dp(b.number("iconSize"))
                val color = when (iconMode) {
                    1 -> p.title
                    2 -> p.accent
                    3 -> runCatching { Color.parseColor(b.value("iconBadgeColor")) }.getOrDefault(p.card)
                    else -> iconColor(key, p.accent)
                }
                val glyph = when (iconMode) {
                    1 -> p.page
                    3 -> runCatching { Color.parseColor(b.value("iconGlyphColor")) }.getOrDefault(p.title)
                    else -> if (b.flag("whiteIcons")) Color.WHITE else p.title
                }
                icon.setImageDrawable(custom ?: icon.drawable?.constantState?.newDrawable()?.mutate() ?: icon.drawable)
                icon.imageTintList = if (custom == null) ColorStateList.valueOf(glyph) else null
                icon.background = shape(color, when (b.number("iconShape")) { 1 -> c.dp(12).toFloat(); 2 -> c.dp(4).toFloat(); else -> size / 2f })
                icon.scaleType = ImageView.ScaleType.FIT_CENTER
                val inset = (size * 0.23f).toInt()
                icon.setPadding(inset, inset, inset, inset)
                icon.layoutParams?.let { it.width = size; it.height = size; icon.layoutParams = it }
                val parent = icon.parent as? View
                if (parent != null && parent !== row && parent !is TextView) {
                    val idName = runCatching { c.resources.getResourceEntryName(parent.id) }.getOrDefault("")
                    if (idName.contains("icon")) {
                        remember(parent)
                        parent.background = null
                        parent.setPadding(0, 0, c.dp(14), 0)
                        parent.layoutParams?.let { it.width = size + c.dp(14); it.height = maxOf(size, c.dp(48)); parent.layoutParams = it }
                    }
                }
            }
        }
        if (b.flag("trailingIcons") && row is android.widget.LinearLayout && row.orientation == android.widget.LinearLayout.HORIZONTAL) {
            var icon = row.findViewById<View>(android.R.id.icon)
            while (icon != null && icon.parent !== row) icon = icon.parent as? View
            if (icon != null && icon.parent === row) {
                val index = row.indexOfChild(icon)
                if (index in 0 until row.childCount - 1) {
                    iconOrders[row] = IconOrder(icon, index)
                    row.bringChildToFront(icon)
                }
            }
        }
        signatures[row] = signature
    }
    companion object {
        fun group(key: String): Int = when {
            key.contains("network") || key.contains("connected") || key.contains("communal") -> 0
            key.contains("display") || key.contains("wallpaper") || key.contains("apps") || key.contains("notification") || key.contains("sound") || key.contains("priority_modes") -> 1
            key.contains("battery") || key.contains("storage") -> 2
            key.contains("security") || key.contains("privacy") || key.contains("safety") || key.contains("location") || key.contains("emergency") -> 3
            key.contains("accessibility") || key.contains("accounts") -> 4
            key.contains("system") || key.contains("about") -> 5
            else -> 6
        }
        fun iconColor(key: String, fallback: Int): Int = when {
            key.contains("network") -> 0xFFFF0060.toInt()
            key.contains("connected") -> 0xFF00B98E.toInt()
            key.contains("display") -> 0xFFFF9700.toInt()
            key.contains("wallpaper") -> 0xFFFF4A19.toInt()
            key.contains("apps") -> 0xFFFF541C.toInt()
            key.contains("notification") -> 0xFFFFC900.toInt()
            key.contains("sound") -> 0xFF7659F7.toInt()
            key.contains("battery") -> 0xFF16AA73.toInt()
            key.contains("storage") -> 0xFF188AF6.toInt()
            key.contains("security") || key.contains("privacy") -> 0xFF00A884.toInt()
            key.contains("location") -> 0xFF4089FF.toInt()
            key.contains("accessibility") -> 0xFF8C57F1.toInt()
            key.contains("accounts") -> 0xFF00B4CD.toInt()
            else -> fallback
        }
    }
}
