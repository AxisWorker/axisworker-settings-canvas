package dev.gui.settingscanvas

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.EditText
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import java.util.WeakHashMap

internal class SettingsContrast(private val root: View) {
    private data class Tint(val original: ColorStateList, val applied: ColorStateList)
    private val changed = WeakHashMap<TextView, Tint>()
    private var observer: ViewTreeObserver? = null
    private var nextScan = 0L
    private val draw = ViewTreeObserver.OnPreDrawListener {
        val now = SystemClock.uptimeMillis()
        if (now >= nextScan) {
            nextScan = now + 180L
            runCatching { update() }
        }
        true
    }

    fun active(enabled: Boolean) {
        if (enabled && observer?.isAlive != true) {
            root.viewTreeObserver.takeIf { it.isAlive }?.let {
                observer = it
                it.addOnPreDrawListener(draw)
                root.invalidate()
            }
        } else if (!enabled) {
            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(draw)
            observer = null
            changed.keys.toList().forEach(::restore)
            nextScan = 0L
        }
    }

    private fun color(drawable: Drawable?, depth: Int = 0): Int? {
        if (drawable == null || depth > 6) return null
        val current = drawable.current
        if (drawable !== current) return color(current, depth + 1)
        return when (drawable) {
            is ColorDrawable -> drawable.color
            is GradientDrawable -> drawable.color?.getColorForState(drawable.state, drawable.color?.defaultColor ?: Color.TRANSPARENT)
            is DrawableWrapper -> color(drawable.drawable, depth + 1)
            is LayerDrawable -> (drawable.numberOfLayers - 1 downTo 0).firstNotNullOfOrNull {
                if (drawable.getId(it) == android.R.id.mask) null else color(drawable.getDrawable(it), depth + 1)
            }
            else -> null
        }
    }

    private fun update() {
        val visible = android.graphics.Rect()
        val visited = HashSet<TextView>()
        var count = 0
        fun visit(view: View, behind: Int) {
            if (++count > 420 || !view.isShown || !view.getGlobalVisibleRect(visible)) return
            val surface = color(view.background)?.let { ColorUtils.compositeColors(it, behind) } ?: behind
            if (view is TextView && view !is EditText && view.isEnabled && view.text.isNotBlank()) {
                visited += view
                val applied = changed[view]
                val original = if (applied != null && view.textColors === applied.applied) applied.original else view.textColors
                val foreground = original.getColorForState(view.drawableState, original.defaultColor)
                if (ColorUtils.calculateContrast(foreground, surface) < 4.5) {
                    val candidate = if (ColorUtils.calculateContrast(Color.WHITE, surface) >= 4.5) Color.WHITE else Color.BLACK
                    val tint = ColorStateList.valueOf(candidate)
                    if (view.textColors !== tint) view.setTextColor(tint)
                    changed[view] = Tint(original, tint)
                } else {
                    restore(view)
                }
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i), surface)
        }
        val dark = root.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        visit(root, if (dark) Color.BLACK else Color.WHITE)
        changed.keys.filterNot { it in visited }.forEach(::restore)
    }

    private fun restore(view: TextView) {
        val tint = changed.remove(view) ?: return
        if (view.textColors === tint.applied) view.setTextColor(tint.original)
    }
}
