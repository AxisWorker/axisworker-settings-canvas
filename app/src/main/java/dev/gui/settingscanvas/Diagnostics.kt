package dev.gui.settingscanvas

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executor

internal object Diagnostics {
    private val events = setOf("homepage", "subpage", "snapshot_failed", "layout_failed", "rows_failed", "missing_header", "recovery", "performance")
    fun send(context: Context, event: String, stats: Bundle? = null) {
        runCatching { context.contentResolver.call(Config.URI, "diagnostic", event, stats) }
    }

    @Synchronized
    fun record(c: Context, event: String?, data: Bundle?) {
        if (event !in events) return
        val p = c.getSharedPreferences("diagnostics", 0)
        val now = System.currentTimeMillis()
        val key = requireNotNull(event)
        val last = p.getLong(key, 0L)
        if (now - last in 0..4999L && key != "performance") return
        val editor = p.edit().putLong(key, now)
        if (key == "performance" && data != null) {
            editor.putInt("frames", data.getInt("frames").coerceIn(0, 1000))
                .putInt("cpu", data.getInt("cpu").coerceIn(0, 2000))
                .putLong("pss", data.getLong("pss").coerceIn(0, 4_194_304))
                .putLong("period", data.getLong("period").coerceIn(1, 120_000))
                .putLong("frame_time", data.getLong("frame_time").coerceIn(0, 5_000_000_000))
        }
        val recent = p.getString("log", "").orEmpty().lineSequence().filter { it.isNotEmpty() }.takeLastLines(59)
        editor.putString("log", (recent + "$now $key").joinToString("\n")).apply()
    }

    private fun Sequence<String>.takeLastLines(count: Int) = toList().takeLast(count)

    fun startupNote(c: Context): String? {
        val settings = runCatching { c.packageManager.getPackageInfo("com.android.settings", 0) }.getOrNull()
        val p = c.getSharedPreferences("diagnostics", 0)
        return when {
            settings == null -> "Android Settings package unavailable. Homepage hooks cannot start."
            Build.VERSION.SDK_INT != 35 -> "Android ${Build.VERSION.RELEASE} is experimental. Header, effects and navigation may vary by ROM."
            p.getLong("missing_header", 0) > p.getLong("homepage", 0) -> "This ROM exposed a different homepage layout. The custom header may be unavailable."
            else -> null
        }
    }

    fun report(c: Context): String = buildString {
        val p = c.getSharedPreferences("diagnostics", 0)
        val version = StudioState.version(c)
        val settings = runCatching {
            c.packageManager.getPackageInfo("com.android.settings", PackageManager.PackageInfoFlags.of(0))
        }.getOrNull()
        appendLine("Settings Canvas ${version.versionName} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Device · ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("ROM display build · ${Build.DISPLAY}")
        appendLine("Settings package · " + if (settings == null) "not detected" else "${settings.versionName ?: "unknown"} (${settings.longVersionCode})")
        val format = DateFormat.getDateTimeInstance()
        fun status(label: String, key: String) {
            val time = p.getLong(key, 0)
            appendLine("$label · " + if (time == 0L) "not observed" else format.format(Date(time)))
        }
        status("Homepage hook", "homepage")
        status("Subpage hook", "subpage")
        status("Missing homepage layout", "missing_header")
        status("Recovery", "recovery")
        appendLine("Customization · " + if (Config.snapshot(c).flag("master")) "enabled" else "paused")
        if (p.getLong("performance", 0) > 0) {
            appendLine()
            status("Last Settings process sample", "performance")
            val seconds = p.getLong("period", 0) / 1000.0
            if (seconds > 0) appendLine("Rendered frames/sec across sample · " + String.format(java.util.Locale.ROOT, "%.1f", p.getInt("frames", 0) / seconds))
            appendLine("Mean measured frame time · " + String.format(java.util.Locale.ROOT, "%.1f ms", p.getLong("frame_time", 0) / 1_000_000.0))
            appendLine("CPU · ${p.getInt("cpu", 0)}% of one core")
            appendLine("Settings process PSS · ${p.getLong("pss", 0) / 1024} MiB")
        }
        appendLine()
        appendLine("Recent module events")
        appendLine(p.getString("log", "").orEmpty().ifBlank { "No events recorded" })
    }

    class Sample(private val page: Activity, private val io: Executor) {
        private val main = Handler(Looper.getMainLooper())
        private var running = false
        private var frames = 0
        private var duration = 0L
        private var began = 0L
        private var cpuStart = 0L
        private val listener = Window.OnFrameMetricsAvailableListener { _, metric, _ ->
            val elapsed = metric.getMetric(FrameMetrics.TOTAL_DURATION)
            if (elapsed >= 0) { frames++; duration += elapsed }
        }
        private val capture = Runnable {
            val period = (SystemClock.elapsedRealtime() - began).coerceAtLeast(1)
            if (frames > 0) {
                val payload = Bundle().apply {
                    putInt("frames", frames)
                    putLong("period", period)
                    putLong("frame_time", duration / frames)
                    putInt("cpu", ((Process.getElapsedCpuTime() - cpuStart) * 100 / period).toInt())
                }
                io.execute { payload.putLong("pss", Debug.getPss()); send(page.applicationContext, "performance", payload) }
            }
            stop()
        }
        fun start() {
            if (running || !page.window.decorView.isHardwareAccelerated) return
            frames = 0
            duration = 0
            began = SystemClock.elapsedRealtime()
            cpuStart = Process.getElapsedCpuTime()
            if (runCatching { page.window.addOnFrameMetricsAvailableListener(listener, main) }.isSuccess) {
                running = true
                main.postDelayed(capture, 6000)
            }
        }
        fun stop() {
            main.removeCallbacks(capture)
            if (running) runCatching { page.window.removeOnFrameMetricsAvailableListener(listener) }
            running = false
        }
    }
}
