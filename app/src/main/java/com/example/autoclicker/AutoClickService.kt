package com.example.autoclicker

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

class AutoClickService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: AutoClickService? = null

        const val PREFS = "autoclicker_prefs"
        const val KEY_INTERVAL_MS = "interval_ms"
        const val KEY_X = "target_x"
        const val KEY_Y = "target_y"
        const val KEY_MODE = "mode"
        const val KEY_SCROLL_UP = "finger_up"
        const val KEY_SHAPE = "shape_index"
        const val KEY_SHAPE_SIZE = "shape_size"
        const val KEY_POINTS = "points"
        const val KEY_JITTER = "jitter_percent"
        const val KEY_MAX_CYCLES = "max_cycles"

        const val DEFAULT_INTERVAL_MS = 100L
        const val MIN_INTERVAL_MS = 20L
        const val MAX_INTERVAL_MS = 604_800_000L // one week

        const val MODE_TAP = 0
        const val MODE_SCROLL = 1
        const val MODE_SHAPE = 2

        const val SHAPE_CIRCLE = 0
        const val SHAPE_SQUARE = 1
        const val SHAPE_TRIANGLE = 2
        const val SHAPE_STAR = 3

        const val TAP_GESTURE_MS = 15L
        const val SCROLL_GESTURE_MS = 240L
        const val SCROLL_DISTANCE_DP = 300
    }

    private lateinit var windowManager: WindowManager

    private var targetView: View? = null
    private var targetParams: WindowManager.LayoutParams? = null
    private var targetSize = 0

    private var controlPanel: LinearLayout? = null
    private var controlParams: WindowManager.LayoutParams? = null
    private var playButton: TextView? = null
    private var addButton: TextView? = null
    private var removeButton: TextView? = null
    private var markerSize = 0

    private data class MarkerHolder(val view: View, val params: WindowManager.LayoutParams)
    private val markers = mutableListOf<MarkerHolder>()
    private val points = mutableListOf<Pair<Int, Int>>()

    private var running = false
    private var pointIndex = 0
    private var cyclesDone = 0
    private var shapePoints: List<Pair<Int, Int>> = emptyList()
    private var shapeCenter: Pair<Int, Int> = Pair(0, 0)

    private val handler = Handler(Looper.getMainLooper())

    private val clickRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            cyclesDone++
            val delay = performAction()
            val maxCycles = currentMaxCycles()
            if (maxCycles > 0 && cyclesDone >= maxCycles) {
                stopClicking()
                return
            }
            handler.postDelayed(this, delay)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        targetSize = dp(64)
        markerSize = dp(30)
        val dm = resources.displayMetrics
        addTargetOverlay(dm)
        addControlOverlay(dm)
        loadPoints()
        rebuildMarkers()
        applyModeUi()
        updateControlLook()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not needed: this service only dispatches gestures.
    }

    override fun onInterrupt() {
        stopClicking()
    }

    override fun onDestroy() {
        stopClicking()
        instance = null
        targetView?.let { view -> runCatching { windowManager.removeView(view) } }
        controlPanel?.let { view -> runCatching { windowManager.removeView(view) } }
        markers.forEach { holder -> runCatching { windowManager.removeView(holder.view) } }
        markers.clear()
        targetView = null
        targetParams = null
        controlPanel = null
        controlParams = null
        super.onDestroy()
    }

    // ---------- preferences ----------

    private fun prefs() = getSharedPreferences(PREFS, MODE_PRIVATE)

    private fun currentMode(): Int = prefs().getInt(KEY_MODE, MODE_TAP)

    private fun currentShape(): Int = prefs().getInt(KEY_SHAPE, SHAPE_CIRCLE)

    private fun currentShapeSize(): Int = prefs().getInt(KEY_SHAPE_SIZE, 200).coerceIn(20, 2000)

    private fun isFingerUp(): Boolean = prefs().getBoolean(KEY_SCROLL_UP, true)

    private fun currentJitter(): Int = prefs().getInt(KEY_JITTER, 0).coerceIn(0, 50)

    private fun currentMaxCycles(): Int = prefs().getInt(KEY_MAX_CYCLES, 0).coerceAtLeast(0)

    private fun currentIntervalMs(): Long =
        prefs().getLong(KEY_INTERVAL_MS, DEFAULT_INTERVAL_MS).coerceIn(MIN_INTERVAL_MS, MAX_INTERVAL_MS)

    private fun jitteredInterval(base: Long): Long {
        val jitter = currentJitter()
        if (jitter <= 0) return base
        val factor = 1.0 + (Random.nextDouble() * 2.0 - 1.0) * (jitter / 100.0)
        return (base * factor).toLong().coerceAtLeast(1L)
    }

    /** Called by MainActivity after settings are saved. */
    fun onPrefsChanged() {
        applyModeUi()
    }

    // ---------- overlay creation ----------

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun baseParams(size: Int, x: Int, y: Int, touchable: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        return WindowManager.LayoutParams(
            size,
            size,
            x,
            y,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
    }

    private fun addTargetOverlay(dm: android.util.DisplayMetrics) {
        val saved = prefs()
        val half = targetSize / 2
        val cx = saved.getInt(KEY_X, dm.widthPixels / 2)
            .coerceIn(half, (dm.widthPixels - half).coerceAtLeast(half))
        val cy = saved.getInt(KEY_Y, dm.heightPixels / 2)
            .coerceIn(half, (dm.heightPixels - half).coerceAtLeast(half))

        val view = TargetView(this)
        val params = baseParams(targetSize, cx - half, cy - half, touchable = true)
        makeClickableDraggable(
            view = view,
            params = params,
            onTap = {},
            onMoved = {
                prefs().edit()
                    .putInt(KEY_X, params.x + half)
                    .putInt(KEY_Y, params.y + half)
                    .apply()
            }
        )
        windowManager.addView(view, params)
        targetView = view
        targetParams = params
    }

    private fun gradientOval(topColor: Int, bottomColor: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            orientation = GradientDrawable.Orientation.TL_BR
            colors = intArrayOf(topColor, bottomColor)
            setStroke(dp(1), Color.argb(110, 255, 255, 255))
        }

    private fun makeRoundButton(label: String, topColor: Int, bottomColor: Int): TextView =
        TextView(this).apply {
            text = label
            textSize = 20f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            width = dp(44)
            height = dp(44)
            elevation = dp(3).toFloat()
            background = gradientOval(topColor, bottomColor)
        }

    private fun addControlOverlay(dm: android.util.DisplayMetrics) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(28).toFloat()
                orientation = GradientDrawable.Orientation.LEFT_RIGHT
                colors = intArrayOf(Color.argb(228, 44, 44, 66), Color.argb(228, 20, 20, 30))
                setStroke(dp(1), Color.argb(95, 255, 255, 255))
            }
            elevation = dp(6).toFloat()
        }

        val handle = TextView(this).apply {
            text = "⋮⋮"
            textSize = 16f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            width = dp(26)
            height = dp(44)
        }

        val play = makeRoundButton("▶", Color.rgb(102, 187, 106), Color.rgb(27, 94, 32))
        play.setOnClickListener { view ->
            runCatching { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
            toggleRunning()
        }
        val add = makeRoundButton("＋", Color.rgb(121, 134, 203), Color.rgb(40, 53, 147))
        add.setOnClickListener { view ->
            runCatching { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
            addPointAtCursor()
        }
        val remove = makeRoundButton("－", Color.rgb(158, 158, 158), Color.rgb(66, 66, 66))
        remove.setOnClickListener { view ->
            runCatching { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
            removeLastPoint()
        }

        panel.addView(handle)
        panel.addView(play)
        panel.addView(add)
        panel.addView(remove)

        val x = (dm.widthPixels - dp(220)).coerceAtLeast(0)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            x,
            dp(140),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        makeHandleDraggable(handle, panel, params)
        windowManager.addView(panel, params)

        controlPanel = panel
        controlParams = params
        playButton = play
        addButton = add
        removeButton = remove
    }

    // ---------- multi-point markers ----------

    private fun loadPoints() {
        points.clear()
        val raw = prefs().getString(KEY_POINTS, "") ?: ""
        if (raw.isNotBlank()) {
            for (part in raw.split(';')) {
                val bits = part.split(',')
                if (bits.size == 2) {
                    val x = bits[0].trim().toIntOrNull()
                    val y = bits[1].trim().toIntOrNull()
                    if (x != null && y != null) points.add(Pair(x, y))
                }
            }
        }
    }

    private fun savePoints() {
        val raw = points.joinToString(";") { "${it.first},${it.second}" }
        prefs().edit().putString(KEY_POINTS, raw).apply()
    }

    private fun rebuildMarkers() {
        markers.forEach { holder -> runCatching { windowManager.removeView(holder.view) } }
        markers.clear()
        if (currentMode() != MODE_TAP) return
        val half = markerSize / 2
        points.forEachIndexed { index, point ->
            val view = TextView(this).apply {
                text = (index + 1).toString()
                textSize = 12f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.rgb(57, 73, 171))
                    setStroke(dp(2), Color.WHITE)
                }
            }
            val params = baseParams(markerSize, point.first - half, point.second - half, touchable = true)
            makeClickableDraggable(
                view = view,
                params = params,
                onTap = {},
                onMoved = {
                    if (index < points.size) {
                        points[index] = Pair(params.x + half, params.y + half)
                        savePoints()
                    }
                }
            )
            windowManager.addView(view, params)
            markers.add(MarkerHolder(view, params))
        }
        applyClickThrough(running)
    }

    private fun addPointAtCursor() {
        val p = cursorCenter()
        points.add(p)
        savePoints()
        rebuildMarkers()
        Toast.makeText(this, "Point ${points.size} added", Toast.LENGTH_SHORT).show()
    }

    private fun removeLastPoint() {
        if (points.isEmpty()) {
            Toast.makeText(this, "No points to remove", Toast.LENGTH_SHORT).show()
            return
        }
        points.removeAt(points.size - 1)
        savePoints()
        rebuildMarkers()
        Toast.makeText(this, "Point removed (${points.size} left)", Toast.LENGTH_SHORT).show()
    }

    private fun cursorCenter(): Pair<Int, Int> {
        val params = targetParams ?: return Pair(0, 0)
        return Pair(params.x + targetSize / 2, params.y + targetSize / 2)
    }

    // ---------- touch handling ----------

    private fun makeClickableDraggable(
        view: View,
        params: WindowManager.LayoutParams,
        onTap: () -> Unit,
        onMoved: () -> Unit = {}
    ) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        val slop = dp(8)

        view.setOnClickListener { onTap() }
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchX
                    val dy = event.rawY - touchY
                    if (!moved && (abs(dx) > slop || abs(dy) > slop)) {
                        moved = true
                    }
                    if (moved) {
                        params.x = (startX + dx).toInt()
                        params.y = (startY + dy).toInt()
                        windowManager.updateViewLayout(v, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        onMoved()
                    } else {
                        v.performClick()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
    }

    private fun makeHandleDraggable(
        handle: View,
        panel: View,
        params: WindowManager.LayoutParams
    ) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f

        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = (startX + event.rawX - touchX).toInt()
                    params.y = (startY + event.rawY - touchY).toInt()
                    runCatching { windowManager.updateViewLayout(panel, params) }
                    true
                }
                else -> true
            }
        }
    }

    // ---------- running state ----------

    private fun applyModeUi() {
        val isTap = currentMode() == MODE_TAP
        addButton?.visibility = if (isTap) View.VISIBLE else View.GONE
        removeButton?.visibility = if (isTap) View.VISIBLE else View.GONE
        rebuildMarkers()
    }

    private fun toggleRunning() {
        if (running) stopClicking() else startClicking()
    }

    private fun startClicking() {
        if (running) return
        running = true
        pointIndex = 0
        cyclesDone = 0
        val mode = currentMode()
        if (mode == MODE_TAP) {
            shapePoints = emptyList()
        } else if (mode == MODE_SHAPE) {
            shapeCenter = cursorCenter()
            shapePoints = buildShapePath(currentShape(), shapeCenter.first, shapeCenter.second, currentShapeSize())
        }
        applyClickThrough(true)
        updateControlLook()
        handler.removeCallbacks(clickRunnable)
        handler.post(clickRunnable)
    }

    private fun stopClicking() {
        if (!running) return
        running = false
        handler.removeCallbacks(clickRunnable)
        applyClickThrough(false)
        updateControlLook()
    }

    private fun applyClickThrough(clickThrough: Boolean) {
        val touchable = !clickThrough
        targetView?.let { view ->
            targetParams?.let { params -> setViewTouchable(view, params, touchable) }
        }
        markers.forEach { holder ->
            setViewTouchable(holder.view, holder.params, touchable)
        }
    }

    private fun setViewTouchable(
        view: View,
        params: WindowManager.LayoutParams,
        touchable: Boolean
    ) {
        if (touchable) {
            params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        } else {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        runCatching { windowManager.updateViewLayout(view, params) }
        view.alpha = if (touchable) 1f else 0.35f
    }

    private fun updateControlLook() {
        val play = playButton ?: return
        play.text = if (running) "■" else "▶"
        play.background = if (running) {
            gradientOval(Color.rgb(239, 83, 80), Color.rgb(183, 28, 28))
        } else {
            gradientOval(Color.rgb(102, 187, 106), Color.rgb(27, 94, 32))
        }
    }

    // ---------- click engine ----------

    private fun performAction(): Long {
        val interval = jitteredInterval(currentIntervalMs())
        return when (currentMode()) {
            MODE_SCROLL -> {
                dispatchScroll()
                max(interval, SCROLL_GESTURE_MS + 30L)
            }
            MODE_SHAPE -> {
                val duration = dispatchShape()
                max(interval, duration + 30L)
            }
            else -> {
                dispatchTap()
                max(interval, MIN_INTERVAL_MS)
            }
        }
    }

    private fun dispatchTap(): Boolean {
        val target: Pair<Int, Int> = if (points.isNotEmpty()) {
            val p = points[pointIndex % points.size]
            pointIndex = (pointIndex + 1) % points.size
            p
        } else {
            cursorCenter()
        }
        val path = Path().apply { moveTo(target.first.toFloat(), target.second.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, TAP_GESTURE_MS)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun dispatchScroll(): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels
        val h = dm.heightPixels
        val center = cursorCenter()
        val cx = center.first.coerceIn(1, w - 1)
        val dist = dp(SCROLL_DISTANCE_DP).coerceAtMost(h / 2)
        val lowY = (center.second - dist / 2).coerceIn(1, h - 2)
        val highY = (center.second + dist / 2).coerceIn(1, h - 1)
        val startY: Int
        val endY: Int
        if (isFingerUp()) {
            startY = highY
            endY = lowY
        } else {
            startY = lowY
            endY = highY
        }
        val path = Path().apply {
            moveTo(cx.toFloat(), startY.toFloat())
            lineTo(cx.toFloat(), endY.toFloat())
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, SCROLL_GESTURE_MS)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun buildShapePath(shape: Int, cx: Int, cy: Int, radius: Int): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        val r = radius.toDouble()
        when (shape) {
            SHAPE_SQUARE -> {
                out.add(Pair((cx - radius), (cy - radius)))
                out.add(Pair((cx + radius), (cy - radius)))
                out.add(Pair((cx + radius), (cy + radius)))
                out.add(Pair((cx - radius), (cy + radius)))
                out.add(Pair((cx - radius), (cy - radius)))
            }
            SHAPE_TRIANGLE -> {
                for (i in 0 until 3) {
                    val a = Math.toRadians(-90.0 + i * 120.0)
                    out.add(Pair((cx + r * cos(a)).toInt(), (cy + r * sin(a)).toInt()))
                }
                out.add(out[0])
            }
            SHAPE_STAR -> {
                for (i in 0 until 5) {
                    val a = Math.toRadians(-90.0 + i * 144.0)
                    out.add(Pair((cx + r * cos(a)).toInt(), (cy + r * sin(a)).toInt()))
                }
                out.add(out[0])
            }
            else -> {
                val steps = 48
                for (i in 0..steps) {
                    val a = i * 2.0 * Math.PI / steps
                    out.add(Pair((cx + r * cos(a)).toInt(), (cy + r * sin(a)).toInt()))
                }
            }
        }
        return out
    }

    private fun dispatchShape(): Long {
        if (shapePoints.size < 2) return 300L
        val path = Path()
        val first = shapePoints[0]
        path.moveTo(first.first.toFloat(), first.second.toFloat())
        for (i in 1 until shapePoints.size) {
            path.lineTo(shapePoints[i].first.toFloat(), shapePoints[i].second.toFloat())
        }
        val duration = (currentShapeSize().toLong() * 2L).coerceIn(200L, 3000L)
        val stroke = GestureDescription.StrokeDescription(path, 0L, duration)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        return duration
    }

    private inner class TargetView(context: Context) : View(context) {
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(36, 255, 100, 95)
            style = Paint.Style.FILL
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(52, 255, 110, 100)
            style = Paint.Style.FILL
        }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 110, 100)
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
        }
        private val innerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(150, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = dp(1).toFloat()
        }
        private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
            strokeCap = Paint.Cap.ROUND
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = width / 2f - dp(5)
            canvas.drawCircle(cx, cy, radius + dp(5), glowPaint)
            canvas.drawCircle(cx, cy, radius, fillPaint)
            canvas.drawCircle(cx, cy, radius, ringPaint)
            canvas.drawCircle(cx, cy, radius * 0.56f, innerRingPaint)
            val gap = dp(11).toFloat()
            canvas.drawLine(cx - gap, cy, cx + gap, cy, crossPaint)
            canvas.drawLine(cx, cy - gap, cx, cy + gap, crossPaint)
            canvas.drawCircle(cx, cy, dp(2).toFloat(), dotPaint)
        }
    }
}
