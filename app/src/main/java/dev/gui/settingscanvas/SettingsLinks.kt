package dev.gui.settingscanvas

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

internal object SettingsLinks {
    private data class Link(val title: String, val action: String, val search: String = "")
    private val links = listOf(
        Link("Wi-Fi", Settings.ACTION_WIFI_SETTINGS, "wifi wireless rede internet"),
        Link("Bluetooth", Settings.ACTION_BLUETOOTH_SETTINGS, "connected pairing conexão"),
        Link("Mobile network", Settings.ACTION_DATA_ROAMING_SETTINGS, "sim cellular dados"),
        Link("Airplane mode", Settings.ACTION_AIRPLANE_MODE_SETTINGS, "avião airplane wireless"),
        Link("VPN", Settings.ACTION_VPN_SETTINGS, "network rede"),
        Link("Data usage", Settings.ACTION_DATA_USAGE_SETTINGS, "network usage dados"),
        Link("Notification access", Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, "apps"),
        Link("All apps", Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS, "applications apps"),
        Link("Default apps", Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, "browser home telefone"),
        Link("Sound and volume", Settings.ACTION_SOUND_SETTINGS, "audio som volume"),
        Link("Display and brightness", Settings.ACTION_DISPLAY_SETTINGS, "tela brilho display"),
        Link("Battery saver", Settings.ACTION_BATTERY_SAVER_SETTINGS, "bateria economia"),
        Link("Storage", Settings.ACTION_INTERNAL_STORAGE_SETTINGS, "armazenamento"),
        Link("Location", Settings.ACTION_LOCATION_SOURCE_SETTINGS, "localização gps"),
        Link("Accessibility", Settings.ACTION_ACCESSIBILITY_SETTINGS, "acessibilidade"),
        Link("Developer options", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, "dev desenvolvedor")
    )

    val titles get() = links.map { it.title }.toTypedArray()

    fun show(c: Context, options: android.os.Bundle = Config.snapshot(c), nativeSearch: () -> Unit) {
        val aliases = ItemRules.json(options, "searchAliases")
        val prefs = c.getSharedPreferences("canvas-search-history", 0)
        fun history() = prefs.getString("terms", "").orEmpty().lineSequence().filter(String::isNotBlank).toList()
        fun store(terms: List<String>) { prefs.edit().putString("terms", terms.take(10).joinToString("\n")).apply() }
        val query = EditText(c).apply { hint = "Find a system setting"; setSingleLine() }
        val results = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val body = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.dp(18), 0, c.dp(18), 0)
            addView(query)
            addView(ScrollView(c).apply { addView(results) }, LinearLayout.LayoutParams(-1, c.dp(265)))
        }
        val dialog = android.app.AlertDialog.Builder(c).setTitle("Find in Android Settings").setView(body)
            .setNeutralButton("Native search") { _, _ -> nativeSearch() }.setNegativeButton("Close", null).create()
        fun refresh(term: String) {
            val words = term.trim().lowercase().split(Regex("\\s+"))
            results.removeAllViews()
            if (term.isBlank()) history().forEach { recent ->
                val row = LinearLayout(c)
                row.addView(android.widget.Button(c).apply {
                    text = recent
                    setOnClickListener { query.setText(recent); query.setSelection(recent.length) }
                }, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(android.widget.Button(c).apply {
                    text = "×"
                    contentDescription = "Remove $recent from history"
                    setOnClickListener { store(history().filterNot { it == recent }); refresh("") }
                }, LinearLayout.LayoutParams(c.dp(44), -2))
                results.addView(row)
            }
            links.filter { link -> words.all { it in "${link.title} ${link.search} ${aliases.optString(link.title)}".lowercase() } }.forEach { link ->
                results.addView(android.widget.Button(c).apply {
                    text = link.title
                    setOnClickListener {
                        runCatching { c.startActivity(Intent(link.action).setPackage("com.android.settings")) }
                            .onSuccess { if (term.isNotBlank()) store((listOf(term.trim().take(70)) + history()).distinct()); dialog.dismiss() }
                            .onFailure { Toast.makeText(c, "This page is unavailable on your ROM", Toast.LENGTH_SHORT).show() }
                    }
                })
            }
        }
        query.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refresh(s.toString())
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        refresh("")
        dialog.show()
    }
}
