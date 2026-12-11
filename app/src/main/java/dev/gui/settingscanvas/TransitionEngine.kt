package dev.gui.settingscanvas

import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewOutlineProvider
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import java.lang.ref.WeakReference

internal enum class TransitionStyle(val label: String) {
    NONE("None"), CHATGPT_PROGRESSIVE("Progressive slide"), HYPEROS_DEPTH("HyperOS depth"),
    VERTICAL_CURTAIN("Vertical curtain"), RADIAL_TOUCH_FOCUS("Radial touch focus"), TOUCH_ZOOM("Zoom from touch"), SIDE_CURTAIN("Side curtain"), EDGE_BLUR("Edge blur"), SCALE_ONLY("Scale only")
}

internal data class TransitionOptions(
    val style: TransitionStyle, val radius: Float, val stiffness: Float, val damping: Float, val adaptive: Boolean = true, val curve: Int = 0, val duration: Long = 260
) {
    companion object {
        fun read(config: Bundle) = TransitionOptions(
            TransitionStyle.entries.getOrElse(config.number("transitionStyle")) { TransitionStyle.NONE },
            config.number("blurIntensity") * 0.45f,
            config.number("springStiffness").toFloat(),
            config.number("springDamping") / 100f, config.flag("adaptiveEffects"), config.number("motionCurve"), config.number("motionDuration").toLong()
        )
    }
}

internal data class TouchFocus(val x: Float = 0.5f, val y: Float = 0.5f, val width: Float = 0.20f, val height: Float = 0.20f)

internal class TransitionEngine(view: View, private val options: TransitionOptions, private val touch: TouchFocus = TouchFocus()) {
    private val target = WeakReference(view)
    private val budget = PerformanceBudget(view.context)
    private val originalX = view.translationX
    private val originalY = view.translationY
    private val scaleX = view.scaleX
    private val scaleY = view.scaleY
    private val originalOutline = view.outlineProvider
    private val originalClip = view.clipToOutline
    private val originalClipBounds = view.clipBounds
    private val density = view.resources.displayMetrics.density
    private var round = 0f
    private var shader: ProgressiveBlurShader? = null
    private var shaderFailed = false
    private var effectSet = false
    private var outlineSet = false
    private var animation: SpringAnimation? = null
    private var timeline: android.animation.ValueAnimator? = null
    private val originalPivotX = view.pivotX
    private val originalPivotY = view.pivotY
    private val scrim = ColorDrawable(Color.TRANSPARENT)
    private var scrimAdded = false
    private val outline = object : ViewOutlineProvider() {
        override fun getOutline(view: View, result: Outline) {
            result.setRoundRect(0, 0, view.width, view.height, round)
        }
    }

