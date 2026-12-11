package dev.gui.settingscanvas

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import org.json.JSONObject
import kotlin.math.roundToInt

internal object ImageTools {
    val adjustments = listOf(
        "Brightness" to "Brightness", "Contrast" to "Contrast",
        "Saturation" to "Saturation", "Blur" to "Blur", "Sepia" to "Sepia"
    )

    fun filter(b: Bundle, prefix: String): ColorMatrixColorFilter? {
        val brightness = b.number(prefix + "Brightness")
        val contrast = b.number(prefix + "Contrast") / 100f
        val saturation = b.number(prefix + "Saturation") / 100f
        val sepia = b.number(prefix + "Sepia") / 100f
        if (brightness == 0 && contrast == 1f && saturation == 1f && sepia == 0f) return null
        val matrix = ColorMatrix().apply { setSaturation(saturation) }
        val gain = 128f * (1f - contrast) + brightness * 1.275f
        matrix.postConcat(ColorMatrix(floatArrayOf(
            contrast, 0f, 0f, 0f, gain, 0f, contrast, 0f, 0f, gain,
            0f, 0f, contrast, 0f, gain, 0f, 0f, 0f, 1f, 0f
        )))
        if (sepia > 0f) {
            val values = floatArrayOf(.393f, .769f, .189f, 0f, 0f, .349f, .686f, .168f, 0f, 0f, .272f, .534f, .131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
            for (i in values.indices) {
                val unit = if (i % 6 == 0) 1f else 0f
                values[i] = unit + (values[i] - unit) * sepia
            }
            matrix.postConcat(ColorMatrix(values))
        }
        return ColorMatrixColorFilter(matrix)
    }

    fun blur(c: Context, b: Bundle, prefix: String): RenderEffect? =
        c.dp(b.number(prefix + "Blur")).takeIf { it > 0 }?.toFloat()?.let {
            RenderEffect.createBlurEffect(it, it, Shader.TileMode.CLAMP)
        }

    fun sample(c: Context): Bitmap? = runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, Config.IMAGE)) { decoder, info, _ ->
            val size = info.size
            val scale = minOf(1f, 1300f / maxOf(size.width, size.height))
            decoder.setTargetSize((size.width * scale).roundToInt().coerceAtLeast(1), (size.height * scale).roundToInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }.getOrNull()

    fun show(activity: Activity, image: Bitmap?, options: Bundle, onApply: (JSONObject) -> Unit) {
        val colors = StudioColors(activity)
        val editor = BannerEditor(activity, image, options)
        val frame = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(colors.background)
            setPadding(activity.dp(20), activity.dp(22), activity.dp(20), activity.dp(22))
        }
        val dialog = Dialog(activity, android.R.style.Theme_NoTitleBar_Fullscreen)
        frame.addView(TextView(activity).apply {
            text = if (image == null) "Banner preview" else "Drag to frame · Pinch to zoom"
            textSize = 20f
            setTextColor(colors.text)
        }, LinearLayout.LayoutParams(-1, -2))
        frame.addView(editor, LinearLayout.LayoutParams(-1, 0, 1f))
        frame.addView(MaterialButton(activity).apply {
            text = "Apply crop"
            isEnabled = image != null
            setOnClickListener { onApply(editor.values()); dialog.dismiss() }
        }, LinearLayout.LayoutParams(-1, -2))
        frame.addView(MaterialButton(activity).apply { text = "Close"; setOnClickListener { dialog.dismiss() } },
            LinearLayout.LayoutParams(-1, -2))
        dialog.setContentView(frame)
        dialog.setOnDismissListener { editor.release() }
        dialog.show()
    }

    private class BannerEditor(c: Context, private val photo: Bitmap?, private val b: Bundle) : View(c) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val frame = RectF()
        private val destination = RectF()
        private val path = android.graphics.Path()
        private val palette = Palette(c, b)
        private val waves = Waves(palette.accent)
        private val pictureFilter = filter(b, "banner")
        private val blurNode = blur(c, b, "banner")?.let { effect ->
            android.graphics.RenderNode("Banner preview image").apply { setRenderEffect(effect) }
        }
        private var x = b.number("focusX") / 100f
        private var y = b.number("focusY") / 100f
        private var zoom = b.number("zoom") / 100f
        private var previousX = 0f
        private var previousY = 0f
        private val pinch = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoom = (zoom * detector.scaleFactor).coerceIn(1f, 2f)
                invalidate()
                return true
            }
        })

        fun release() { blurNode?.discardDisplayList() }

        fun values() = JSONObject().put("focusX", (x * 100).roundToInt()).put("focusY", (y * 100).roundToInt())
            .put("zoom", (zoom * 100).roundToInt()).put("preset", "Custom")

        override fun onDraw(canvas: Canvas) {
            val margin = context.dp(b.number("margin")).toFloat()
            val referenceWidth = (resources.displayMetrics.widthPixels - 2f * margin).coerceAtLeast(1f)
            val heightScale = ((width - 2f * margin) / referenceWidth).coerceIn(0f, 1f)
            val h = (context.dp(b.number("height")) * heightScale).coerceAtMost(height.toFloat())
            frame.set(margin, (height - h) / 2f, width - margin, (height + h) / 2f)
            if (frame.isEmpty) return
            val corner = context.dp(b.number("radius")).toFloat()
            path.rewind()
            path.addRoundRect(frame, corner, corner, android.graphics.Path.Direction.CW)
            canvas.save()
            canvas.clipPath(path)
            if (photo == null) {
                waves.setBounds(frame.left.toInt(), frame.top.toInt(), frame.right.toInt(), frame.bottom.toInt())
                waves.draw(canvas)
            } else {
                val ratio = maxOf(frame.width() / photo.width, frame.height() / photo.height) * zoom
                val w = photo.width * ratio
                val ch = photo.height * ratio
                val left = frame.left - (w - frame.width()) * x
                val top = frame.top - (ch - frame.height()) * y
                destination.set(left, top, left + w, top + ch)
                paint.colorFilter = pictureFilter
                if (blurNode != null && canvas.isHardwareAccelerated && width > 0 && height > 0) {
                    blurNode.setPosition(0, 0, width, height)
                    val recorder = blurNode.beginRecording()
                    try { recorder.drawBitmap(photo, null, destination, paint) } finally { blurNode.endRecording() }
                    canvas.drawRenderNode(blurNode)
                } else canvas.drawBitmap(photo, null, destination, paint)
                paint.colorFilter = null
            }
            paint.color = (b.number("dim") * 255 / 100) shl 24
            canvas.drawRect(frame, paint)
            if (b.flag("showBannerTitle")) {
                paint.color = palette.bannerText
                paint.typeface = android.graphics.Typeface.create(b.font(context), android.graphics.Typeface.BOLD)
                paint.textSize = b.number("bannerTextSize") * resources.displayMetrics.scaledDensity
                val text = b.value("bannerTitle").ifBlank { android.os.Build.MODEL }
                paint.textAlign = when (b.number("bannerAlign")) { 0 -> Paint.Align.LEFT; 2 -> Paint.Align.RIGHT; else -> Paint.Align.CENTER }
                val at = when (paint.textAlign) { Paint.Align.LEFT -> frame.left + context.dp(18); Paint.Align.RIGHT -> frame.right - context.dp(18); else -> frame.centerX() }
                canvas.drawText(text, at, frame.centerY() - (paint.ascent() + paint.descent()) / 2f, paint)
            }
            paint.color = palette.border
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f * context.dp(b.number("bannerBorder"))
            if (paint.strokeWidth > 0f) canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
            canvas.restore()
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (photo == null) return false
            pinch.onTouchEvent(event)
            val px = event.x
            val py = event.y
            if (event.actionMasked == MotionEvent.ACTION_MOVE && !pinch.isInProgress && event.pointerCount == 1) {
                x = (x - (px - previousX) / (destination.width() - frame.width()).coerceAtLeast(1f)).coerceIn(0f, 1f)
                y = (y - (py - previousY) / (destination.height() - frame.height()).coerceAtLeast(1f)).coerceIn(0f, 1f)
                invalidate()
            }
            previousX = px
            previousY = py
            if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
            return true
        }

        override fun performClick() = super.performClick()
    }
}
