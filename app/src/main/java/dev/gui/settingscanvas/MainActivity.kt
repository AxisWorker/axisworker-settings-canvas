package dev.gui.settingscanvas

import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.textfield.TextInputEditText
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private var pickingAvatar = false
    private var previewGeneration = 0
    private var banner: Bitmap? = null
    private var avatar: Bitmap? = null
    private var previewKey = ""
    private lateinit var controls: LinearLayout
    private lateinit var previewHeader: HomeHeader
    private lateinit var previewRows: LinearLayout
    private var presetButton: MaterialButton? = null
    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val target = pickingAvatar
            worker.execute {
                val result = runCatching { Images.import(this, uri, target) }
                runOnUiThread { if (!isDestroyed) { if (result.isSuccess) { updatePreview(); toast("Original image saved") } else toast(result.exceptionOrNull()?.message ?: "Unable to load image") } }
            }
        }
    }
    private val export = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) worker.execute {
            val result = runCatching {
                val b = Config.snapshot(this)
                val json = JSONObject().put("format", "SettingsCanvas").put("version", 2)
                b.keySet().filterNot { it.endsWith("Version") }.forEach { k -> json.put(k, b.get(k)) }
                contentResolver.openOutputStream(uri)?.use { it.write(json.toString(2).toByteArray(Charsets.UTF_8)) } ?: error("Unable to write file")
            }
            runOnUiThread { if (!isDestroyed) toast(if (result.isSuccess) "Preset exported" else "Export failed") }
        }
    }
    private val importPreset = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) worker.execute {
            val result = runCatching {
                val bytes = contentResolver.openInputStream(uri)?.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(4096)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        require(output.size() + n <= 65536)
                        output.write(buffer, 0, n)
                    }
                    output.toByteArray()
                } ?: error("Unable to read preset")
                require(bytes.size <= 65536)
                val json = JSONObject(bytes.toString(Charsets.UTF_8))
                require(json.optString("format") == "SettingsCanvas")
                val e = Config.prefs(this).edit()
                Config.flags.forEach { (k, _) -> if (json.has(k)) e.putBoolean(k, json.getBoolean(k)) }
                Config.numbers.forEach { (k, v) -> if (json.has(k)) e.putInt(k, json.getInt(k).coerceIn(v.low, v.high)) }
                Config.strings.forEach { (k, _) -> if (json.has(k)) e.putString(k, json.getString(k).take(if (k == "rowTitles") 8192 else 160)) }
                e.putString("preset", "Imported").apply()
                Config.notify(this)
            }
            runOnUiThread { if (!isDestroyed) { if (result.isSuccess) { buildUi(); toast("Preset imported") } else toast("Invalid preset file") } }
        }
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Config.initialize(this)
        pickingAvatar = state?.getBoolean("pickingAvatar") ?: false
        setContentView(R.layout.activity_main)
        controls = findViewById(R.id.controls)
        controls.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            val pad = dp(20)
            v.setPadding(pad + bars.left, pad + bars.top, pad + bars.right, pad + bars.bottom)
            insets
        }
        controls.requestApplyInsets()
        buildUi()
    }
    override fun onSaveInstanceState(outState: Bundle) { outState.putBoolean("pickingAvatar", pickingAvatar); super.onSaveInstanceState(outState) }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun text(value: String, size: Int = 14) = TextView(this).apply { text = value; textSize = size.toFloat(); setPadding(0, dp(6), 0, dp(8)) }
    private fun button(parent: LinearLayout, title: String, action: () -> Unit): MaterialButton {
        val b = MaterialButton(this).apply { text = title; isAllCaps = false; setOnClickListener { action() } }
        parent.addView(b, LinearLayout.LayoutParams(-1, -2))
        return b
    }
    private fun section(title: String, expanded: Boolean = false, content: (LinearLayout) -> Unit) {
        val body = column().apply { visibility = if (expanded) View.VISIBLE else View.GONE; setPadding(dp(12), 0, dp(12), dp(14)) }
        button(controls, if (expanded) "$title −" else "$title +") {
            body.visibility = if (body.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            ((body.tag as? MaterialButton))?.text = "$title ${if (body.visibility == View.VISIBLE) "−" else "+"}"
        }.also { body.tag = it }
        controls.addView(body)
        content(body)
    }
    private fun changed(key: String, value: Any) {
        val e = Config.prefs(this).edit().putString("preset", "Custom")
        when (value) { is Boolean -> e.putBoolean(key, value); is Int -> e.putInt(key, value); is String -> e.putString(key, value) }
        e.apply()
        presetButton?.text = "Preset: Custom"
        Config.notify(this)
        updatePreview()
    }
    private fun toggle(parent: LinearLayout, key: String, title: String) {
        parent.addView(MaterialSwitch(this).apply {
            text = title; isChecked = Config.snapshot(this@MainActivity).flag(key)
            setOnCheckedChangeListener { _, value -> changed(key, value) }
        }, LinearLayout.LayoutParams(-1, -2))
    }
    private fun slider(parent: LinearLayout, key: String, title: String, unit: String = " dp") {
        val spec = requireNotNull(Config.numbers[key])
        val value = Config.snapshot(this).number(key)
        val label = text("$title: $value$unit")
        parent.addView(label)
        parent.addView(SeekBar(this).apply {
            min = spec.low; max = spec.high; progress = value; contentDescription = title
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) { label.text = "$title: $value$unit" }
                override fun onStopTrackingTouch(bar: SeekBar) { changed(key, bar.progress) }
            })
        }, LinearLayout.LayoutParams(-1, dp(48)))
    }
    private fun input(parent: LinearLayout, key: String, title: String) {
        val layout = TextInputLayout(this).apply { hint = title; setPadding(0, dp(6), 0, dp(6)) }
        val edit = TextInputEditText(this).apply { setSingleLine(); setText(Config.snapshot(this@MainActivity).value(key)) }
        layout.addView(edit)
        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { changed(key, s.toString().take(160)) }
            override fun afterTextChanged(s: Editable?) {}
        })
        parent.addView(layout, LinearLayout.LayoutParams(-1, -2))
    }
    private fun choice(parent: LinearLayout, key: String, title: String, options: Array<String>) {
        val b = button(parent, "$title: ${options[Config.snapshot(this).number(key).coerceIn(options.indices)]}") {}
        b.setOnClickListener {
            MaterialAlertDialogBuilder(this).setTitle(title).setSingleChoiceItems(options, Config.snapshot(this).number(key)) { dialog, which ->
                changed(key, which); b.text = "$title: ${options[which]}"; dialog.dismiss()
            }.setNegativeButton("Cancel", null).show()
        }
    }
    private fun color(parent: LinearLayout, key: String, title: String) {
        val b = button(parent, "$title: ${Config.snapshot(this).value(key)}") {}
        b.setOnClickListener {
            val edit = EditText(this).apply { setSingleLine(); setText(Config.snapshot(this@MainActivity).value(key)); hint = "#RRGGBB" }
            val dialog = MaterialAlertDialogBuilder(this).setTitle(title).setView(edit).setPositiveButton("Apply", null).setNegativeButton("Cancel", null).create()
            dialog.setOnShowListener {
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val value = edit.text.toString().trim()
                    if (!value.matches(Regex("#[0-9a-fA-F]{6}"))) edit.error = "Use #RRGGBB"
                    else { changed(key, value); b.text = "$title: $value"; dialog.dismiss() }
                }
            }
            dialog.show()
        }
    }
    private fun buildUi() {
        controls.removeAllViews()
        controls.addView(text("Settings Canvas", 30))
        controls.addView(text("1.1.0 · Vector · Settings homepage only"))
        controls.addView(text("Changes update Settings live. The greeting, search and banner scroll away with the page."))
        presetButton = button(controls, "Preset: ${Config.snapshot(this).value("preset")}") {
            MaterialAlertDialogBuilder(this).setTitle("Choose a preset").setItems(Presets.names) { _, which ->
                Presets.apply(this, Presets.names[which]); buildUi(); toast("Preset applied")
            }.setNegativeButton("Cancel", null).show()
        }
        toggle(controls, "master", "Enable Settings customization")
        section("Live preview", true) { body ->
            previewHeader = HomeHeader(this)
            previewRows = column()
            body.addView(previewHeader); body.addView(previewRows)
            body.addView(text("Preview uses your chosen image, colors and typography. Native categories remain those supplied by your ROM.", 12))
        }
        section("Homepage and greeting") { body ->
            toggle(body, "customHomepage", "Use the scrolling custom homepage header")
            toggle(body, "showGreeting", "Show greeting")
            toggle(body, "timeGreeting", "Greeting follows time of day")
            input(body, "name", "Your display name")
            input(body, "title", "Custom greeting, optional")
            toggle(body, "showSubtitle", "Show subtitle")
            input(body, "subtitle", "Subtitle")
            slider(body, "greetingSize", "Greeting text size", " sp")
            slider(body, "subtitleSize", "Subtitle text size", " sp")
            slider(body, "greetingGap", "Subtitle spacing")
            slider(body, "topSpace", "Space below status bar")
            toggle(body, "hideSuggestions", "Hide homepage suggestions")
            toggle(body, "hideScrollBar", "Hide homepage scroll bar")
        }
        section("Search and avatar") { body ->
            toggle(body, "hideSearch", "Hide search")
            input(body, "searchHint", "Search placeholder")
            slider(body, "searchHeight", "Search height")
            toggle(body, "hideAvatar", "Hide avatar")
            slider(body, "avatarSize", "Avatar diameter")
            button(body, "Choose avatar image") { pickingAvatar = true; picker.launch("image/*") }
            button(body, "Remove custom avatar") { removeImage(true) }
        }
        section("Banner and image quality") { body ->
            toggle(body, "enabled", "Show device banner")
            button(body, "Choose original banner image") { pickingAvatar = false; picker.launch("image/*") }
            button(body, "Use built-in vector waves") { removeImage(false) }
            body.addView(text("Original bytes are retained. Re-select your original photo once if it was imported in v1.0. Images cannot gain detail that is missing from the source.", 12))
            slider(body, "height", "Banner height")
            slider(body, "radius", "Banner corner radius")
            slider(body, "margin", "Header side margins")
            slider(body, "bannerGap", "Gap below banner")
            slider(body, "dim", "Dark overlay", "%")
            slider(body, "bannerBorder", "Border thickness")
            slider(body, "focusX", "Horizontal crop position", "%")
            slider(body, "focusY", "Vertical crop position", "%")
            slider(body, "zoom", "Image zoom", "%")
            slider(body, "imageQuality", "Decode resolution", "%")
            toggle(body, "showBannerTitle", "Show device name on banner")
            input(body, "bannerTitle", "Device name, blank for actual device")
            slider(body, "bannerTextSize", "Device name text size", " sp")
            choice(body, "bannerAlign", "Device name alignment", arrayOf("Start", "Center", "End"))
            toggle(body, "bannerShadow", "Device name text shadow")
        }
        section("Cards and layout") { body ->
            toggle(body, "cards", "Rounded cards")
            toggle(body, "groupCards", "Group related categories")
            toggle(body, "referenceOrder", "Reference category order")
            slider(body, "cardRadius", "Card corner radius")
            slider(body, "cardMargin", "List side margins")
            slider(body, "rowHeight", "Minimum row height")
            slider(body, "rowPadding", "Row inner padding")
            slider(body, "rowGap", "Gap between joined rows")
            slider(body, "groupGap", "Gap between groups")
            slider(body, "cardBorder", "Card border thickness")
            toggle(body, "hideSummaries", "Hide category summaries")
        }
        section("Icons and typography") { body ->
            toggle(body, "coloredIcons", "Colorful category icons")
            toggle(body, "whiteIcons", "White icon glyphs")
            slider(body, "iconSize", "Icon size")
            choice(body, "iconShape", "Icon background", arrayOf("Circle", "Squircle", "Soft square"))
            choice(body, "font", "Font family", arrayOf("System", "Rounded", "Medium", "Condensed"))
            slider(body, "titleSize", "Category title size", " sp")
            slider(body, "summarySize", "Category summary size", " sp")
            toggle(body, "boldTitles", "Bold category titles")
        }
        section("Colors") { body ->
            toggle(body, "useCustomColors", "Use custom colors")
            toggle(body, "followSystem", "Adapt to system light mode")
            listOf("pageColor" to "Page", "cardColor" to "Cards", "accentColor" to "Accent", "titleColor" to "Titles", "summaryColor" to "Summaries", "searchColor" to "Search", "borderColor" to "Banner border", "bannerTextColor" to "Banner text").forEach { color(body, it.first, it.second) }
        }
        section("Rename categories") { body ->
            body.addView(text("Rename visible homepage entries. Leave blank to keep the ROM title."))
            val names = arrayOf("Network & internet", "Connected devices", "Display", "Wallpaper & style", "Apps", "Notifications", "Sound", "Battery", "Storage", "Security", "Privacy", "Location", "Accessibility", "Accounts", "System", "About device")
            val keys = arrayOf("network", "connected_devices", "display", "wallpaper", "apps", "notifications", "sound", "battery", "storage", "security", "privacy", "location", "accessibility", "accounts", "system", "about_device")
            names.forEachIndexed { i, title ->
                button(body, title) {
                    val key = "top_level_${keys[i]}"
                    val json = runCatching { JSONObject(Config.snapshot(this).value("rowTitles")) }.getOrDefault(JSONObject())
                    val edit = EditText(this).apply { setSingleLine(); hint = title; setText(json.optString(key)) }
                    MaterialAlertDialogBuilder(this).setTitle(title).setView(edit).setPositiveButton("Apply") { _, _ ->
                        json.put(key, edit.text.toString().trim().take(80)); changed("rowTitles", json.toString())
                    }.setNegativeButton("Cancel", null).show()
                }
            }
        }
        section("Saved presets") { body ->
            button(body, "Export current preset") { export.launch("SettingsCanvas-preset.json") }
            button(body, "Import preset") { importPreset.launch(arrayOf("application/json", "text/plain")) }
            button(body, "Reset appearance to Reference") {
                MaterialAlertDialogBuilder(this).setTitle("Reset appearance?").setMessage("Your selected images and personal text will be kept.").setPositiveButton("Reset") { _, _ -> Presets.apply(this, "Reference"); buildUi() }.setNegativeButton("Cancel", null).show()
            }
        }
        button(controls, "Open Settings") { runCatching { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) } }
        val restart = button(controls, "Restart Settings") {}
        restart.setOnClickListener { restartSettings(restart) }
        updatePreview()
    }
    private fun removeImage(targetAvatar: Boolean) {
        worker.execute {
            val name = if (targetAvatar) "avatar" else "image"
            File(filesDir, "$name.original").delete()
            if (!targetAvatar) File(filesDir, "header.png").delete()
            Config.prefs(this).edit().putLong(if (targetAvatar) "avatarVersion" else "imageVersion", System.currentTimeMillis()).apply()
            Config.notify(this)
            runOnUiThread { if (!isDestroyed) updatePreview() }
        }
    }
    private fun updatePreview() {
        if (!::previewHeader.isInitialized || isDestroyed) return
        val b = Config.snapshot(this)
        val width = (resources.displayMetrics.widthPixels - dp(64 + b.number("margin") * 2)).coerceAtLeast(dp(120))
        val height = dp(b.number("height"))
        val key = "${b.getLong("imageVersion")}:${b.getLong("avatarVersion")}:$width:$height:${b.number("focusX")}:${b.number("focusY")}:${b.number("zoom")}:${b.number("imageQuality")}:${b.number("avatarSize")}"
        renderPreview(b)
        if (key == previewKey) return
        previewKey = key
        val ticket = ++previewGeneration
        worker.execute {
            val picture = Images.load(this, false, width, height, b)
            val face = Images.load(this, true, dp(b.number("avatarSize")), dp(b.number("avatarSize")), b)
            runOnUiThread {
                if (isDestroyed || ticket != previewGeneration) { picture?.recycle(); face?.recycle() }
                else { banner = picture; avatar = face; renderPreview(Config.snapshot(this)) }
            }
        }
    }
    private fun renderPreview(b: Bundle) {
        previewHeader.bind(b, banner, avatar)
        previewHeader.setBackgroundColor(Palette(this, b).page)
        previewRows.removeAllViews()
        previewRows.setBackgroundColor(Palette(this, b).page)
        val styler = RowStyler()
        listOf("Network & internet" to "Mobile, Wi-Fi, hotspot", "Connected devices" to "Bluetooth, pairing").forEachIndexed { i, (title, summary) ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
            val icon = ImageView(this).apply { id = android.R.id.icon; setImageResource(if (i == 0) android.R.drawable.ic_menu_share else android.R.drawable.ic_menu_manage) }
            row.addView(icon, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(14) })
            row.addView(column().apply {
                addView(TextView(this@MainActivity).apply { id = android.R.id.title; text = title })
                addView(TextView(this@MainActivity).apply { id = android.R.id.summary; text = summary })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            previewRows.addView(row, LinearLayout.LayoutParams(-1, -2).apply { marginStart = dp(b.number("cardMargin")); marginEnd = marginStart })
            styler.apply(row, if (i == 0) "top_level_network" else "top_level_connected_devices", i == 0, i == 1, b, previewGeneration, i == 0)
        }
    }
    private fun restartSettings(button: View) {
        button.isEnabled = false
        worker.execute {
            val success = runCatching {
                val p = ProcessBuilder("su", "-c", "am force-stop com.android.settings").redirectErrorStream(true).redirectOutput(File(cacheDir, "restart.log")).start()
                if (!p.waitFor(12, TimeUnit.SECONDS)) { p.destroyForcibly(); false } else p.exitValue() == 0
            }.getOrDefault(false)
            runOnUiThread {
                if (!isDestroyed) {
                    button.isEnabled = true
                    if (success) { runCatching { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) }; toast("Settings restarted") }
                    else toast("Root access denied or unavailable; live updates still work")
                }
            }
        }
    }
    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_LONG).show()
    override fun onDestroy() { worker.shutdown(); super.onDestroy() }
}
