package dev.gui.settingscanvas

import android.app.Activity
import android.os.Bundle
import org.json.JSONArray
import org.json.JSONObject

internal object ItemRules {
    val homeKeys = listOf("network", "connected_devices", "communal", "display", "wallpaper", "apps", "notifications", "sound",
        "priority_modes", "battery", "storage", "security", "safety_center", "privacy", "location", "emergency",
        "accessibility", "accounts", "system", "about_device", "support").map { "top_level_$it" }
    val cardNames = arrayOf("Default", "Solid", "Gradient", "Outline", "Flat", "Double outline", "Soft shadow", "Separator", "Frosted wallpaper glass")
    fun friendly(key: String) = key.removePrefix("top_level_").replace('_', ' ').replaceFirstChar { it.uppercaseChar() }
    fun json(b: Bundle, key: String) = runCatching { JSONObject(b.value(key)) }.getOrDefault(JSONObject())
    fun homeOrder(b: Bundle): List<String> {
        val values = runCatching { JSONArray(b.value("homepageOrder")) }.getOrDefault(JSONArray())
        return (0 until values.length()).map { values.optString(it) }.filter { it in homeKeys }.distinct()
    }

    fun isExcluded(page: Activity, b: Bundle, target: String? = null): Boolean {
        val options = b.value("motionExclusions").split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (options.isEmpty()) return false
        val fragment = runCatching { page.intent.getStringExtra(":settings:show_fragment") }.getOrNull().orEmpty()
        val destination = "${target ?: page.javaClass.name} ${if (target == null) fragment else ""}".lowercase()
        val normalized = destination.replace("-", "").replace(" ", "")
        return options.any { match ->
            val key = match.replace("-", "").replace(" ", "")
            key.isNotBlank() && (key in normalized || (key == "wifi" && "internetdashboard" in normalized))
        }
    }

}