    fun drive(amount: Float, outgoing: Boolean = false, layered: Boolean = false, direction: Float = 1f) {
        val view = target.get() ?: return
        if (options.style == TransitionStyle.NONE) return
        val p = amount.coerceIn(0f, 1f)
        val travel = amount.coerceIn(-0.12f, 1f)
        val width = view.width.toFloat()
        val height = view.height.toFloat()
        val entryDistance = if (layered) width else width * 0.23f
        val depth = options.style == TransitionStyle.HYPEROS_DEPTH
        when (options.style) {
            TransitionStyle.CHATGPT_PROGRESSIVE, TransitionStyle.HYPEROS_DEPTH -> {
                view.translationX = originalX + travel * direction * if (outgoing) -width * 0.07f else entryDistance
            }
            TransitionStyle.VERTICAL_CURTAIN -> {
                view.translationY = originalY + travel * if (outgoing) -height * 0.08f else height * 0.30f
            }
            TransitionStyle.RADIAL_TOUCH_FOCUS -> {
                view.translationX = originalX + travel * (touch.x - 0.5f) * width * 0.12f
                view.translationY = originalY + travel * (touch.y - 0.5f) * height * 0.12f
            }
            TransitionStyle.SIDE_CURTAIN -> {
                val length = (width * p).toInt().coerceIn(0, view.width)
                view.clipBounds = if (direction > 0) android.graphics.Rect(length, 0, view.width, view.height)
                    else android.graphics.Rect(0, 0, view.width - length, view.height)
            }
            TransitionStyle.EDGE_BLUR -> view.translationX = originalX + travel * direction * width * if (outgoing) -0.045f else 0.18f
            TransitionStyle.SCALE_ONLY -> {
                val size = 1f - p * if (outgoing) 0.08f else 0.18f
                view.scaleX = scaleX * size
                view.scaleY = scaleY * size
            }
            TransitionStyle.TOUCH_ZOOM -> {
                view.pivotX = touch.x * width
                view.pivotY = touch.y * height
                val revealX = 1f - p * (if (outgoing) 0.12f else 1f - touch.width)
                val revealY = 1f - p * (if (outgoing) 0.12f else 1f - touch.height)
                view.scaleX = scaleX * revealX
                view.scaleY = scaleY * revealY
                if (!outgoing) {
                    view.translationX = originalX + p * (touch.x - 0.5f) * width * revealX
                    view.translationY = originalY + p * (touch.y - 0.5f) * height * revealY
                }
            }
            TransitionStyle.NONE -> Unit
        }
        if (options.style != TransitionStyle.TOUCH_ZOOM && options.style != TransitionStyle.SCALE_ONLY && (outgoing || options.style == TransitionStyle.RADIAL_TOUCH_FOCUS)) {
            val shrink = p * if (depth) 0.08f else 0.035f
            view.scaleX = scaleX * (1f - shrink)
            view.scaleY = scaleY * (1f - shrink)
        }
        if (depth && outgoing && p > 0f) {
            round = 28f * density * p
            if (!outlineSet) {
                view.outlineProvider = outline
                view.clipToOutline = true
                outlineSet = true
            }
            view.invalidateOutline()
            if (!scrimAdded) { view.overlay.add(scrim); scrimAdded = true }
            scrim.setBounds(0, 0, view.width, view.height)
            scrim.color = Color.argb((48 * p).toInt(), 0, 0, 0)
        }
        val radius = (if (options.style == TransitionStyle.SCALE_ONLY) 0f else options.radius) * when (budget.tier(options.adaptive)) { 4 -> 0f; 3 -> 0.25f; 2 -> 0.5f; 1 -> 0.75f; else -> 1f }
        if (Build.VERSION.SDK_INT >= 35 && !shaderFailed && view.isHardwareAccelerated) {
            if (p <= 0.005f || radius == 0f) clearBlur(view)
            else if (width > 0f && height > 0f) {
                runCatching {
                    val instance = shader ?: ProgressiveBlurShader().also { shader = it }
                    view.setRenderEffect(instance.effect(options.style, p, radius, view.width, view.height, touch.x, touch.y))
                    effectSet = true
                }.onFailure {
                    shaderFailed = true
                    clearBlur(view)
                }
            }
        }
    }

    fun spring(from: Float, to: Float, initialVelocity: Float = 0f, frame: (Float) -> Unit, finished: () -> Unit) {
        cancelSpring()
        frame(from)
        if (options.curve != 0) {
            val animator = android.animation.ValueAnimator.ofFloat(from, to)
            animator.duration = options.duration
            animator.interpolator = Motion.curve(options.curve)
            animator.addUpdateListener { runCatching { frame(it.animatedValue as Float) } }
            animator.addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (timeline === animator) { timeline = null; runCatching(finished) }
                }
            })
            timeline = animator
            animator.start()
            return
        }
        val spring = SpringAnimation(FloatValueHolder(from)).apply {
            this.spring = SpringForce(to).setStiffness(options.stiffness).setDampingRatio(options.damping)
            setMinimumVisibleChange(0.0015f)
            setStartVelocity(initialVelocity)
            addUpdateListener { _, value, _ -> runCatching { frame(value) } }
            addEndListener { _, cancelled, _, _ -> if (!cancelled) { animation = null; runCatching(finished) } }
        }
        animation = spring
        spring.start()
    }

    fun cancelSpring() {
        val animator = timeline
        timeline = null
        animator?.cancel()
        val running = animation
        animation = null
        running?.cancel()
    }

    private fun clearBlur(view: View) {
        if (effectSet) view.setRenderEffect(null)
        effectSet = false
    }

    fun reset() {
        cancelSpring()
        val view = target.get() ?: return
        clearBlur(view)
        if (options.style == TransitionStyle.SIDE_CURTAIN) view.clipBounds = originalClipBounds
        view.pivotX = originalPivotX
        view.pivotY = originalPivotY
        view.translationX = originalX
        view.translationY = originalY
        view.scaleX = scaleX
        view.scaleY = scaleY
        if (outlineSet) {
            view.outlineProvider = originalOutline
            view.clipToOutline = originalClip
            view.invalidateOutline()
        }
        if (scrimAdded) view.overlay.remove(scrim)
        outlineSet = false
        scrimAdded = false
        shader = null
    }
}
