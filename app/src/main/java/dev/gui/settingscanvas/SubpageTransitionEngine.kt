package dev.gui.settingscanvas

import android.app.Activity
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.ImageView
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedDispatcher
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.Executor
import kotlin.math.roundToInt

internal class SubpageTransitionEngine(private val reader: Executor) {
    private class Launch(val source: WeakReference<Activity>, val destination: String, val options: TransitionOptions, val focus: TouchFocus) {
        val time = SystemClock.uptimeMillis()
        var image: Bitmap? = null
    }

    private class State {
        var transition: TransitionEngine? = null
        var background: TransitionEngine? = null
        var image: WeakReference<ImageView>? = null
        var back: OnBackAnimationCallback? = null
        var backEdge = 1f
        var backProgress = 0f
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
        if (Build.VERSION.SDK_INT < 35 || !value.flag("master") || !value.flag("pageMotion") || !Motion.allowed(page, value)) return null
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
        touches[page] = TouchFocus(
            ((event.rawX - location[0]) / view.width.coerceAtLeast(1)).coerceIn(0f, 1f),
            ((event.rawY - location[1]) / view.height.coerceAtLeast(1)).coerceIn(0f, 1f)
        )
    }

    fun launching(page: Activity, intent: Intent) {
        if (!owned(page) || !page.hasWindowFocus() || intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0) return
        val component = intent.component ?: return
        val name = component.className
        if (component.packageName != "com.android.settings" || !supported(name)) return
        val options = options(page) ?: return
        if (pending?.let { it.source.get() === page && it.destination == name && SystemClock.uptimeMillis() - it.time < 90 } == true) return
        val launch = Launch(WeakReference(page), name, options, touches[page] ?: TouchFocus())
        pending = launch
        main.postDelayed({ if (pending === launch) pending = null }, 1200L)
        val view = content(page) ?: return
        if (options.style == TransitionStyle.CHATGPT_PROGRESSIVE || options.style == TransitionStyle.HYPEROS_DEPTH) capture(page, view, launch)
        if (!view.isLaidOut) return
        clearAnimation(page)
        val state = states.getOrPut(page) { State() }
        val motion = TransitionEngine(view, options, launch.focus)
        state.transition = motion
        motion.spring(0f, 0.72f, frame = { motion.drive(it, outgoing = true) }) { motion.reset() }
    }

    private fun capture(page: Activity, view: View, launch: Launch) {
        if (page.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0 || page.isInMultiWindowMode ||
            view.width <= 0 || view.height <= 0 || !view.isHardwareAccelerated) return
        val origin = IntArray(2)
        view.getLocationInWindow(origin)
        val area = Rect(origin[0], origin[1], origin[0] + view.width, origin[1] + view.height)
        val decor = page.window.decorView
        if (!area.intersect(0, 0, decor.width, decor.height)) return
        val ratio = (1080f / maxOf(area.width(), area.height())).coerceAtMost(1f)
        val bitmap = Bitmap.createBitmap(
            (area.width() * ratio).roundToInt().coerceAtLeast(1),
            (area.height() * ratio).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888
        )
        runCatching {
            PixelCopy.request(page.window, area, bitmap, { result ->
                if (result == PixelCopy.SUCCESS && pending === launch) launch.image = bitmap
            }, main)
        }
    }

    fun launchFailed(page: Activity) {
        if (pending?.source?.get() === page) {
            pending = null
            clearAnimation(page)
        }
    }

    fun creating(page: Activity) {
        if (!owned(page) || !supported(page.javaClass.name) || options(page) == null) return
        page.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, 0, 0)
    }

    fun resuming(page: Activity) {
        if (owned(page)) clearAnimation(page)
    }

    fun postResume(page: Activity): Boolean {
        if (!owned(page)) return false
        if (Build.VERSION.SDK_INT < 35) return false
        read(page)
        resumed[page] = true
        if (!supported(page.javaClass.name)) return false
        updateBack(page)
        if (handled.put(page, true) == true) return true
        val options = options(page) ?: return false
        val launch = pending?.takeIf { it.destination == page.javaClass.name && SystemClock.uptimeMillis() - it.time <= 1200L }
        if (launch != null) pending = null
        val host = content(page) ?: return false
        val target = host.getChildAt(0) ?: host
        val state = states.getOrPut(page) { State() }
        beginWhenReady(target, state) {
            val secure = page.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
            val bitmap = launch?.image?.takeUnless { secure }
            val background = bitmap?.let {
                ImageView(page).apply {
                    scaleType = ImageView.ScaleType.FIT_XY
                    setImageBitmap(it)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }.also { image ->
                    host.addView(image, 0, ViewGroup.LayoutParams(-1, -1))
                    image.layout(target.left, target.top, target.right, target.bottom)
                    state.image = WeakReference(image)
                }
            }
            enter(page, state, target, options, launch?.focus ?: TouchFocus(), background)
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

    private fun enter(page: Activity, state: State, view: View, options: TransitionOptions, focus: TouchFocus, image: ImageView?) {
        val front = TransitionEngine(view, options, focus)
        val behind = image?.let { TransitionEngine(it, options, focus) }
        state.transition = front
        state.background = behind
        val owner = WeakReference(page)
        front.spring(1f, 0f, frame = { amount ->
            front.drive(amount, layered = behind != null)
            behind?.drive((1f - amount) * 0.95f, outgoing = true)
        }) { owner.get()?.let(::clearAnimation) }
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
                state.transition = TransitionEngine(view, options, TouchFocus(
                    ((event.touchX - location[0]) / view.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                    ((event.touchY - location[1]) / view.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                ))
                state.backProgress = 0f
            } }

            override fun onBackProgressed(event: BackEvent) { runCatching {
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
        state.image?.get()?.let { image ->
            (image.parent as? ViewGroup)?.removeView(image)
            image.setImageDrawable(null)
        }
        state.image = null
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
