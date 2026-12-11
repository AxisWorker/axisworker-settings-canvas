package dev.gui.settingscanvas

import android.app.Activity
import android.content.Intent
import android.view.MotionEvent
import android.database.ContentObserver
import android.graphics.drawable.Drawable
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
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
    private val subpageEffects = WeakHashMap<Activity, SubpageEffects>()
    private val subpageReader by lazy { Executors.newSingleThreadExecutor() }
    private val transitions by lazy { SubpageTransitionEngine(subpageReader) }
    private val openedPages = WeakHashMap<Activity, Boolean>()
    override fun handleLoadPackage(param: XC_LoadPackage.LoadPackageParam) {
        if (param.packageName != "com.android.settings" || param.processName != "com.android.settings") return
        runCatching {
            installTransitionHooks(param.classLoader)
            runCatching {
                val preference = XposedHelpers.findClass("androidx.preference.PreferenceFragmentCompat", param.classLoader)
                XposedBridge.hookAllMethods(preference, "onCreate", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) { runCatching {
                        val fragment = param.thisObject
                        val page = XposedHelpers.callMethod(fragment, "getActivity") as? Activity ?: return@runCatching
                        NativeItemRules.register(page, fragment)
                    } }
                })
            }
            val clazz = XposedHelpers.findClass("com.android.settings.homepage.SettingsHomepageActivity", param.classLoader)
            XposedBridge.hookAllMethods(clazz, "onCreate", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    runCatching {
                        val activity = param.thisObject as Activity
                        if (!activity.isFinishing && sessions[activity] == null) sessions[activity] = Session(activity).also { it.start() }
                    }.onFailure { XposedBridge.log(it) }
                }
            })
            XposedBridge.hookAllMethods(Activity::class.java, "onDestroy", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) { runCatching {
                    val page = param.thisObject as Activity
                    if (android.os.Build.VERSION.SDK_INT >= 35) runCatching { transitions.destroy(page) }
                    subpageEffects.remove(page)?.close()
                    sessions.remove(page)?.close()
                } }
            })
            XposedBridge.hookAllMethods(Activity::class.java, "onPause", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) { runCatching {
                    val page = param.thisObject as Activity
                    val keepUnderlay = android.os.Build.VERSION.SDK_INT >= 35 &&
                        runCatching { transitions.keepUnderlay(page) }.getOrDefault(false)
                    if (android.os.Build.VERSION.SDK_INT >= 35) runCatching { transitions.pause(page) }
                    if (keepUnderlay) {
                        val owner = java.lang.ref.WeakReference(page)
                        Handler(Looper.getMainLooper()).postDelayed({
                            runCatching {
                                val source = owner.get() ?: return@runCatching
                                if (!transitions.isResumed(source)) {
                                    subpageEffects[source]?.pause()
                                    sessions[source]?.playback(false)
                                }
                            }
                        }, 1150L)
                    } else {
                        subpageEffects[page]?.pause()
                        sessions[page]?.playback(false)
                    }
                } }
            })
            XposedBridge.hookAllMethods(Activity::class.java, "onPostResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) { runCatching {
                    val page = param.thisObject as Activity
                    val advanced = android.os.Build.VERSION.SDK_INT >= 35 && runCatching { transitions.postResume(page) }.getOrDefault(false)
                    sessions[page]?.playback(true)
                    if (!sessions.containsKey(page) && isSettingsSubpage(page)) {
                        subpageEffects.getOrPut(page) { SubpageEffects(page, subpageReader) }.resume()
                    }
                    if (!sessions.containsKey(page) && page.javaClass.name.startsWith("com.android.settings.") && openedPages[page] != true) {
                        openedPages[page] = true
                        if (!advanced) sessions.values.firstOrNull()?.animatePage(page)
                    }
                } }
            })
            XposedBridge.hookAllMethods(Activity::class.java, "onResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) { runCatching {
                    val page = param.thisObject as Activity
                    if (android.os.Build.VERSION.SDK_INT >= 35) runCatching { transitions.resuming(page) }
                    sessions[page]?.reload()
                } }
            })
        }.onFailure { XposedBridge.log(it) }
        runCatching {
            val adapter = XposedHelpers.findClass("androidx.preference.PreferenceGroupAdapter", param.classLoader)
            XposedBridge.hookAllMethods(adapter, "onBindViewHolder", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    runCatching {
                        val row = XposedHelpers.getObjectField(param.args[0], "itemView") as View
                        sessions.values.toList().forEach { it.rowBound(row) }
                    }
                }
            })
        }.onFailure { XposedBridge.log(it) }
    }
    private fun installTransitionHooks(loader: ClassLoader) {
        if (android.os.Build.VERSION.SDK_INT < 35) return
        runCatching {
            XposedHelpers.findAndHookMethod(Activity::class.java, "dispatchTouchEvent", MotionEvent::class.java, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) { runCatching {
                    val page = param.thisObject as Activity
                    val event = param.args[0] as MotionEvent
                    transitions.touch(page, event)
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        sessions[page]?.particleTouch(event)
                        subpageEffects[page]?.particleTouch(event)
                    }
                } }
            })
            XposedHelpers.findAndHookMethod(Activity::class.java, "startActivityForResult", Intent::class.java, Int::class.javaPrimitiveType, Bundle::class.java, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) { runCatching {
                    (param.args[0] as? Intent)?.let { transitions.launching(param.thisObject as Activity, it) }
                } }

                override fun afterHookedMethod(param: MethodHookParam) { runCatching {
                    if (param.hasThrowable()) transitions.launchFailed(param.thisObject as Activity)
                } }
            })
            XposedHelpers.findAndHookMethod(Activity::class.java, "onCreate", Bundle::class.java, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) { runCatching {
                    transitions.creating(param.thisObject as Activity)
                } }
            })
        }.onFailure { XposedBridge.log(it) }
        runCatching {
            val manager = XposedHelpers.findClass("androidx.fragment.app.FragmentStateManager", loader)
            XposedHelpers.findAndHookMethod(manager, "createView", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) { runCatching {
                    if (param.hasThrowable()) return@runCatching
                    val fragment = XposedHelpers.callMethod(param.thisObject, "getFragment")
                    if (XposedHelpers.callMethod(fragment, "getParentFragment") != null ||
                        !fragment.javaClass.name.startsWith("com.android.settings.")) return@runCatching
                    val activity = XposedHelpers.callMethod(fragment, "getActivity") as? Activity ?: return@runCatching
                    val view = XposedHelpers.callMethod(fragment, "getView") as? View ?: return@runCatching
                    if (view.visibility == View.VISIBLE) transitions.fragment(activity, view)
                } }
            })
        }.onFailure { XposedBridge.log(it) }
    }

    private fun isSettingsSubpage(page: Activity): Boolean {
        val name = page.javaClass.name
        return name == "com.android.settings.SubSettings" || name.startsWith("com.android.settings.Settings\$") ||
            name.startsWith("com.android.settings.wifi.") || name.startsWith("com.android.settings.applications.")
    }

    private class SubpageEffects(private val page: Activity, private val reader: java.util.concurrent.Executor) {
        private val scene = EffectsScene(page.window.decorView, false)
        private val decorExtras = CanvasOverlay(page.window.decorView)
        private val contrast = SettingsContrast(page.window.decorView)
        private val resolver = page.contentResolver
        private var watching = false
        private var generation = 0
        private var running = false
        private val changes = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = read()
        }

        fun resume() {
            running = true
            reader.execute { Diagnostics.send(page, "subpage") }
            if (!watching) watching = runCatching { resolver.registerContentObserver(Config.URI, true, changes) }.isSuccess
            scene.active(true)
            decorExtras.active(true)
            read()
        }

        fun pause() {
            running = false
            generation++
            scene.active(false)
            decorExtras.active(false)
            contrast.active(false)
            if (watching) runCatching { resolver.unregisterContentObserver(changes) }
            watching = false
        }

        fun close() = pause()
        fun particleTouch(event: MotionEvent) { scene.touch(event.rawX, event.rawY); decorExtras.touch(event.rawX, event.rawY) }

        private fun read() {
            val ticket = ++generation
            reader.execute {
                val options = runCatching { resolver.call(Config.URI, "snapshot", null, null) }.getOrNull()
                page.runOnUiThread {
                    if (running && ticket == generation) {
                        val current = options ?: Bundle().apply { putBoolean("fxEnabled", false) }
                        decorExtras.update(current)
                        scene.update(if (ItemRules.isExcluded(page, current)) Bundle(current).apply { putBoolean("fxEnabled", false) } else current)
                        runCatching { NativeItemRules.update(page, current) }.getOrDefault(emptyMap()).forEach { (screen, keys) ->
                            reader.execute { runCatching { resolver.call(Config.URI, "itemCatalog", screen, Bundle().apply { putString("keys", keys) }) } }
                        }
                        contrast.active(options != null && options.flag("master") && options.flag("highContrast"))
                    }
                }
            }
        }
    }
    private class Session(private val activity: Activity) {
        private val main = Handler(Looper.getMainLooper())
        private val io = Executors.newSingleThreadExecutor()
        private val root get() = activity.window.decorView
        private var closed = false
        private var resumed = true
        private var revision = 0
        private var loadGeneration = 0
        private var recoveryChecked = false
        private val sample = Diagnostics.Sample(activity, io)
        private var missingLayout = false
        private var hiddenSystemBars = 0
        private var presentationActive = false
        private fun presentation(show: Boolean) {
            if (show == presentationActive) return
            val controller = activity.window.insetsController ?: return
            val insets = root.rootWindowInsets
            val status = WindowInsets.Type.statusBars()
            val nav = WindowInsets.Type.navigationBars()
            if (show) {
                hiddenSystemBars = (if (insets?.isVisible(status) == true) status else 0) or (if (insets?.isVisible(nav) == true) nav else 0)
                controller.hide(status or nav)
            } else if (hiddenSystemBars != 0) controller.show(hiddenSystemBars)
            presentationActive = show
        }
        private var receiverAttached = false
        private var lastPageColor: Int? = null
        private val minute = object : Runnable {
            override fun run() {
                if (closed || !resumed) return
                if (loaded && config.flag("master")) runCatching {
                    val value = Palette(activity, config).page
                    if (lastPageColor != value) {
                        lastPageColor = value
                        revision++
                        styler.clear()
                        applyLayout()
                        rebuildHeader()
                        scheduleRows()
                    }
                    if (config.number("bannerRotation") == 1) requestImages()
                }
                main.postDelayed(this, 15000)
            }
        }
        private val unlock = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_USER_PRESENT && config.number("bannerRotation") == 2 && !closed) {
                    io.execute { runCatching { activity.contentResolver.call(Config.URI, "rotateUnlock", null, null) } }
                }
            }
        }
        private var config = Bundle()
        private var loaded = false
        private var header: HomeHeader? = null
        private var banner: Drawable? = null
        private var avatar: Drawable? = null
        private var imageKey = ""
        private val styler = RowStyler()
        private val effects = EffectsScene(activity.window.decorView, true)
        private val decorExtras = CanvasOverlay(activity.window.decorView)
        private val homeMotion = HomeMotion(activity.window.decorView)
        private var wallpaper: android.graphics.Bitmap? = null
        private var frostedWallpaper: android.graphics.Bitmap? = null
        private var flingScroller: android.widget.OverScroller? = null
        private var lastFriction = 100

        private fun updateFling(view: View?, percent: Int) {
            if (percent == lastFriction && (percent == 100 || flingScroller != null)) return
            val current = flingScroller ?: runCatching {
                if (view == null) null else XposedHelpers.getObjectField(view, "mScroller") as? android.widget.OverScroller
            }.getOrNull()
            if (current != null) {
                current.setFriction(android.view.ViewConfiguration.getScrollFriction() * percent / 100f)
                flingScroller = if (percent == 100) null else current
                lastFriction = percent
            }
        }
        private var wallpaperVersion = -1L
        private var wallpaperSurface: Drawable? = null
        private var wallpaperSignature = ""
        private var motionList: ViewGroup? = null
        private var columnsHost: ViewGroup? = null
        private var originalManager: Any? = null

        private fun restoreColumns() {
            val list = columnsHost ?: return
            val original = originalManager
            columnsHost = null
            originalManager = null
            if (original != null) runCatching { XposedHelpers.callMethod(list, "setLayoutManager", original) }
        }

        private fun tabletColumns(list: ViewGroup): Boolean {
            if (!config.flag("tabletColumns") || activity.resources.configuration.smallestScreenWidthDp < 600) {
                restoreColumns()
                return false
            }
            if (columnsHost === list) return true
            restoreColumns()
            return runCatching {
                val old = XposedHelpers.callMethod(list, "getLayoutManager") ?: return@runCatching false
                val clazz = XposedHelpers.findClass("androidx.recyclerview.widget.GridLayoutManager", list.javaClass.classLoader)
                val grid = XposedHelpers.newInstance(clazz, activity, 2)
                XposedHelpers.callMethod(list, "setLayoutManager", grid)
                columnsHost = list
                originalManager = old
                true
            }.getOrDefault(false)
        }
        private val touchListeners = WeakHashMap<View, View.OnTouchListener?>()
        private val visibility = WeakHashMap<View, Int>()
        private val backgrounds = WeakHashMap<View, Drawable?>()
        private val paddings = WeakHashMap<View, IntArray>()
        private val titles = WeakHashMap<TextView, CharSequence>()
        private val orders = WeakHashMap<Any, Int>()
        private var orderedRevision = -1
        private var scrollBehavior: Any? = null
        private var behaviorSaved = false
        private val originalBars = activity.window.insetsController?.systemBarsAppearance ?: 0
        private var originalScrollBar: Boolean? = null
        private var originalListScrollBar: Boolean? = null
        private val reloadTask = Runnable { load() }
        private val rowsTask = Runnable { runCatching { applyRows() }.onFailure { XposedBridge.log(it); io.execute { Diagnostics.send(activity, "rows_failed") } } }
        private val observer = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) { main.removeCallbacks(reloadTask); main.postDelayed(reloadTask, 180) }
        }
        private val layout = android.view.ViewTreeObserver.OnGlobalLayoutListener {
            decorExtras.updateBounds()
            if (loaded) runCatching { applyLayout(); scheduleRows(); requestImages() }
        }
        private val scroll = android.view.ViewTreeObserver.OnScrollChangedListener {
            header?.updatePlayback(resumed)
            scrollPosition()
            scheduleRows()
        }

        private fun scrollPosition() {
            val viewport = find("main_content_scrollable_container")
            val list = motionList
            val listOffset = if (list == null) 0 else runCatching {
                XposedHelpers.callMethod(list, "computeVerticalScrollOffset") as Int
            }.getOrDefault(0)
            val offset = (viewport?.scrollY ?: 0) + listOffset
            homeMotion.scroll(offset)
            effects.scroll(offset)
            header?.translationY = if (config.flag("fixedHeader")) (viewport?.scrollY ?: 0).toFloat() else 0f
        }
        fun start() {
            io.execute { Diagnostics.send(activity, "homepage") }
            receiverAttached = runCatching {
                activity.registerReceiver(unlock, android.content.IntentFilter(Intent.ACTION_USER_PRESENT), android.content.Context.RECEIVER_EXPORTED)
            }.isSuccess
            runCatching { activity.contentResolver.registerContentObserver(Config.URI, true, observer) }.onFailure { XposedBridge.log(it) }
            root.viewTreeObserver.addOnGlobalLayoutListener(layout)
            root.viewTreeObserver.addOnScrollChangedListener(scroll)
            load()
        }
        fun reload() { if (!closed) { main.removeCallbacks(reloadTask); main.post(reloadTask) } }
        private fun load() {
            if (closed) return
            val ticket = ++loadGeneration
            val checkRecovery = !recoveryChecked
            recoveryChecked = true
            io.execute {
                if (checkRecovery) runCatching {
                    val exits = activity.getSystemService(android.app.ActivityManager::class.java)
                        ?.getHistoricalProcessExitReasons(activity.packageName, 0, 3).orEmpty()
                    val oldestCrash = exits.lastOrNull()?.timestamp ?: 0L
                    val consecutive = exits.size == 3 && exits.all {
                        it.processName == "com.android.settings" && (it.reason == android.app.ApplicationExitInfo.REASON_CRASH ||
                            it.reason == android.app.ApplicationExitInfo.REASON_CRASH_NATIVE)
                    } && System.currentTimeMillis() - oldestCrash in 0..600_000L
                    activity.contentResolver.call(Config.URI, "recovery", null, Bundle().apply {
                        if (consecutive) putLong("oldestCrash", oldestCrash)
                    })
                }
                val result = runCatching { requireNotNull(activity.contentResolver.call(Config.URI, "snapshot", null, null)) }
                main.post {
                    if (closed || ticket != loadGeneration) return@post
                    result.onSuccess { b ->
                        if (loaded && config.size() == b.size() && config.keySet().all { config.get(it) == b.get(it) }) return@onSuccess
                        styler.clear()
                        homeMotion.stop()
                        restoreTouches()
                        config = b
                        lastPageColor = Palette(activity, b).page
                        if (resumed && b.flag("diagnosticSample")) sample.start()
                        effects.update(b)
                        decorExtras.update(b)
                        effects.active(resumed)
                        loaded = true
                        revision++
                        runCatching {
                            if (!b.flag("master")) restore()
                            else { applyLayout(); rebuildHeader(); scheduleRows(); requestImages() }
                        }.onFailure { XposedBridge.log(it); io.execute { Diagnostics.send(activity, "layout_failed") } }
                    }.onFailure { XposedBridge.log(it); io.execute { Diagnostics.send(activity, "snapshot_failed") } }
                }
            }
        }
        private fun find(name: String): View? {
            val id = activity.resources.getIdentifier(name, "id", "com.android.settings")
            return if (id == 0) null else root.findViewById(id)
        }
        private fun hide(view: View?, hidden: Boolean) {
            view ?: return
            if (hidden) {
                if (!visibility.containsKey(view)) visibility[view] = view.visibility
                if (view.visibility != View.GONE) view.visibility = View.GONE
            } else visibility.remove(view)?.let { view.visibility = it }
        }
        private fun color(view: View?, color: Int) {
            view ?: return
            if (!backgrounds.containsKey(view)) backgrounds[view] = view.background
            if ((view.background as? android.graphics.drawable.ColorDrawable)?.color != color) view.setBackgroundColor(color)
        }
        private fun padding(view: View, left: Int, top: Int, right: Int, bottom: Int) {
            if (!paddings.containsKey(view)) paddings[view] = intArrayOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
            if (view.paddingLeft != left || view.paddingTop != top || view.paddingRight != right || view.paddingBottom != bottom) view.setPadding(left, top, right, bottom)
        }
        private fun ensureHeader(): Boolean {
            if (header != null) return true
            val host = find("homepage_container") as? LinearLayout ?: return false
            val viewport = find("main_content_scrollable_container") as? ViewGroup ?: return false
            if (host.parent !== viewport) return false
            header = HomeHeader(activity).apply {
                onSearch = { openSearch() }
                onSearchLong = { SettingsLinks.show(activity, config, ::openSearch) }
                onAvatar = { openAvatar() }
            }
            host.addView(header, 0, LinearLayout.LayoutParams(-1, -2))
            rebuildHeader()
            return true
        }
        private fun rebuildHeader() {
            val face = (find("account_avatar") as? ImageView)?.drawable
            header?.bind(config, banner, avatar, face)
        }
        private fun applyLayout() {
            if (closed || !config.flag("master")) return
            presentation(config.flag("immersivePresentation") && resumed)
            val custom = config.flag("customHomepage") && ensureHeader()
            if (!custom && config.flag("customHomepage") && !missingLayout && root.isLaidOut) {
                missingLayout = true
                io.execute { Diagnostics.send(activity, "missing_header") }
            }
            header?.elevation = if (config.flag("fixedHeader")) activity.dp(8).toFloat() else 0f
            header?.let { hide(it, !custom) }
            val appbar = find("app_bar")
            hide(appbar, custom)
            val viewport = find("main_content_scrollable_container")
            updateFling(viewport, config.number("flingFriction"))
            if (viewport != null) {
                val lp = viewport.layoutParams
                if (custom && lp != null) runCatching {
                    if (!behaviorSaved) { scrollBehavior = XposedHelpers.callMethod(lp, "getBehavior"); behaviorSaved = true }
                    if (XposedHelpers.callMethod(lp, "getBehavior") != null) { XposedHelpers.callMethod(lp, "setBehavior", null); viewport.layoutParams = lp }
                }
                else restoreBehavior()
                if (originalScrollBar == null) originalScrollBar = viewport.isVerticalScrollBarEnabled
                viewport.isVerticalScrollBarEnabled = if (config.flag("hideScrollBar")) false else originalScrollBar ?: true
                val host = find("homepage_container")
                if (host != null && custom) {
                    val pos = IntArray(2)
                    viewport.getLocationOnScreen(pos)
                    val safe = root.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout())?.top ?: 0
                    val original = paddings[host] ?: intArrayOf(host.paddingLeft, host.paddingTop, host.paddingRight, host.paddingBottom)
                    padding(host, original[0], original[1] + maxOf(0, safe - pos[1]), original[2], original[3])
                } else if (host != null) paddings.remove(host)?.let { host.setPadding(it[0], it[1], it[2], it[3]) }
            }
            if (!custom) {
                listOf("search_bar", "homepage_app_bar_footer", "search_action_bar", "search_action_bar_two_pane").forEach { hide(find(it), config.flag("hideSearch")) }
                listOf("account_avatar", "account_avatar_two_pane_version").forEach { hide(find(it), config.flag("hideAvatar")) }
                (find("homepage_title") as? TextView)?.let {
                    if (config.value("title").isNotBlank()) { if (!titles.containsKey(it)) titles[it] = it.text; if (it.text.toString() != config.value("title")) it.text = config.value("title") }
                    else titles.remove(it)?.let { text -> it.text = text }
                }
            } else {
                listOf("search_bar", "homepage_app_bar_footer", "search_action_bar", "search_action_bar_two_pane", "account_avatar", "account_avatar_two_pane_version").forEach { hide(find(it), false) }
            }
            listOf("suggestion_content", "suggestion_container_two_pane", "contextual_cards_content").forEach { hide(find(it), config.flag("hideSuggestions")) }
            val p = Palette(activity, config)
            val canvas = find("settings_homepage_container")
            val bitmap = wallpaper?.takeIf { config.flag("wallpaperEnabled") && !config.flag("highContrast") }
            val showField = config.flag("fxEnabled") && config.number("fxAtmosphere") != 0 && config.number("fxScope") in 0..1
            if (canvas != null && (bitmap != null || showField)) {
                if (!backgrounds.containsKey(canvas)) backgrounds[canvas] = canvas.background
                val signature = "${bitmap != null}:${wallpaperVersion}:${p.page}:${config.number("wallpaperDim")}:${config.number("wallpaperFit")}:" +
                    ImageTools.adjustments.joinToString { config.number("wallpaper" + it.first).toString() }
                if (wallpaperSignature != signature || wallpaperSurface == null) {
                    wallpaperSignature = signature
                    wallpaperSurface = if (bitmap != null) HomepageWallpaper(bitmap, p.page, config.number("wallpaperDim"), config.number("wallpaperFit"),
                        ImageTools.filter(config, "wallpaper"), ImageTools.blur(activity, config, "wallpaper"))
                        else android.graphics.drawable.ColorDrawable(p.page)
                }
                val surface = requireNotNull(wallpaperSurface)
                val expected = if (showField) effects.backdrop(surface) else surface.also { effects.clearBackdrop() }
                if (canvas.background !== expected) {
                    canvas.background = expected
                    expected.callback = canvas
                }
                color(find("homepage_container"), Color.TRANSPARENT)
            } else {
                effects.clearBackdrop()
                color(canvas, p.page)
                color(find("homepage_container"), p.page)
            }
            color(find("app_bar_container"), p.page)
            color(root.findViewById(android.R.id.content), p.page)
            val light = Color.red(p.page) * 299 + Color.green(p.page) * 587 + Color.blue(p.page) * 114 > 150000
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            activity.window.insetsController?.setSystemBarsAppearance(if (light) mask else 0, mask)
        }
        private fun requestImages() {
            if (closed || !loaded || !config.flag("master")) return
            val b = Bundle(config)
            val version = b.getLong("wallpaperVersion")
            if (version != wallpaperVersion) {
                wallpaperVersion = version
                wallpaper = null
                frostedWallpaper = null
                if (version > 0) io.execute {
                    val photo = Images.wallpaper(activity)
                    val frost = photo?.let(FrostedBackdrop::generate)
                    main.post {
                        if (!closed && wallpaperVersion == version) {
                            wallpaper = photo
                            frostedWallpaper = frost
                            revision++
                            scheduleRows()
                            runCatching { applyLayout() }.onFailure { XposedBridge.log(it) }
                        }
                    }
                }
            }
            val width = ((header?.width?.takeIf { it > 0 } ?: activity.resources.displayMetrics.widthPixels) - activity.dp(b.number("margin") * 2)).coerceAtLeast(activity.dp(120))
            val height = activity.dp(b.number("height"))
            val key = "${b.getLong("imageVersion")}:${b.getLong("rotationVersion")}:${RotatingBanner.slot(b)}:${b.getLong("avatarVersion")}:$width:$height:${b.number("focusX")}:${b.number("focusY")}:${b.number("zoom")}:${b.number("imageQuality")}:${b.number("avatarSize")}:${b.flag("enabled")}:${b.flag("hideAvatar")}"
            if (imageKey == key) return
            imageKey = key
            io.execute {
                val picture = if (b.flag("enabled")) Images.load(activity, false, width, height, b) else null
                val face = if (!b.flag("hideAvatar")) Images.load(activity, true, activity.dp(b.number("avatarSize")), activity.dp(b.number("avatarSize")), b) else null
                main.post {
                    if (closed || imageKey != key) { Images.release(picture); Images.release(face); return@post }
                    header?.clearImages()
                    Images.release(banner); Images.release(avatar)
                    banner = picture; avatar = face
                    runCatching { rebuildHeader() }.onFailure { XposedBridge.log(it) }
                }
            }
        }
        private fun openSearch() {
            runCatching {
                val search = listOf("search_action_bar", "search_bar", "search_bar_title").mapNotNull { find(it) }.firstOrNull { it.hasOnClickListeners() }
                if (search == null || !search.performClick()) {
                    val intent = android.content.Intent("android.settings.APP_SEARCH_SETTINGS").setPackage("com.android.settings")
                    if (intent.resolveActivity(activity.packageManager) != null) activity.startActivity(intent)
                }
            }.onFailure { XposedBridge.log(it) }
        }
        private fun openAvatar() {
            runCatching {
                val native = find("account_avatar")
                if (native == null || !native.hasOnClickListeners() || !native.performClick()) activity.startActivity(android.content.Intent(android.provider.Settings.ACTION_SYNC_SETTINGS))
            }.onFailure { XposedBridge.log(it) }
        }
        private fun adapter(list: ViewGroup): Any? = runCatching { XposedHelpers.callMethod(list, "getAdapter") }.getOrNull()
        private fun key(adapter: Any, position: Int): String = if (position < 0) "" else runCatching {
            val preference = XposedHelpers.callMethod(adapter, "getItem", position) ?: return@runCatching ""
            XposedHelpers.callMethod(preference, "getKey")?.toString().orEmpty()
        }.getOrDefault("")
        private fun reorder(adapter: Any, count: Int) {
            if (orderedRevision == revision) return
            orderedRevision = revision
            val desired = listOf("network", "connected_devices", "communal", "display", "wallpaper", "apps", "notifications", "sound", "priority_modes", "battery", "storage", "security", "safety_center", "privacy", "location", "emergency", "accessibility", "accounts", "system", "about_device", "support")
            val custom = ItemRules.homeOrder(config)
            val preferences = (0 until count).mapNotNull { runCatching { XposedHelpers.callMethod(adapter, "getItem", it) }.getOrNull() }
            preferences.forEach { pref -> runCatching {
                if (!orders.containsKey(pref)) orders[pref] = XposedHelpers.callMethod(pref, "getOrder") as Int
                val name = XposedHelpers.callMethod(pref, "getKey")?.toString().orEmpty().removePrefix("top_level_")
                val index = desired.indexOf(name)
                val customIndex = custom.indexOf("top_level_$name")
                val order = if (customIndex >= 0) -5000 + customIndex * 10 else if (config.flag("referenceOrder") && index >= 0) -1000 + index * 10 else orders[pref] ?: 0
                if (XposedHelpers.callMethod(pref, "getOrder") != order) XposedHelpers.callMethod(pref, "setOrder", order)
            } }
        }
        private fun applyRows() {
            if (closed || !loaded || !config.flag("master")) return
            val list = find("recycler_view") as? ViewGroup ?: return
            val adapter = adapter(list) ?: return
            val count = runCatching { XposedHelpers.callMethod(adapter, "getItemCount") as Int }.getOrDefault(0)
            if (runCatching { XposedHelpers.callMethod(list, "isComputingLayout") as Boolean }.getOrDefault(true)) { scheduleRows(); return }
            val grid = tabletColumns(list)
            val style = if (grid) Bundle(config).apply { putBoolean("groupCards", false) } else config
            reorder(adapter, count)
            if (orderedRevision == revision && runCatching { XposedHelpers.callMethod(list, "hasPendingAdapterUpdates") as Boolean }.getOrDefault(false)) { scheduleRows(); return }
            val margin = activity.dp(config.number("cardMargin"))
            val saved = paddings[list] ?: intArrayOf(list.paddingLeft, list.paddingTop, list.paddingRight, list.paddingBottom)
            padding(list, margin, saved[1], margin, saved[3])
            if (originalListScrollBar == null) originalListScrollBar = list.isVerticalScrollBarEnabled
            list.isVerticalScrollBarEnabled = if (config.flag("hideScrollBar")) false else originalListScrollBar ?: true
            data class Item(val key: String, val title: String, val category: Boolean, val selectable: Boolean)
            val items = (0 until count).map { pos ->
                runCatching {
                    val pref = XposedHelpers.callMethod(adapter, "getItem", pos) ?: error("Missing item")
                    val title = XposedHelpers.callMethod(pref, "getTitle")?.toString().orEmpty()
                    val category = generateSequence(pref.javaClass as Class<*>?) { it.superclass }.any { it.name.endsWith("PreferenceCategory") || it.simpleName.contains("Spacer") }
                    Item(key(adapter, pos), title, category, XposedHelpers.callMethod(pref, "isSelectable") as Boolean)
                }.getOrDefault(Item("", "", true, false))
            }
            motionList = list
            val motionRows = ArrayList<View>()
            val wallpaperHost = find("settings_homepage_container")
            val contentPositions = items.indices.filter { RowPolicy.style(items[it].title, "", items[it].category) }
            for (i in 0 until list.childCount) {
                val row = list.getChildAt(i)
                val pos = runCatching { XposedHelpers.callMethod(list, "getChildAdapterPosition", row) as Int }.getOrDefault(-1)
                if (pos !in items.indices) continue
                val item = items[pos]
                val rendered = (row.findViewById<View>(android.R.id.title) as? TextView)?.text?.toString().orEmpty()
                if (RowPolicy.empty(item.title, rendered, item.selectable, item.category)) {
                    if (config.flag("hideEmptyRows")) styler.collapse(row) else styler.restoreRow(row)
                    continue
                }
                if (!RowPolicy.style(item.title, rendered, item.category)) { styler.restoreRow(row); continue }
                val group = RowStyler.group(item.key)
                val previous = contentPositions.lastOrNull { it < pos }
                val next = contentPositions.firstOrNull { it > pos }
                val first = !config.flag("groupCards") || previous == null || RowStyler.group(items[previous].key) != group
                val last = !config.flag("groupCards") || next == null || RowStyler.group(items[next].key) != group
                styler.apply(row, item.key, first, last, style, revision, previous == null, frostedWallpaper, wallpaperHost)
                if ((config.flag("pressMotion") || config.flag("categoryHaptics") || config.flag("interactionSound")) && !touchListeners.containsKey(row)) runCatching {
                    val listenerInfo = XposedHelpers.callMethod(row, "getListenerInfo")
                    val native = XposedHelpers.getObjectField(listenerInfo, "mOnTouchListener") as? View.OnTouchListener
                    touchListeners[row] = native
                    row.setOnTouchListener { view, event ->
                        Motion.press(view, event, config)
                        if (event.actionMasked == MotionEvent.ACTION_DOWN && config.flag("categoryHaptics")) VisualExtras.haptic(view, config)
                        if (event.actionMasked == MotionEvent.ACTION_UP) VisualExtras.sound(view, config)
                        native?.onTouch(view, event) ?: false
                    }
                }
                motionRows.add(row)
            }
            homeMotion.update(motionRows, find("main_content_scrollable_container") ?: list, config)
            homeMotion.active(resumed)
            scrollPosition()
            header?.updatePlayback(resumed)
        }
        fun particleTouch(event: MotionEvent) { effects.touch(event.rawX, event.rawY); decorExtras.touch(event.rawX, event.rawY) }
        fun rowBound(row: View) { styler.invalidate(row); scheduleRows() }
        fun scheduleRows() { if (!closed && !main.hasCallbacks(rowsTask)) main.postDelayed(rowsTask, 16) }
        fun playback(active: Boolean) {
            resumed = active
            effects.active(active)
            decorExtras.active(active)
            homeMotion.active(active)
            header?.updatePlayback(active)
            main.removeCallbacks(minute)
            presentation(active && config.flag("master") && config.flag("immersivePresentation"))
            if (active) {
                main.post(minute)
                if (config.flag("diagnosticSample")) sample.start()
            } else sample.stop()
        }
        fun animatePage(page: Activity) {
            if (!config.flag("master") || !config.flag("pageMotion") || !Motion.allowed(page, config) || ItemRules.isExcluded(page, config)) return
            val content = page.findViewById<ViewGroup>(android.R.id.content)
            val view = content?.getChildAt(0) ?: return
            HomeMotion.enterPage(view, config)
        }
        private fun restoreTouches() {
            touchListeners.forEach { (view, listener) -> view.setOnTouchListener(listener); Motion.reset(view) }
            touchListeners.clear()
        }

        private fun restoreBehavior() {
            if (!behaviorSaved) return
            find("main_content_scrollable_container")?.let { view -> runCatching {
                val lp = view.layoutParams
                XposedHelpers.callMethod(lp, "setBehavior", scrollBehavior)
                view.layoutParams = lp
            } }
            scrollBehavior = null; behaviorSaved = false
        }
        private fun restore() {
            presentation(false)
            updateFling(null, 100)
            restoreColumns()
            effects.clearBackdrop()
            styler.clear()
            homeMotion.active(false)
            homeMotion.update(emptyList(), root, config)
            restoreTouches()
            restoreBehavior()
            header?.clearImages()
            (header?.parent as? ViewGroup)?.removeView(header)
            header = null
            visibility.forEach { (view, value) -> view.visibility = value }; visibility.clear()
            backgrounds.forEach { (view, value) -> view.background = value }; backgrounds.clear()
            paddings.forEach { (view, p) -> view.setPadding(p[0], p[1], p[2], p[3]) }; paddings.clear()
            titles.forEach { (view, text) -> view.text = text }; titles.clear()
            orders.forEach { (pref, order) -> runCatching { XposedHelpers.callMethod(pref, "setOrder", order) } }; orders.clear()
            originalScrollBar?.let { find("main_content_scrollable_container")?.isVerticalScrollBarEnabled = it }
            originalListScrollBar?.let { find("recycler_view")?.isVerticalScrollBarEnabled = it }
            activity.window.insetsController?.setSystemBarsAppearance(originalBars, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
            orderedRevision = -1
        }
        fun close() {
            presentation(false)
            updateFling(null, 100)
            restoreColumns()
            closed = true
            main.removeCallbacks(reloadTask); main.removeCallbacks(rowsTask); main.removeCallbacks(minute)
            sample.stop()
            if (receiverAttached) runCatching { activity.unregisterReceiver(unlock) }
            runCatching { activity.contentResolver.unregisterContentObserver(observer) }
            if (root.viewTreeObserver.isAlive) { root.viewTreeObserver.removeOnGlobalLayoutListener(layout); root.viewTreeObserver.removeOnScrollChangedListener(scroll) }
            effects.active(false)
            decorExtras.active(false)
            homeMotion.stop(); restoreTouches()
            header?.clearImages(); header = null; Images.release(banner); Images.release(avatar); banner = null; avatar = null
            io.shutdown()
        }
    }
}
