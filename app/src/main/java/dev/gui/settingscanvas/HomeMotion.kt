package dev.gui.settingscanvas

import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.animation.PathInterpolator
import kotlin.math.*

class HomeMotion(private val host: View) {
    private var rows = emptyList<View>()
    private var viewport: View = host
    private var config = Bundle()
    private var active = false
    private var pending = false
    private var transformed = false
    private var lastOffset: Int? = null
    private var lastScroll = 0L
    private var target = 0f
    private var response = 0f
    private val viewportLocation = IntArray(2)
    private val rowLocation = IntArray(2)
    private val frame = Runnable { pending = false; draw() }

    fun update(items: List<View>, clip: View, settings: Bundle) {
        rows.filter { it !in items }.forEach(::reset)
        rows = items
        viewport = clip
        config = settings
        if (needed()) schedule() else if (transformed) stop()
    }

    fun scroll(offset: Int) {
        val previous = lastOffset
        lastOffset = offset
        if (previous == null || previous == offset || !needed()) return
        val range = host.context.dp(42).coerceAtLeast(1)
        val delta = ((offset - previous).toFloat() / range).coerceIn(-1f, 1f)
        lastScroll = SystemClock.uptimeMillis()
        host.removeCallbacks(frame)
        pending = false
        if (config.flag("scrollMotion")) target = (target * 0.55f + delta * 1.8f).coerceIn(-1f, 1f)
        schedule()
    }

    fun active(value: Boolean) {
        if (active == value) return
        active = value
        lastOffset = null
        lastScroll = SystemClock.uptimeMillis()
        if (value && needed()) schedule() else stop()
    }

    fun stop() {
        host.removeCallbacks(frame)
        pending = false
        response = 0f
        target = 0f
        if (transformed) rows.forEach(::reset)
        transformed = false
    }

    private fun needed() = active && config.flag("master") && Motion.allowed(host.context, config) &&
        ((config.flag("scrollMotion") && config.number("settingsScroll") != 0) || config.number("idleStyle") != 0)

    private fun schedule() {
        if (pending) return
        pending = true
        host.postOnAnimation(frame)
    }

    private fun draw() {
        if (!needed() || !host.isShown || host.windowVisibility != View.VISIBLE) { stop(); return }
        val now = SystemClock.uptimeMillis()
        transformed = true
        if (now - lastScroll > 40L) target = 0f
        val settling = config.number("scrollSettling")
        response += (target - response) * (0.42f - settling / 100f * 0.31f)
        if (abs(response) < 0.006f && target == 0f) response = 0f
        viewport.getLocationOnScreen(viewportLocation)
        val height = viewport.height.coerceAtLeast(1)
        val intensity = config.number("scrollIntensity") / 100f
        val style = if (config.flag("scrollMotion")) config.number("settingsScroll") else 0
        val idleStyle = config.number("idleStyle")
        val delay = config.number("idleDelay") * 1000L
        val px = host.context.resources.displayMetrics.density
        val idleGain = ((now - lastScroll - delay) / 380f).coerceIn(0f, 1f) * config.number("idleIntensity") / 100f
        val period = (4600 - config.number("idleSpeed") * 31).toDouble()
        val phase = now % period.toLong() / period * 2 * PI

        for ((index, row) in rows.withIndex()) {
            if (!row.isShown || row.height <= 0) { reset(row); continue }
            row.getLocationOnScreen(rowLocation)
            val center = rowLocation[1] - row.translationY + row.height / 2f - viewportLocation[1]
            if (center < -row.height || center > height + row.height) { reset(row); continue }
            val depth = (center / height).coerceIn(0f, 1f)
            val weight = 0.48f + 0.52f * abs(depth - 0.5f) * 2f
            val signal = response * intensity * weight
            val strength = abs(signal)
            val wave = sin(depth * 2 * PI + response * PI).toFloat()
            var x = 0f
            var y = 0f
            var tilt = 0f
            var twist = 0f
            var scale = 1f
            when (style) {
                1 -> y = -signal * 19 * px
                2 -> { tilt = signal * 38; y = -signal * 10 * px }
                3 -> { x = signal * wave * 25 * px; twist = signal * wave * 7 }
                4 -> { scale = 1f - strength * 0.17f; y = -signal * 13 * px }
                5 -> { x = signal * (depth - 0.5f) * 35 * px; tilt = signal * 25; scale = 1f - strength * 0.13f }
            }
            if (idleStyle != 0 && idleGain > 0f && !row.isPressed) {
                val cycle = sin(phase + depth * 6.0 + index % 2 * 0.23).toFloat()
                when (idleStyle) {
                    1 -> y += cycle * idleGain * 5 * px
                    2 -> scale += cycle * idleGain * 0.045f
                    3 -> twist += cycle * idleGain * 3.5f
                    4 -> { x += cycle * idleGain * 4 * px; y += cos(phase + depth * 6).toFloat() * idleGain * 3 * px }
                }
            }
            row.translationX = x
            row.translationY = y
            row.rotationX = tilt
            row.rotation = twist
            if (!row.isPressed) {
                row.scaleX = scale
                row.scaleY = scale
            }
        }
        if (abs(response) > 0f || (idleStyle != 0 && now >= lastScroll + delay)) {
            schedule()
        } else if (idleStyle != 0 && rows.isNotEmpty()) {
            pending = true
            host.postDelayed(frame, (lastScroll + delay - now).coerceAtLeast(16L))
        }
    }

    private fun reset(view: View) {
        view.translationX = 0f
        view.translationY = 0f
        view.rotationX = 0f
        view.rotation = 0f
        view.scaleX = 1f
        view.scaleY = 1f
    }

    companion object {
        val scrollStyles = arrayOf("Off", "Elastic", "Tilt", "Wave", "Zoom", "Cascade")
        val idleStyles = arrayOf("Off", "Float", "Breathe", "Sway", "Orbit")
        val pageStyles = arrayOf("Off", "Slide", "Lift", "Spring", "Flip")

        fun enterPage(view: View, config: Bundle) {
            val style = config.number("settingsPageMotion")
            if (style == 0 || !Motion.allowed(view.context, config)) return
            val distance = view.context.dp(config.number("motionDistance")).toFloat()
            view.animate().cancel()
            view.translationX = if (style == 1 || style == 4) distance * 1.4f else 0f
            view.translationY = if (style == 2 || style == 3) distance else 0f
            view.rotationY = if (style == 4) 20f else 0f
            view.scaleX = if (style == 1) 1f else 0.94f
            view.scaleY = view.scaleX
            view.animate().translationX(0f).translationY(0f).rotationY(0f).scaleX(1f).scaleY(1f)
                .setStartDelay(0).setDuration(config.number("motionDuration").toLong())
                .setInterpolator(if (config.number("entryCurve") == 0) PathInterpolator(0.18f, 0.78f, 0.24f, if (style == 3) 1.2f else 1f) else Motion.curve(config.number("entryCurve")))
                .start()
        }
    }
}
