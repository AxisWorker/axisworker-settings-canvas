package dev.gui.settingscanvas

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.provider.Settings
import java.util.UUID

internal object LauncherLinks {
    private const val ACTION = "dev.gui.settingscanvas.OPEN_SHORTCUT"
    val targets = linkedMapOf("Wi-Fi" to Settings.ACTION_WIFI_SETTINGS, "Bluetooth" to Settings.ACTION_BLUETOOTH_SETTINGS,
        "Display" to Settings.ACTION_DISPLAY_SETTINGS, "Battery saver" to Settings.ACTION_BATTERY_SAVER_SETTINGS,
        "Apps" to Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)

    fun pin(c: Context, name: String, preset: Boolean): Boolean {
        val shortcuts = c.getSystemService(ShortcutManager::class.java) ?: return false
        if (!shortcuts.isRequestPinShortcutSupported) return false
        val prefs = c.getSharedPreferences("launcher-links", 0)
        val token = prefs.getString("token", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("token", it).apply() }
        val intent = Intent(c, MainActivity::class.java).setAction(ACTION).putExtra("key", name)
            .putExtra("preset", preset).putExtra("token", token)
        return shortcuts.requestPinShortcut(ShortcutInfo.Builder(c, (if (preset) "preset-" else "setting-") + name)
            .setShortLabel(name).setIcon(Icon.createWithResource(c, R.mipmap.ic_launcher))
            .setIntent(intent).build(), null)
    }

    fun resolve(c: Context, intent: Intent?): Pair<String, Boolean>? {
        if (intent?.action != ACTION) return null
        val token = c.getSharedPreferences("launcher-links", 0).getString("token", null) ?: return null
        if (intent.getStringExtra("token") != token) return null
        val key = intent.getStringExtra("key") ?: return null
        return key to intent.getBooleanExtra("preset", false)
    }
}
