package dev.gui.settingscanvas

import android.graphics.ImageDecoder
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import android.text.TextWatcher
import android.text.Editable
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) worker.execute {
            val result = runCatching {
                val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
                    val factor = minOf(1.0, 2048.0 / maxOf(info.size.width, info.size.height))
                    decoder.setTargetSize(maxOf(1, (info.size.width * factor).toInt()), maxOf(1, (info.size.height * factor).toInt()))
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                val pending = File(filesDir, "header.pending")
                pending.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                bitmap.recycle()
                check(pending.renameTo(File(filesDir, "header.png")))
                Config.notify(this)
            }
            runOnUiThread { if (!isDestroyed) { if (result.isSuccess) preview() else toast("Image could not be loaded") } }
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        val root = findViewById<LinearLayout>(R.id.controls)
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
            val pad = (24 * resources.displayMetrics.density).toInt()
            v.setPadding(pad + bars.left, pad + bars.top, pad + bars.right, pad + bars.bottom)
            insets
        }
        root.requestApplyInsets()
        findViewById<View>(R.id.pick).setOnClickListener { picker.launch("image/*") }
        fun toggle(key: String, title: String) {
            root.addView(MaterialSwitch(this).apply {
                text = title
                isChecked = Config.prefs(this@MainActivity).getBoolean(key, false)
                setOnCheckedChangeListener { _, checked -> Config.prefs(this@MainActivity).edit().putBoolean(key, checked).apply(); Config.notify(this@MainActivity) }
            })
        }
        fun slider(key: String, title: String, low: Int, high: Int, default: Int, unit: String) {
            val value = Config.prefs(this).getInt(key, default).coerceIn(low, high)
            val label = TextView(this).apply { text = "$title: $value$unit" }
            root.addView(label)
            root.addView(SeekBar(this).apply {
                max = high - low; progress = value - low
                contentDescription = title
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) { label.text = "$title: ${progress + low}$unit" }
                    override fun onStartTrackingTouch(bar: SeekBar?) {}
                    override fun onStopTrackingTouch(bar: SeekBar) { Config.prefs(this@MainActivity).edit().putInt(key, bar.progress + low).apply(); Config.notify(this@MainActivity) }
                })
            })
        }
        toggle("enabled", "Enable custom header")
        slider("height", "Header height", 100, 300, 180, " dp")
        slider("radius", "Corner radius", 0, 32, 20, " dp")
        slider("margin", "Horizontal margin", 0, 24, 16, " dp")
        slider("dim", "Image dim", 0, 80, 0, "%")
        toggle("hideSearch", "Hide search bar")
        toggle("hideAvatar", "Hide user avatar")
        toggle("cards", "Rounded preference cards")
        root.addView(EditText(this).apply {
            hint = "Custom homepage title"; setSingleLine(); setText(Config.prefs(this@MainActivity).getString("title", ""))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { Config.prefs(this@MainActivity).edit().putString("title", s.toString().take(120)).apply(); Config.notify(this@MainActivity) }
                override fun afterTextChanged(s: Editable?) {}
            })
        })
        root.addView(MaterialButton(this).apply {
            text = "Restart Settings"
            setOnClickListener {
                isEnabled = false
                worker.execute {
                    val success = runCatching {
                        val process = ProcessBuilder("su", "-c", "am force-stop com.android.settings").redirectErrorStream(true).redirectOutput(File(cacheDir, "restart.log")).start()
                        if (!process.waitFor(12, TimeUnit.SECONDS)) { process.destroyForcibly(); false } else process.exitValue() == 0
                    }.getOrDefault(false)
                    runOnUiThread {
                        if (!isDestroyed) {
                            isEnabled = true
                            if (success) { runCatching { startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) }; toast("Settings restarted") }
                            else toast("Root access denied or unavailable")
                        }
                    }
                }
            }
        })
        preview()
    }
    private fun preview() { findViewById<ImageView>(R.id.preview).apply { setImageDrawable(null); setImageURI(Config.IMAGE) } }
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    override fun onDestroy() { worker.shutdown(); super.onDestroy() }
}
