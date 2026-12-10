package dev.gui.settingscanvas

import android.content.Context
import android.net.Uri
import android.os.Bundle

object Config {
    const val AUTHORITY = "dev.gui.settingscanvas.config"
    val URI: Uri = Uri.parse("content://$AUTHORITY/config")
    val IMAGE: Uri = Uri.parse("content://$AUTHORITY/image")
    fun prefs(c: Context) = c.getSharedPreferences("config", Context.MODE_PRIVATE)
    fun snapshot(c: Context) = Bundle().apply {
        val p = prefs(c)
        listOf("enabled", "hideSearch", "hideAvatar", "cards").forEach { putBoolean(it, p.getBoolean(it, false)) }
        putInt("height", p.getInt("height", 180).coerceIn(100, 300))
        putInt("radius", p.getInt("radius", 20).coerceIn(0, 32))
        putInt("margin", p.getInt("margin", 16).coerceIn(0, 24))
        putInt("dim", p.getInt("dim", 0).coerceIn(0, 80))
        putString("title", p.getString("title", "") ?: "")
    }
    fun notify(c: Context) = c.contentResolver.notifyChange(URI, null)
}
