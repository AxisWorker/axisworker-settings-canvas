package dev.gui.settingscanvas

import android.content.Context

object Presets {
    val names = arrayOf("Reference", "AMOLED Violet", "Ocean", "Material", "Compact", "iOS 26", "HyperOS", "One UI", "Pixel Expressive", "Nothing", "Stock")
    fun description(name: String) = when (name) {
        "iOS 26" -> "Translucent gradients, fine borders and compact groups"
        "HyperOS" -> "Tall heading, soft cards and square icon badges"
        "One UI" -> "Spacious heading and large rounded groups"
        "Pixel Expressive" -> "System colors, generous shapes and spring motion"
        "Nothing" -> "Monochrome surfaces, condensed type and red accent"
        "AMOLED Violet" -> "Black surfaces and violet highlights"
        "Ocean" -> "Deep blue surfaces and cyan highlights"
        "Material" -> "Native system colors and typography"
        "Compact" -> "Smaller rows and a compact device banner"
        "Stock" -> "Restore the native Settings appearance"
        else -> "The original colorful, grouped reference layout"
    }
    fun apply(c: Context, name: String) {
        val e = Config.prefs(c).edit()
        Config.flags.forEach { (k, v) -> e.putBoolean(k, v) }
        Config.numbers.forEach { (k, v) -> e.putInt(k, v.default) }
        Config.strings.filterKeys { it.endsWith("Color") }.forEach { (k, v) -> e.putString(k, v) }
        when (name) {
            "AMOLED Violet" -> {
                e.putString("accentColor", "#A477FF").putString("cardColor", "#16121E")
                    .putString("borderColor", "#C9B2FF").putInt("radius", 28)
            }
            "Ocean" -> {
                e.putString("pageColor", "#06131F").putString("cardColor", "#102538")
                    .putString("searchColor", "#06131F").putString("accentColor", "#31B6FF")
                    .putString("borderColor", "#8DDEFF").putInt("height", 110)
            }
            "Material" -> {
                e.putBoolean("useCustomColors", false).putBoolean("coloredIcons", false)
                    .putInt("font", 0).putInt("bannerBorder", 0).putInt("cardRadius", 20)
            }
            "Compact" -> {
                e.putInt("rowHeight", 58).putInt("titleSize", 16).putInt("summarySize", 12)
                    .putInt("iconSize", 32).putInt("height", 64).putInt("greetingSize", 24)
                    .putInt("topSpace", 8).putInt("groupGap", 10).putInt("cardRadius", 18)
                    .putInt("searchHeight", 48).putInt("avatarSize", 48)
            }
            "iOS 26" -> {
                e.putString("pageColor", "#08090D").putString("cardColor", "#20232D")
                    .putString("searchColor", "#191C24").putString("accentColor", "#408CFF")
                    .putString("borderColor", "#8D97B1").putBoolean("glassCards", true)
                    .putInt("cardOpacity", 88).putInt("cardBorder", 1).putInt("cardRadius", 18)
                    .putInt("rowHeight", 64).putInt("titleSize", 17).putInt("summarySize", 12)
                    .putInt("iconShape", 1).putInt("iconSize", 36).putInt("font", 0)
                    .putInt("searchHeight", 50).putInt("avatarSize", 50).putInt("rowGap", 1)
                    .putInt("motionStyle", 3).putInt("motionDuration", 320)
            }
            "HyperOS" -> {
                e.putString("pageColor", "#090909").putString("cardColor", "#1C1C1E")
                    .putString("accentColor", "#5699FF").putString("borderColor", "#8F929A")
                    .putInt("font", 0).putInt("greetingSize", 36).putInt("titleSize", 18)
                    .putInt("rowHeight", 76).putInt("cardRadius", 24).putInt("iconShape", 1)
                    .putInt("iconSize", 40).putInt("bannerBorder", 0).putInt("height", 100)
                    .putInt("motionStyle", 2).putInt("motionDuration", 300)
            }
            "One UI" -> {
                e.putString("cardColor", "#1D1D1F").putString("accentColor", "#829BFF")
                    .putInt("topSpace", 44).putInt("greetingSize", 38).putInt("subtitleSize", 17)
                    .putInt("cardRadius", 28).putInt("rowHeight", 82).putInt("font", 0)
                    .putInt("height", 100).putInt("bannerBorder", 0).putInt("motionStyle", 3)
            }
            "Pixel Expressive" -> {
                e.putBoolean("useCustomColors", false).putInt("iconShape", 1)
                    .putInt("cardRadius", 32).putInt("rowGap", 4).putInt("groupGap", 20)
                    .putInt("font", 1).putInt("bannerBorder", 0).putInt("motionStyle", 3)
            }
            "Nothing" -> {
                e.putString("pageColor", "#080808").putString("cardColor", "#191919")
                    .putString("accentColor", "#FF3131").putString("borderColor", "#686868")
                    .putBoolean("coloredIcons", false).putInt("font", 3).putInt("cardRadius", 14)
                    .putInt("bannerBorder", 1).putInt("radius", 14).putInt("motionStyle", 1)
            }
            "Stock" -> e.putBoolean("master", false)
        }
        e.putString("preset", name).apply()
        Config.notify(c)
    }
}
