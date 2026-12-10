package dev.gui.settingscanvas

import android.app.Activity
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.WeakHashMap
import java.util.concurrent.Executors

class SettingsHook : IXposedHookLoadPackage {
    private val sessions = WeakHashMap<Activity, Session>()
    override fun handleLoadPackage(param: XC_LoadPackage.LoadPackageParam) {
        if (param.packageName != "com.android.settings" || param.processName != "com.android.settings") return
        runCatching {
            val clazz = XposedHelpers.findClass("com.android.settings.homepage.SettingsHomepageActivity", param.classLoader)
            XposedBridge.hookAllMethods(clazz, "onCreate", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    runCatching {
                        val activity = param.thisObject as Activity
                        if (!activity.isFinishing && sessions[activity] == null) {
                            sessions[activity] = Session(activity).also { it.start() }
                        }
                    }.onFailure { XposedBridge.log(it) }
                }
            })
            XposedBridge.hookAllMethods(Activity::class.java, "onDestroy", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) { runCatching { sessions.remove(param.thisObject as Activity)?.close() } }
            })
        }.onFailure { XposedBridge.log(it) }
    }

    private class Session(private val activity: Activity) {
        private val main = Handler(Looper.getMainLooper())
        private val io = Executors.newSingleThreadExecutor()
        private val root get() = activity.window.decorView
        private var closed = false
        private var generation = 0
        private var config = Bundle()
        private var header: FrameLayout? = null
        private var image: ImageView? = null
        private var overlay: View? = null
        private var bitmap: Bitmap? = null
        private val visibility = WeakHashMap<View, Int>()
        private val titles = WeakHashMap<TextView, CharSequence>()
        private val toolbarTitles = WeakHashMap<View, CharSequence>()
        private val backgrounds = WeakHashMap<View, Drawable?>()
        private val clips = WeakHashMap<View, Boolean>()
        private val refresh = Runnable { load() }
        private val observer = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) { main.removeCallbacks(refresh); main.postDelayed(refresh, 180) }
        }
        private val layout = android.view.ViewTreeObserver.OnGlobalLayoutListener { runCatching { ensureHeader(); applyVisuals() } }
        private val scroll = android.view.ViewTreeObserver.OnScrollChangedListener { runCatching { applyVisuals() } }
        fun start() {
            runCatching { activity.contentResolver.registerContentObserver(Config.URI, true, observer) }.onFailure { XposedBridge.log(it) }
            root.viewTreeObserver.addOnGlobalLayoutListener(layout)
            root.viewTreeObserver.addOnScrollChangedListener(scroll)
            load()
        }
        private fun load() {
            if (closed) return
            val ticket = ++generation
            io.execute {
                val result = runCatching {
                    val prefs = activity.contentResolver.call(Config.URI, "snapshot", null, null) ?: Bundle()
                    val picture = if (prefs.getBoolean("enabled")) runCatching {
                        activity.contentResolver.openInputStream(Config.IMAGE)?.use { BitmapFactory.decodeStream(it) }
                    }.getOrNull() else null
                    prefs to picture
                }
                main.post {
                    if (closed || ticket != generation) { result.getOrNull()?.second?.recycle(); return@post }
                    result.onSuccess { (prefs, picture) ->
                        config = prefs
                        runCatching {
                            val old = bitmap
                            bitmap = picture
                            ensureHeader()
                            image?.setImageBitmap(picture)
                            if (old !== picture) old?.recycle()
                            applyVisuals()
                        }.onFailure { XposedBridge.log(it) }
                    }.onFailure { XposedBridge.log(it) }
                }
            }
        }
        private fun dp(value: Int) = (value * activity.resources.displayMetrics.density + 0.5f).toInt()
        private fun find(name: String): View? {
            val id = activity.resources.getIdentifier(name, "id", "com.android.settings")
            return if (id == 0) null else root.findViewById(id)
        }
        private fun walk(view: View, action: (View) -> Unit) {
            action(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i), action)
        }
        private fun ensureHeader() {
            if (header != null || !config.getBoolean("enabled") || bitmap == null) return
            var parent = find("app_bar_container") as? LinearLayout
            if (parent == null) walk(root) { if (parent == null && it.javaClass.name.endsWith(".AppBarLayout")) parent = it as? LinearLayout }
            if (parent == null) parent = find("homepage_container") as? LinearLayout
            val host = parent ?: return
            val frame = FrameLayout(activity).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                clipToOutline = true
            }
            image = ImageView(activity).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            overlay = View(activity).apply { setBackgroundColor(Color.BLACK); isClickable = false }
            frame.addView(image, FrameLayout.LayoutParams(-1, -1))
            frame.addView(overlay, FrameLayout.LayoutParams(-1, -1))
            host.addView(frame, 0, LinearLayout.LayoutParams(-1, dp(180)))
            header = frame
            frame.setOnApplyWindowInsetsListener { _, insets -> updateInsets(insets); insets }
            frame.requestApplyInsets()
        }
        private fun updateInsets(insets: WindowInsets?) {
            val frame = header ?: return
            val top = insets?.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout())?.top ?: 0
            val location = IntArray(2)
            (frame.parent as? View)?.getLocationOnScreen(location)
            val safe = maxOf(0, top - location[1])
            val lp = frame.layoutParams as? ViewGroup.MarginLayoutParams ?: return
            val margin = dp(config.getInt("margin", 16).coerceIn(0, 24))
            val height = dp(config.getInt("height", 180).coerceIn(100, 300))
            if (lp.topMargin != safe || lp.marginStart != margin || lp.marginEnd != margin || lp.height != height) {
                lp.topMargin = safe; lp.marginStart = margin; lp.marginEnd = margin; lp.height = height
                frame.layoutParams = lp
            }
        }
        private fun applyVisuals() {
            if (closed) return
            val enabled = config.getBoolean("enabled") && bitmap != null
            header?.let {
                val wanted = if (enabled) View.VISIBLE else View.GONE
                if (it.visibility != wanted) it.visibility = wanted
                val radius = dp(config.getInt("radius", 20).coerceIn(0, 32)).toFloat()
                val bg = it.background as? GradientDrawable
                if (bg == null || bg.cornerRadius != radius) it.background = GradientDrawable().apply { setColor(Color.TRANSPARENT); cornerRadius = radius }
                overlay?.alpha = config.getInt("dim", 0).coerceIn(0, 80) / 100f
                updateInsets(root.rootWindowInsets)
            }
            fun hide(name: String, shouldHide: Boolean) {
                find(name)?.let {
                    if (shouldHide) {
                        if (!visibility.containsKey(it)) visibility[it] = it.visibility
                        if (it.visibility != View.GONE) it.visibility = View.GONE
                    } else visibility.remove(it)?.let { value -> it.visibility = value }
                }
            }
            listOf("search_bar", "homepage_app_bar_footer", "search_action_bar", "search_action_bar_two_pane").forEach { hide(it, config.getBoolean("hideSearch")) }
            listOf("account_avatar", "account_avatar_two_pane_version").forEach { hide(it, config.getBoolean("hideAvatar")) }
            val title = config.getString("title", "").orEmpty()
            listOf("homepage_title", "search_bar_title").forEach { name ->
                (find(name) as? TextView)?.let {
                    if (title.isNotBlank()) { if (!titles.containsKey(it)) titles[it] = it.text; if (it.text.toString() != title) it.text = title }
                    else titles.remove(it)?.let { original -> it.text = original }
                }
            }
            walk(root) { view ->
                if (view.javaClass.name.endsWith("CollapsingToolbarLayout")) runCatching {
                    if (title.isNotBlank()) {
                        if (!toolbarTitles.containsKey(view)) toolbarTitles[view] = XposedHelpers.callMethod(view, "getTitle") as? CharSequence ?: ""
                        if (XposedHelpers.callMethod(view, "getTitle")?.toString() != title) XposedHelpers.callMethod(view, "setTitle", title)
                    } else toolbarTitles.remove(view)?.let { XposedHelpers.callMethod(view, "setTitle", it) }
                }
            }
            val list = find("recycler_view") as? ViewGroup
            if (config.getBoolean("cards") && list != null) {
                val value = android.util.TypedValue()
                activity.theme.resolveAttribute(android.R.attr.colorBackground, value, true)
                val color = if (value.resourceId != 0) activity.getColor(value.resourceId) else value.data
                for (i in 0 until list.childCount) {
                    val row = list.getChildAt(i)
                    if (!backgrounds.containsKey(row)) {
                        backgrounds[row] = row.background
                        clips[row] = row.clipToOutline
                        row.background = GradientDrawable().apply { setColor(color); cornerRadius = dp(20).toFloat(); setStroke(dp(1), 0x33808080) }
                        row.clipToOutline = true
                    }
                }
            } else if (!config.getBoolean("cards")) {
                backgrounds.forEach { (view, bg) -> view.background = bg; view.clipToOutline = clips[view] ?: false }
                backgrounds.clear(); clips.clear()
            }
        }
        fun close() {
            closed = true
            main.removeCallbacks(refresh)
            runCatching { activity.contentResolver.unregisterContentObserver(observer) }
            if (root.viewTreeObserver.isAlive) {
                root.viewTreeObserver.removeOnGlobalLayoutListener(layout)
                root.viewTreeObserver.removeOnScrollChangedListener(scroll)
            }
            image?.setImageDrawable(null)
            bitmap?.recycle(); bitmap = null
            io.shutdown()
        }
    }
}
