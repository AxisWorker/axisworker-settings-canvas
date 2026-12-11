package dev.gui.settingscanvas

import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import android.content.res.ColorStateList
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
    private lateinit var history: StudioHistory
    private var apkVersion = 0L
    private var comparing = false
    private var recoveryDisplayed = false
    private var contrastStatus: TextView? = null
    private var fontSample: EditText? = null
    private var skipHistory = false
    private val historyListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key in Config.flags || key in Config.numbers || key in Config.strings || key == "recoveryActive") {
            val next = StudioState.json(Config.snapshot(this))
            if (!skipHistory && !(key == "recoveryActive" || (key == "master" && Config.prefs(this).getBoolean("recoveryActive", false)))) history.record(next)
            val record = !skipHistory
            worker.execute { runCatching {
                StudioState.save(applicationContext, next, apkVersion)
                if (record) StudioArchive.record(applicationContext, next)
            } }
        }
    }
    private val pickFont = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) worker.execute {
            val result = runCatching { StudioFonts.import(this, uri) }
            runOnUiThread {
                if (!isDestroyed) {
                    if (result.isSuccess) showPage("Icons and typography")
                    else toast("Choose a valid TTF or OTF font under 12 MB")
                }
            }
        }
    }
    private val exportPack = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) worker.execute {
            val result = runCatching { CanvasPack.write(this, uri) }
            runOnUiThread { if (!isDestroyed) toast(if (result.isSuccess) "ZIP exported" else "Could not export ZIP") }
        }
    }
    private val importPack = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) worker.execute {
            val archive = runCatching { CanvasPack.open(this, uri) }.getOrNull()
            runOnUiThread {
                if (isDestroyed) archive?.close()
                else if (archive == null) toast("Invalid or oversized Settings Canvas ZIP")
                else chooseRestoreSections(archive)
            }
        }
    }
    private val pickIconZip = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importIcons(uri, false)
    }
    private val pickIconFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) importIcons(uri, true)
    }
    private val exportDiagnostics = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) worker.execute {
            val saved = runCatching {
                requireNotNull(contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write(Diagnostics.report(this)) }
            }.isSuccess
            runOnUiThread { if (!isDestroyed) toast(if (saved) "Report exported" else "Could not export report") }
        }
    }
    private val pickQuotes = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) worker.execute {
            val lines = runCatching {
                requireNotNull(contentResolver.openInputStream(uri)).use {
                    val bytes = it.readNBytes(48_001)
                    require(bytes.size <= 48_000)
                    bytes.toString(Charsets.UTF_8).lineSequence().map(String::trim).filter(String::isNotEmpty)
                        .take(300).map { it.take(160) }.joinToString("\n").take(Config.textLimit("greetingQuotes"))
                }
            }.getOrNull()
            runOnUiThread {
                if (!isDestroyed) {
                    if (lines.isNullOrBlank()) toast("Choose a non-empty UTF-8 text file")
                    else { changed("greetingQuotes", lines); showPage("Homepage and greeting") }
                }
            }
        }
    }
    private var categoryIconTarget = ""
    private val pickCategoryIcon = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val target = categoryIconTarget
        if (uri != null && target.isNotEmpty()) worker.execute {
            val ok = runCatching { CategoryIcons.replaceCategory(this, target, uri) }.isSuccess
            runOnUiThread { if (!isDestroyed) {
                if (ok) showPage("Icons and typography") else toast("Could not replace category icon")
            } }
        }
    }
    private val pickBannerVideo = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) worker.execute {
            val imported = runCatching { VideoBanner.import(this, uri) }.isSuccess
            runOnUiThread { if (!isDestroyed) {
                if (imported) showPage("Banner and image quality")
                else toast("Choose a valid MP4, up to 30 seconds, 1920 px and 24 MB")
            } }
        }
    }
    private val pickRotation = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) worker.execute {
            val result = runCatching { RotatingBanner.import(this, uris) }
            runOnUiThread { if (!isDestroyed) {
                if (result.isSuccess) { toast("Saved up to three rotation images"); updatePreview() }
                else toast("Choose valid images under 12 MB each")
            } }
        }
    }
    private var pickingAvatar = false
    private var pickingWallpaper = false
    private var previewWallpaper: android.graphics.Bitmap? = null
    private var demoMotion: HomeMotion? = null
    private var transitionPreview: TransitionPreview? = null
    private var demoEffects: EffectsScene? = null
    private var previewGeneration = 0
    private var banner: Drawable? = null
    private var avatar: Drawable? = null
    private var previewKey = ""
    private lateinit var controls: LinearLayout
    private lateinit var previewHeader: HomeHeader
    private lateinit var previewRows: LinearLayout
    private var presetButton: MaterialButton? = null
    private data class Panel(val title: String, val render: (LinearLayout) -> Unit)
    private val panels = linkedMapOf<String, Panel>()
    private var currentPage = "Home"
    private var dashboardCards = emptyList<View>()
    private var pageHeading: View? = null
    private var pageArtwork: View? = null
    private var studioRows = emptyList<View>()
    private var motionConfig = Bundle()
    private var dashboardOffset = 0
    private var navigationEpoch = 0
    private var sliderTracking = false
    private lateinit var backCallback: OnBackPressedCallback
    private val scrollListener = android.view.ViewTreeObserver.OnScrollChangedListener {
        if (::previewHeader.isInitialized && previewHeader.isShown) previewHeader.updatePlayback()
        updateStudioScroll()
    }
    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val target = pickingAvatar
            val wallpaper = pickingWallpaper
            pickingWallpaper = false
            worker.execute {
                val result = runCatching { Images.import(this, uri, target, wallpaper) }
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
                Config.strings.forEach { (k, _) -> if (json.has(k)) e.putString(k, json.getString(k).take(Config.textLimit(k))) }
                e.putString("preset", "Imported").apply()
                Config.notify(this)
            }
            runOnUiThread { if (!isDestroyed) { if (result.isSuccess) { buildUi(); toast("Preset imported") } else toast("Invalid preset file") } }
        }
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val openingState = StudioState.json(Config.snapshot(this))
        val upgradingLegacy = Config.prefs(this).getInt("schema", 0) >= 2
        Config.initialize(this)
        categoryIconTarget = state?.getString("categoryIconTarget").orEmpty()
        history = StudioHistory(this)
        apkVersion = StudioState.version(this).longVersionCode
        val checkpoint = history.current
        worker.execute {
            runCatching {
                if (upgradingLegacy && StudioState.read(StudioState.checkpoint(this)) == null &&
                    StudioState.read(StudioState.previous(this)) == null) {
                    StudioState.write(StudioState.previous(this), JSONObject().put("appearance", openingState))
                }
                StudioState.prepare(this, checkpoint, apkVersion)
            }
        }
        Config.prefs(this).registerOnSharedPreferenceChangeListener(historyListener)
        pickingAvatar = state?.getBoolean("pickingAvatar") ?: false
        pickingWallpaper = state?.getBoolean("pickingWallpaper") ?: false
        setContentView(R.layout.activity_main)
        controls = findViewById(R.id.controls)
        findViewById<View>(R.id.studio_shell).setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        findViewById<View>(R.id.studio_shell).requestApplyInsets()
        currentPage = state?.getString("currentPage") ?: "Home"
        backCallback = object : OnBackPressedCallback(currentPage != "Home") {
            override fun handleOnBackPressed() { showPage("Home") }
        }
        onBackPressedDispatcher.addCallback(this, backCallback)
        findViewById<ScrollView>(R.id.scroll).viewTreeObserver.addOnScrollChangedListener(scrollListener)
        buildUi()
        handleLauncherShortcut(intent)
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleLauncherShortcut(intent) }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("categoryIconTarget", categoryIconTarget); outState.putBoolean("pickingAvatar", pickingAvatar); outState.putBoolean("pickingWallpaper", pickingWallpaper); outState.putString("currentPage", currentPage); super.onSaveInstanceState(outState) }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun text(value: String, size: Int = 14) = TextView(this).apply { text = value; textSize = size.toFloat(); setTextColor(StudioColors(this@MainActivity).text); setPadding(0, dp(6), 0, dp(8)) }
    private fun button(parent: LinearLayout, title: String, action: () -> Unit): MaterialButton {
        val b = MaterialButton(this).apply {
            val c = StudioColors(this@MainActivity)
            tag = title
            text = title; isAllCaps = false; cornerRadius = dp(20)
            backgroundTintList = ColorStateList.valueOf(c.raised); setTextColor(c.text)
            setPadding(dp(16), dp(6), dp(16), dp(6)); minHeight = dp(52)
            setOnClickListener { action() }
        }
        parent.addView(b, LinearLayout.LayoutParams(-1, -2))
        return b
    }
    private fun section(title: String, expanded: Boolean = false, content: (LinearLayout) -> Unit) {
        panels[title] = Panel(title, content)
    }
    private fun showPage(page: String) {
        comparing = false
        contrastStatus = null
        fontSample = null
        transitionPreview?.close()
        transitionPreview = null
        demoMotion?.active(false)
        demoEffects?.active(false)
        demoEffects = null
        demoMotion = null
        motionDemoScroll = null
        motionDemoRows = emptyList()
        if (::previewHeader.isInitialized) previewHeader.clearImages()
        val scroller = findViewById<ScrollView>(R.id.scroll)
        val returning = page == "Home" && currentPage != "Home"
        if (page != "Home" && currentPage == "Home") dashboardOffset = scroller.scrollY
        val epoch = ++navigationEpoch
        pageHeading = null
        pageArtwork = null
        studioRows = emptyList()
        dashboardCards = emptyList()
        motionConfig = Config.snapshot(this)
        currentPage = if (page == "Home" || panels.containsKey(page)) page else "Home"
        controls.removeAllViews()
        val c = StudioColors(this)
        findViewById<ScrollView>(R.id.scroll).setBackgroundColor(c.background)
        backCallback.isEnabled = currentPage != "Home"
        val bar = findViewById<LinearLayout>(R.id.studio_bar)
        bar.removeAllViews()
        bar.gravity = android.view.Gravity.CENTER_VERTICAL
        bar.setPadding(dp(20), dp(6), dp(20), dp(6))
        if (currentPage != "Home") {
            bar.addView(ImageButton(this).apply {
                contentDescription = "Back"
                setImageDrawable(studioIcon(this@MainActivity, "back", c.text))
                touchBackground(shape(c.surface, dp(17).toFloat()))
                setOnClickListener { showPage("Home") }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        bar.addView(text(if (currentPage == "Home") "SETTINGS CANVAS" else currentPage, 15).apply {
            setPadding(dp(if (currentPage == "Home") 0 else 14), 0, 0, 0)
            gravity = android.view.Gravity.CENTER_VERTICAL
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        if (currentPage == "Home") {
            controls.addView(text("Studio", 48))
            Diagnostics.startupNote(this)?.let { controls.addView(text(it, 14)) }
            recoveryDisplayed = Config.prefs(this).getBoolean("recoveryActive", false)
            if (recoveryDisplayed) {
                controls.addView(text("Recovery mode paused customization after three consecutive Settings crashes. You can re-enable it below.", 15))
            }
            button(controls, "Find a control") { searchControls() }
            favoriteControls().forEach { (page, title) ->
                button(controls, "★ $title") { openControl(page, title) }.setOnLongClickListener {
                    toggleFavoriteControl(page, title)
                    showPage("Home")
                    true
                }
            }
            favorites().forEach { favorite ->
                if (panels.containsKey(favorite)) button(controls, "★ $favorite") { showPage(favorite) }
            }
            toggle(controls, "master", "Enable customization")
            val dashboard = StudioDashboard(this, { showPage(it) }, { restartSettings(it) })
            dashboard.render(controls)
            dashboardCards = dashboard.animated
        } else {
            button(controls, if (currentPage in favorites()) "Remove from favorites" else "Add to favorites") {
                val current = currentPage
                val saved = favorites().toMutableList()
                if (!saved.remove(current)) saved.add(current)
                getSharedPreferences("studio-favorites", 0).edit().putString("pages", org.json.JSONArray(saved).toString()).apply()
                showPage(current)
            }
            val historyRow = LinearLayout(this)
            val undo = button(historyRow, "Undo") { replayEdit(history.undo()) }
            val redo = button(historyRow, "Redo") { replayEdit(history.redo()) }
            listOf(undo, redo).forEach { it.layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
            controls.addView(historyRow)
            val heading = text(currentPage, 38).apply { setPadding(0, dp(20), 0, dp(16)) }
            pageHeading = heading
            controls.addView(heading)
            val artwork = StudioArtwork(this, currentPage)
            pageArtwork = artwork
            controls.addView(artwork, LinearLayout.LayoutParams(-1, dp(126)).apply { bottomMargin = dp(20) })
            controls.addView(text(if (currentPage == "Live preview") "APPEARANCE" else "CONTROLS", 13).apply { letterSpacing = 0.13f; setTextColor(c.secondary) })
            val body = column()
            controls.addView(body, LinearLayout.LayoutParams(-1, -2))
            if (currentPage !in listOf("Live preview", "About", "Advanced", "Presets", "Saved presets", "Effects")) {
                val preview = column().apply { visibility = View.GONE }
                button(body, "Show / hide live preview") {
                    preview.visibility = if (preview.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                    if (preview.visibility == View.VISIBLE) updatePreview() else previewHeader.updatePlayback(false)
                }
                previewHeader = HomeHeader(this)
                previewRows = column()
                preview.addView(previewHeader); preview.addView(previewRows)
                body.addView(preview)
            }
            panels[currentPage]?.render?.invoke(body)
            if (currentPage == "Live preview") updatePreview()
            studioRows = (0 until body.childCount).map(body::getChildAt)
        }
        scroller.post {
            if (epoch != navigationEpoch) return@post
            scroller.scrollTo(0, if (returning) dashboardOffset else 0)
            updateStudioScroll()
            val entry = if (currentPage == "Home") dashboardCards else listOfNotNull(pageHeading, pageArtwork) + studioRows
            if (motionConfig.flag("pageMotion")) StudioMotion.enter(entry.filter { it.isShown && it.top < scroller.height }, motionConfig, returning)
        }
    }
    private fun updateStudioScroll() {
        val scroll = findViewById<ScrollView>(R.id.scroll)
        StudioMotion.scroll(scroll, pageHeading, pageArtwork, dashboardCards, motionConfig)
    }
    private fun changed(key: String, value: Any) {
        val e = Config.prefs(this).edit().putString("preset", "Custom")
        val stats = getSharedPreferences("studio-usage", 0)
        stats.edit().putInt(key, (stats.getInt(key, 0) + 1).coerceAtMost(100_000)).apply()
        if (key == "master" && value == true) e.putBoolean("recoveryActive", false)
            .putLong("recoverySince", System.currentTimeMillis())
        when (value) { is Boolean -> e.putBoolean(key, value); is Int -> e.putInt(key, value); is String -> e.putString(key, value.take(Config.textLimit(key))) }
        e.apply()
        presetButton?.text = "Preset: Custom"
        motionConfig = Config.snapshot(this)
        refreshMotionDemo()
        refreshContrastStatus()
        fontSample?.typeface = motionConfig.font(this)
        transitionPreview?.update(motionConfig)
        if (key.startsWith("fx") || key == "motionEnabled" || key == "respectPowerSaver") refreshEffectsDemo()
        Config.notify(this)
        updatePreview()
        if (key == "master" && value == true && recoveryDisplayed && currentPage == "Home") showPage("Home")
    }
    private fun toggle(parent: LinearLayout, key: String, title: String) {
        parent.addView(MaterialSwitch(this).apply {
            val c = StudioColors(this@MainActivity)
            minHeight = dp(62)
            textSize = 16f
            setTextColor(c.text)
            setPadding(dp(2), 0, dp(4), 0)
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            trackTintList = ColorStateList(states, intArrayOf(c.text, c.raised))
            thumbTintList = ColorStateList(states, intArrayOf(c.background, c.secondary))
            tag = title
            text = title; isChecked = Config.snapshot(this@MainActivity).flag(key)
            setOnCheckedChangeListener { _, value -> changed(key, value) }
        }, LinearLayout.LayoutParams(-1, -2))
    }
    private fun slider(parent: LinearLayout, key: String, title: String, unit: String = " dp") {
        val spec = requireNotNull(Config.numbers[key])
        val value = Config.snapshot(this).number(key)
        val c = StudioColors(this)
        val bar = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL; tag = title }
        bar.addView(text(title, 16), LinearLayout.LayoutParams(0, -2, 1f))
        val badge = TextView(this).apply {
            gravity = android.view.Gravity.CENTER
            setTextColor(c.text)
            text = "$value$unit"
            background = shape(c.raised, dp(18).toFloat())
            setPadding(dp(12), 0, dp(12), 0)
        }
        bar.addView(badge, LinearLayout.LayoutParams(-2, dp(42)))
        parent.addView(bar)
        val slider = com.google.android.material.slider.Slider(this).apply {
            valueFrom = spec.low.toFloat()
            valueTo = spec.high.toFloat()
            stepSize = 1f
            this.value = value.toFloat()
            trackHeight = dp(9)
            thumbRadius = dp(9)
            trackActiveTintList = ColorStateList.valueOf(c.text)
            trackInactiveTintList = ColorStateList.valueOf(c.raised)
            thumbTintList = ColorStateList.valueOf(c.text)
            contentDescription = title
            addOnChangeListener { _, step, fromUser ->
                badge.text = "${step.toInt()}$unit"
                if (fromUser && sliderTracking && (key == "blurIntensity" || key.startsWith("spring"))) {
                    transitionPreview?.update(Bundle(motionConfig).apply { putInt(key, step.toInt()) })
                }
                if (fromUser && !sliderTracking) changed(key, step.toInt())
            }
            addOnSliderTouchListener(object : com.google.android.material.slider.Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: com.google.android.material.slider.Slider) { sliderTracking = true }
                override fun onStopTrackingTouch(slider: com.google.android.material.slider.Slider) {
                    sliderTracking = false
                    changed(key, slider.value.toInt())
                }
            })
        }
        badge.contentDescription = "Reset $title to default"
        badge.setOnClickListener { slider.value = spec.default.toFloat(); changed(key, spec.default) }
        parent.addView(slider, LinearLayout.LayoutParams(-1, dp(54)).apply { bottomMargin = dp(8) })
    }
    private fun input(parent: LinearLayout, key: String, title: String) {
        val layout = TextInputLayout(this).apply { tag = title; hint = title; setPadding(0, dp(6), 0, dp(6)) }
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
        parent.addView(text(title, 16).apply { tag = title })
        val c = StudioColors(this)
        val strip = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(this)
        strip.addView(row)
        val chips = mutableListOf<MaterialButton>()
        fun select(index: Int) {
            chips.forEachIndexed { i, chip ->
                val selected = i == index
                chip.isSelected = selected
                chip.backgroundTintList = ColorStateList.valueOf(if (selected) c.text else c.raised)
                chip.setTextColor(if (selected) c.background else c.text)
            }
            chips.getOrNull(index)?.let { chip -> strip.post { strip.smoothScrollTo((chip.left - (strip.width - chip.width) / 2).coerceAtLeast(0), 0) } }
        }
        options.forEachIndexed { index, label ->
            val chip = MaterialButton(this).apply {
                text = label
                isAllCaps = false
                cornerRadius = dp(16)
                setOnClickListener { select(index); changed(key, index) }
            }
            chips.add(chip)
            row.addView(chip, LinearLayout.LayoutParams(-2, dp(53)).apply { marginEnd = dp(7) })
        }
        parent.addView(strip, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        select(Config.snapshot(this).number(key))
    }
    private fun color(parent: LinearLayout, key: String, title: String) {
        val selected = runCatching { android.graphics.Color.parseColor(Config.snapshot(this).value(key)) }.getOrDefault(android.graphics.Color.WHITE)
        val button = button(parent, title) {}
        fun swatch(value: Int) {
            val drawable = shape(value, dp(9).toFloat(), dp(1), 0x66888888).apply { setBounds(0, 0, dp(28), dp(28)) }
            button.setCompoundDrawablesRelative(null, null, drawable, null)
            button.compoundDrawablePadding = dp(12)
        }
        swatch(selected)
        button.setOnClickListener {
            ColorPicker.show(this, title, Config.snapshot(this).value(key)) { value ->
                rememberColor(value)
                changed(key, value)
                swatch(android.graphics.Color.parseColor(value))
            }
        }
    }
    private fun multiline(key: String, title: String, hint: String) {
        val value = EditText(this).apply {
            setText(Config.snapshot(this@MainActivity).value(key))
            this.hint = hint
            minLines = 4
            maxLines = 10
        }
        MaterialAlertDialogBuilder(this).setTitle(title).setView(value).setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ -> changed(key, value.text.toString()) }.show()
    }

    private fun report() {
        val details = TextView(this).apply {
            text = Diagnostics.report(this@MainActivity)
            setTextIsSelectable(true)
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }
        val content = ScrollView(this).apply { addView(details) }
        MaterialAlertDialogBuilder(this).setTitle("Settings Canvas diagnostics").setView(content)
            .setNeutralButton("Export report") { _, _ -> exportDiagnostics.launch("SettingsCanvas-Diagnostics.txt") }
            .setPositiveButton("Close", null).show()
    }

    private fun choosePalette(body: LinearLayout) {
        button(body, "Named palettes and color-vision palettes") {
            val names = VisualExtras.palettes.keys.toTypedArray()
            MaterialAlertDialogBuilder(this).setTitle("Apply a color palette").setItems(names) { _, which ->
                val settings = JSONObject().put("preset", "Custom").put("useCustomColors", true).put("followSystem", false)
                VisualExtras.colorKeys.zip(VisualExtras.palettes.getValue(names[which])).forEach { (key, value) -> settings.put(key, value) }
                StudioState.apply(this, settings)
                showPage("Colors")
            }.show()
        }
        button(body, "Edit and save a named palette") { paletteEditor() }
        button(body, "Color history") { recentColors() }
        button(body, "Pick accent from the background photo") { eyedropper() }
    }

    private fun paletteEditor() {
        val values = JSONObject()
        val original = Config.snapshot(this)
        val form = column().apply { setPadding(dp(18), 0, dp(18), 0) }
        val name = EditText(this).apply { hint = "Palette name"; setSingleLine() }
        form.addView(name)
        VisualExtras.colorKeys.forEach { key ->
            val label = button(form, "$key · ${original.value(key)}") {}
            label.setOnClickListener {
                ColorPicker.show(this, key, values.optString(key, original.value(key))) {
                    values.put(key, it)
                    rememberColor(it)
                    label.text = "$key · $it"
                }
            }
        }
        val dialog = MaterialAlertDialogBuilder(this).setTitle("Palette editor")
            .setView(ScrollView(this).apply { addView(form) }).setNegativeButton("Cancel", null)
            .setNeutralButton("Saved palettes") { _, _ -> savedPalettes() }
            .setPositiveButton("Save") { _, _ ->
                val key = name.text.toString().trim().take(40)
                if (key.isEmpty()) { toast("Give the palette a name"); return@setPositiveButton }
                val prefs = getSharedPreferences("canvas-palettes", 0)
                if (prefs.all.size >= 24 && !prefs.contains(key)) { toast("Saved palette limit reached"); return@setPositiveButton }
                VisualExtras.colorKeys.forEach { if (!values.has(it)) values.put(it, original.value(it)) }
                prefs.edit().putString(key, values.toString()).apply()
                toast("Saved $key")
            }.create()
        dialog.show()
    }

    private fun savedPalettes() {
        val p = getSharedPreferences("canvas-palettes", 0)
        val names = p.all.keys.sorted().toTypedArray()
        if (names.isEmpty()) { toast("No saved palettes"); return }
        MaterialAlertDialogBuilder(this).setTitle("Saved palettes").setItems(names) { _, index ->
            val name = names[index]
            val colors = JSONObject(p.getString(name, "{}").orEmpty())
            MaterialAlertDialogBuilder(this).setTitle(name)
                .setPositiveButton("Apply") { _, _ ->
                    StudioState.apply(this, colors.put("useCustomColors", true).put("followSystem", false).put("preset", "Custom"))
                    showPage("Colors")
                }.setNeutralButton("Delete") { _, _ -> p.edit().remove(name).apply() }.setNegativeButton("Cancel", null).show()
        }.show()
    }

    private fun rememberColor(color: String) {
        val prefs = getSharedPreferences("canvas-colors", 0)
        val recent = prefs.getString("history", "").orEmpty().lineSequence().filter(String::isNotBlank).toList()
        prefs.edit().putString("history", (listOf(color) + recent).distinct().take(10).joinToString("\n")).apply()
    }

    private fun recentColors() {
        val colors = getSharedPreferences("canvas-colors", 0).getString("history", "").orEmpty()
            .lineSequence().filter(String::isNotBlank).toList().toTypedArray()
        if (colors.isEmpty()) { toast("Pick a color first"); return }
        MaterialAlertDialogBuilder(this).setTitle("Use a recent color as the accent").setItems(colors) { _, which ->
            changed("accentColor", colors[which])
            showPage("Colors")
        }.show()
    }

    private fun eyedropper() {
        worker.execute {
            val photo = Images.wallpaper(this)
            runOnUiThread {
                if (isDestroyed) { photo?.recycle(); return@runOnUiThread }
                if (photo == null) { toast("Choose a background photo first"); return@runOnUiThread }
                val image = ImageView(this).apply {
                    setImageBitmap(photo)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    adjustViewBounds = true
                    contentDescription = "Background photo color picker"
                }
                val dialog = MaterialAlertDialogBuilder(this).setTitle("Tap a color in your photo").setView(image)
                    .setNegativeButton("Close", null).create()
                image.setOnTouchListener { _, event ->
                    if (event.actionMasked == android.view.MotionEvent.ACTION_UP) {
                        val inverse = android.graphics.Matrix()
                        val point = floatArrayOf(event.x, event.y)
                        if (image.imageMatrix.invert(inverse)) {
                            inverse.mapPoints(point)
                            val x = point[0].toInt()
                            val y = point[1].toInt()
                            if (x in 0 until photo.width && y in 0 until photo.height) {
                                val color = String.format(java.util.Locale.ROOT, "#%06X", photo.getPixel(x, y) and 0xFFFFFF)
                                rememberColor(color)
                                changed("accentColor", color)
                                image.performClick()
                                dialog.dismiss()
                                showPage("Colors")
                            }
                        }
                    }
                    true
                }
                dialog.setOnDismissListener { image.setImageDrawable(null) }
                dialog.show()
            }
        }
    }

    private fun editSearchAliases() {
        val choices = SettingsLinks.titles
        MaterialAlertDialogBuilder(this).setTitle("Choose a Settings shortcut").setItems(choices) { _, which ->
            val label = choices[which]
            val aliases = ItemRules.json(Config.snapshot(this), "searchAliases")
            val field = EditText(this).apply { hint = "Keywords, separated by spaces"; setSingleLine(); setText(aliases.optString(label)) }
            MaterialAlertDialogBuilder(this).setTitle(label).setView(field).setNegativeButton("Cancel", null)
                .setPositiveButton("Save") { _, _ ->
                    val input = field.text.toString().trim().take(80)
                    if (input.isEmpty()) aliases.remove(label) else aliases.put(label, input)
                    changed("searchAliases", aliases.toString())
                }.show()
        }.show()
    }

    private fun quickEdit() {
        val body = column().apply { setPadding(dp(16), 0, dp(16), 0) }
        toggle(body, "master", "Enable customization")
        toggle(body, "enabled", "Show banner")
        toggle(body, "highContrast", "High contrast")
        toggle(body, "fxEnabled", "Enable effects")
        toggle(body, "reducedMotion", "Reduce motion")
        slider(body, "height", "Banner height")
        slider(body, "wallpaperDim", "Background dim", "%")
        MaterialAlertDialogBuilder(this).setTitle("Quick editing")
            .setView(ScrollView(this).apply { addView(body) }).setPositiveButton("Close", null).show()
    }

    private fun editorTour() {
        val steps = listOf(
            Triple("Banner and image quality", "Full-screen crop, still images and silent video", "Banner"),
            Triple("Cards and layout", "Density, spacing, grouping and per-category styles", "Cards"),
            Triple("Colors", "Palette editor, contrast and appearance schedules", "Colors"),
            Triple("Effects", "Tune particles, title shine and card edges with a live preview", "Effects")
        )
        fun step(index: Int) {
            val (page, guide, heading) = steps[index]
            MaterialAlertDialogBuilder(this).setTitle(heading).setMessage(guide).setNegativeButton("Close", null)
                .setNeutralButton("Open") { _, _ -> showPage(page) }.setPositiveButton(if (index == steps.lastIndex) "Done" else "Next") { _, _ ->
                    if (index < steps.lastIndex) step(index + 1)
                }.show()
        }
        step(0)
    }

    private fun firstRunChecklist() {
        worker.execute {
            val root = runCatching {
                val task = ProcessBuilder("su", "-c", "id -u").redirectErrorStream(true).start()
                try { task.waitFor(5, TimeUnit.SECONDS) && task.exitValue() == 0 &&
                    task.inputStream.bufferedReader().readLine()?.trim() == "0" }
                finally { task.destroy() }
            }.getOrDefault(false)
            val probes = getSharedPreferences("diagnostics", 0)
            val found = probes.getLong("homepage", 0) > 0 || probes.getLong("subpage", 0) > 0
            runOnUiThread {
                if (!isDestroyed) {
                    val message = "Root probe · ${if (root) "UID 0 confirmed" else "no UID 0 response"}\n" +
                        "Vector/Xposed hook · ${if (found) "Settings hook observed" else "open Settings and retry"}\n" +
                        "API target · ${android.os.Build.VERSION.SDK_INT}"
                    MaterialAlertDialogBuilder(this).setTitle("Device checklist").setMessage(message)
                        .setPositiveButton("Close", null).show()
                }
            }
        }
    }

    private fun effectImpact() {
        val b = Config.snapshot(this)
        val particles = if (b.flag("fxEnabled") && b.number("fxAtmosphere") > 0) b.number("fxDensity") else 0
        val blur = if (b.number("transitionStyle") in 1..7) b.number("blurIntensity") else 0
        val score = particles + blur + if (b.flag("videoEnabled")) 35 else 0
        val tier = if (score > 125) "High" else if (score > 62) "Moderate" else "Light"
        MaterialAlertDialogBuilder(this).setTitle("$tier estimated effect load")
            .setMessage("Particles · $particles\nTransition blur · $blur%\nBanner video · ${if (b.flag("videoEnabled")) "on" else "off"}\n\nFor actual frame and CPU measurements, enable the performance sample in About.")
            .setPositiveButton("Close", null).show()
    }

    private fun selectRomProfile() {
        val labels = arrayOf("LineageOS", "AOSP", "Pixel", "One UI", "HyperOS")
        val looks = arrayOf("Reference", "Stock", "Pixel Expressive", "One UI", "HyperOS")
        MaterialAlertDialogBuilder(this).setTitle("ROM appearance profile").setItems(labels) { _, index ->
            Presets.apply(this, looks[index])
            if (index >= 3) {
                StudioState.apply(this, JSONObject().put("referenceOrder", false).put("hideEmptyRows", false))
            }
            showPage("Advanced")
        }.show()
    }

    private fun showHistory() {
        worker.execute {
            val items = StudioArchive.entries(this)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (items.isEmpty()) { toast("Make an appearance change first"); return@runOnUiThread }
                val dates = java.text.DateFormat.getDateTimeInstance()
                val names = items.map { dates.format(java.util.Date(it.optLong("time"))) }.toTypedArray()
                MaterialAlertDialogBuilder(this).setTitle("Restore appearance settings").setItems(names) { _, index ->
                    val options = items[index].optJSONObject("appearance") ?: return@setItems
                    MaterialAlertDialogBuilder(this).setTitle("Restore ${names[index]}?")
                        .setMessage("Media files stay in their current state.").setNegativeButton("Cancel", null)
                        .setPositiveButton("Restore") { _, _ -> StudioState.apply(this, options); showPage("Saved presets") }.show()
                }.show()
            }
        }
    }

    private fun applyMode(presentation: Boolean) {
        val values = JSONObject().put("preset", "Custom").put("fxEnabled", false).put("reducedMotion", true)
            .put("immersivePresentation", presentation)
            .put("fontScale", if (presentation) 145 else 85).put("showSubtitle", false)
            .put("cardBorder", 0).put("hideSearch", presentation).put("hideAvatar", true)
            .put("hideSummaries", true).put("showGreeting", presentation).put("enabled", presentation)
            .put("rowHeight", if (presentation) 94 else 60)
        StudioState.apply(this, values)
        showPage("Live preview")
    }

    private fun buildUi() {
        panels.clear()
        section("Presets") { body ->
            body.addView(text("Choose an appearance. Photos and personal text are kept.", 14))
            Presets.names.forEach { name ->
                val card = column().apply {
                    val c = StudioColors(this@MainActivity)
                    background = shape(c.surface, dp(26).toFloat()); setPadding(dp(18), dp(16), dp(18), dp(16))
                }
                card.addView(PresetSketch(this, name), LinearLayout.LayoutParams(-1, dp(94)))
                card.addView(text(name, 23))
                card.addView(text(Presets.description(name), 14))
                button(card, if (Config.snapshot(this).value("preset") == name) "Applied" else "Apply preset") {
                    Presets.apply(this, name); showPage("Presets"); toast("$name applied")
                }
                body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
            }
        }
        section("Live preview", true) { body ->
            previewHeader = HomeHeader(this)
            previewRows = column()
            val stage = column()
            stage.addView(previewHeader); stage.addView(previewRows)
            button(body, "Hold for before / after") {
                comparing = !comparing
                updatePreview()
            }.apply {
                setOnTouchListener { _, event ->
                    when (event.actionMasked) {
                        android.view.MotionEvent.ACTION_DOWN -> { comparing = true; updatePreview(); true }
                        android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> { comparing = false; updatePreview(); true }
                        else -> true
                    }
                }
            }
            body.addView(stage)
            body.addView(text("The before view is a stock-style sample. The after view uses your chosen images, colors and typography.", 12))
        }
        section("Homepage and greeting") { body ->
            if (Config.snapshot(this).flag("showEditorTips")) body.addView(text("Templates support {name}, {time}, {date}, {battery}, {day} and {device}.", 13))
            choice(body, "headerClock", "Date and clock", arrayOf("Off", "Date", "Time", "Weekday and time"))
            toggle(body, "fixedHeader", "Keep header visible when scrolling")
            choice(body, "quoteMode", "Quote rotation", arrayOf("Off", "Daily", "Each opening"))
            button(body, "Edit daily quotes") { multiline("greetingQuotes", "Quotes", "One quote per line") }
            button(body, "Import quotes from TXT") { pickQuotes.launch(arrayOf("text/plain", "*/*")) }
            button(body, "Edit special-date greetings") { multiline("greetingEvents", "Special dates", "12-25=Happy holidays, {name}") }
            toggle(body, "showFirstVisitGreeting", "First-visit greeting each day")
            input(body, "firstVisitGreeting", "First-visit message")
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
            slider(body, "avatarBorder", "Avatar ring thickness")
            color(body, "avatarBorderColor", "Avatar ring color")
            toggle(body, "avatarPulse", "Pulse on avatar tap")
            button(body, "Edit search keyword shortcuts") { editSearchAliases() }
            button(body, "Find in Android Settings") {
                SettingsLinks.show(this) {
                    runCatching { startActivity(Intent("android.settings.APP_SEARCH_SETTINGS").setPackage("com.android.settings")) }
                        .onFailure { toast("Native search is unavailable on this ROM") }
                }
            }
            toggle(body, "hideSearch", "Hide search")
            input(body, "searchHint", "Search placeholder")
            slider(body, "searchHeight", "Search height")
            toggle(body, "hideAvatar", "Hide avatar")
            slider(body, "avatarSize", "Avatar diameter")
            toggle(body, "animateMedia", "Play animated GIF and WebP images")
            button(body, "Choose avatar image or GIF") { pickingAvatar = true; picker.launch("image/*") }
            button(body, "Remove custom avatar") { removeImage(true) }
        }
        section("Banner and image quality") { body ->
            choice(body, "bannerStyle", "Banner source", arrayOf("Image or video", "Vector waves", "Solid color", "Gradient"))
            color(body, "bannerStartColor", "Banner first color")
            color(body, "bannerEndColor", "Banner second color")
            color(body, "bannerWaveColor", "Vector wave color")
            slider(body, "waveOpacity", "Vector wave opacity", "%")
            slider(body, "titleMask", "Device title mask", "%")
            toggle(body, "videoEnabled", "Use looping MP4")
            button(body, "Choose silent banner video") { pickBannerVideo.launch(arrayOf("video/mp4", "video/*")) }
            choice(body, "bannerRotation", "Rotate images", arrayOf("Off", "Every few hours", "When device unlocks"))
            slider(body, "rotationHours", "Rotation interval", " h")
            button(body, "Choose up to three rotation images") { pickRotation.launch(arrayOf("image/*")) }
            button(body, "Full-screen banner preview and crop") {
                worker.execute {
                    val bitmap = ImageTools.sample(this)
                    runOnUiThread {
                        if (!isDestroyed) ImageTools.show(this, bitmap, Config.snapshot(this)) {
                            StudioState.apply(this, it)
                            showPage("Banner and image quality")
                        }
                    }
                }
            }
            ImageTools.adjustments.forEach { (id, title) ->
                slider(body, "banner$id", "Banner $title", if (id == "Blur") " dp" else "%")
            }
            toggle(body, "enabled", "Show device banner")
            button(body, "Choose banner image or GIF") { pickingAvatar = false; picker.launch("image/*") }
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
            toggle(body, "tabletColumns", "Two columns on large screens")
            toggle(body, "trailingIcons", "Move icons to the trailing side")
            toggle(body, "ghostCards", "Ghost cards")
            toggle(body, "dynamicShadow", "Tinted card shadows")
            toggle(body, "focusOutline", "Keyboard focus outline")
            button(body, "Card style by category") { chooseCategoryStyle() }
            button(body, "Reorder homepage categories") {
                val defaults = ItemRules.homeKeys
                val custom = ItemRules.homeOrder(Config.snapshot(this))
                OrderDialog.show(this, "Reorder homepage", (custom + defaults).distinct(), defaults) {
                    changed("homepageOrder", if (it == defaults) "[]" else org.json.JSONArray(it).toString())
                }
            }
            button(body, "Card density presets") {
                val names = arrayOf("Comfortable", "Compact", "Spacious")
                val dimensions = listOf(listOf(76, 16, 18, 24, 2), listOf(60, 12, 9, 14, 1), listOf(94, 22, 28, 32, 4))
                MaterialAlertDialogBuilder(this).setTitle("Card density").setItems(names) { _, index ->
                    val values = JSONObject().put("preset", "Custom")
                    listOf("rowHeight", "rowPadding", "groupGap", "cardRadius", "rowGap")
                        .zip(dimensions[index]).forEach { (key, amount) -> values.put(key, amount) }
                    StudioState.apply(this, values)
                    showPage("Cards and layout")
                }.show()
            }
            toggle(body, "cards", "Rounded cards")
            toggle(body, "groupCards", "Group related categories")
            toggle(body, "hideEmptyRows", "Remove empty separators")
            toggle(body, "glassCards", "Translucent gradient cards")
            slider(body, "cardOpacity", "Card opacity", "%")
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
            slider(body, "fontScale", "Typography scale", "%")
            slider(body, "letterTracking", "Letter spacing", " /100 em")
            slider(body, "lineSpacing", "Additional line height")
            choice(body, "titleCase", "Title capitalization", arrayOf("Original", "Uppercase", "Initial capital"))
            val textSample = EditText(this).apply { hint = "Type a font sample"; typeface = Config.snapshot(this@MainActivity).font(this@MainActivity) }
            fontSample = textSample
            body.addView(textSample, LinearLayout.LayoutParams(-1, dp(54)))
            body.addView(text("Name PNG or SVG icons after category keys, for example display.png or top_level_network.svg.", 14))
            toggle(body, "customIconPack", "Use imported icon pack")
            button(body, "Choose an image for one category") {
                val keys = ItemRules.homeKeys
                MaterialAlertDialogBuilder(this).setTitle("Select a category")
                    .setItems(keys.map(ItemRules::friendly).toTypedArray()) { _, index ->
                        categoryIconTarget = keys[index]
                        pickCategoryIcon.launch("image/*")
                    }.show()
            }
            button(body, "Import ZIP icon pack") { pickIconZip.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }
            button(body, "Import folder of icons") { pickIconFolder.launch(null) }
            button(body, "Remove custom icon pack") {
                File(filesDir, "category-icons.zip").delete()
                Config.prefs(this).edit().remove("iconsVersion").putBoolean("customIconPack", false).apply()
                Config.notify(this)
                updatePreview()
            }
            toggle(body, "coloredIcons", "Colorful category icons")
            toggle(body, "whiteIcons", "White icon glyphs")
            slider(body, "iconSize", "Icon size")
            choice(body, "iconShape", "Icon background", arrayOf("Circle", "Squircle", "Soft square"))
            choice(body, "font", "Font family", arrayOf("System", "Rounded", "Medium", "Condensed", "Imported"))
            button(body, "Import TTF or OTF font") { pickFont.launch("*/*") }
            slider(body, "titleSize", "Category title size", " sp")
            slider(body, "summarySize", "Category summary size", " sp")
            toggle(body, "boldTitles", "Bold category titles")
        }
        section("Colors") { body ->
            choosePalette(body)
            toggle(body, "grayscale", "Monochrome colors")
            slider(body, "warmOverlay", "Warm screen tint", "%")
            choice(body, "paletteSchedule", "Schedule light and dark colors", arrayOf("System or fixed", "Hours", "Sunset"))
            slider(body, "paletteStart", "Dark colors start hour", " h")
            slider(body, "paletteEnd", "Dark colors end hour", " h")
            input(body, "sunsetCity", "Sunset city or latitude, longitude")
            button(body, "Choose sunset city") {
                val cities = VisualExtras.cityNames
                MaterialAlertDialogBuilder(this).setTitle("Sunset city").setItems(cities) { _, index ->
                    StudioState.apply(this, JSONObject().put("sunsetCity", cities[index]).put("paletteSchedule", 2))
                    showPage("Colors")
                }.show()
            }
            toggle(body, "highContrast", "High contrast")
            contrastStatus = text("", 14).also { body.addView(it) }
            refreshContrastStatus()
            button(body, "Check text contrast") { showContrast() }
            button(body, "Extract accent from background image") { applyWallpaperColors(fullPalette = false) }
            button(body, "Build palette from background image") { applyWallpaperColors(fullPalette = true) }
            button(body, "Apply monochrome palette") {
                val e = Config.prefs(this).edit()
                e.putBoolean("useCustomColors", true).putBoolean("followSystem", false)
                e.putInt("iconPalette", 1).putBoolean("glassCards", false)
                mapOf("pageColor" to "#080808", "cardColor" to "#232323", "accentColor" to "#C7C7C7",
                    "titleColor" to "#F2F2F2", "summaryColor" to "#BBBBBB", "searchColor" to "#161616",
                    "borderColor" to "#AAAAAA", "bannerTextColor" to "#FFFFFF"
                ).forEach { (key, value) -> e.putString(key, value) }
                e.putString("preset", "Custom").apply()
                Config.notify(this)
                showPage("Colors")
            }
            choice(body, "iconPalette", "Category icon colors", arrayOf("Original", "Monochrome", "Single accent", "Custom pair"))
            color(body, "iconBadgeColor", "Custom icon background")
            color(body, "iconGlyphColor", "Custom icon glyph")
            body.addView(text("HOMEPAGE BACKGROUND", 13).apply { letterSpacing = 0.12f })
            toggle(body, "wallpaperEnabled", "Show custom background")
            button(body, "Pick background image") { pickingWallpaper = true; picker.launch("image/*") }
            button(body, "Remove background image") {
                File(filesDir, "wallpaper.original").delete()
                Config.prefs(this).edit().remove("wallpaperVersion").apply()
                Config.notify(this)
                updatePreview()
            }
            choice(body, "wallpaperFit", "Background framing", arrayOf("Fill", "Fit", "Top crop"))
            slider(body, "wallpaperDim", "Background dim", "%")
            ImageTools.adjustments.forEach { (id, title) ->
                slider(body, "wallpaper$id", "Background $title", if (id == "Blur") " dp" else "%")
            }
            slider(body, "wallpaperCardOpacity", "Card opacity over photo", "%")
            body.addView(text("PALETTE", 13).apply { letterSpacing = 0.12f })
            toggle(body, "useCustomColors", "Use custom colors")
            toggle(body, "followSystem", "Adapt to system light mode")
            listOf("pageColor" to "Page", "cardColor" to "Cards", "accentColor" to "Accent", "titleColor" to "Titles", "summaryColor" to "Summaries", "searchColor" to "Search", "borderColor" to "Banner border", "bannerTextColor" to "Banner text").forEach { color(body, it.first, it.second) }
        }
        section("Rename categories") { body ->
            button(body, "Edit items inside subpages") { chooseNativePage() }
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
        section("Effects") { body ->
            slider(body, "fxScroll", "Particles respond to scrolling", "%")
            slider(body, "fxTilt", "Title shine follows device tilt", "%")
            choice(body, "fxNotify", "Battery full effect", arrayOf("Off", "Edge pulse"))
            addEffectsDemo(body)
            toggle(body, "fxEnabled", "Enable effects in Settings")
            choice(body, "fxScope", "Apply to", arrayOf("Homepage", "Homepage and subpages", "Subpages only", "Header only"))
            toggle(body, "adaptiveEffects", "Adaptive performance")
            toggle(body, "fxThirty", "Limit effects to 30 frames per second")
            body.addView(text("ATMOSPHERE", 13).apply { letterSpacing = 0.12f })
            choice(body, "fxAtmosphere", "Background particles", EffectsScene.atmosphere)
            choice(body, "particleTouch", "Particle touch reaction", arrayOf("Off", "Repel", "Attract"))
            color(body, "fxAtmosphereColor", "Particle color")
            slider(body, "fxDensity", "Particle count", "")
            slider(body, "fxOpacity", "Particle opacity", "%")
            slider(body, "fxSize", "Particle size")
            slider(body, "fxSpeed", "Effect speed", "%")
            slider(body, "fxDrift", "Sideways drift")
            choice(body, "fxDirection", "Direction", arrayOf("Down", "Up", "Sideways"))
            choice(body, "fxShape", "Shape in Custom mode", arrayOf("Dot", "Square", "Diamond", "Streak"))
            body.addView(text("TITLES", 13).apply { letterSpacing = 0.12f })
            choice(body, "fxTitles", "Title effect", EffectsScene.titleStyles)
            color(body, "fxTitleStart", "Title base")
            color(body, "fxTitleEnd", "Title highlight")
            body.addView(text("CARDS", 13).apply { letterSpacing = 0.12f })
            choice(body, "fxCards", "Card edges", EffectsScene.cardStyles)
            color(body, "fxCardColor", "Edge color")
            slider(body, "fxCardStrength", "Edge intensity", "%")
            slider(body, "fxCardWidth", "Edge thickness")
            body.addView(text("RECIPES", 13).apply { letterSpacing = 0.12f })
            button(body, "Choose effect preset") {
                val names = EffectRecipes.presets.keys.toTypedArray()
                MaterialAlertDialogBuilder(this).setTitle("Effect presets").setItems(names) { _, which ->
                    val values = JSONObject(requireNotNull(EffectRecipes.presets[names[which]])).put("fxEnabled", true)
                    EffectRecipes.apply(this, values, reset = true)
                    showPage("Effects")
                }.show()
            }
            button(body, "Save my effect") {
                val name = EditText(this).apply { setSingleLine(); hint = "Effect name" }
                MaterialAlertDialogBuilder(this).setTitle("Save effect").setView(name)
                    .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                        val key = name.text.toString().trim().take(40)
                        if (key.isNotEmpty()) {
                            val saved = EffectRecipes.read(this)
                            if (saved.length() >= 24 && !saved.has(key)) toast("Remove a saved effect to make room.")
                            else {
                                saved.put(key, EffectRecipes.capture(Config.snapshot(this)))
                                Config.prefs(this).edit().putString("effectRecipes", saved.toString()).apply()
                                showPage("Effects")
                            }
                        }
                    }.show()
            }
            val recipes = EffectRecipes.read(this)
            recipes.keys().asSequence().sorted().forEach { name ->
                recipes.optJSONObject(name)?.let { recipe ->
                    val thumbnail = TextView(this).apply {
                        val particle = EffectsScene.atmosphere.getOrElse(recipe.optInt("fxAtmosphere")) { "Off" }
                        val edge = EffectsScene.cardStyles.getOrElse(recipe.optInt("fxCards")) { "Off" }
                        val content = EffectsScene.titleStyles.getOrElse(recipe.optInt("fxTitles")) { "Off" }
                        text = "$particle  ·  $content  ·  $edge"
                        val foreground = runCatching { android.graphics.Color.parseColor(recipe.optString("fxTitleStart")) }
                            .getOrDefault(android.graphics.Color.WHITE)
                        val border = runCatching { android.graphics.Color.parseColor(recipe.optString("fxCardColor")) }
                            .getOrDefault(0xFF6C6C72.toInt())
                        setTextColor(foreground)
                        setPadding(dp(12), dp(9), dp(12), dp(9))
                        background = shape(0xFF222226.toInt(), dp(12).toFloat(), dp(1), border)
                    }
                    body.addView(thumbnail)
                }
                val item = button(body, name) {
                    recipes.optJSONObject(name)?.let { EffectRecipes.apply(this, it); showPage("Effects") }
                }
                item.setOnLongClickListener {
                    MaterialAlertDialogBuilder(this).setTitle("Remove $name?").setNegativeButton("Cancel", null)
                        .setPositiveButton("Remove") { _, _ ->
                            recipes.remove(name)
                            Config.prefs(this).edit().putString("effectRecipes", recipes.toString()).apply()
                            showPage("Effects")
                        }.show()
                    true
                }
            }
        }
        section("Motion and playback") { body ->
            toggle(body, "reducedMotion", "Reduce Canvas motion")
            toggle(body, "categoryHaptics", "Vibrate on category tap")
            toggle(body, "transitionHaptics", "Vibrate at subpage entry")
            toggle(body, "hapticSync", "Vibrate when the transition settles")
            toggle(body, "interactionSound", "Play interaction click")
            choice(body, "hapticStrength", "Haptics intensity", arrayOf("Light", "Medium", "Firm"))
            input(body, "motionExclusions", "Exclude pages from motion, e.g. wifi, bluetooth")
            choice(body, "motionCurve", "Subpage transition curve", arrayOf("Spring", "Linear", "Ease", "Bounce"))
            slider(body, "flingFriction", "Homepage fling friction", "%")
            slider(body, "entryStagger", "Stagger between subpage cards", " ms")
            choice(body, "entryCurve", "Page opening curve", arrayOf("Default spring", "Linear", "Ease", "Bounce"))
            choice(body, "pressCurve", "Press release curve", arrayOf("Default", "Linear", "Ease", "Bounce"))
            button(body, "Transitions by back gesture direction") { directionStyles() }
            body.addView(text("Direction overrides use the Android predictive back gesture.", 13))
            body.addView(text("Animation respects Android's animation setting and can pause in battery saver. GIFs pause when offscreen.", 14))
            toggle(body, "motionEnabled", "Enable motion effects")
            addMotionDemo(body)
            body.addView(text("SETTINGS HOMEPAGE", 13).apply { letterSpacing = 0.12f })
            toggle(body, "scrollMotion", "React to scrolling in both directions")
            choice(body, "settingsScroll", "Scroll effect", HomeMotion.scrollStyles)
            slider(body, "scrollIntensity", "Scroll intensity", "%")
            slider(body, "scrollSettling", "Scroll elasticity", "%")
            choice(body, "idleStyle", "Idle movement on cards", HomeMotion.idleStyles)
            slider(body, "idleIntensity", "Idle intensity", "%")
            slider(body, "idleSpeed", "Idle speed", "%")
            slider(body, "idleDelay", "Start after sitting still", " s")
            toggle(body, "pressMotion", "Soft press animation")
            toggle(body, "pageMotion", "Animate opening pages")
            choice(body, "settingsPageMotion", "Settings page opening", HomeMotion.pageStyles)
            slider(body, "motionDuration", "Opening duration", " ms")
            slider(body, "motionDistance", "Opening distance")
            body.addView(text("SUBPAGE TRANSITIONS", 13).apply { letterSpacing = 0.12f })
            choice(body, "transitionStyle", "Transition style", TransitionStyle.entries.map { it.label }.toTypedArray())
            slider(body, "blurIntensity", "Blur intensity", "%")
            slider(body, "springStiffness", "Spring stiffness", "")
            slider(body, "springDamping", "Spring damping", "%")
            toggle(body, "enablePredictiveBack", "Predictive back blur")
            body.addView(text("Drag the preview slider or tap the scene to set the focus point. Live Settings transitions require Android 15.", 14))
            addTransitionPreview(body)
            body.addView(text("SETTINGS CANVAS EDITOR", 13).apply { letterSpacing = 0.12f })
            choice(body, "studioTransition", "Studio transitions", arrayOf("Off", "Depth", "Hinge", "Stack"))
            choice(body, "studioScroll", "Studio scroll response", arrayOf("Off", "Gentle", "Elastic"))
            toggle(body, "animateMedia", "Play animated GIF and WebP")
            toggle(body, "respectPowerSaver", "Pause motion and GIF in battery saver")
            val sample = text("Motion preview", 23).apply { setPadding(dp(20), dp(24), dp(20), dp(24)); background = shape(StudioColors(this@MainActivity).surface, dp(24).toFloat()) }
            body.addView(sample)
            button(body, "Replay Studio transition") { StudioMotion.enter(listOf(sample), Config.snapshot(this), false) }
            button(body, "Replay Settings entry") { HomeMotion.enterPage(sample, Config.snapshot(this)) }
        }
        section("Advanced") { body ->
            button(body, "Minimalist mode") { applyMode(false) }
            button(body, "Presentation mode") { applyMode(true) }
            toggle(body, "immersivePresentation", "Hide system bars in Settings")
            button(body, "ROM appearance profile") { selectRomProfile() }
            button(body, "Quick editing controls") { quickEdit() }
            button(body, "First-time tour") { editorTour() }
            button(body, "Most changed controls") {
                val counts = getSharedPreferences("studio-usage", 0).all.entries
                    .sortedByDescending { it.value as? Int ?: 0 }.take(12)
                val detail = counts.joinToString("\n") { "${it.key.replace(Regex("([a-z])([A-Z])"), "$1 $2")} · ${it.value}" }
                MaterialAlertDialogBuilder(this).setTitle("Local editing statistics")
                    .setMessage(detail.ifBlank { "No changes recorded yet" }).setPositiveButton("Close", null).show()
            }
            toggle(body, "showEditorTips", "Show contextual tips")
            toggle(body, "debugLayout", "Show layout bounds and tapped view IDs")
            button(body, "Pin Settings or preset shortcut") { shortcutPicker() }
            toggle(body, "master", "Enable customization")
            toggle(body, "hideEmptyRows", "Collapse empty homepage separators")
            toggle(body, "respectPowerSaver", "Respect battery saver")
            button(body, "Open Settings") { runCatching { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) } }
            val restart = button(body, "Restart Settings") {}
            restart.setOnClickListener { restartSettings(restart) }
        }
        section("About") { body ->
            button(body, "Compatibility and performance report") { report() }
            button(body, "Export module logs") { exportDiagnostics.launch("SettingsCanvas-Diagnostics.txt") }
            toggle(body, "diagnosticSample", "Sample Settings performance on next opening")
            button(body, "Check module and root") { firstRunChecklist() }
            button(body, "Estimate visual impact") { effectImpact() }
            body.addView(text("1.9.0 · Diagnostics, greetings, banner media, palettes, accessibility and interaction controls", 15))
            body.addView(DeviceSketch(this), LinearLayout.LayoutParams(dp(110), dp(190)).apply { gravity = android.view.Gravity.CENTER_HORIZONTAL })
            body.addView(text("Settings Canvas ${StudioState.version(this).versionName}", 26))
            body.addView(text("""Built for Vector and Android 15 Settings.
Kotlin · Native Android Views · Xposed API 82

Appearance presets are inspired styles, not ports of another operating system. Your ROM supplies the actual Settings features.

Changes save live. The header scrolls away with the page.""", 15))
            button(body, "Source code") { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/AxisWorker/axisworker-settings-canvas"))) }
        }
        section("Saved presets") { body ->
            button(body, "Appearance history") { showHistory() }
            button(body, "Export ZIP with images") { exportPack.launch("SettingsCanvas-Pack.zip") }
            button(body, "Import ZIP and choose sections") { importPack.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }
            button(body, "Share appearance as QR code") { showPresetQr() }
            button(body, "Import scanned QR text") { pastePresetQr() }
            button(body, "Reset a section") { resetSection() }
            button(body, "Restore pre-update appearance") {
                worker.execute {
                    val before = StudioState.read(StudioState.previous(this))?.optJSONObject("appearance")
                    runOnUiThread {
                        if (!isDestroyed) {
                            if (before == null) toast("No pre-update backup is available")
                            else MaterialAlertDialogBuilder(this).setTitle("Restore pre-update appearance?")
                                .setNegativeButton("Cancel", null).setPositiveButton("Restore") { _, _ ->
                                    StudioState.apply(this, before)
                                    showPage("Saved presets")
                                }.show()
                        }
                    }
                }
            }
            button(body, "Save current style") { saveStyle() }
            val saved = runCatching { JSONObject(Config.prefs(this).getString("savedStyles", "{}")) }.getOrDefault(JSONObject())
            saved.keys().asSequence().toList().sorted().forEach { name ->
                button(body, "Apply $name") {
                    applyStyle(saved.getJSONObject(name), name)
                    showPage("Saved presets"); toast("$name applied")
                }.setOnLongClickListener {
                    MaterialAlertDialogBuilder(this).setTitle("Remove $name?").setPositiveButton("Remove") { _, _ ->
                        saved.remove(name); Config.prefs(this).edit().putString("savedStyles", saved.toString()).apply(); showPage("Saved presets")
                    }.setNegativeButton("Cancel", null).show(); true
                }
            }

            button(body, "Export current preset") { export.launch("SettingsCanvas-preset.json") }
            button(body, "Import preset") { importPreset.launch(arrayOf("application/json", "text/plain")) }
            button(body, "Reset appearance to Reference") {
                MaterialAlertDialogBuilder(this).setTitle("Reset appearance?").setMessage("Your selected images and personal text will be kept.").setPositiveButton("Reset") { _, _ -> Presets.apply(this, "Reference"); buildUi() }.setNegativeButton("Cancel", null).show()
            }
        }
        showPage(currentPage)
    }
    private fun saveStyle() {
        val input = EditText(this).apply { hint = "Style name"; setSingleLine() }
        MaterialAlertDialogBuilder(this).setTitle("Save current style").setView(input).setPositiveButton("Save") { _, _ ->
            val name = input.text.toString().trim().take(40)
            if (name.isBlank()) { toast("Enter a style name"); return@setPositiveButton }
            val b = Config.snapshot(this)
            val values = JSONObject()
            b.keySet().filterNot { it.endsWith("Version") }.forEach { key -> values.put(key, b.get(key)) }
            val saved = runCatching { JSONObject(Config.prefs(this).getString("savedStyles", "{}")) }.getOrDefault(JSONObject())
            if (saved.length() >= 24 && !saved.has(name)) { toast("You can save up to 24 styles"); return@setPositiveButton }
            saved.put(name, values)
            Config.prefs(this).edit().putString("savedStyles", saved.toString()).apply()
            showPage("Saved presets")
        }.setNegativeButton("Cancel", null).show()
    }
    private fun applyStyle(json: JSONObject, name: String) {
        val e = Config.prefs(this).edit()
        Config.flags.forEach { (k, _) -> if (json.has(k)) e.putBoolean(k, json.getBoolean(k)) }
        Config.numbers.forEach { (k, spec) -> if (json.has(k)) e.putInt(k, json.getInt(k).coerceIn(spec.low, spec.high)) }
        Config.strings.forEach { (k, _) -> if (json.has(k)) e.putString(k, json.getString(k).take(Config.textLimit(k))) }
        e.putString("preset", name).apply(); Config.notify(this)
    }
    private fun addTransitionPreview(parent: LinearLayout) {
        val c = StudioColors(this)
        val scene = android.widget.FrameLayout(this).apply {
            background = shape(c.background, dp(24).toFloat())
            clipToOutline = true
            contentDescription = "Subpage transition preview"
        }
        fun panel(title: String, rows: List<String>, color: Int) = column().apply {
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = shape(color, dp(22).toFloat())
            addView(text(title, 24))
            rows.forEach { label ->
                addView(text(label, 15).apply {
                    background = shape(c.background, dp(13).toFloat())
                    setPadding(dp(14), dp(6), dp(14), dp(6))
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            }
        }
        val behind = panel("Settings", listOf("Network & internet", "Connected devices", "Apps"), c.surface)
        val front = panel("Network & internet", listOf("Wi-Fi", "Mobile network", "Hotspot & tethering"), c.raised)
        scene.addView(behind, android.widget.FrameLayout.LayoutParams(-1, -1))
        scene.addView(front, android.widget.FrameLayout.LayoutParams(-1, -1))
        parent.addView(scene, LinearLayout.LayoutParams(-1, dp(210)))
        val scrub = com.google.android.material.slider.Slider(this).apply {
            valueFrom = 0f
            valueTo = 1f
            trackActiveTintList = ColorStateList.valueOf(c.text)
            trackInactiveTintList = ColorStateList.valueOf(c.raised)
            thumbTintList = ColorStateList.valueOf(c.text)
            contentDescription = "Preview gesture progress"
        }
        val preview = TransitionPreview(front, behind, scrub)
        transitionPreview = preview
        preview.update(Config.snapshot(this))
        scene.setOnTouchListener { _, event ->
            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                preview.focus(TouchFocus((event.x / scene.width.coerceAtLeast(1)).coerceIn(0f, 1f), (event.y / scene.height.coerceAtLeast(1)).coerceIn(0f, 1f)))
            }
            false
        }
        scene.setOnClickListener { preview.replay() }
        scrub.addOnChangeListener { _, progress, user -> if (user) preview.scrub(progress) }
        parent.addView(scrub, LinearLayout.LayoutParams(-1, dp(50)))
        button(parent, "Play interactive preview") { preview.replay() }
    }

    private class TransitionPreview(
        private val front: View,
        private val behind: View,
        private val slider: com.google.android.material.slider.Slider
    ) {
        private var options = TransitionOptions(TransitionStyle.NONE, 0f, 380f, 0.82f)
        private var enabled = true
        private var focus = TouchFocus()
        private var motion: TransitionEngine? = null
        private var underlay: TransitionEngine? = null

        fun update(config: Bundle) {
            val next = TransitionOptions.read(config)
            val allowed = Motion.allowed(front.context, config)
            if (next == options && enabled == allowed) return
            close()
            options = next
            enabled = allowed
            if (slider.value > 0f) scrub(slider.value)
        }

        fun focus(touch: TouchFocus) { focus = touch }

        private fun create(): TransitionEngine {
            underlay = TransitionEngine(behind, options, focus)
            return TransitionEngine(front, options, focus).also { motion = it }
        }

        private fun draw(progress: Float) {
            motion?.drive(progress, layered = true)
            underlay?.drive((1f - progress).coerceIn(0f, 1f) * 0.95f, outgoing = true)
        }

        fun scrub(progress: Float) {
            motion?.cancelSpring()
            if (!enabled || options.style == TransitionStyle.NONE || progress <= 0f || progress >= 1f) {
                close()
                front.visibility = if (progress >= 1f) View.INVISIBLE else View.VISIBLE
                return
            }
            front.visibility = View.VISIBLE
            if (motion == null) create()
            draw(progress)
        }

        fun replay() {
            close()
            slider.value = 0f
            if (!enabled || options.style == TransitionStyle.NONE || front.width == 0) return
            create().spring(1f, 0f, frame = ::draw, finished = ::close)
        }

        fun close() {
            motion?.reset()
            underlay?.reset()
            motion = null
            underlay = null
            front.visibility = View.VISIBLE
        }
    }

    private fun addEffectsDemo(parent: LinearLayout) {
        val c = StudioColors(this)
        val stage = column().apply {
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = shape(c.background, dp(22).toFloat())
            clipToOutline = true
        }
        stage.addView(text("Effect preview", 24).apply { tag = "settings_canvas_effect_title" })
        listOf("Wi-Fi", "Apps").forEach { label ->
            val row = column().apply {
                tag = "settings_canvas_effect_card"
                setPadding(dp(14), 0, dp(14), 0)
                background = shape(c.surface, dp(15).toFloat())
                isClickable = true
            }
            row.addView(text(label, 17).apply { id = android.R.id.title; gravity = android.view.Gravity.CENTER_VERTICAL },
                LinearLayout.LayoutParams(-1, dp(48)))
            stage.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        parent.addView(stage, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        val scene = EffectsScene(stage, true)
        demoEffects = scene
        stage.setOnTouchListener { _, event ->
            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) scene.touch(event.rawX, event.rawY)
            if (event.actionMasked == android.view.MotionEvent.ACTION_UP) stage.performClick()
            true
        }
        stage.post {
            if (demoEffects === scene) {
                refreshEffectsDemo()
                scene.active(true)
            }
        }
    }

    private fun refreshEffectsDemo() {
        val options = Config.snapshot(this).apply {
            putBoolean("fxEnabled", true)
            putBoolean("master", true)
            putInt("fxScope", 0)
        }
        demoEffects?.update(options)
    }

    private var motionDemoRows = emptyList<View>()
    private var motionDemoScroll: ScrollView? = null

    private fun addMotionDemo(parent: LinearLayout) {
        parent.addView(text("Scroll this preview, or leave it still to see the idle effect.", 14))
        val clip = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipToOutline = true
            background = shape(StudioColors(this@MainActivity).surface, dp(22).toFloat())
        }
        val content = column().apply { setPadding(dp(12), dp(8), dp(12), dp(8)) }
        val rows = listOf("Network & internet", "Connected devices", "Display", "Sound", "Apps", "Accessibility").map { label ->
            text(label, 17).apply {
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(16), 0, dp(16), 0)
                background = shape(StudioColors(this@MainActivity).raised, dp(14).toFloat())
                content.addView(this, LinearLayout.LayoutParams(-1, dp(56)).apply { bottomMargin = dp(6) })
            }
        }
        clip.addView(content)
        parent.addView(clip, LinearLayout.LayoutParams(-1, dp(208)))
        motionDemoRows = rows
        motionDemoScroll = clip
        val motion = HomeMotion(clip)
        demoMotion = motion
        clip.setOnScrollChangeListener { _, _, y, _, _ -> motion.scroll(y) }
        clip.post {
            if (demoMotion === motion) {
                refreshMotionDemo()
                motion.active(true)
                motion.scroll(clip.scrollY)
            }
        }
    }

    private fun refreshMotionDemo() {
        val clip = motionDemoScroll ?: return
        val options = Config.snapshot(this).apply { putBoolean("master", true) }
        demoMotion?.update(motionDemoRows, clip, options)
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
    private fun favorites(): List<String> {
        val stored = getSharedPreferences("studio-favorites", 0).getString("pages", "[]")
        val pages = runCatching { org.json.JSONArray(stored) }.getOrDefault(org.json.JSONArray())
        return (0 until pages.length()).map { pages.optString(it) }.distinct()
    }

    private fun importIcons(uri: android.net.Uri, folder: Boolean) {
        worker.execute {
            val result = runCatching { CategoryIcons.import(this, uri, folder) }
            runOnUiThread {
                if (!isDestroyed) {
                    toast(if (result.isSuccess) "Icon pack imported" else "Invalid PNG/SVG icon pack")
                    updatePreview()
                }
            }
        }
    }

    private fun chooseCategoryStyle() {
        val keys = ItemRules.homeKeys
        MaterialAlertDialogBuilder(this).setTitle("Choose a category").setItems(keys.map(ItemRules::friendly).toTypedArray()) { _, index ->
            val key = keys[index]
            val cards = ItemRules.json(Config.snapshot(this), "categoryCards")
            MaterialAlertDialogBuilder(this).setTitle(ItemRules.friendly(key))
                .setSingleChoiceItems(ItemRules.cardNames, cards.optInt(key)) { dialog, chosen ->
                    if (chosen == 0) cards.remove(key) else cards.put(key, chosen)
                    changed("categoryCards", cards.toString())
                    dialog.dismiss()
                }.setNegativeButton("Close", null).show()
        }.show()
    }

    private fun chooseNativePage() {
        val opened = getSharedPreferences("item-catalog", 0).all.filterValues { it is String }.toSortedMap()
        val screens = opened.keys.toTypedArray()
        if (screens.isEmpty()) {
            toast("Open a native Settings subpage first so Canvas can list its preferences")
            return
        }
        MaterialAlertDialogBuilder(this).setTitle("Choose a Settings subpage")
            .setItems(screens.map { it.substringAfterLast('.') }.toTypedArray()) { _, index ->
                val screen = screens[index]
                val found = org.json.JSONArray(opened.getValue(screen) as String)
                val keys = (0 until found.length()).map { found.getString(it) }
                chooseNativeItem(screen, keys)
            }.show()
    }

    private fun chooseNativeItem(screen: String, keys: List<String>) {
        val names = keys.map(ItemRules::friendly).toTypedArray()
        val all = ItemRules.json(Config.snapshot(this), "itemRules")
        val rules = all.optJSONObject(screen) ?: JSONObject()
        MaterialAlertDialogBuilder(this).setTitle(screen.substringAfterLast('.')).setItems(names) { _, index ->
            val key = keys[index]
            val rule = rules.optJSONObject(key) ?: JSONObject()
            val title = EditText(this).apply { hint = "Custom title"; setSingleLine(); setText(rule.optString("title")) }
            val hide = CheckBox(this).apply { text = "Hide this item"; isChecked = rule.optBoolean("hide") }
            val fields = column().apply { setPadding(dp(18), 0, dp(18), 0); addView(title); addView(hide) }
            MaterialAlertDialogBuilder(this).setTitle(names[index]).setView(fields).setNegativeButton("Cancel", null)
                .setPositiveButton("Save") { _, _ ->
                    val replacement = title.text.toString().trim().take(80)
                    if (replacement.isEmpty() && !hide.isChecked) rules.remove(key)
                    else rules.put(key, JSONObject().put("title", replacement).put("hide", hide.isChecked))
                    changed("itemRules", all.put(screen, rules).toString())
                }.show()
        }.setNeutralButton("Reorder") { _, _ ->
            val stored = rules.optJSONArray("order")
            val order = if (stored == null) keys else (0 until stored.length()).map { stored.optString(it) }.filter { it in keys }
            OrderDialog.show(this, "Reorder within native groups", (order + keys).distinct(), keys) {
                if (it == keys) rules.remove("order") else rules.put("order", org.json.JSONArray(it))
                changed("itemRules", all.put(screen, rules).toString())
            }
        }.setNegativeButton("Close", null).show()
    }

    private fun directionStyles() {
        val directions = arrayOf("Left", "Right", "Up", "Down")
        val styles = arrayOf("Use selected style") + TransitionStyle.entries.drop(1).map { it.label }.toTypedArray()
        MaterialAlertDialogBuilder(this).setTitle("Choose gesture direction").setItems(directions) { _, index ->
            val key = directions[index].lowercase()
            val choices = ItemRules.json(Config.snapshot(this), "gestureTransitions")
            MaterialAlertDialogBuilder(this).setTitle(directions[index]).setSingleChoiceItems(styles, choices.optInt(key)) { dialog, style ->
                if (style == 0) choices.remove(key) else choices.put(key, style)
                changed("gestureTransitions", choices.toString())
                dialog.dismiss()
            }.setNegativeButton("Cancel", null).show()
        }.show()
    }

    private fun chooseRestoreSections(archive: CanvasPack.Archive) {
        val sections = CanvasPack.Section.entries
        val selected = BooleanArray(sections.size) { true }
        var transferred = false
        val dialog = MaterialAlertDialogBuilder(this).setTitle("Choose sections to restore")
            .setMultiChoiceItems(sections.map { it.label }.toTypedArray(), selected) { _, index, value -> selected[index] = value }
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Restore") { _, _ ->
                val areas = sections.filterIndexed { i, _ -> selected[i] }.toSet()
                if (areas.isNotEmpty()) {
                    transferred = true
                    worker.execute {
                        val result = runCatching { CanvasPack.apply(this, archive, areas) }
                        runOnUiThread {
                            if (!isDestroyed) {
                                toast(if (result.isSuccess) "Selected sections restored" else "Could not restore ZIP")
                                showPage("Saved presets")
                            }
                        }
                    }
                }
            }.create()
        dialog.setOnDismissListener { if (!transferred) archive.close() }
        dialog.show()
    }

    private fun showPresetQr() {
        worker.execute {
            val bitmap = runCatching {
                val code = com.google.zxing.qrcode.QRCodeWriter().encode(CanvasPack.qr(this), com.google.zxing.BarcodeFormat.QR_CODE,
                    640, 640, mapOf(com.google.zxing.EncodeHintType.ERROR_CORRECTION to com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.L))
                val pixels = IntArray(code.width * code.height) { i ->
                    if (code[i % code.width, i / code.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                }
                android.graphics.Bitmap.createBitmap(pixels, code.width, code.height, android.graphics.Bitmap.Config.ARGB_8888)
            }.getOrNull()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (bitmap == null) { toast("This preset is too large for QR. Use ZIP export."); return@runOnUiThread }
                val image = ImageView(this).apply { adjustViewBounds = true; setImageBitmap(bitmap); contentDescription = "Settings Canvas sharing QR code" }
                MaterialAlertDialogBuilder(this).setTitle("Scan appearance QR on another phone").setView(image)
                    .setPositiveButton("Close", null).show()
            }
        }
    }

    private fun pastePresetQr() {
        val input = EditText(this).apply { hint = "Paste the SC18 text from the scanner" }
        MaterialAlertDialogBuilder(this).setTitle("Import QR text").setView(input)
            .setNegativeButton("Cancel", null).setPositiveButton("Read") { _, _ ->
                val result = runCatching { CanvasPack.fromQr(input.text.toString()) }
                result.onSuccess(::chooseRestoreSections).onFailure { toast("Invalid Settings Canvas QR text") }
            }.show()
    }

    private fun resetSection() {
        val sections = CanvasPack.Section.entries
        MaterialAlertDialogBuilder(this).setTitle("Reset a section").setItems(sections.map { it.label }.toTypedArray()) { _, index ->
            val section = sections[index]
            MaterialAlertDialogBuilder(this).setTitle("Reset ${section.label}?").setMessage("Imported files are kept.")
                .setNegativeButton("Cancel", null).setPositiveButton("Reset") { _, _ ->
                    val defaults = StudioState.json(Bundle())
                    val values = JSONObject()
                    defaults.keys().forEach { key -> if (key != "master" && CanvasPack.section(key) == section) values.put(key, defaults.get(key)) }
                    StudioState.apply(this, values.put("preset", "Custom"))
                    showPage(currentPage)
                }.show()
        }.show()
    }

    private fun shortcutPicker() {
        val options = (LauncherLinks.targets.keys + Presets.names).toTypedArray()
        MaterialAlertDialogBuilder(this).setTitle("Pin a shortcut to the launcher").setItems(options) { _, index ->
            val name = options[index]
            val accepted = runCatching { LauncherLinks.pin(this, name, index >= LauncherLinks.targets.size) }.getOrDefault(false)
            if (!accepted) toast("The launcher does not support pinning this shortcut")
        }.show()
    }

    private fun handleLauncherShortcut(intent: Intent?) {
        val (name, preset) = LauncherLinks.resolve(this, intent) ?: return
        if (preset && name in Presets.names) {
            Presets.apply(this, name)
            showPage("Presets")
            toast("$name applied")
        } else if (!preset) LauncherLinks.targets[name]?.let { target ->
            runCatching { startActivity(Intent(target).setPackage("com.android.settings")) }
                .onFailure { toast("This Settings page is unavailable") }
        }
        setIntent(Intent(this, MainActivity::class.java))
    }

    private fun previewConfig(): Bundle {
        val current = Config.snapshot(this)
        if (!comparing) return current
        return Bundle().apply {
            putBoolean("useCustomColors", false)
            putBoolean("followSystem", true)
            putBoolean("showSubtitle", false)
            putBoolean("enabled", false)
            putBoolean("hideAvatar", true)
            putBoolean("timeGreeting", false)
            putBoolean("cards", false)
            putBoolean("coloredIcons", false)
            putString("title", "Settings")
            putInt("font", 0)
        }
    }

    private fun replayEdit(state: JSONObject?) {
        if (state == null) {
            toast("No changes in this direction")
            return
        }
        skipHistory = true
        try { StudioState.apply(this, state) } finally { skipHistory = false }
        showPage(currentPage)
    }

    private fun favoriteControls(): List<Pair<String, String>> {
        val value = getSharedPreferences("studio-favorites", 0).getString("controls", "[]")
        val items = runCatching { org.json.JSONArray(value) }.getOrDefault(org.json.JSONArray())
        return (0 until items.length()).mapNotNull {
            val item = items.optJSONArray(it) ?: return@mapNotNull null
            (item.optString(0) to item.optString(1)).takeIf { entry -> entry in StudioControlIndex.entries }
        }
    }

    private fun toggleFavoriteControl(page: String, title: String) {
        val item = page to title
        val list = favoriteControls().toMutableList()
        val removed = list.remove(item)
        if (!removed) {
            if (list.size >= 18) { toast("Remove a favorite before adding another"); return }
            list.add(item)
        }
        val json = org.json.JSONArray()
        list.forEach { (screen, label) -> json.put(org.json.JSONArray(listOf(screen, label))) }
        getSharedPreferences("studio-favorites", 0).edit().putString("controls", json.toString()).apply()
        toast(if (removed) "Removed from favorites" else "Added to favorites")
    }

    private fun openControl(page: String, title: String) {
        showPage(page)
        val scroll = findViewById<ScrollView>(R.id.scroll)
        scroll.post {
            val target = controls.findViewWithTag<View>(title) ?: return@post
            val rect = android.graphics.Rect()
            target.getDrawingRect(rect)
            scroll.offsetDescendantRectToMyCoords(target, rect)
            scroll.smoothScrollTo(0, rect.top)
        }
    }

    private fun searchControls() {
        val query = EditText(this).apply { hint = "Search controls"; setSingleLine() }
        val results = column()
        val body = column().apply {
            setPadding(dp(16), 0, dp(16), 0)
            addView(query)
            addView(text("Hold a result to add or remove it from favorites.", 13))
            addView(ScrollView(this@MainActivity).apply { addView(results) }, LinearLayout.LayoutParams(-1, dp(280)))
        }
        val dialog = MaterialAlertDialogBuilder(this).setTitle("Find a control").setView(body).setNegativeButton("Close", null).create()
        fun refresh() {
            results.removeAllViews()
            val term = query.text.toString().trim().lowercase()
            if (term.isEmpty()) return
            val words = term.split(Regex("\\s+"))
            StudioControlIndex.entries.asSequence().filter { (page, title) ->
                words.all { it in "$page $title".lowercase() }
            }.take(24).forEach { (page, title) ->
                button(results, "$title · $page") {
                    dialog.dismiss()
                    openControl(page, title)
                }.setOnLongClickListener {
                    toggleFavoriteControl(page, title)
                    true
                }
            }
            if (results.childCount == 0) results.addView(text("No matching controls"))
        }
        query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refresh()
            override fun afterTextChanged(s: Editable?) {}
        })
        dialog.show()
    }

    private fun applyWallpaperColors(fullPalette: Boolean) {
        worker.execute {
            val colors = runCatching {
                Images.wallpaper(this)?.let { bitmap ->
                    try { android.app.WallpaperColors.fromBitmap(bitmap) } finally { bitmap.recycle() }
                } ?: android.app.WallpaperManager.getInstance(this)
                    .getWallpaperColors(android.app.WallpaperManager.FLAG_SYSTEM)
            }.getOrNull()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (colors == null) {
                    toast("Choose a background image first")
                    return@runOnUiThread
                }
                fun hex(value: Int) = String.format(java.util.Locale.ROOT, "#%06X", value and 0xFFFFFF)
                fun blend(from: Int, to: Int, portion: Float) = androidx.core.graphics.ColorUtils.blendARGB(from, to, portion)
                val primary = colors.primaryColor.toArgb()
                val secondary = colors.secondaryColor?.toArgb() ?: primary
                val accent = blend(primary, android.graphics.Color.WHITE, 0.25f)
                val options = JSONObject().put("preset", "Custom").put("useCustomColors", true).put("accentColor", hex(accent))
                if (fullPalette) {
                    val black = android.graphics.Color.BLACK
                    val white = android.graphics.Color.WHITE
                    options.put("followSystem", false)
                        .put("pageColor", hex(blend(black, primary, 0.12f)))
                        .put("cardColor", hex(blend(0xFF171717.toInt(), secondary, 0.22f)))
                        .put("searchColor", hex(blend(0xFF171717.toInt(), primary, 0.18f)))
                        .put("titleColor", hex(blend(white, primary, 0.09f)))
                        .put("summaryColor", hex(blend(white, secondary, 0.22f)))
                        .put("borderColor", hex(blend(white, primary, 0.36f)))
                        .put("bannerTextColor", "#FFFFFF")
                }
                StudioState.apply(this, options)
                showPage("Colors")
            }
        }
    }

    private fun contrastPairs(): List<Pair<String, Double>> {
        val palette = Palette(this, Config.snapshot(this))
        val pairs = listOf("Title on page" to (palette.title to palette.page),
            "Title on card" to (palette.title to palette.card), "Summary on card" to (palette.summary to palette.card),
            "Text on search" to (palette.summary to palette.search))
        return pairs.map { (label, colors) ->
            label to androidx.core.graphics.ColorUtils.calculateContrast(colors.first, colors.second or android.graphics.Color.BLACK)
        }
    }

    private fun refreshContrastStatus() {
        val view = contrastStatus ?: return
        val low = contrastPairs().filter { it.second < 4.5 }
        val dark = StudioColors(this).dark
        view.text = if (low.isEmpty()) "Text palette meets 4.5:1 on solid colors" else "Low contrast · ${low.joinToString { it.first }}"
        view.setTextColor(when {
            low.any { it.second < 3 } -> if (dark) 0xFFFF9494.toInt() else 0xFFA61F2A.toInt()
            low.isNotEmpty() -> if (dark) 0xFFFFD476.toInt() else 0xFF725000.toInt()
            else -> StudioColors(this).secondary
        })
    }

    private fun showContrast() {
        val report = contrastPairs().joinToString("\n") { (label, ratio) ->
            val result = if (ratio >= 4.5) "Pass" else if (ratio >= 3) "Low" else "Very low"
            String.format(java.util.Locale.ROOT, "%s  %.2f:1 · %s", label, ratio, result)
        }
        MaterialAlertDialogBuilder(this).setTitle("Text contrast").setMessage("$report\n\nTarget 4.5:1. This checks solid palette colors.")
            .setPositiveButton("OK", null).show()
    }

    private fun updatePreview() {
        if (!::previewHeader.isInitialized || isDestroyed || currentPage == "Home" || !previewHeader.isShown) return
        val b = previewConfig()
        val width = (resources.displayMetrics.widthPixels - dp(64 + b.number("margin") * 2)).coerceAtLeast(dp(120))
        val height = dp(b.number("height"))
        val key = "${b.getLong("wallpaperVersion")}:${b.getLong("rotationVersion")}:${RotatingBanner.slot(b)}:${b.getLong("imageVersion")}:${b.getLong("avatarVersion")}:$width:$height:${b.number("focusX")}:${b.number("focusY")}:${b.number("zoom")}:${b.number("imageQuality")}:${b.number("avatarSize")}"
        renderPreview(b)
        if (key == previewKey) return
        previewKey = key
        val ticket = ++previewGeneration
        worker.execute {
            val picture = Images.load(this, false, width, height, b)
            val background = if (b.getLong("wallpaperVersion") > 0) Images.wallpaper(this) else null
            val face = Images.load(this, true, dp(b.number("avatarSize")), dp(b.number("avatarSize")), b)
            runOnUiThread {
                if (isDestroyed || ticket != previewGeneration) { Images.release(picture); Images.release(face) }
                else {
                    previewHeader.clearImages()
                    Images.release(banner); Images.release(avatar)
                    banner = picture; avatar = face; previewWallpaper = background
                    if (currentPage != "Home" && previewHeader.isShown) renderPreview(previewConfig())
                }
            }
        }
    }
    private fun renderPreview(b: Bundle) {
        previewHeader.bind(b, banner, avatar)
        val page = Palette(this, b).page
        val photo = previewWallpaper?.takeIf { !b.flag("highContrast") && b.flag("wallpaperEnabled") && b.getLong("wallpaperVersion") > 0 }
        val holder = previewHeader.parent as? View
        holder?.background = photo?.let { HomepageWallpaper(it, page, b.number("wallpaperDim"), b.number("wallpaperFit"), ImageTools.filter(b, "wallpaper"), ImageTools.blur(this, b, "wallpaper")) }
        previewHeader.setBackgroundColor(if (photo == null) page else android.graphics.Color.TRANSPARENT)
        previewRows.removeAllViews()
        previewRows.setBackgroundColor(if (photo == null) page else android.graphics.Color.TRANSPARENT)
        val styler = RowStyler()
        listOf("Network & internet" to "Mobile, Wi-Fi, hotspot", "Connected devices" to "Bluetooth, pairing").forEachIndexed { i, (title, summary) ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
            val icon = ImageView(this).apply { id = android.R.id.icon; setImageResource(if (i == 0) R.drawable.studio_wifi else R.drawable.studio_bluetooth) }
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
    override fun onResume() {
        super.onResume()
        if (currentPage == "Home" && recoveryDisplayed != Config.prefs(this).getBoolean("recoveryActive", false)) showPage("Home")
        demoEffects?.active(true)
        demoMotion?.active(true)
        if (::previewHeader.isInitialized && currentPage == "Live preview") previewHeader.updatePlayback(true)
    }
    override fun onPause() { transitionPreview?.close(); demoEffects?.active(false); demoMotion?.active(false); if (::previewHeader.isInitialized) previewHeader.updatePlayback(false); super.onPause() }
    override fun onDestroy() {
        Config.prefs(this).unregisterOnSharedPreferenceChangeListener(historyListener)
        val observer = findViewById<ScrollView>(R.id.scroll)?.viewTreeObserver
        if (observer?.isAlive == true) observer.removeOnScrollChangedListener(scrollListener)
        if (::previewHeader.isInitialized) previewHeader.clearImages()
        Images.release(banner); Images.release(avatar)
        worker.shutdown(); super.onDestroy()
    }
}
