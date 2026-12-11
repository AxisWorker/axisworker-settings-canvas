package dev.gui.settingscanvas

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import java.util.Calendar

class HomeHeader(c: Context) : LinearLayout(c) {
    private var bannerImage: ImageView? = null
    private var avatarImage: ImageView? = null
    private var bannerFrame: FrameLayout? = null
    var onSearchLong: (() -> Unit)? = null
    var onSearch: (() -> Unit)? = null
    var onAvatar: (() -> Unit)? = null
    init { orientation = VERTICAL; clipChildren = false }
    fun bind(b: Bundle, banner: Drawable?, avatar: Drawable?, nativeAvatar: Drawable? = null) {
        clearImages()
        removeAllViews()
        val p = Palette(context, b)
        val margin = context.dp(b.number("margin"))
        setPadding(margin, context.dp(b.number("topSpace")), margin, 0)
        fun label(text: String, size: Int, color: Int, bold: Boolean = false) = TextView(context).apply {
            this.text = text
            if (size == b.number("greetingSize") || size == b.number("bannerTextSize")) tag = "settings_canvas_effect_title"
            textSize = size.toFloat()
            setTextColor(color)
            typeface = Typeface.create(b.font(context), if (bold) Typeface.BOLD else Typeface.NORMAL)
            includeFontPadding = false
            layoutParams = LayoutParams(-1, -2)
            textDirection = View.TEXT_DIRECTION_LOCALE
        }
        if (b.flag("showGreeting")) {
            val locale = resources.configuration.locales[0]
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val part = if (hour < 12) 0 else if (hour < 18) 1 else 2
            val greeting = if (locale.language == "pt") arrayOf("Bom dia", "Boa tarde", "Boa noite")[part] else arrayOf("Good morning", "Good afternoon", "Good evening")[part]
            val name = b.value("name").trim()
            val dynamic = if (b.flag("timeGreeting")) "$greeting${if (name.isNotEmpty()) " $name," else ""}" else if (name.isNotEmpty()) name else if (locale.language == "pt") "Configurações" else "Settings"
            addView(label(b.value("title").ifBlank { dynamic }, b.number("greetingSize"), p.title, true))
        }
        if (b.flag("showSubtitle") && b.value("subtitle").isNotBlank()) {
            addView(label(b.value("subtitle"), b.number("subtitleSize"), p.summary).apply {
                (layoutParams as LayoutParams).topMargin = context.dp(b.number("greetingGap"))
            })
        }
        if (!b.flag("hideSearch") || !b.flag("hideAvatar")) {
            val row = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            addView(row, LayoutParams(-1, -2).apply { topMargin = context.dp(20); bottomMargin = context.dp(16) })
            if (!b.flag("hideSearch")) {
                val search = LinearLayout(context).apply {
                    orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(context.dp(20), 0, context.dp(16), 0)
                    touchBackground(shape(p.search, context.dp(40).toFloat(), context.dp(1), p.outline))
                    contentDescription = b.value("searchHint")
                    isFocusable = true
                    setOnClickListener { onSearch?.invoke() }
                    if (onSearchLong != null) setOnLongClickListener { onSearchLong?.invoke(); true }
                }
                search.addView(ImageView(context).apply { setImageDrawable(SearchGlyph(p.summary)); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }, LayoutParams(context.dp(24), context.dp(24)))
                search.addView(label(b.value("searchHint"), 15, p.summary).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LayoutParams(0, -2, 1f).apply { marginStart = context.dp(14) })
                row.addView(search, LayoutParams(0, context.dp(b.number("searchHeight")), 1f))
            }
            if (!b.flag("hideAvatar")) {
                val size = context.dp(b.number("avatarSize"))
                val frame = FrameLayout(context).apply {
                    background = shape(p.accent, size / 2f)
                    clipToOutline = true
                    contentDescription = "Account settings"
                    isFocusable = true
                    setOnClickListener { onAvatar?.invoke() }
                }
                val icon = MediaImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; playbackEnabled = b.flag("animateMedia"); respectPowerSaver = b.flag("respectPowerSaver") }
                frame.addView(icon, FrameLayout.LayoutParams(-1, -1))
                avatarImage = icon
                if (avatar != null) icon.setImageDrawable(avatar)
                else if (nativeAvatar != null) icon.setImageDrawable(nativeAvatar.constantState?.newDrawable()?.mutate() ?: nativeAvatar)
                else frame.addView(label(b.value("name").firstOrNull()?.uppercase() ?: "G", 23, Color.WHITE, true).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1))
                row.addView(frame, LayoutParams(size, size).apply { if (!b.flag("hideSearch")) marginStart = context.dp(10) })
            }
        }
        if (b.flag("enabled")) {
            val frame = FrameLayout(context).apply {
                background = shape(Color.TRANSPARENT, context.dp(b.number("radius")).toFloat())
                clipToOutline = true
            }
            bannerFrame = frame
            val picture = MediaImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; playbackEnabled = b.flag("animateMedia"); respectPowerSaver = b.flag("respectPowerSaver"); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
            if (banner == null) picture.setImageDrawable(Waves(p.accent))
            else picture.setImageDrawable(banner)
            if (banner != null) {
                picture.colorFilter = ImageTools.filter(b, "banner")
                picture.setRenderEffect(ImageTools.blur(context, b, "banner"))
            }
            bannerImage = picture
            frame.addView(picture, FrameLayout.LayoutParams(-1, -1))
            frame.addView(View(context).apply { setBackgroundColor(Color.BLACK); alpha = b.number("dim") / 100f }, FrameLayout.LayoutParams(-1, -1))
            if (b.flag("showBannerTitle")) {
                val device = b.value("bannerTitle").ifBlank { runCatching { android.provider.Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull() ?: Build.MODEL }
                frame.addView(label(device, b.number("bannerTextSize"), p.bannerText, true).apply {
                    gravity = Gravity.CENTER_VERTICAL or when (b.number("bannerAlign")) { 0 -> Gravity.START; 2 -> Gravity.END; else -> Gravity.CENTER_HORIZONTAL }
                    setPadding(context.dp(18), 0, context.dp(18), 0)
                    if (b.flag("highContrast")) {
                        setBackgroundColor(Color.BLACK)
                        setPadding(context.dp(6), 0, context.dp(6), 0)
                    }
                    if ((b.flag("bannerShadow") || b.flag("highContrast"))) setShadowLayer(context.dp(3).toFloat(), 0f, context.dp(1).toFloat(), 0xCC000000.toInt())
                }, FrameLayout.LayoutParams(-1, -1))
            }
            frame.foreground = shape(Color.TRANSPARENT, context.dp(b.number("radius")).toFloat(), context.dp(b.number("bannerBorder")), p.border)
            addView(frame, LayoutParams(-1, context.dp(b.number("height"))).apply { topMargin = context.dp(2); bottomMargin = context.dp(b.number("bannerGap")) })
        }
    }
    fun updatePlayback(active: Boolean = true) {
        (bannerImage as? MediaImageView)?.updatePlayback(active)
        (avatarImage as? MediaImageView)?.updatePlayback(active)
    }
    fun clearImages() {
        (bannerImage as? MediaImageView)?.updatePlayback(false)
        (avatarImage as? MediaImageView)?.updatePlayback(false)
        bannerImage?.setImageDrawable(null); avatarImage?.setImageDrawable(null)
    }
}
