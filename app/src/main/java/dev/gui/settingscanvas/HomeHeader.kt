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
    private var video: VideoBanner? = null
    private var tick: Runnable? = null
    private var playing = true
    private val opened = System.currentTimeMillis()
    private var firstVisit: Boolean? = null
    var onSearchLong: (() -> Unit)? = null
    var onSearch: (() -> Unit)? = null
    var onAvatar: (() -> Unit)? = null
    init { orientation = VERTICAL; clipChildren = false; tag = "settings_canvas_home_header" }
    fun bind(b: Bundle, banner: Drawable?, avatar: Drawable?, nativeAvatar: Drawable? = null) {
        clearImages()
        tick?.let(::removeCallbacks)
        removeAllViews()
        val p = Palette(context, b)
        setBackgroundColor(if (b.flag("fixedHeader")) p.page else Color.TRANSPARENT)
        val margin = context.dp(b.number("margin"))
        setPadding(margin, context.dp(b.number("topSpace")), margin, 0)
        fun label(text: String, size: Int, color: Int, bold: Boolean = false) = TextView(context).apply {
            this.text = text
            if (size == b.number("greetingSize") || size == b.number("bannerTextSize")) tag = "settings_canvas_effect_title"
            textSize = VisualExtras.textScale(b, size)
            letterSpacing = b.number("letterTracking") / 100f
            setLineSpacing(context.dp(b.number("lineSpacing")).toFloat(), 1f)
            setTextColor(color)
            typeface = Typeface.create(b.font(context), if (bold) Typeface.BOLD else Typeface.NORMAL)
            includeFontPadding = false
            layoutParams = LayoutParams(-1, -2)
            textDirection = View.TEXT_DIRECTION_LOCALE
        }
        val headerTitle = if (b.flag("showGreeting")) label("", b.number("greetingSize"), p.title, true).also { addView(it) } else null
        val subtitle = if (b.flag("showSubtitle")) label("", b.number("subtitleSize"), p.summary).also {
            addView(it)
            (it.layoutParams as LayoutParams).topMargin = context.dp(b.number("greetingGap"))
        } else null
        val clock = if (b.number("headerClock") != 0) label("", 14, p.summary).also { addView(it) } else null
        if (b.flag("showFirstVisitGreeting") && firstVisit == null) {
            val today = java.time.LocalDate.now().toString()
            val prefs = context.getSharedPreferences("canvas-first-visit", 0)
            firstVisit = prefs.getString("day", "") != today
            prefs.edit().putString("day", today).apply()
        }
        val dynamicHeader = object : Runnable {
            override fun run() {
                val locale = resources.configuration.locales[0]
                val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                val part = if (hour < 12) 0 else if (hour < 18) 1 else 2
                val greeting = if (locale.language == "pt") arrayOf("Bom dia", "Boa tarde", "Boa noite")[part]
                    else arrayOf("Good morning", "Good afternoon", "Good evening")[part]
                val name = b.value("name").trim()
                val standard = if (b.flag("timeGreeting")) "$greeting${if (name.isNotEmpty()) " $name," else ""}"
                    else name.ifBlank { if (locale.language == "pt") "Configurações" else "Settings" }
                val headline = GreetingText.event(b) ?: if (b.flag("showFirstVisitGreeting") && firstVisit == true) b.value("firstVisitGreeting")
                    else b.value("title").ifBlank { standard }
                fun show(view: TextView?, value: String) {
                    view ?: return
                    val text = GreetingText.expand(context, b, value)
                    if (view.text.toString() != text) view.text = text
                    val visible = if (text.isBlank()) View.GONE else View.VISIBLE
                    if (view.visibility != visible) view.visibility = visible
                }
                show(headerTitle, headline)
                show(subtitle, GreetingText.quote(b, opened) ?: b.value("subtitle"))
                show(clock, GreetingText.clock(context, b.number("headerClock")))
                if (playing && isAttachedToWindow && windowVisibility == View.VISIBLE) postDelayed(this, 15000)
            }
        }
        tick = dynamicHeader
        dynamicHeader.run()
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
                    setOnClickListener {
                        if (b.flag("avatarPulse") && Motion.allowed(context, b)) {
                            animate().scaleX(0.94f).scaleY(0.94f).setDuration(80).withEndAction {
                                animate().scaleX(1f).scaleY(1f).setDuration(180).start()
                            }.start()
                        }
                        onAvatar?.invoke()
                    }
                }
                val icon = MediaImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; playbackEnabled = b.flag("animateMedia"); respectPowerSaver = b.flag("respectPowerSaver") }
                frame.addView(icon, FrameLayout.LayoutParams(-1, -1))
                avatarImage = icon
                if (avatar != null) icon.setImageDrawable(avatar)
                else if (nativeAvatar != null) icon.setImageDrawable(nativeAvatar.constantState?.newDrawable()?.mutate() ?: nativeAvatar)
                else frame.addView(label(b.value("name").firstOrNull()?.uppercase() ?: "G", 23, Color.WHITE, true).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1))
                if (b.number("avatarBorder") > 0) frame.foreground = shape(Color.TRANSPARENT, size / 2f, context.dp(b.number("avatarBorder")), VisualExtras.color(b, "avatarBorderColor", Color.WHITE))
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
            if (banner == null || b.number("bannerStyle") != 0) picture.setImageDrawable(VisualExtras.banner(b, p))
            else picture.setImageDrawable(banner)
            if (banner != null) {
                picture.colorFilter = ImageTools.filter(b, "banner")
                picture.setRenderEffect(ImageTools.blur(context, b, "banner"))
            }
            bannerImage = picture
            frame.addView(picture, FrameLayout.LayoutParams(-1, -1))
            if (b.flag("videoEnabled") && b.getLong("videoVersion") > 0 && b.number("bannerStyle") == 0) {
                video = VideoBanner(context, b.flag("respectPowerSaver")).apply {
                    alpha = 0f; update(playing)
                    setRenderEffect(ImageTools.blur(context, b, "banner"))
                }.also { frame.addView(it, FrameLayout.LayoutParams(-1, -1)) }
            }
            frame.addView(View(context).apply { setBackgroundColor(Color.BLACK); alpha = b.number("dim") / 100f }, FrameLayout.LayoutParams(-1, -1))
            if (b.flag("showBannerTitle")) {
                val device = b.value("bannerTitle").ifBlank { runCatching { android.provider.Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull() ?: Build.MODEL }
                frame.addView(label(device, b.number("bannerTextSize"), p.bannerText, true).apply {
                    gravity = Gravity.CENTER_VERTICAL or when (b.number("bannerAlign")) { 0 -> Gravity.START; 2 -> Gravity.END; else -> Gravity.CENTER_HORIZONTAL }
                    setPadding(context.dp(18), 0, context.dp(18), 0)
                    if (b.number("titleMask") > 0 && !b.flag("highContrast")) {
                        background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                            intArrayOf(Color.TRANSPARENT, (b.number("titleMask") * 255 / 100) shl 24, Color.TRANSPARENT))
                    }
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
        val changed = active != playing
        playing = active
        video?.update(active)
        if (changed) tick?.let { removeCallbacks(it); if (playing) it.run() }
        (bannerImage as? MediaImageView)?.updatePlayback(active)
        (avatarImage as? MediaImageView)?.updatePlayback(active)
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); tick?.let { removeCallbacks(it); it.run() } }
    override fun onDetachedFromWindow() { tick?.let(::removeCallbacks); super.onDetachedFromWindow() }
    fun clearImages() {
        video?.release()
        video = null
        (bannerImage as? MediaImageView)?.updatePlayback(false)
        (avatarImage as? MediaImageView)?.updatePlayback(false)
        bannerImage?.setImageDrawable(null); avatarImage?.setImageDrawable(null)
    }
}
