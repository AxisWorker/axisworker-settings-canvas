package dev.gui.settingscanvas

import android.app.Activity
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedDispatcher
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.Executor

internal class SubpageTransitionEngine(private val reader: Executor) {
    private class Launch(val source: WeakReference<Activity>, val destination: String, val focus: TouchFocus) {
        val time = SystemClock.uptimeMillis()
    }

    private class LiveWindow(val launch: Launch) {
        var target: WeakReference<View>? = null
        var decorBackground: Drawable? = null
        var contentBackground: Drawable? = null
        var backgroundMoved = false
    }

    private class State {
        var transition: TransitionEngine? = null
        var background: TransitionEngine? = null
        var live: LiveWindow? = null
        var back: OnBackAnimationCallback? = null
        var backEdge = 1f
        var backProgress = 0f
        var backOriginX = 0f
        var backOriginY = 0f
        var backTarget: WeakReference<View>? = null
        var backFocus = TouchFocus()
        var backStyle: TransitionStyle? = null
        var preDraw: WeakReference<ViewTreeObserver.OnPreDrawListener>? = null
        var preDrawView: WeakReference<View>? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private val states = WeakHashMap<Activity, State>()
    private val touches = WeakHashMap<Activity, TouchFocus>()
    private val handled = WeakHashMap<Activity, Boolean>()
    private val resumed = WeakHashMap<Activity, Boolean>()
    private var pending: Launch? = null
    private var config: Bundle? = null
    private var observing = false
    private var lastRead = 0

    fun options(page: Activity): TransitionOptions? {
        val value = config ?: return null
        if (Build.VERSION.SDK_INT < 35 || !value.flag("master") || !value.flag("pageMotion") || !Motion.allowed(page, value) || ItemRules.isExcluded(page, value)) return null
        return TransitionOptions.read(value).takeUnless { it.style == TransitionStyle.NONE }
    }

