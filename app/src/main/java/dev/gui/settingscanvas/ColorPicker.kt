package dev.gui.settingscanvas

import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.*
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONArray

class ColorField(c: Context, initial: Int, private val changed: (Int) -> Unit) : View(c) {
    private val hsv = FloatArray(3).also { Color.colorToHSV(initial, it) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    init { isFocusable = true; contentDescription = "Saturation and brightness. Use arrow keys to adjust." }
    fun hue(value: Float) { hsv[0] = value; invalidate(); changed(Color.HSVToColor(hsv)) }
    fun setColor(value: Int) { Color.colorToHSV(value, hsv); invalidate(); changed(value) }
    override fun onDraw(canvas: Canvas) {
        val base = Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f))
        val horizontal = LinearGradient(0f, 0f, width.toFloat(), 0f, Color.WHITE, base, Shader.TileMode.CLAMP)
        val vertical = LinearGradient(0f, 0f, 0f, height.toFloat(), Color.WHITE, Color.BLACK, Shader.TileMode.CLAMP)
        paint.shader = ComposeShader(horizontal, vertical, PorterDuff.Mode.MULTIPLY)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), context.dp(16).toFloat(), context.dp(16).toFloat(), paint)
        paint.shader = null
        val x = hsv[1] * width
        val y = (1f - hsv[2]) * height
        paint.style = Paint.Style.STROKE; paint.strokeWidth = context.dp(4).toFloat(); paint.color = Color.BLACK
        canvas.drawCircle(x, y, context.dp(9).toFloat(), paint)
        paint.strokeWidth = context.dp(2).toFloat(); paint.color = Color.WHITE
        canvas.drawCircle(x, y, context.dp(9).toFloat(), paint)
        paint.style = Paint.Style.FILL
    }
    private fun update(x: Float, y: Float) {
        hsv[1] = (x / width.coerceAtLeast(1)).coerceIn(0f, 1f)
        hsv[2] = (1f - y / height.coerceAtLeast(1)).coerceIn(0f, 1f)
        invalidate(); changed(Color.HSVToColor(hsv))
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> { parent?.requestDisallowInterceptTouchEvent(true); update(event.x, event.y) }
            MotionEvent.ACTION_UP -> { update(event.x, event.y); parent?.requestDisallowInterceptTouchEvent(false); performClick() }
            MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> hsv[1] = (hsv[1] - 0.02f).coerceAtLeast(0f)
            KeyEvent.KEYCODE_DPAD_RIGHT -> hsv[1] = (hsv[1] + 0.02f).coerceAtMost(1f)
            KeyEvent.KEYCODE_DPAD_UP -> hsv[2] = (hsv[2] + 0.02f).coerceAtMost(1f)
            KeyEvent.KEYCODE_DPAD_DOWN -> hsv[2] = (hsv[2] - 0.02f).coerceAtLeast(0f)
            else -> return super.onKeyDown(keyCode, event)
        }
        invalidate(); changed(Color.HSVToColor(hsv)); return true
    }
}

object ColorPicker {
    fun show(c: Context, title: String, initial: String, apply: (String) -> Unit) {
        var selected = runCatching { Color.parseColor(initial) }.getOrDefault(Color.WHITE)
        val body = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(c.dp(22), c.dp(12), c.dp(22), c.dp(12)) }
        val preview = TextView(c).apply { text = "Selected color"; gravity = android.view.Gravity.CENTER; textSize = 16f; setPadding(0, c.dp(12), 0, c.dp(12)) }
        fun update(value: Int) {
            selected = value
            preview.background = shape(value, c.dp(14).toFloat())
            preview.setTextColor(if (Color.red(value) * 299 + Color.green(value) * 587 + Color.blue(value) * 114 > 150000) Color.BLACK else Color.WHITE)
        }
        body.addView(preview, LinearLayout.LayoutParams(-1, c.dp(48)).apply { bottomMargin = c.dp(14) })
        val field = ColorField(c, selected) { update(it) }
        body.addView(field, LinearLayout.LayoutParams(-1, c.dp(180)))
        body.addView(TextView(c).apply { text = "Hue"; setPadding(0, c.dp(12), 0, 0) })
        val hsv = FloatArray(3).also { Color.colorToHSV(selected, it) }
        val hue = SeekBar(c).apply {
            max = 359; progress = hsv[0].toInt(); contentDescription = "Hue"
            progressDrawable = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED)).apply { cornerRadius = c.dp(10).toFloat() }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) { if (fromUser) field.hue(value.toFloat()) }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        }
        body.addView(hue, LinearLayout.LayoutParams(-1, c.dp(44)))
        val choices = listOf("#FFFFFF", "#000000", "#1C1C1E", "#797B88", "#FF375F", "#FF9500", "#FFD60A", "#30D158", "#64D2FF", "#0A84FF", "#BF5AF2", "#FF77CB")
        val recent = runCatching { JSONArray(Config.prefs(c).getString("recentColors", "[]")) }.getOrDefault(JSONArray())
        val colors = (choices + (0 until recent.length()).map { recent.getString(it) }).distinct().take(20)
        val grid = GridLayout(c).apply { columnCount = 6 }
        colors.forEach { hex ->
            val value = runCatching { Color.parseColor(hex) }.getOrDefault(Color.WHITE)
            grid.addView(View(c).apply {
                background = shape(value, c.dp(12).toFloat(), c.dp(1), 0x66888888)
                contentDescription = "Choose $hex"; isFocusable = true
                setOnClickListener { field.setColor(value); Color.colorToHSV(value, hsv); hue.progress = hsv[0].toInt() }
            }, GridLayout.LayoutParams().apply { width = 0; height = c.dp(38); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); setMargins(c.dp(3), c.dp(3), c.dp(3), c.dp(3)) })
        }
        body.addView(grid, LinearLayout.LayoutParams(-1, -2))
        val hex = EditText(c).apply { setSingleLine(); hint = "Optional HEX value"; setText(initial); visibility = View.GONE }
        body.addView(Button(c).apply { text = "Advanced HEX"; setOnClickListener { hex.visibility = if (hex.visibility == View.VISIBLE) View.GONE else View.VISIBLE } })
        body.addView(hex)
        val scroll = ScrollView(c).apply { addView(body) }
        val dialog = MaterialAlertDialogBuilder(c).setTitle(title).setView(scroll).setNegativeButton("Cancel", null).setPositiveButton("Apply", null).create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (hex.visibility == View.VISIBLE && hex.text.toString() != initial) {
                    val value = hex.text.toString().trim()
                    if (!value.matches(Regex("#[0-9a-fA-F]{6}"))) { hex.error = "Use #RRGGBB"; return@setOnClickListener }
                    selected = Color.parseColor(value)
                }
                val value = String.format("#%06X", selected and 0xFFFFFF)
                val updated = JSONArray().apply { put(value); colors.filter { it != value && !choices.contains(it) }.take(7).forEach { put(it) } }
                Config.prefs(c).edit().putString("recentColors", updated.toString()).apply()
                apply(value); dialog.dismiss()
            }
        }
        update(selected)
        dialog.show()
    }
}
