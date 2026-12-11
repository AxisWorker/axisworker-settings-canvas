package dev.gui.settingscanvas

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.os.PowerManager
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import java.util.WeakHashMap

object Motion {
    fun allowed(c: Context, b: Bundle): Boolean = b.flag("motionEnabled") && ValueAnimator.areAnimatorsEnabled() && (!b.flag("respectPowerSaver") || c.getSystemService(PowerManager::class.java)?.isPowerSaveMode != true)
    fun reset(v: View) { v.animate().cancel(); v.alpha = 1f; v.translationX = 0f; v.translationY = 0f; v.scaleX = 1f; v.scaleY = 1f }
    fun enter(v: View, b: Bundle, index: Int = 0) {
        if (!allowed(v.context, b) || b.number("motionStyle") == 0) { reset(v); return }
        v.animate().cancel()
        val mode = b.number("motionStyle")
        v.alpha = 0f
        v.translationY = if (mode >= 2) v.context.dp(b.number("motionDistance")).toFloat() else 0f
        v.scaleX = if (mode == 3) 0.965f else 1f
        v.scaleY = v.scaleX
        v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setStartDelay((index * 18L).coerceAtMost(90)).setDuration(b.number("motionDuration").toLong())
            .setInterpolator(if (mode == 3) OvershootInterpolator(0.65f) else DecelerateInterpolator()).start()
    }
    fun press(v: View, event: MotionEvent, b: Bundle) {
        if (!b.flag("pressMotion") || !allowed(v.context, b)) return
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.98f).scaleY(0.98f).setStartDelay(0).setDuration(90).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(180).setInterpolator(DecelerateInterpolator()).start()
        }
    }
}

class ScrollMotion {
    private val seen = WeakHashMap<View, String>()
    private val rect = Rect()
    fun update(view: View, key: String, b: Bundle, index: Int = 0) {
        if (!b.flag("scrollMotion") || !Motion.allowed(view.context, b)) {
            if (view.alpha != 1f || view.translationY != 0f || view.scaleX != 1f) Motion.reset(view)
            return
        }
        val visible = view.isShown && view.getGlobalVisibleRect(rect) && rect.height() >= minOf(view.height / 4, view.context.dp(24))
        if (visible && seen[view] != key) { seen[view] = key; Motion.enter(view, b, index) }
        else if (!visible && b.flag("replayScroll")) seen.remove(view)
    }
    fun reset(view: View) { Motion.reset(view) }
    fun clear() { seen.keys.toList().forEach { Motion.reset(it) }; seen.clear() }
}