    private fun read(page: Activity) {
        val context = page.applicationContext
        val resolver = context.contentResolver
        if (!observing) {
            val observer = object : ContentObserver(main) {
                override fun onChange(selfChange: Boolean) { refresh() }
                fun refresh() {
                    val request = ++lastRead
                    reader.execute {
                        val result = runCatching { resolver.call(Config.URI, "snapshot", null, null) }.getOrNull()
                        main.post {
                            if (request == lastRead) {
                                config = result
                                resumed.keys.toList().forEach {
                                    runCatching {
                                        if (options(it) == null) clear(it)
                                        updateBack(it)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            observing = runCatching { resolver.registerContentObserver(Config.URI, true, observer) }.isSuccess
            observer.refresh()
        }
    }

    fun touch(page: Activity, event: MotionEvent) {
        if (Build.VERSION.SDK_INT < 35 || event.actionMasked != MotionEvent.ACTION_DOWN || !owned(page) || options(page) == null) return
        val view = content(page) ?: return
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        val x = event.rawX
        val y = event.rawY
        val card = if (options(page)?.style == TransitionStyle.TOUCH_ZOOM) touchedCard(view, x, y) else null
        touches[page] = TouchFocus(
            (((card?.exactCenterX() ?: x) - location[0]) / view.width.coerceAtLeast(1)).coerceIn(0f, 1f),
            (((card?.exactCenterY() ?: y) - location[1]) / view.height.coerceAtLeast(1)).coerceIn(0f, 1f),
            card?.let { (it.width().toFloat() / view.width.coerceAtLeast(1)).coerceIn(0.12f, 0.96f) } ?: 0.20f,
            card?.let { (it.height().toFloat() / view.height.coerceAtLeast(1)).coerceIn(0.04f, 0.40f) } ?: 0.20f
        )
    }

    private fun touchedCard(root: View, rawX: Float, rawY: Float): android.graphics.Rect? {
        val position = IntArray(2)
        var visited = 0
        fun find(view: View): android.graphics.Rect? {
            if (++visited > 160 || !view.isShown) return null
            view.getLocationOnScreen(position)
            val bounds = android.graphics.Rect(position[0], position[1], position[0] + view.width, position[1] + view.height)
            if (!bounds.contains(rawX.toInt(), rawY.toInt())) return null
            if (view is ViewGroup) {
                for (i in view.childCount - 1 downTo 0) find(view.getChildAt(i))?.let { return it }
            }
            return bounds.takeIf { view.isClickable && view.width > root.width / 2 &&
                view.findViewById<View>(android.R.id.title) != null }
        }
        return find(root)
    }

    fun launching(page: Activity, intent: Intent) {
        if (!owned(page) || !page.hasWindowFocus() || intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0) return
        val component = intent.component ?: return
        val name = component.className
        if (component.packageName != "com.android.settings" || !supported(name)) return
        if (options(page) == null || !canLayer(page) || config?.let { ItemRules.isExcluded(page, it, name + " " + intent.getStringExtra(":settings:show_fragment").orEmpty()) } == true) return
        if (pending?.let { it.source.get() === page && it.destination == name && SystemClock.uptimeMillis() - it.time < 90 } == true) return
        val launch = Launch(WeakReference(page), name, touches[page] ?: TouchFocus())
        pending = launch
        main.postDelayed({ if (pending === launch) pending = null }, 1200L)
    }

    fun launchFailed(page: Activity) {
        if (pending?.source?.get() === page) pending = null
    }

    private fun canLayer(page: Activity) = !page.isInMultiWindowMode && !page.isFinishing &&
        page.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE == 0

    fun keepUnderlay(page: Activity) = pending?.source?.get() === page

    fun isResumed(page: Activity) = resumed[page] == true

    fun creating(page: Activity) {
        if (!owned(page) || !supported(page.javaClass.name) || options(page) == null) return
        page.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, 0, 0)
        val launch = pending?.takeIf { it.destination == page.javaClass.name } ?: return
        val source = launch.source.get() ?: return
        if (source.taskId != page.taskId || !canLayer(source) || !canLayer(page)) return
        if (!page.setTranslucent(true)) return
        val state = states.getOrPut(page) { State() }
        val live = LiveWindow(launch)
        state.live = live
        val owner = WeakReference(page)
        main.postDelayed({
            val current = owner.get()
            if (current != null && states[current]?.live === live) runCatching { clearAnimation(current) }
        }, 1150L)
    }

    fun resuming(page: Activity) {
        if (owned(page) && handled[page] == true) clearAnimation(page)
    }

    fun postResume(page: Activity): Boolean {
        if (!owned(page)) return false
        if (Build.VERSION.SDK_INT < 35) return false
        read(page)
        resumed[page] = true
        if (!supported(page.javaClass.name)) return false
        updateBack(page)
        if (handled.put(page, true) == true) return true
        val options = options(page) ?: run {
            states[page]?.let { restoreWindow(page, it) }
            return false
        }
        val state = states.getOrPut(page) { State() }
        val launch = state.live?.launch ?: pending?.takeIf {
            it.destination == page.javaClass.name && SystemClock.uptimeMillis() - it.time <= 1200L
        }
        if (pending === launch) pending = null
        val host = content(page) ?: return false
        val target = if (state.live != null) host else host.getChildAt(0) ?: host
        beginWhenReady(target, state) {
            runCatching {
                val behind = state.live?.let { live ->
                    live.launch.source.get()?.takeIf { canLayer(page) && canLayer(it) }?.let(::content)
                        ?.takeIf { it.isAttachedToWindow && it.isLaidOut }
                        ?.also { moveWindowBackground(page, host, live) }
                }
                if (behind == null) restoreWindow(page, state)
                enter(page, state, target, options, launch?.focus ?: TouchFocus(), behind)
            }.onFailure { clearAnimation(page) }
        }
        return true
    }

    fun fragment(page: Activity, view: View) {
        if (resumed[page] != true || !page.hasWindowFocus() || page.isInMultiWindowMode) return
        val options = options(page) ?: return
        val state = states.getOrPut(page) { State() }
        if (state.transition != null || state.preDraw != null) return
        beginWhenReady(view, state) { enter(page, state, view, options, touches[page] ?: TouchFocus(), null) }
    }

    private fun beginWhenReady(view: View, state: State, action: () -> Unit) {
        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                removePreDraw(state)
                if (view.isAttachedToWindow && view.isLaidOut && view.isShown) runCatching(action)
                return true
            }
        }
        state.preDraw = WeakReference(listener)
        state.preDrawView = WeakReference(view)
        view.viewTreeObserver.addOnPreDrawListener(listener)
    }

    private fun removePreDraw(state: State) {
        val view = state.preDrawView?.get()
        val listener = state.preDraw?.get()
        if (listener != null && view?.viewTreeObserver?.isAlive == true) view.viewTreeObserver.removeOnPreDrawListener(listener)
        state.preDraw = null
        state.preDrawView = null
    }

    private fun moveWindowBackground(page: Activity, target: View, live: LiveWindow) {
        val decor = page.window.decorView.background
        live.decorBackground = decor
        live.contentBackground = target.background
        live.target = WeakReference(target)
        live.backgroundMoved = true
        val backing = decor?.constantState?.newDrawable(page.resources, page.theme)?.mutate()
            ?: ColorDrawable(android.util.TypedValue().let {
                if (page.theme.resolveAttribute(android.R.attr.colorBackground, it, true) &&
                    it.type in android.util.TypedValue.TYPE_FIRST_COLOR_INT..android.util.TypedValue.TYPE_LAST_COLOR_INT) it.data
                else Color.BLACK
            })
        val padding = intArrayOf(target.paddingLeft, target.paddingTop, target.paddingRight, target.paddingBottom)
        target.background = live.contentBackground?.let {
            LayerDrawable(arrayOf(backing, it)).apply { paddingMode = LayerDrawable.PADDING_MODE_STACK }
        } ?: backing
        target.setPadding(padding[0], padding[1], padding[2], padding[3])
        page.window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    }

    private fun restoreWindow(page: Activity, state: State) {
        val live = state.live ?: return
        state.live = null
        if (live.backgroundMoved) {
            runCatching {
                live.target?.get()?.let { target ->
                    val padding = intArrayOf(target.paddingLeft, target.paddingTop, target.paddingRight, target.paddingBottom)
                    target.background = live.contentBackground
                    target.setPadding(padding[0], padding[1], padding[2], padding[3])
                }
            }
            runCatching { page.window.setBackgroundDrawable(live.decorBackground) }
        }
        runCatching { page.setTranslucent(false) }
    }

    private fun enter(page: Activity, state: State, view: View, options: TransitionOptions, focus: TouchFocus, previous: View?) {
        val front = TransitionEngine(view, options, focus)
        val behind = previous?.let { TransitionEngine(it, options, focus) }
        state.transition = front
        state.background = behind
        val owner = WeakReference(page)
        config?.let {
            if (it.flag("transitionHaptics")) VisualExtras.haptic(view, it)
            stagger(view, it.number("entryStagger"))
        }
        front.spring(1f, 0f, frame = { amount ->
            front.drive(amount, layered = behind != null)
            behind?.drive(((0.94f - amount) / 0.94f).coerceIn(0f, 1f) * 0.92f, outgoing = true)
        }) {
            config?.let { if (it.flag("hapticSync") && view.isAttachedToWindow) VisualExtras.haptic(view, it) }
            owner.get()?.let(::clearAnimation)
        }
    }

    private fun stagger(root: View, delay: Int) {
        if (delay == 0) return
        var scanned = 0
        fun find(view: View): ViewGroup? {
            if (++scanned > 200 || view !is ViewGroup || !view.isShown) return null
            if (view.javaClass.name.contains("RecyclerView") || view is android.widget.AbsListView) return view
            for (i in 0 until view.childCount) find(view.getChildAt(i))?.let { return it }
            return null
        }
        val list = find(root) ?: return
        for (index in 0 until minOf(list.childCount, 8)) {
            list.getChildAt(index).startAnimation(android.view.animation.TranslateAnimation(0f, 0f, root.context.dp(8).toFloat(), 0f).apply {
                startOffset = index * delay.toLong()
                duration = 200
                isFillEnabled = true
                fillBefore = true
                fillAfter = false
                interpolator = android.view.animation.DecelerateInterpolator()
            })
        }
    }

    private fun updateBack(page: Activity) {
        val state = states.getOrPut(page) { State() }
        val enabled = supported(page.javaClass.name) && !page.isInMultiWindowMode && config?.flag("enablePredictiveBack") == true && options(page) != null
        if (!enabled) { unregisterBack(page, state); return }
        if (state.back != null) return
        val owner = WeakReference(page)
        val callback = object : OnBackAnimationCallback {
            override fun onBackStarted(event: BackEvent) { runCatching {
                val activity = owner.get() ?: return
                val view = content(activity)?.getChildAt(0) ?: return
                val options = options(activity) ?: return
                clearAnimation(activity)
                state.backEdge = if (event.swipeEdge == BackEvent.EDGE_RIGHT) -1f else 1f
                val location = IntArray(2)
                view.getLocationOnScreen(location)
                state.backTarget = WeakReference(view)
                state.backOriginX = event.touchX
                state.backOriginY = event.touchY
                state.backFocus = TouchFocus(
                    ((event.touchX - location[0]) / view.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                    ((event.touchY - location[1]) / view.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                )
                state.backStyle = options.style
                state.transition = TransitionEngine(view, options, state.backFocus)
                state.backProgress = 0f
            } }

            override fun onBackProgressed(event: BackEvent) { runCatching {
                val activity = owner.get() ?: return
                val target = state.backTarget?.get() ?: return
                val current = config ?: return
                val options = options(activity) ?: return
                val dx = event.touchX - state.backOriginX
                val dy = event.touchY - state.backOriginY
                val direction = if (kotlin.math.abs(dy) > maxOf(activity.dp(18).toFloat(), kotlin.math.abs(dx) * 1.15f)) {
                    if (dy < 0) "up" else "down"
                } else if (state.backEdge > 0f) "right" else "left"
                val choice = ItemRules.json(current, "gestureTransitions").optInt(direction)
                val style = TransitionStyle.entries.getOrNull(choice)?.takeUnless { it == TransitionStyle.NONE } ?: options.style
                if (state.backStyle != style && state.backProgress < 0.30f) {
                    state.transition?.reset()
                    state.transition = TransitionEngine(target, options.copy(style = style), state.backFocus)
                    state.backStyle = style
                }
                state.backProgress = event.progress
                state.transition?.drive(event.progress, outgoing = true, direction = -state.backEdge)
            } }

            override fun onBackCancelled() { runCatching {
                val motion = state.transition ?: return
                motion.spring(state.backProgress, 0f, frame = {
                    motion.drive(it, outgoing = true, direction = -state.backEdge)
                }) { owner.get()?.let(::clearAnimation) }
            } }

            @Suppress("DEPRECATION")
            override fun onBackInvoked() { runCatching {
                val activity = owner.get() ?: return
                clearAnimation(activity)
                unregisterBack(activity, state)
                activity.onBackPressed()
                main.postDelayed({
                    val active = owner.get()
                    if (active != null && resumed[active] == true && !active.isFinishing && !active.isDestroyed) runCatching { updateBack(active) }
                }, 160L)
            } }
        }
        page.onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
        state.back = callback
    }

    private fun unregisterBack(page: Activity, state: State) {
        state.back?.let { runCatching { page.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) } }
        state.back = null
    }

    private fun clearAnimation(page: Activity) {
        val state = states[page] ?: return
        removePreDraw(state)
        state.transition?.reset()
        state.background?.reset()
        state.transition = null
        state.background = null
        state.backTarget = null
        state.backStyle = null
        restoreWindow(page, state)
    }

    private fun clear(page: Activity) {
        clearAnimation(page)
        states[page]?.let { unregisterBack(page, it) }
    }

    fun pause(page: Activity) { resumed.remove(page); clear(page) }

    fun destroy(page: Activity) {
        pause(page)
        states.remove(page)
        touches.remove(page)
        handled.remove(page)
    }

    private fun content(page: Activity) = page.findViewById<ViewGroup>(android.R.id.content)

    private fun owned(page: Activity) = page.javaClass.name.startsWith("com.android.settings.")

    private fun supported(name: String) = name == "com.android.settings.SubSettings" ||
        name.startsWith("com.android.settings.Settings\$") || name.startsWith("com.android.settings.wifi.") ||
        name.startsWith("com.android.settings.applications.")
}
