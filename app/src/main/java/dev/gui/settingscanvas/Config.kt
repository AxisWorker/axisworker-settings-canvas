package dev.gui.settingscanvas

import android.content.Context
import android.net.Uri
import android.os.Bundle

object Config {
    const val AUTHORITY = "dev.gui.settingscanvas.config"
    val URI: Uri = Uri.parse("content://$AUTHORITY/config")
    val IMAGE: Uri = Uri.parse("content://$AUTHORITY/image")
    val AVATAR: Uri = Uri.parse("content://$AUTHORITY/avatar")
    val WALLPAPER: Uri = Uri.parse("content://$AUTHORITY/wallpaper")
    val FONT: Uri = Uri.parse("content://$AUTHORITY/font")
    val ICONS = Uri.parse("content://$AUTHORITY/icons")
    val VIDEO = Uri.parse("content://$AUTHORITY/video")
    val flags = linkedMapOf(
        "master" to true, "fixedHeader" to false, "tabletColumns" to false, "trailingIcons" to false, "avatarPulse" to false, "videoEnabled" to false, "ghostCards" to false,
        "reducedMotion" to false, "immersivePresentation" to false, "debugLayout" to false, "diagnosticSample" to false,
        "categoryHaptics" to false, "transitionHaptics" to false, "hapticSync" to false, "interactionSound" to false,
        "focusOutline" to false, "showEditorTips" to true, "grayscale" to false,
        "dynamicShadow" to false, "showFirstVisitGreeting" to false, "adaptiveEffects" to true, "customIconPack" to false, "highContrast" to false, "customHomepage" to true, "enabled" to true,
        "showGreeting" to true, "timeGreeting" to true, "showSubtitle" to true,
        "hideSearch" to false, "hideAvatar" to false, "showBannerTitle" to true,
        "cards" to true, "groupCards" to true, "coloredIcons" to true,
        "whiteIcons" to true, "hideSummaries" to false, "hideSuggestions" to true,
        "hideScrollBar" to true, "boldTitles" to false, "bannerShadow" to true,
        "hideEmptyRows" to true, "animateMedia" to true, "respectPowerSaver" to true,
        "motionEnabled" to true, "scrollMotion" to true, "wallpaperEnabled" to true,
        "pressMotion" to true, "pageMotion" to true, "glassCards" to false,
        "enablePredictiveBack" to false, "fxEnabled" to false, "fxThirty" to true,
        "referenceOrder" to true, "useCustomColors" to true, "followSystem" to true
    )
    data class Number(val default: Int, val low: Int, val high: Int)
    val numbers = linkedMapOf(
        "height" to Number(88, 60, 300), "radius" to Number(24, 0, 48),
        "margin" to Number(16, 0, 32), "dim" to Number(10, 0, 80),
        "bannerBorder" to Number(2, 0, 6), "bannerGap" to Number(18, 0, 48),
        "focusX" to Number(50, 0, 100), "focusY" to Number(50, 0, 100),
        "zoom" to Number(100, 100, 200), "imageQuality" to Number(150, 100, 200),
        "bannerTextSize" to Number(24, 12, 40), "greetingSize" to Number(30, 18, 44),
        "subtitleSize" to Number(19, 12, 28), "topSpace" to Number(18, 0, 64),
        "greetingGap" to Number(10, 0, 32), "searchHeight" to Number(60, 44, 80),
        "avatarSize" to Number(60, 32, 80), "cardRadius" to Number(24, 0, 40),
        "cardMargin" to Number(16, 0, 32), "rowHeight" to Number(76, 56, 112),
        "rowGap" to Number(2, 0, 16), "groupGap" to Number(18, 0, 40),
        "rowPadding" to Number(16, 8, 32), "titleSize" to Number(19, 14, 26),
        "summarySize" to Number(14, 10, 20), "iconSize" to Number(42, 28, 60),
        "iconShape" to Number(0, 0, 2), "bannerAlign" to Number(1, 0, 2),
        "font" to Number(1, 0, 4), "cardBorder" to Number(0, 0, 3),
        "settingsScroll" to Number(5, 0, 5), "settingsPageMotion" to Number(3, 0, 4),
        "scrollIntensity" to Number(65, 10, 100), "scrollSettling" to Number(55, 0, 100),
        "idleStyle" to Number(0, 0, 4), "idleIntensity" to Number(48, 10, 100),
        "idleSpeed" to Number(45, 10, 100), "idleDelay" to Number(2, 0, 15),
        "iconPalette" to Number(0, 0, 3), "wallpaperDim" to Number(34, 0, 90),
        "wallpaperFit" to Number(0, 0, 2), "wallpaperCardOpacity" to Number(80, 30, 100),
        "transitionStyle" to Number(0, 0, 8), "blurIntensity" to Number(65, 0, 100),
        "springStiffness" to Number(380, 150, 800), "springDamping" to Number(82, 50, 100),
        "headerClock" to Number(0, 0, 3), "quoteMode" to Number(0, 0, 2),
        "bannerRotation" to Number(0, 0, 2), "rotationHours" to Number(4, 1, 24),
        "bannerStyle" to Number(0, 0, 3), "waveOpacity" to Number(14, 0, 80), "titleMask" to Number(0, 0, 90),
        "fontScale" to Number(100, 75, 160), "letterTracking" to Number(0, -4, 12), "lineSpacing" to Number(0, 0, 12),
        "titleCase" to Number(0, 0, 2), "warmOverlay" to Number(0, 0, 35), "paletteSchedule" to Number(0, 0, 2),
        "paletteStart" to Number(18, 0, 23), "paletteEnd" to Number(6, 0, 23),
        "avatarBorder" to Number(0, 0, 7), "fxScroll" to Number(0, 0, 100), "fxTilt" to Number(0, 0, 100),
        "fxNotify" to Number(0, 0, 1), "entryStagger" to Number(0, 0, 75), "flingFriction" to Number(100, 55, 200), "hapticStrength" to Number(1, 0, 2),
        "motionCurve" to Number(0, 0, 3), "entryCurve" to Number(0, 0, 3), "pressCurve" to Number(0, 0, 3), "particleTouch" to Number(0, 0, 2),
        "bannerBrightness" to Number(0, -60, 60), "bannerContrast" to Number(100, 40, 180),
        "bannerSaturation" to Number(100, 0, 180), "bannerBlur" to Number(0, 0, 12), "bannerSepia" to Number(0, 0, 100),
        "wallpaperBrightness" to Number(0, -60, 60), "wallpaperContrast" to Number(100, 40, 180),
        "wallpaperSaturation" to Number(100, 0, 180), "wallpaperBlur" to Number(0, 0, 12), "wallpaperSepia" to Number(0, 0, 100),
        "fxScope" to Number(1, 0, 3), "fxAtmosphere" to Number(1, 0, 13),
        "fxTitles" to Number(1, 0, 4), "fxCards" to Number(1, 0, 4),
        "fxDensity" to Number(36, 8, 96), "fxSpeed" to Number(35, 5, 100),
        "fxSize" to Number(2, 1, 10), "fxDrift" to Number(9, 0, 36),
        "fxOpacity" to Number(32, 5, 90), "fxDirection" to Number(0, 0, 2),
        "fxShape" to Number(0, 0, 3), "fxCardStrength" to Number(46, 5, 100),
        "fxCardWidth" to Number(1, 1, 5), "fxCardRadius" to Number(20, 0, 40),
        "studioTransition" to Number(1, 0, 3), "studioScroll" to Number(2, 0, 2),
        "motionStyle" to Number(2, 0, 3), "motionDuration" to Number(260, 120, 600),
        "motionDistance" to Number(16, 4, 36), "cardOpacity" to Number(94, 50, 100)
    )
    val strings = linkedMapOf(
        "greetingQuotes" to "", "greetingEvents" to "", "firstVisitGreeting" to "Welcome back, {name}",
        "avatarBorderColor" to "#FFFFFF", "bannerStartColor" to "#123665", "bannerEndColor" to "#062452", "bannerWaveColor" to "#4DCEFF",
        "sunsetCity" to "", "searchAliases" to "{}", "renamedPalette" to "{}",
        "itemRules" to "{}", "categoryCards" to "{}", "homepageOrder" to "[]",
        "motionExclusions" to "", "gestureTransitions" to "{}",
        "name" to "", "title" to "", "subtitle" to "Make it yours.",
        "bannerTitle" to "", "searchHint" to "Search settings", "preset" to "Reference",
        "pageColor" to "#000000", "cardColor" to "#171717", "accentColor" to "#377DFF",
        "titleColor" to "#F0F0FA", "summaryColor" to "#B8BAC4", "bannerTextColor" to "#FFFFFF",
        "fxAtmosphereColor" to "#B9D8FF", "fxTitleStart" to "#E2EEFF",
        "fxTitleEnd" to "#A5B9FF", "fxCardColor" to "#A0C4FF",
        "iconBadgeColor" to "#242424", "iconGlyphColor" to "#F4F4F4",
        "borderColor" to "#DCE2FF", "searchColor" to "#000000", "rowTitles" to "{}"
    )
    fun prefs(c: Context) = c.getSharedPreferences("config", Context.MODE_PRIVATE)
    fun initialize(c: Context) {
        if (prefs(c).getInt("schema", 0) < 2) {
            val e = prefs(c).edit()
            flags.forEach { (k, v) -> e.putBoolean(k, v) }
            numbers.forEach { (k, v) -> e.putInt(k, v.default) }
            strings.forEach { (k, v) -> if (!prefs(c).contains(k)) e.putString(k, v) }
            e.putInt("schema", 2).apply()
        }
    }
    fun snapshot(c: Context) = Bundle().apply {
        val p = prefs(c)
        flags.forEach { (k, v) -> putBoolean(k, p.getBoolean(k, v)) }
        if (p.getBoolean("recoveryActive", false)) putBoolean("master", false)
        numbers.forEach { (k, v) -> putInt(k, p.getInt(k, v.default).coerceIn(v.low, v.high)) }
        strings.forEach { (k, v) -> putString(k, p.getString(k, v) ?: v) }
        putInt("rotationAssets", RotatingBanner.names.indices.fold(0) { acc, i ->
            if (java.io.File(c.filesDir, RotatingBanner.names[i]).exists()) acc or (1 shl (i + 1)) else acc
        })
        putLong("rotationVersion", p.getLong("rotationVersion", 0))
        putLong("unlockSequence", p.getLong("unlockSequence", 0))
        putLong("videoVersion", p.getLong("videoVersion", 0))
        putLong("iconsVersion", p.getLong("iconsVersion", 0))
        putLong("fontVersion", p.getLong("fontVersion", 0))
        putLong("wallpaperVersion", p.getLong("wallpaperVersion", 0))
        putLong("imageVersion", p.getLong("imageVersion", 0))
        putLong("avatarVersion", p.getLong("avatarVersion", 0))
    }
    fun textLimit(key: String) = when (key) {
        "itemRules" -> 65_536
        "greetingQuotes" -> 24_000
        "rowTitles", "categoryCards", "homepageOrder", "gestureTransitions", "greetingEvents", "searchAliases", "renamedPalette" -> 8192
        else -> 160
    }
    fun notify(c: Context) = c.contentResolver.notifyChange(URI, null)
}
