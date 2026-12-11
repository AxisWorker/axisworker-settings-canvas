package dev.gui.settingscanvas

import android.animation.ValueAnimator
import android.content.Context
import android.os.Bundle
import android.os.PowerManager
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator

object Motion {
    fun allowed(c: Context, b: Bundle): Boolean = b.flag("motionEnabled") && !b.flag("reducedMotion") && ValueAnimator.areAnimatorsEnabled() && (!b.flag("respectPowerSaver") || c.getSystemService(PowerManager::class.java)?.isPowerSaveMode != true)
    fun curve(style: Int): android.animation.TimeInterpolator = when (style) {
        1 -> android.view.animation.LinearInterpolator()
        2 -> android.view.animation.AccelerateDecelerateInterpolator()
        3 -> android.view.animation.BounceInterpolator()
        else -> android.view.animation.OvershootInterpolator(0.8f)
    }
    fun reset(v: View) { v.animate().cancel(); v.alpha = 1f; v.translationX = 0f; v.translationY = 0f; v.scaleX = 1f; v.scaleY = 1f }
    fun press(v: View, event: MotionEvent, b: Bundle) {
        if (!b.flag("pressMotion") || !allowed(v.context, b)) return
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.98f).scaleY(0.98f).setStartDelay(0).setDuration(90).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(180).setInterpolator(if (b.number("pressCurve") == 0) DecelerateInterpolator() else curve(b.number("pressCurve"))).start()
        }
    }
}
