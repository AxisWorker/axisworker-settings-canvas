package dev.gui.settingscanvas

import android.content.Context

object Presets {
    val names = arrayOf("Reference", "AMOLED Violet", "Ocean", "Material", "Compact", "Stock")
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
            "Stock" -> e.putBoolean("master", false)
        }
        e.putString("preset", name).apply()
        Config.notify(c)
    }
}
