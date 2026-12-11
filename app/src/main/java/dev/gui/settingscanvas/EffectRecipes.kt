package dev.gui.settingscanvas

import android.content.Context
import android.os.Bundle
import org.json.JSONObject

object EffectRecipes {
    val presets = linkedMapOf(
        "Alpine" to mapOf("fxAtmosphere" to 1, "fxTitles" to 3, "fxCards" to 2, "fxSpeed" to 23, "fxAtmosphereColor" to "#D9EEFF"),
        "Monsoon" to mapOf("fxAtmosphere" to 2, "fxTitles" to 2, "fxCards" to 3, "fxSpeed" to 42, "fxAtmosphereColor" to "#7DBEFF"),
        "Ember Trail" to mapOf("fxAtmosphere" to 3, "fxTitles" to 4, "fxCards" to 1, "fxSpeed" to 26, "fxAtmosphereColor" to "#FFA77D", "fxTitleEnd" to "#FFAE6F", "fxCardColor" to "#FFC18A"),
        "Orbital" to mapOf("fxAtmosphere" to 5, "fxTitles" to 1, "fxCards" to 4, "fxSpeed" to 35, "fxAtmosphereColor" to "#CCD2FF")
    )

    fun read(c: Context) = runCatching {
        JSONObject(Config.prefs(c).getString("effectRecipes", "{}").orEmpty())
    }.getOrDefault(JSONObject())

    fun capture(options: Bundle) = JSONObject().apply {
        options.keySet().filter { it.startsWith("fx") }.forEach { key -> put(key, options.get(key)) }
    }

    fun apply(c: Context, recipe: JSONObject, reset: Boolean = false) {
        val editor = Config.prefs(c).edit().putString("preset", "Custom")
        Config.flags.filterKeys { it.startsWith("fx") }.forEach { (key, default) ->
            if (reset || recipe.has(key)) editor.putBoolean(key, recipe.optBoolean(key, default))
        }
        Config.numbers.filterKeys { it.startsWith("fx") }.forEach { (key, spec) ->
            if (reset || recipe.has(key)) editor.putInt(key, recipe.optInt(key, spec.default).coerceIn(spec.low, spec.high))
        }
        Config.strings.filterKeys { it.startsWith("fx") }.forEach { (key, default) ->
            if (reset || recipe.has(key)) editor.putString(key, recipe.optString(key, default))
        }
        editor.apply()
        Config.notify(c)
    }
}
