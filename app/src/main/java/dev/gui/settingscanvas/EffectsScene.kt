package dev.gui.settingscanvas

import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import kotlin.math.*
import kotlin.random.Random

class EffectsScene(private val host: View, private val isHome: Boolean) {
    private data class Particle(val x: Float, val y: Float, val speed: Float, val size: Float)
    private data class TitleInk(val original: Shader?, val shader: Shader, val span: Float)
    private var config = Bundle()
    private var started = false
    private var installed = false
    private var clock = 0f
    private var lastFrame = 0L
    private var nextScan = 0L
    private val origin = IntArray(2)
    private val position = IntArray(2)
    private val visible = Rect()
    private val target = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val matrix = Matrix()
    private val cardEdges = LinkedHashMap<View, CardEdge>()
    private var nextCardPhase = 0
    private var scrollObserver: android.view.ViewTreeObserver? = null
    private val scrollChanged = android.view.ViewTreeObserver.OnScrollChangedListener { nextScan = 0L }
    private val headings = LinkedHashMap<TextView, TitleInk>()
    private val keepClear = ArrayList<View>(40)
    private val budget = PerformanceBudget(host.context)
    private var loadTier = 0
    private var scrollOffset: Int? = null
    private var chargeFull = false
    private var lastBatteryCheck = 0L
    private var batteryPulse = -10f
    private var headerArea: View? = null
    private val charge = host.context.getSystemService(android.os.BatteryManager::class.java)
    private var scrollForce = 0f
    private var scrollPhase = 0f
    private var tilt = 0f
    private var tiltActive = false
    private val sensorManager = host.context.getSystemService(android.hardware.SensorManager::class.java)
    private val orientation = FloatArray(3)
    private val rotation = FloatArray(9)
    private val tiltListener = object : android.hardware.SensorEventListener {
        override fun onSensorChanged(event: android.hardware.SensorEvent) {
            android.hardware.SensorManager.getRotationMatrixFromVector(rotation, event.values)
            android.hardware.SensorManager.getOrientation(rotation, orientation)
            tilt += (orientation[2].coerceIn(-1f, 1f) - tilt) * 0.18f
        }
        override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) {}
    }

    fun scroll(offset: Int) {
        val previous = scrollOffset
        if (previous != null && previous != offset) scrollForce = ((offset - previous) / (60f * density)).coerceIn(-1f, 1f)
        scrollOffset = offset
    }

    private fun sensors(enabled: Boolean) {
        if (tiltActive == enabled) return
        val manager = sensorManager ?: return
        if (enabled) {
            val sensor = manager.getDefaultSensor(android.hardware.Sensor.TYPE_GAME_ROTATION_VECTOR)
                ?: manager.getDefaultSensor(android.hardware.Sensor.TYPE_ROTATION_VECTOR) ?: return
            tiltActive = manager.registerListener(tiltListener, sensor, android.hardware.SensorManager.SENSOR_DELAY_UI)
        } else {
            manager.unregisterListener(tiltListener)
            tiltActive = false
            tilt = 0f
        }
    }

    private var touchAt = -10f
    private var touchX = 0f
    private var touchY = 0f

    fun touch(rawX: Float, rawY: Float) {
        if (!started || config.number("particleTouch") == 0) return
        host.getLocationOnScreen(position)
        touchX = rawX - position[0]
        touchY = rawY - position[1]
        touchAt = clock
    }
    private val density = host.resources.displayMetrics.density
    private val random = Random(524)
    private val particles = List(96) { Particle(random.nextFloat(), random.nextFloat(), 0.52f + random.nextFloat(), 0.55f + random.nextFloat()) }
    private var fieldSurface: Drawable? = null
    private var fieldBase: Drawable? = null

    fun backdrop(base: Drawable): Drawable {
        if (fieldBase === base) fieldSurface?.let { return it }
        fieldBase = base
        val field = object : Drawable() {
            override fun draw(canvas: Canvas) {
                runCatching { drawField(canvas, false, bounds.width(), bounds.height()) }
            }
            override fun setAlpha(alpha: Int) {}
            override fun setColorFilter(colorFilter: ColorFilter?) {}
            override fun getOpacity() = PixelFormat.TRANSLUCENT
        }
        return android.graphics.drawable.LayerDrawable(arrayOf(base, field)).also { fieldSurface = it }
    }

    fun clearBackdrop() {
        fieldBase = null
        fieldSurface = null
    }
    private val artwork = object : Drawable() {
        override fun draw(canvas: Canvas) {
            runCatching {
                host.getLocationOnScreen(origin)
                if (fieldSurface == null) drawField(canvas, true, host.width, host.height)
                val pulseAge = clock - batteryPulse
                if (pulseAge in 0f..1.1f && config.number("fxNotify") == 1) {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 3f * density
                    paint.color = ink("fxCardColor", 0xFFA0C4FF.toInt())
                    paint.alpha = ((1f - pulseAge / 1.1f) * 125).toInt()
                    if (config.number("fxScope") == 3) {
                        headerArea?.let { if (place(it, target)) canvas.drawRoundRect(target, 12f * density, 12f * density, paint) }
                    } else canvas.drawRect(2f, 2f, host.width - 2f, host.height - 2f, paint)
                    paint.style = Paint.Style.FILL
                }
            }
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
    private val tick = Runnable { runCatching { frame() }.onFailure { stopDrawing() } }

    fun update(bundle: Bundle) {
        config = bundle
        clearInk()
        nextScan = 0
        refresh()
    }

    fun active(value: Boolean) {
        started = value
        lastFrame = 0
        refresh()
    }

    private fun refresh() {
        host.removeCallbacks(tick)
        if (eligible()) host.post(tick) else stopDrawing()
    }

    private fun eligible(): Boolean {
        val scope = config.number("fxScope")
        return started && config.flag("master") && config.flag("fxEnabled") && Motion.allowed(host.context, config) &&
            (if (isHome) scope != 2 else scope in 1..2) &&
            (config.number("fxAtmosphere") != 0 || config.number("fxTitles") != 0 || config.number("fxCards") != 0 || config.number("fxNotify") != 0)
    }

    private fun frame() {
        if (!eligible() || !host.isAttachedToWindow || !host.isShown || host.windowVisibility != View.VISIBLE) {
            stopDrawing()
            if (started && eligible() && host.isAttachedToWindow) host.postDelayed(tick, 400)
            return
        }
        val now = SystemClock.uptimeMillis()
        loadTier = budget.tier(config.flag("adaptiveEffects"))
        val fps = when {
            loadTier >= 4 -> 66L
            loadTier == 3 -> 50L
            loadTier > 0 || config.flag("fxThirty") -> 33L
            else -> 16L
        }
        if (lastFrame != 0L) {
            val step = (now - lastFrame).coerceAtMost(85L) / 1000f
            clock += step
            scrollPhase += scrollForce * step * config.number("fxScroll") / 14f
            scrollForce *= 0.88f
        }
        if (config.number("fxNotify") != 0 && now - lastBatteryCheck >= 2000) {
            val full = charge?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) == 100
            if (full && !chargeFull && lastBatteryCheck != 0L) batteryPulse = clock
            chargeFull = full
            lastBatteryCheck = now
        }
        sensors(config.number("fxTilt") > 0 && config.number("fxTitles") > 0)
        lastFrame = now
        val useAtmosphereOverlay = (config.number("fxAtmosphere") != 0 && fieldSurface == null) || config.number("fxNotify") != 0
        if (useAtmosphereOverlay != installed) {
            if (useAtmosphereOverlay) host.overlay.add(artwork) else host.overlay.remove(artwork)
            installed = useAtmosphereOverlay
        }
        if (scrollObserver == null && config.number("fxCards") != 0) {
            host.viewTreeObserver.takeIf { it.isAlive }?.let { observer ->
                observer.addOnScrollChangedListener(scrollChanged)
                scrollObserver = observer
            }
        } else if (config.number("fxCards") == 0) {
            stopWatchingScroll()
        }
        if (now >= nextScan) { scan(); nextScan = now + 180L }
        if (installed) {
            artwork.setBounds(0, 0, host.width, host.height)
            artwork.invalidateSelf()
        }
        for ((row, edge) in cardEdges) {
            edge.setBounds(0, 0, row.width, row.height)
            edge.invalidateSelf()
        }
        fieldSurface?.invalidateSelf()
        for ((view, ink) in headings) {
            if (view.paint.shader !== ink.shader) continue
            val phase = clock * speed() * 0.34f
            matrix.setTranslate(((phase % 1f) + tilt * config.number("fxTilt") / 100f) * ink.span, 0f)
            ink.shader.setLocalMatrix(matrix)
            view.invalidate()
        }
        host.postDelayed(tick, fps)
    }

    private fun scan() {
        val rows = LinkedHashSet<View>(20)
        headerArea = host.findViewWithTag("settings_canvas_home_header")
        val cardsEnabled = config.number("fxCards") != 0
        keepClear.clear()
        val titles = linkedSetOf<TextView>()
        var visited = 0
        fun visit(view: View, row: View?, toolbar: Boolean) {
            if (++visited > 480 || view.visibility != View.VISIBLE || !view.getGlobalVisibleRect(visible)) return
            val parent = view.parent as? ViewGroup
            val parentIsList = parent != null && (parent is android.widget.AbsListView || parent.javaClass.name.contains("RecyclerView"))
            val currentRow = if (parentIsList || view.tag == "settings_canvas_effect_card") view else row
            val inToolbar = toolbar || view.javaClass.simpleName.endsWith("Toolbar")
            if (view is TextView && view.text.isNotBlank()) {
                if (keepClear.size < 80) keepClear.add(view)
                val title = view.id == android.R.id.title || view.tag == "settings_canvas_effect_title" ||
                    (inToolbar && view.textSize >= 18 * density) ||
                    (currentRow == null && view.javaClass == TextView::class.java && view.textSize >= 22 * density)
                if (title && titles.size < 20) titles.add(view)
                if (cardsEnabled && title && currentRow is ViewGroup && currentRow !== view &&
                    currentRow.isClickable && currentRow.width > host.width / 2 &&
                    rows.size < 18) rows.add(currentRow)
            } else if (view is android.widget.ImageView && keepClear.size < 80) {
                keepClear.add(view)
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i), currentRow, inToolbar)
        }
        val scope = config.number("fxScope")
        if (scope == 3) headerArea?.let { visit(it, null, false) } else visit(host, null, false)
        syncCardEdges(rows)
        val it = headings.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            if (entry.key !in titles) { restore(entry.key, entry.value); it.remove() }
        }
        val style = if (config.flag("highContrast")) 0 else config.number("fxTitles")
        if (style == 0) return
        val a = ink("fxTitleStart", 0xFFE2EEFF.toInt())
        val b = ink("fxTitleEnd", 0xFF9DAEF7.toInt())
        for (view in titles) {
            if (view in headings || view.width <= 0) continue
            val span = maxOf(80f * density, view.paint.measureText(view.text.toString())) * 1.6f
            val colors = when (style) {
                1 -> intArrayOf(a, b, a)
                2 -> intArrayOf(a, a, b, a, a)
                3 -> intArrayOf(Color.WHITE, a, b, a, Color.WHITE)
                else -> intArrayOf(a, b, Color.WHITE, b, a)
            }
            val shader = LinearGradient(0f, 0f, span, 0f, colors, null, Shader.TileMode.REPEAT)
            headings[view] = TitleInk(view.paint.shader, shader, span)
            view.paint.shader = shader
            view.invalidate()
        }
    }

    private fun speed() = config.number("fxSpeed") / 40f
    private fun ink(key: String, fallback: Int) = runCatching { Color.parseColor(config.value(key)) }.getOrDefault(fallback)
    private fun place(view: View, output: RectF): Boolean {
        if (!view.isShown || !view.getGlobalVisibleRect(visible)) return false
        view.getLocationOnScreen(position)
        output.set((position[0] - origin[0]).toFloat(), (position[1] - origin[1]).toFloat(),
            (position[0] - origin[0] + view.width).toFloat(), (position[1] - origin[1] + view.height).toFloat())
        return output.intersect(0f, 0f, host.width.toFloat(), host.height.toFloat())
    }

    private fun drawField(canvas: Canvas, protectContent: Boolean, w: Int, h: Int) {
        val style = config.number("fxAtmosphere")
        val width = w.toFloat()
        val height = h.toFloat()
        if (!started || !eligible() || config.flag("highContrast") || style == 0 || width <= 0f || height <= 0f) return
        val color = ink("fxAtmosphereColor", 0xFFB9D8FF.toInt())
        val alpha = config.number("fxOpacity") * 255 / 100
        val travel = (clock + scrollPhase) * speed()
        val direction = when (config.number("fxDirection")) { 1 -> -1f; 2 -> 0f; else -> 1f }
        if (config.number("fxScope") == 3 && headerArea?.let { place(it, target) } != true) return
        canvas.save()
        if (config.number("fxScope") == 3) canvas.clipRect(target)
        if (protectContent) for (view in keepClear) if (place(view, target)) canvas.clipOutRect(target)
        for (i in 0 until minOf(particles.size, config.number("fxDensity"), when (loadTier) { 4 -> 12; 3 -> 22; 2 -> 36; 1 -> 65; else -> 96 })) {
            val p = particles[i]
            val size = p.size * config.number("fxSize") * density
            val wobble = sin(travel * (0.4f + p.speed) + p.y * 6) * config.number("fxDrift") * density
            val multiplier = when (style) { 2 -> 3.3f; 3 -> 0.58f; 5 -> 1.85f; else -> 1f }
            val dy = travel * p.speed * multiplier * 0.065f
            var y = wrap(p.y + (if (style == 3) -direction else direction) * dy) * height
            var x = if (direction == 0f) wrap(p.x + dy) * width + wobble else p.x * width + wobble
            val reaction = config.number("particleTouch")
            val age = clock - touchAt
            if (reaction != 0 && age in 0f..0.7f) {
                val dx = x - touchX
                val deltaY = y - touchY
                val distance = sqrt(dx * dx + deltaY * deltaY)
                val range = 140f * density
                if (distance in 1f..range) {
                    val strength = (1f - age / 0.7f) * (1f - distance / range) * 55f * density
                    val sign = if (reaction == 1) 1f else -1f
                    x += sign * (dx / distance) * strength
                    y += sign * (deltaY / distance) * strength
                }
            }
            paint.color = if (style == 13) intArrayOf(0xFFE69FFF.toInt(), 0xFF9BE7FF.toInt(), 0xFFFFD480.toInt())[i % 3] else color
            paint.alpha = (alpha * (0.44f + p.y * 0.56f)).roundToInt().coerceIn(0, 255)
            paint.strokeWidth = maxOf(1f, size * 0.32f)
            paint.strokeCap = Paint.Cap.ROUND
            paint.style = Paint.Style.FILL
            when (style) {
                1 -> {
                    canvas.drawLine(x - size, y, x + size, y, paint)
                    canvas.drawLine(x, y - size, x, y + size, paint)
                    canvas.drawLine(x - size * 0.65f, y - size * 0.65f, x + size * 0.65f, y + size * 0.65f, paint)
                }
                2 -> canvas.drawLine(x, y, x + (if (direction == 0f) size * 5 else size * 0.45f), y + direction * size * 6, paint)
                3 -> canvas.drawCircle(x, y, size * 0.85f, paint)
                4 -> {
                    paint.style = Paint.Style.STROKE
                    canvas.drawCircle(x, y, size * 1.25f, paint)
                }
                5 -> {
                    val tail = size * 6
                    canvas.drawLine(x, y, x - tail * 0.75f, y - tail * direction, paint)
                    canvas.drawCircle(x, y, size * 0.56f, paint)
                }
                7 -> {
                    canvas.drawLine(x - size, y, x + size, y, paint)
                    canvas.drawLine(x, y - size, x, y + size, paint)
                    canvas.drawCircle(x, y, size * 0.52f, paint)
                }
                8 -> {
                    canvas.save()
                    canvas.rotate(travel * 25f + i * 17f, x, y)
                    canvas.drawOval(x - size, y - size * 1.8f, x + size, y + size * 1.8f, paint)
                    canvas.restore()
                }
                9 -> canvas.drawLine(x - size, y + size, x + size, y - size * 2, paint)
                10 -> canvas.drawLine(x, y, x + size * 0.35f, y + size * 4.5f, paint)
                11 -> {
                    canvas.drawLine(x - size, y, x + size, y, paint)
                    canvas.drawLine(x, y - size, x, y + size, paint)
                }
                12 -> canvas.drawCircle(x, y, size * (0.7f + (sin(travel + i) + 1f) * 0.25f), paint)
                13 -> {
                    canvas.save()
                    canvas.rotate(travel * 32f + i * 21f, x, y)
                    canvas.drawRect(x - size, y - size * 0.6f, x + size, y + size * 0.6f, paint)
                    canvas.restore()
                }
                6 -> when (config.number("fxShape")) {
                    1 -> canvas.drawRect(x - size, y - size, x + size, y + size, paint)
                    2 -> {
                        canvas.save()
                        canvas.rotate(45f, x, y)
                        canvas.drawRect(x - size * 0.7f, y - size * 0.7f, x + size * 0.7f, y + size * 0.7f, paint)
                        canvas.restore()
                    }
                    3 -> canvas.drawLine(x - size, y - size, x + size, y + size, paint)
                    else -> canvas.drawCircle(x, y, size, paint)
                }
            }
        }
        canvas.restore()
    }

    private fun syncCardEdges(rows: Set<View>) {
        cardEdges.keys.filterNot { it in rows }.forEach(::removeCardEdge)
        for (row in rows) {
            if (!row.isAttachedToWindow || cardEdges.containsKey(row)) continue
            val edge = CardEdge(row, nextCardPhase)
            nextCardPhase = (nextCardPhase + 1) % 18
            cardEdges[row] = edge
            row.overlay.add(edge)
            row.addOnAttachStateChangeListener(edge)
        }
    }

    private fun removeCardEdge(row: View) {
        val edge = cardEdges.remove(row) ?: return
        row.overlay.remove(edge)
        row.removeOnAttachStateChangeListener(edge)
    }

    private fun stopWatchingScroll() {
        scrollObserver?.takeIf { it.isAlive }?.removeOnScrollChangedListener(scrollChanged)
        scrollObserver = null
    }

    private inner class CardEdge(private val row: View, private val phaseIndex: Int) : Drawable(), View.OnAttachStateChangeListener {
        private val area = RectF()
        private val edgePath = Path()
        private val traces = Path()
        private val measure = PathMeasure()
        private val radii = FloatArray(8)
        private val outline = Outline()
        private val outlineRect = Rect()

        private fun silhouette(drawable: Drawable?, depth: Int = 0): Drawable? {
            if (drawable == null || depth > 8) return null
            val current = drawable.current
            if (current !== drawable) return silhouette(current, depth + 1)
            return when (drawable) {
                is GradientDrawable -> drawable.takeIf { it.shape == GradientDrawable.RECTANGLE || it.shape == GradientDrawable.OVAL }
                is DrawableWrapper -> silhouette(drawable.drawable, depth + 1)
                is LayerDrawable -> (0 until drawable.numberOfLayers).firstNotNullOfOrNull { index ->
                    if (drawable.getId(index) == android.R.id.mask) null
                    else silhouette(drawable.getDrawable(index), depth + 1)
                }
                else -> null
            }
        }

        private fun updatePath(thickness: Float): Boolean {
            val background = row.background ?: return false
            val shape = silhouette(background) as? GradientDrawable
            val inset = thickness / 2f
            edgePath.rewind()
            if (shape != null) {
                area.set(shape.bounds)
                if (!area.intersect(0f, 0f, bounds.width().toFloat(), bounds.height().toFloat())) return false
                area.inset(inset, inset)
                if (area.isEmpty) return false
                if (shape.shape == GradientDrawable.OVAL) {
                    edgePath.addOval(area, Path.Direction.CW)
                } else {
                    val corners = shape.cornerRadii
                    for (i in radii.indices) radii[i] = ((corners?.getOrNull(i) ?: shape.cornerRadius) - inset).coerceAtLeast(0f)
                    edgePath.addRoundRect(area, radii, Path.Direction.CW)
                }
            } else {
                outline.setEmpty()
                background.getOutline(outline)
                if (!outline.getRect(outlineRect) || outline.alpha == 0f) return false
                area.set(outlineRect)
                if (!area.intersect(0f, 0f, bounds.width().toFloat(), bounds.height().toFloat())) return false
                area.inset(inset, inset)
                if (area.isEmpty) return false
                val radius = (outline.radius - inset).coerceAtLeast(0f)
                edgePath.addRoundRect(area, radius, radius, Path.Direction.CW)
            }
            return true
        }
        private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        override fun onViewAttachedToWindow(view: View) {}

        override fun onViewDetachedFromWindow(view: View) {
            removeCardEdge(view)
            nextScan = 0L
        }

        override fun draw(canvas: Canvas) {
            runCatching { drawEdge(canvas) }
        }

        private fun drawEdge(canvas: Canvas) {
            val style = config.number("fxCards")
            if (style == 0) return
            val glow = ink("fxCardColor", 0xFFA0C4FF.toInt())
            val strength = config.number("fxCardStrength") * 255 / 100
            val thickness = config.number("fxCardWidth") * density
            val phase = clock * speed()
            if (!updatePath(thickness)) return

            edgePaint.shader = null
            edgePaint.pathEffect = null
            edgePaint.color = glow
            edgePaint.strokeWidth = thickness
            edgePaint.alpha = strength
            when (style) {
                1 -> {
                    val level = 0.65f + 0.25f * sin(phase * 2f + phaseIndex * 0.32f)
                    edgePaint.alpha = (strength * level).roundToInt().coerceIn(0, 255)
                    canvas.drawPath(edgePath, edgePaint)
                }
                2 -> {
                    val x = area.left + area.width() * wrap(phase * 0.23f + phaseIndex * 0.085f)
                    val band = maxOf(16f, area.width() * 0.24f)
                    edgePaint.shader = LinearGradient(x - band, 0f, x + band, 0f,
                        intArrayOf(Color.TRANSPARENT, glow, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
                    canvas.drawPath(edgePath, edgePaint)
                }
                3 -> {
                    measure.setPath(edgePath, true)
                    val perimeter = measure.length
                    if (perimeter <= 0f) return
                    val shift = wrap(phase * 0.66f + phaseIndex * 0.1f) * perimeter
                    val span = minOf(area.height() * 0.7f, perimeter * 0.15f)
                    traces.rewind()
                    for (offset in 0..1) {
                        val start = (shift + offset * perimeter * 0.5f) % perimeter
                        val stop = start + span
                        measure.getSegment(start, minOf(stop, perimeter), traces, true)
                        if (stop > perimeter) measure.getSegment(0f, stop - perimeter, traces, true)
                    }
                    canvas.drawPath(traces, edgePaint)
                }
                4 -> {
                    edgePaint.pathEffect = DashPathEffect(floatArrayOf(10f * density, 7f * density), -phase * 22f * density)
                    canvas.drawPath(edgePath, edgePaint)
                }
            }
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private fun wrap(value: Float) = value - floor(value)
    private fun restore(view: TextView, ink: TitleInk) {
        if (view.paint.shader === ink.shader) { view.paint.shader = ink.original; view.invalidate() }
    }
    private fun clearInk() {
        headings.forEach { (view, ink) -> restore(view, ink) }
        headings.clear()
    }
    private fun stopDrawing() {
        if (installed) { host.overlay.remove(artwork); installed = false }
        fieldSurface?.invalidateSelf()
        sensors(false)
        headerArea = null
        lastBatteryCheck = 0L
        scrollOffset = null
        scrollForce = 0f
        clearInk()
        cardEdges.keys.toList().forEach(::removeCardEdge)
        stopWatchingScroll()
        keepClear.clear()
        nextScan = 0
        lastFrame = 0
    }

    companion object {
        val atmosphere = arrayOf("Off", "Snow", "Waterfall", "Embers", "Bubbles", "Meteors", "Custom", "Holiday snow", "Autumn leaves", "Sparks", "Rain", "Stars", "Fireflies", "Confetti")
        val titleStyles = arrayOf("Off", "Iridescent", "Light sweep", "Chrome", "Aurora")
        val cardStyles = arrayOf("Off", "Pulse outline", "Edge sweep", "Corner tracers", "Moving dashes")
    }
}
