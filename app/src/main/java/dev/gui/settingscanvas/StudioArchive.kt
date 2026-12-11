package dev.gui.settingscanvas

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal object StudioArchive {
    private fun store(c: Context) = AtomicFile(File(c.filesDir, "studio-history.json"))

    @Synchronized
    fun entries(c: Context): List<JSONObject> {
        val saved = StudioState.read(store(c))?.optJSONArray("history") ?: return emptyList()
        return (0 until saved.length()).mapNotNull { saved.optJSONObject(it) }
    }

    @Synchronized
    fun record(c: Context, appearance: JSONObject) {
        val old = entries(c)
        if (old.firstOrNull()?.optJSONObject("appearance")?.toString() == appearance.toString()) return
        val now = System.currentTimeMillis()
        val recent = if (now - (old.firstOrNull()?.optLong("time") ?: 0) in 0..1499L) old.drop(1) else old
        val newest = JSONObject().put("time", now).put("appearance", appearance)
        StudioState.write(store(c), JSONObject().put("history", JSONArray((listOf(newest) + recent).take(20))))
    }
}
