package com.example.autoclicker

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class AutoClickService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: AutoClickService? = null

        const val RECORDER_DRAW = 0
        const val RECORDER_MACRO = 1

        const val TAP_GESTURE_MS = 15L
        const val SCROLL_GESTURE_MS = 240L
        const val SCROLL_DISTANCE_DP = 300
        const val PINCH_GESTURE_MS = 320L

        const val POPUP_NONE = 0
        const val POPUP_SETTINGS = 1
        const val POPUP_MORE = 2
        const val POPUP_ADD_MODE = 3
    }

    private lateinit var windowManager: WindowManager

    private var targetView: View? = null
    private var targetParams: WindowManager.LayoutParams? = null
    private var targetSize = 0
    private var markerSize = 0

    private data class MarkerHolder(val view: View, val params: WindowManager.LayoutParams)
    private val markers = mutableListOf<MarkerHolder>()
    private val points = mutableListOf<Pt>()

    private var controlPanel: LinearLayout? = null
    private var controlParams: WindowManager.LayoutParams? = null
    private var playButton: TextView? = null
    private var addButton: TextView? = null
    private var removeButton: TextView? = null
    private var settingsButton: TextView? = null

    private var hudView: TextView? = null
    private var hudParams: WindowManager.LayoutParams? = null

    private var popupView: View? = null
    private var popupParams: WindowManager.LayoutParams? = null
    private var popupKind = POPUP_NONE

    private var recorderView: View? = null
    private var recorderParams: WindowManager.LayoutParams? = null
    private var recorderType = -1

    private var running = false
    private var cyclesDone = 0
    private var totalClicks = 0L
    private val clickTimes = ArrayDeque<Long>()
    private var sessionStart = 0L
    private var pointIndex = 0
    private var macroIndex = 0
    private var macroStrokes: List<RecStroke> = emptyList()
    private var drawPoints: List<Pt> = emptyList()
    private var shapePoints: List<Pt> = emptyList()
    private var burstBudget = 0.0
    private var batteryLevel = -1

    private var pixelBaseline: Int? = null
    private var pixelTriggered = false
    private var pixelSampleInFlight = false
    private var pixelWarned = false

    private val handler = Handler(Looper.getMainLooper())

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            batteryLevel = if (level >= 0 && scale > 0) level * 100 / scale else level
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        points.clear()
        points.addAll(ConfigUtil.parsePoints(prefs().getString(Keys.POINTS, "")))
        drawPoints = ConfigUtil.parsePoints(prefs().getString(Keys.DRAW_PATH, ""))
        macroStrokes = MacroUtil.parse(prefs().getString(Keys.MACRO, ""))
        computeSizes()
        addTargetOverlay()
        rebuildMarkers()
        rebuildControlPanel()
        addHudOverlay()
        applyOverlayAlpha()
        applyClickThrough(false)
        updateHudVisibility()
        updateHud()
        runCatching { registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }
        handler.post(hudUpdater)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {
        stopClicking()
    }

    override fun onDestroy() {
        stopClicking()
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacks(pixelSampler)
        handler.removeCallbacks(hudUpdater)
        runCatching { unregisterReceiver(batteryReceiver) }
        removeRecorder()
        closePopup()
        targetView?.let { runCatching { windowManager.removeView(it) } }
        controlPanel?.let { runCatching { windowManager.removeView(it) } }
        hudView?.let { runCatching { windowManager.removeView(it) } }
        markers.forEach { runCatching { windowManager.removeView(it.view) } }
        markers.clear()
        targetView = null
        targetParams = null
        controlPanel = null
        controlParams = null
        hudView = null
        instance = null
        super.onDestroy()
    }

    // =====================================================================
    // Preferences / helpers
    // =====================================================================

    private fun prefs() = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)

    private fun currentMode(): Int = prefs().getInt(Keys.MODE, Mode.SINGLE_TAP).coerceIn(0, Mode.names.size - 1)
    private fun currentCps(): Int = prefs().getInt(Keys.CPS, 10).coerceIn(1, 9000)
    private fun currentIntervalMs(): Long = prefs().getLong(Keys.INTERVAL_MS, 100L).coerceIn(1L, 604800000L)
    private fun currentJitter(): Int = prefs().getInt(Keys.JITTER, 0).coerceIn(0, 50)
    private fun currentMaxCycles(): Int = prefs().getInt(Keys.MAX_CYCLES, 0).coerceAtLeast(0)
    private fun currentAddMode(): Int = prefs().getInt(Keys.ADD_MODE, AddMode.NORMAL).coerceIn(0, 2)
    private fun currentTouchRadius(): Int = prefs().getInt(Keys.TOUCH_RADIUS, 0).coerceIn(0, 30)
    private fun currentDurationJitter(): Int = prefs().getInt(Keys.DURATION_JITTER, 0).coerceIn(0, 50)
    private fun currentMicroPause(): Boolean = prefs().getBoolean(Keys.MICRO_PAUSE, false)
    private fun currentTriggerEnabled(): Boolean = prefs().getBoolean(Keys.TRIGGER_ENABLED, false)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun dpf(value: Float): Int = (value * resources.displayMetrics.density).toInt()

    private fun currentScale(): Float {
        val idx = prefs().getInt(Keys.OVERLAY_SIZE, OverlaySize.MEDIUM).coerceIn(0, 2)
        return OverlaySize.scales[idx].toFloat()
    }

    private fun computeSizes() {
        val scale = currentScale()
        targetSize = dp((64f * scale).roundToInt()).coerceAtLeast(dp(24))
        markerSize = dp((30f * scale).roundToInt()).coerceAtLeast(dp(14))
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun overlayParams(
        w: Int,
        h: Int,
        x: Int,
        y: Int,
        touchable: Boolean,
        extraFlags: Int = 0
    ): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or extraFlags
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(
            w, h, x, y,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
    }

    /** Called by MainActivity after settings are saved. */
    fun onPrefsChanged() {
        stopClicking()
        points.clear()
        points.addAll(ConfigUtil.parsePoints(prefs().getString(Keys.POINTS, "")))
        drawPoints = ConfigUtil.parsePoints(prefs().getString(Keys.DRAW_PATH, ""))
        macroStrokes = MacroUtil.parse(prefs().getString(Keys.MACRO, ""))
        closePopup()
        computeSizes()
        applySizeChange()
        rebuildMarkers()
        rebuildControlPanel()
        applyOverlayAlpha()
        applyClickThrough(false)
        updateHudVisibility()
        updateHud()
        updateControlLook()
    }

    // =====================================================================
    // Target overlay
    // =====================================================================

    private fun addTargetOverlay() {
        val dm = resources.displayMetrics
        val saved = prefs()
        val half = targetSize / 2
        val cx = saved.getInt(Keys.TARGET_X, dm.widthPixels / 2)
            .coerceIn(half, (dm.widthPixels - half).coerceAtLeast(half))
        val cy = saved.getInt(Keys.TARGET_Y, dm.heightPixels / 2)
            .coerceIn(half, (dm.heightPixels - half).coerceAtLeast(half))
        val view = TargetView(this)
        val params = overlayParams(targetSize, targetSize, cx - half, cy - half, touchable = true)
        makeClickableDraggable(
            view = view,
            params = params,
            onMoved = {
                val nx = params.x + targetSize / 2
                val ny = params.y + targetSize / 2
                prefs().edit().putInt(Keys.TARGET_X, nx).putInt(Keys.TARGET_Y, ny).apply()
            }
        )
        windowManager.addView(view, params)
        targetView = view
        targetParams = params
    }

    private fun cursorCenter(): Pt {
        val dm = resources.displayMetrics
        val params = targetParams ?: return Pt(dm.widthPixels / 2, dm.heightPixels / 2)
        return Pt(params.x + targetSize / 2, params.y + targetSize / 2)
    }

    private fun applySizeChange() {
        val dm = resources.displayMetrics
        val oldCenter = targetParams?.let { Pt(it.x + targetSize / 2, it.y + targetSize / 2) }
            ?: Pt(dm.widthPixels / 2, dm.heightPixels / 2)
        computeSizes()
        targetView?.let { view ->
            targetParams?.let { params ->
                val half = targetSize / 2
                params.width = targetSize
                params.height = targetSize
                params.x = (oldCenter.x - half).coerceIn(0, (dm.widthPixels - targetSize).coerceAtLeast(0))
                params.y = (oldCenter.y - half).coerceIn(0, (dm.heightPixels - targetSize).coerceAtLeast(0))
                runCatching { windowManager.updateViewLayout(view, params) }
                view.invalidate()
            }
        }
    }

    // =====================================================================
    // Multi-point markers
    // =====================================================================

    private fun savePoints() {
        prefs().edit().putString(Keys.POINTS, ConfigUtil.serializePoints(points)).apply()
    }

    private fun rebuildMarkers() {
        markers.forEach { holder -> runCatching { windowManager.removeView(holder.view) } }
        markers.clear()
        if (currentMode() != Mode.MULTI_POINT) return
        val half = markerSize / 2
        points.forEachIndexed { index, point ->
            val view = TextView(this).apply {
                text = (index + 1).toString()
                textSize = (11f * currentScale()).coerceIn(9f, 18f)
                setTextColor(Color.WHITE)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = Neon.oval(this@AutoClickService, Neon.MAGENTA, Color.rgb(90, 20, 140))
            }
            val params = overlayParams(markerSize, markerSize, point.x - half, point.y - half, touchable = true)
            makeClickableDraggable(
                view = view,
                params = params,
                onMoved = {
                    if (index < points.size) {
                        points[index] = Pt(params.x + half, params.y + half)
                        savePoints()
                    }
                }
            )
            runCatching { windowManager.addView(view, params) }
            markers.add(MarkerHolder(view, params))
        }
        applyClickThrough(running)
    }

    private fun addSmartTargets() {
        val dm = resources.displayMetrics
        val c = cursorCenter()
        val scale = currentScale()
        val rad = dp((62f * scale).roundToInt()).coerceAtLeast(dp(28))
        val dy = (rad * 0.866).roundToInt()
        val candidates = listOf(
            Pt(c.x.coerceIn(8, dm.widthPixels - 8), (c.y - rad).coerceIn(8, dm.heightPixels - 8)),
            Pt((c.x - dy).coerceIn(8, dm.widthPixels - 8), (c.y + rad / 2).coerceIn(8, dm.heightPixels - 8)),
            Pt((c.x + dy).coerceIn(8, dm.widthPixels - 8), (c.y + rad / 2).coerceIn(8, dm.heightPixels - 8))
        )
        points.addAll(candidates)
        savePoints()
        rebuildMarkers()
        applyClickThrough(running)

        val addMode = currentAddMode()
        val p = prefs()
        when (addMode) {
            AddMode.NORMAL -> {
                val oldCps = currentCps()
                val newCps = (oldCps * 3).coerceIn(1, 9000)
                val ms = 1000.0 / newCps
                val newInterval = ms.roundToLong().coerceAtLeast(1L)
                p.edit()
                    .putInt(Keys.CPS, newCps)
                    .putLong(Keys.INTERVAL_MS, newInterval)
                    .putString(Keys.VALUE_TEXT, ConfigUtil.formatNumber(ms, 3))
                    .putInt(Keys.UNIT_INDEX, 1)
                    .apply()
                toast("Normal 1/3: 3 targets added — cycle split → $newCps CPS")
            }
            AddMode.PLUS -> {
                val perTapMs = 1000.0 / currentCps()
                val loopMs = perTapMs * points.size
                toast("Plus: 3 targets added — loop ${ConfigUtil.formatNumber(loopMs, 1)} ms (${points.size} taps, e.g. 200(1)→600(3))")
            }
            else -> {
                toast("Smart AI: 3 targets added — parallel >100 CPS, staggered ≤100 CPS")
            }
        }
        updateHud()
    }

    private fun removeLastPoint() {
        if (points.isEmpty()) {
            toast("No targets to remove")
            return
        }
        points.removeAt(points.size - 1)
        savePoints()
        rebuildMarkers()
        applyClickThrough(running)
        toast("Target removed (${points.size} left)")
    }

    private fun clearPoints() {
        if (points.isEmpty()) {
            toast("No targets to clear")
            return
        }
        points.clear()
        savePoints()
        rebuildMarkers()
        toast("All targets cleared")
    }

    // =====================================================================
    // Floating control panel
    // =====================================================================

    private fun panelButtonWidth(scale: Float): Int =
        dp((104f * scale).roundToInt()).coerceAtLeast(dp(76))

    private fun panelButtonHeight(scale: Float): Int =
        dp((38f * scale).roundToInt()).coerceAtLeast(dp(30))

    private fun makeMenuButton(label: String, top: Int, bottom: Int, scale: Float): TextView {
        val buttonHeight = panelButtonHeight(scale)
        return TextView(this).apply {
            text = label
            textSize = (12.5f * scale).coerceIn(10f, 16f)
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(dp(6), 0, dp(6), 0)
            height = buttonHeight
            elevation = dp(3).toFloat()
            background = Neon.pill(this@AutoClickService, top, bottom, 12f)
            isClickable = true
            isFocusable = true
        }
    }

    private fun tapFeedback(v: View) {
        runCatching { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
    }

    private fun defaultPanelY(): Int = dp(150)

    private fun panelEdge(): Int = dp(6)

    private fun currentPanelSide(): Int =
        prefs().getInt(Keys.PANEL_SIDE, PanelSide.RIGHT).coerceIn(PanelSide.LEFT, PanelSide.RIGHT)

    private fun savePanelPosition(side: Int, y: Int) {
        prefs().edit()
            .putInt(Keys.PANEL_SIDE, side.coerceIn(PanelSide.LEFT, PanelSide.RIGHT))
            .putInt(Keys.PANEL_Y, y)
            .putInt(Keys.ORIENT, OverlayOrient.VERTICAL)
            .apply()
    }

    private fun dockPanel(panel: View, params: WindowManager.LayoutParams, side: Int, y: Int) {
        val dm = resources.displayMetrics
        val edge = panelEdge()
        val w = when {
            panel.width > 0 -> panel.width
            params.width > 0 -> params.width
            else -> panel.measuredWidth
        }
        val h = if (panel.height > 0) panel.height else panel.measuredHeight
        val maxY = max(edge, dm.heightPixels - h - edge)
        params.x = if (side == PanelSide.LEFT) edge else max(edge, dm.widthPixels - w - edge)
        params.y = y.coerceIn(edge, maxY)
        runCatching { windowManager.updateViewLayout(panel, params) }
        savePanelPosition(side, params.y)
    }

    private fun rebuildControlPanel() {
        controlPanel?.let { runCatching { windowManager.removeView(it) } }
        val p = prefs()
        val side = currentPanelSide()
        val scale = currentScale()
        val panelWidth = panelButtonWidth(scale)
        val buttonHeight = panelButtonHeight(scale)
        val pad = dp((5f * scale).roundToInt()).coerceAtLeast(dp(2))
        val gap = dp((3f * scale).roundToInt()).coerceAtLeast(dp(1))
        val handleHeight = dp((20f * scale).roundToInt()).coerceAtLeast(dp(15))
        val panelHeightEstimate = pad * 2 + handleHeight + 6 * (buttonHeight + gap)

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(pad, pad, pad, pad)
            background = Neon.card(this@AutoClickService, Color.argb(240, 11, 17, 33), Color.argb(185, 0, 229, 255), 20f)
            elevation = dp(9).toFloat()
            clipChildren = false
            clipToPadding = false
        }

        val handle = TextView(this).apply {
            text = "⋮⋮⋮"
            textSize = (11f * scale).coerceIn(9f, 15f)
            setTextColor(Neon.MUTED)
            gravity = Gravity.CENTER
            height = handleHeight
            setPadding(0, 0, 0, 0)
        }

        val play = makeMenuButton("▶ Start", Neon.GREEN, Color.rgb(0, 110, 74), scale)
        play.setOnClickListener { v ->
            tapFeedback(v)
            toggleRunning()
        }
        val add = makeMenuButton("＋ Add", Neon.CYAN, Color.rgb(0, 110, 170), scale)
        add.setOnClickListener { v ->
            tapFeedback(v)
            addSmartTargets()
        }
        add.setOnLongClickListener {
            showAddModePicker()
            true
        }
        val move = makeMenuButton("⇄ Move", Neon.AMBER, Color.rgb(160, 86, 14), scale)
        move.setOnClickListener { v ->
            tapFeedback(v)
            panel.post { togglePanelSide() }
        }
        val remove = makeMenuButton("－ Remove", Neon.MAGENTA, Color.rgb(120, 20, 110), scale)
        remove.setOnClickListener { v ->
            tapFeedback(v)
            removeLastPoint()
        }
        remove.setOnLongClickListener {
            clearPoints()
            true
        }
        val settings = makeMenuButton("⚙ Settings", Color.rgb(92, 112, 170), Color.rgb(38, 48, 90), scale)
        settings.setOnClickListener { v ->
            tapFeedback(v)
            toggleSettingsPopup()
        }
        val more = makeMenuButton("⋯ More", Color.rgb(104, 114, 140), Color.rgb(40, 47, 70), scale)
        more.setOnClickListener { v ->
            tapFeedback(v)
            toggleMorePopup()
        }

        fun addChild(v: View, h: Int, topMargin: Int) {
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, h)
            lp.topMargin = topMargin
            panel.addView(v, lp)
        }
        addChild(handle, handleHeight, 0)
        addChild(play, buttonHeight, gap)
        addChild(add, buttonHeight, gap)
        addChild(move, buttonHeight, gap)
        addChild(remove, buttonHeight, gap)
        addChild(settings, buttonHeight, gap)
        addChild(more, buttonHeight, gap)

        val dm = resources.displayMetrics
        val edge = panelEdge()
        val savedY = controlParams?.y ?: p.getInt(Keys.PANEL_Y, defaultPanelY())
        val maxY = max(edge, dm.heightPixels - panelHeightEstimate - edge)
        val y = savedY.coerceIn(edge, maxY)
        val x = if (side == PanelSide.LEFT) edge else max(edge, dm.widthPixels - panelWidth - edge)
        val params = overlayParams(panelWidth, WindowManager.LayoutParams.WRAP_CONTENT, x, y, touchable = true)
        makePanelGrip(panel, handle, params)
        makePanelGrip(panel, move, params)
        windowManager.addView(panel, params)
        controlPanel = panel
        controlParams = params
        playButton = play
        addButton = add
        removeButton = remove
        settingsButton = settings
        applyOverlayAlpha()
        updateControlLook()
        panel.post {
            if (controlPanel === panel) {
                dockPanel(panel, params, currentPanelSide(), params.y)
            }
        }
    }

    private fun togglePanelSide() {
        val next = if (currentPanelSide() == PanelSide.RIGHT) PanelSide.LEFT else PanelSide.RIGHT
        setPanelSide(next)
    }

    private fun setPanelSide(side: Int) {
        val safeSide = side.coerceIn(PanelSide.LEFT, PanelSide.RIGHT)
        val y = controlParams?.y ?: prefs().getInt(Keys.PANEL_Y, defaultPanelY())
        savePanelPosition(safeSide, y)
        closePopup()
        rebuildControlPanel()
        toast("Menu moved to ${PanelSide.names[safeSide]} side")
    }

    private fun resetPanelPosition() {
        controlParams = null
        savePanelPosition(PanelSide.RIGHT, defaultPanelY())
        closePopup()
        rebuildControlPanel()
        toast("Panel reset to top right")
    }

    private fun centerTarget() {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2
        val cy = dm.heightPixels / 2
        prefs().edit().putInt(Keys.TARGET_X, cx).putInt(Keys.TARGET_Y, cy).apply()
        targetParams?.let { params ->
            val half = targetSize / 2
            params.x = (cx - half).coerceIn(0, max(0, dm.widthPixels - targetSize))
            params.y = (cy - half).coerceIn(0, max(0, dm.heightPixels - targetSize))
            targetView?.let { runCatching { windowManager.updateViewLayout(it, params) } }
        }
        toast("Crosshair centered")
    }

    private fun applyOverlayAlpha() {
        val op = prefs().getInt(Keys.OPACITY, 100).coerceIn(20, 100) / 100f
        controlPanel?.alpha = op
    }

    private fun updateControlLook() {
        val play = playButton ?: return
        play.text = if (running) "■ Stop" else "▶ Start"
        play.background = if (running) {
            Neon.pill(this, Neon.RED, Color.rgb(150, 20, 50), 12f)
        } else {
            Neon.pill(this, Neon.GREEN, Color.rgb(0, 110, 74), 12f)
        }
    }

    // =====================================================================
    // HUD
    // =====================================================================

    private val hudUpdater = object : Runnable {
        override fun run() {
            updateHud()
            handler.postDelayed(this, 500L)
        }
    }

    private fun addHudOverlay() {
        val view = TextView(this).apply {
            textSize = 12f
            setTextColor(Neon.CYAN)
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = Neon.card(this@AutoClickService, Color.argb(220, 8, 12, 24), Color.argb(130, 0, 229, 255), 12f)
        }
        val params = overlayParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            dp(12), dp(84),
            touchable = false
        )
        runCatching { windowManager.addView(view, params) }
        hudView = view
        hudParams = params
        updateHudVisibility()
        updateHud()
    }

    private fun updateHudVisibility() {
        hudView?.visibility = if (prefs().getBoolean(Keys.HUD, true)) View.VISIBLE else View.GONE
    }

    private fun realCps(): Double {
        if (!running) return 0.0
        val now = SystemClock.uptimeMillis()
        while (clickTimes.isNotEmpty() && now - clickTimes.peekFirst() > 1000L) {
            clickTimes.removeFirst()
        }
        val recent = clickTimes.size
        val elapsed = ((now - sessionStart).coerceAtLeast(1L)).coerceAtMost(1000L)
        return if (recent <= 0) 0.0 else recent * 1000.0 / elapsed
    }

    private fun updateHud() {
        val hud = hudView ?: return
        if (!running) {
            hud.text = "READY · CPS 0.0 · Clicks 0 · 00:00"
            return
        }
        val elapsed = (SystemClock.uptimeMillis() - sessionStart).coerceAtLeast(0L) / 1000L
        val mm = (elapsed / 60).toString().padStart(2, '0')
        val ss = (elapsed % 60).toString().padStart(2, '0')
        val cps = realCps()
        hud.text = "● REC  CPS ${String.format(java.util.Locale.US, "%.1f", cps)} · Clicks $totalClicks · $mm:$ss"
    }

    // =====================================================================
    // Floating settings & add-mode popup
    // =====================================================================

    private fun popupButton(label: String, active: Boolean = false): TextView {
        return TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(if (active) Color.rgb(4, 16, 24) else Neon.TEXT)
            setTypeface(typeface, if (active) Typeface.BOLD else Typeface.NORMAL)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(7), dp(8), dp(7))
            background = if (active) {
                Neon.pill(this@AutoClickService, Neon.CYAN, Neon.GREEN, 12f)
            } else {
                Neon.card(this@AutoClickService, Color.rgb(16, 22, 42), Neon.STROKE, 12f)
            }
        }
    }

    private fun popupLabel(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 11f
            setTextColor(Neon.MUTED)
            setPadding(0, dp(8), 0, dp(3))
        }
    }

    private fun closePopup() {
        popupView?.let { runCatching { windowManager.removeView(it) } }
        popupView = null
        popupParams = null
        popupKind = POPUP_NONE
    }

    private fun toggleSettingsPopup() {
        if (popupKind == POPUP_SETTINGS) closePopup() else showSettingsPopup()
    }

    private fun showSettingsPopup() {
        closePopup()
        val p = prefs()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = Neon.card(this@AutoClickService, Color.argb(250, 9, 13, 28), Neon.CYAN, 20f)
            elevation = dp(10).toFloat()
        }
        val title = TextView(this).apply {
            text = "Floating Settings"
            textSize = 16f
            setTextColor(Neon.CYAN)
            setTypeface(typeface, Typeface.BOLD)
        }
        box.addView(title)

        fun addRow(vararg children: TextView) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            for (c in children) {
                val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                lp.marginEnd = dp(4)
                row.addView(c, lp)
            }
            box.addView(row)
        }

        val side = currentPanelSide()
        box.addView(popupLabel("Menu Position (vertical)"))
        val btnLeft = popupButton("◀ Left", side == PanelSide.LEFT)
        val btnRight = popupButton("Right ▶", side == PanelSide.RIGHT)
        btnLeft.setOnClickListener {
            setPanelSide(PanelSide.LEFT)
            showSettingsPopup()
        }
        btnRight.setOnClickListener {
            setPanelSide(PanelSide.RIGHT)
            showSettingsPopup()
        }
        addRow(btnLeft, btnRight)

        val size = p.getInt(Keys.OVERLAY_SIZE, 1).coerceIn(0, 2)
        box.addView(popupLabel("UI Size"))
        val btnS = popupButton("Small 75%", size == OverlaySize.SMALL)
        val btnM = popupButton("Medium 100%", size == OverlaySize.MEDIUM)
        val btnL = popupButton("Large 130%", size == OverlaySize.LARGE)
        btnS.setOnClickListener { p.edit().putInt(Keys.OVERLAY_SIZE, OverlaySize.SMALL).apply(); applySizeChange(); rebuildControlPanel() }
        btnM.setOnClickListener { p.edit().putInt(Keys.OVERLAY_SIZE, OverlaySize.MEDIUM).apply(); applySizeChange(); rebuildControlPanel() }
        btnL.setOnClickListener { p.edit().putInt(Keys.OVERLAY_SIZE, OverlaySize.LARGE).apply(); applySizeChange(); rebuildControlPanel() }
        addRow(btnS, btnM, btnL)

        val opacity = p.getInt(Keys.OPACITY, 100).coerceIn(20, 100)
        val opLabel = popupLabel("Opacity: $opacity%")
        box.addView(opLabel)
        val seek = SeekBar(this).apply {
            max = 80
            progress = opacity - 20
            progressTintList = ColorStateList.valueOf(Neon.CYAN)
            thumbTintList = ColorStateList.valueOf(Neon.MAGENTA)
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val v = progress + 20
                p.edit().putInt(Keys.OPACITY, v).apply()
                opLabel.text = "Opacity: $v%"
                applyOverlayAlpha()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        box.addView(seek)

        box.addView(popupLabel("Overlay Extras"))
        val ghostBtn = popupButton("Ghost: ${if (p.getBoolean(Keys.GHOST, false)) "ON" else "OFF"}", p.getBoolean(Keys.GHOST, false))
        ghostBtn.setOnClickListener {
            val nv = !p.getBoolean(Keys.GHOST, false)
            p.edit().putBoolean(Keys.GHOST, nv).apply()
            ghostBtn.text = "Ghost: ${if (nv) "ON" else "OFF"}"
            applyClickThrough(running)
        }
        val hudBtn = popupButton("HUD: ${if (p.getBoolean(Keys.HUD, true)) "ON" else "OFF"}", p.getBoolean(Keys.HUD, true))
        hudBtn.setOnClickListener {
            val nv = !p.getBoolean(Keys.HUD, true)
            p.edit().putBoolean(Keys.HUD, nv).apply()
            hudBtn.text = "HUD: ${if (nv) "ON" else "OFF"}"
            updateHudVisibility()
            toast("Live HUD ${if (nv) "enabled" else "hidden"}")
        }
        addRow(ghostBtn, hudBtn)

        box.addView(popupLabel("Quick Mode"))
        val modeBtn = popupButton("Mode: ${Mode.names[currentMode()]}  ⟳")
        modeBtn.setOnClickListener {
            val next = (currentMode() + 1) % Mode.names.size
            p.edit().putInt(Keys.MODE, next).apply()
            stopClicking()
            applyModeUi()
            modeBtn.text = "Mode: ${Mode.names[next]}  ⟳"
            toast("Mode: ${Mode.names[next]}")
        }
        addRow(modeBtn)

        box.addView(popupLabel("Smart + Button"))
        val addBtn = popupButton("Add +: ${AddMode.names[currentAddMode()].substringBefore('—').trim()}  ⟳")
        addBtn.setOnClickListener {
            val next = (currentAddMode() + 1) % 3
            p.edit().putInt(Keys.ADD_MODE, next).apply()
            addBtn.text = "Add +: ${AddMode.names[next].substringBefore('—').trim()}  ⟳"
            toast("Add mode: ${AddMode.names[next]}")
        }
        addRow(addBtn)

        val close = popupButton("Close Settings")
        close.setOnClickListener { closePopup() }
        box.addView(close, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) })

        val params = createPopupParams(dp(96))
        windowManager.addView(box, params)
        popupView = box
        popupParams = params
        popupKind = POPUP_SETTINGS
    }

    private fun popupWidth(): Int {
        val dm = resources.displayMetrics
        val panelWidth = panelButtonWidth(currentScale())
        val edge = dp(8)
        val available = dm.widthPixels - panelWidth - edge * 2
        val maxWidth = min(dp(330), dm.widthPixels - dp(16)).coerceAtLeast(dp(160))
        val minWidth = min(dp(200), maxWidth)
        return available.coerceIn(minWidth, maxWidth)
    }

    private fun createPopupParams(y: Int): WindowManager.LayoutParams {
        val dm = resources.displayMetrics
        val width = popupWidth()
        val side = currentPanelSide()
        val edge = dp(8)
        val x = if (side == PanelSide.LEFT) {
            max(edge, dm.widthPixels - width - edge)
        } else {
            edge
        }
        val safeY = y.coerceIn(edge, max(edge, dm.heightPixels - dp(160)))
        return overlayParams(width, WindowManager.LayoutParams.WRAP_CONTENT, x, safeY, touchable = true)
    }

    private fun toggleMorePopup() {
        if (popupKind == POPUP_MORE) closePopup() else showMorePopup()
    }

    private fun showMorePopup() {
        closePopup()
        val p = prefs()
        val side = currentPanelSide()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = Neon.card(this@AutoClickService, Color.argb(250, 9, 13, 28), Neon.AMBER, 20f)
            elevation = dp(10).toFloat()
        }
        box.addView(TextView(this).apply {
            text = "More Tools & Quick Fixes"
            textSize = 16f
            setTextColor(Neon.AMBER)
            setTypeface(typeface, Typeface.BOLD)
        })

        fun addRow(vararg children: TextView) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            for (c in children) {
                val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                lp.marginEnd = dp(4)
                row.addView(c, lp)
            }
            box.addView(row)
        }

        box.addView(popupLabel("Menu Position"))
        val leftBtn = popupButton("◀ Dock Left", side == PanelSide.LEFT)
        val rightBtn = popupButton("Dock Right ▶", side == PanelSide.RIGHT)
        leftBtn.setOnClickListener { setPanelSide(PanelSide.LEFT) }
        rightBtn.setOnClickListener { setPanelSide(PanelSide.RIGHT) }
        addRow(leftBtn, rightBtn)

        box.addView(popupLabel("Quick Mode"))
        val modeBtn = popupButton("Mode: ${Mode.names[currentMode()]}  ⟳")
        modeBtn.setOnClickListener {
            val next = (currentMode() + 1) % Mode.names.size
            p.edit().putInt(Keys.MODE, next).apply()
            stopClicking()
            applyModeUi()
            modeBtn.text = "Mode: ${Mode.names[next]}  ⟳"
            toast("Mode: ${Mode.names[next]}")
        }
        addRow(modeBtn)

        val addBtn = popupButton("Add +: ${AddMode.names[currentAddMode()].substringBefore('—').trim()}  ⟳")
        addBtn.setOnClickListener {
            val next = (currentAddMode() + 1) % 3
            p.edit().putInt(Keys.ADD_MODE, next).apply()
            addBtn.text = "Add +: ${AddMode.names[next].substringBefore('—').trim()}  ⟳"
            toast("Add mode: ${AddMode.names[next]}")
        }
        addRow(addBtn)

        box.addView(popupLabel("Overlay"))
        val ghostBtn = popupButton("Ghost: ${if (p.getBoolean(Keys.GHOST, false)) "ON" else "OFF"}", p.getBoolean(Keys.GHOST, false))
        ghostBtn.setOnClickListener {
            val nv = !p.getBoolean(Keys.GHOST, false)
            p.edit().putBoolean(Keys.GHOST, nv).apply()
            ghostBtn.text = "Ghost: ${if (nv) "ON" else "OFF"}"
            applyClickThrough(running)
        }
        val hudBtn = popupButton("HUD: ${if (p.getBoolean(Keys.HUD, true)) "ON" else "OFF"}", p.getBoolean(Keys.HUD, true))
        hudBtn.setOnClickListener {
            val nv = !p.getBoolean(Keys.HUD, true)
            p.edit().putBoolean(Keys.HUD, nv).apply()
            hudBtn.text = "HUD: ${if (nv) "ON" else "OFF"}"
            updateHudVisibility()
            toast("Live HUD ${if (nv) "enabled" else "hidden"}")
        }
        addRow(ghostBtn, hudBtn)

        box.addView(popupLabel("Fixes"))
        val resetBtn = popupButton("⟲ Reset Panel")
        val centerBtn = popupButton("⌖ Center Target")
        resetBtn.setOnClickListener { resetPanelPosition() }
        centerBtn.setOnClickListener { centerTarget() }
        addRow(resetBtn, centerBtn)

        val clearBtn = popupButton("Clear All Targets (${points.size})")
        clearBtn.setOnClickListener {
            closePopup()
            clearPoints()
        }
        addRow(clearBtn)

        val close = popupButton("Close")
        close.setOnClickListener { closePopup() }
        box.addView(close, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) })

        val params = createPopupParams(dp(96))
        windowManager.addView(box, params)
        popupView = box
        popupParams = params
        popupKind = POPUP_MORE
    }

    private fun showAddModePicker() {
        closePopup()
        val p = prefs()
        val current = currentAddMode()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = Neon.card(this@AutoClickService, Color.argb(250, 9, 13, 28), Neon.MAGENTA, 18f)
        }
        box.addView(TextView(this).apply {
            text = "Smart “+” mode"
            textSize = 14f
            setTextColor(Neon.MAGENTA)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, dp(4))
        })
        val descriptions = arrayOf(
            "Normal — adds 3 targets, each gets 1/3 of the cycle time",
            "Plus — proportional: 200 ms (1 tap) → 600 ms (3 taps)",
            "Smart AI — parallel when CPS > 100, staggered + jitter when ≤ 100"
        )
        for (i in 0..2) {
            val b = popupButton(descriptions[i], i == current)
            b.setOnClickListener {
                p.edit().putInt(Keys.ADD_MODE, i).apply()
                closePopup()
                toast("Add-target mode: ${AddMode.names[i]}")
            }
            box.addView(b, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) })
        }
        val close = popupButton("Cancel")
        close.setOnClickListener { closePopup() }
        box.addView(close, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })
        val params = createPopupParams(dp(140))
        windowManager.addView(box, params)
        popupView = box
        popupParams = params
        popupKind = POPUP_ADD_MODE
    }

    private fun applyModeUi() {
        rebuildMarkers()
        updateHud()
    }

    // =====================================================================
    // Touch handling / dragging
    // =====================================================================

    private fun makeClickableDraggable(
        view: View,
        params: WindowManager.LayoutParams,
        onTap: () -> Unit = {},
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
                    if (!moved && (abs(dx) > slop || abs(dy) > slop)) moved = true
                    if (moved) {
                        params.x = (startX + dx).toInt()
                        params.y = (startY + dy).toInt()
                        runCatching { windowManager.updateViewLayout(v, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) onMoved() else v.performClick()
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
    }

    private fun makePanelGrip(panel: View, grip: View, params: WindowManager.LayoutParams) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        val slop = dp(7)
        grip.setOnTouchListener { v, event ->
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
                    if (!moved && (abs(dx) > slop || abs(dy) > slop)) moved = true
                    if (moved) {
                        val dm = resources.displayMetrics
                        val edge = dp(2)
                        val w = when {
                            panel.width > 0 -> panel.width
                            params.width > 0 -> params.width
                            else -> panel.measuredWidth
                        }
                        val h = if (panel.height > 0) panel.height else panel.measuredHeight
                        params.x = (startX + dx).toInt().coerceIn(edge, max(edge, dm.widthPixels - w - edge))
                        params.y = (startY + dy).toInt().coerceIn(edge, max(edge, dm.heightPixels - h - edge))
                        runCatching { windowManager.updateViewLayout(panel, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        panel.post { snapPanelAfterDrag(panel, params) }
                    } else {
                        v.performClick()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (moved) panel.post { snapPanelAfterDrag(panel, params) }
                    true
                }
                else -> false
            }
        }
    }

    private fun snapPanelAfterDrag(panel: View, params: WindowManager.LayoutParams) {
        val dm = resources.displayMetrics
        val edge = panelEdge()
        val w = when {
            panel.width > 0 -> panel.width
            params.width > 0 -> params.width
            else -> panel.measuredWidth
        }
        val h = if (panel.height > 0) panel.height else panel.measuredHeight
        val side = if (params.x + w / 2 < dm.widthPixels / 2) PanelSide.LEFT else PanelSide.RIGHT
        val y = params.y.coerceIn(edge, max(edge, dm.heightPixels - h - edge))
        closePopup()
        savePanelPosition(side, y)
        rebuildControlPanel()
    }

    private fun setViewTouchable(view: View, params: WindowManager.LayoutParams, touchable: Boolean) {
        if (touchable) {
            params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        } else {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    private fun applyClickThrough(clickThrough: Boolean) {
        val touchable = !clickThrough
        val ghost = prefs().getBoolean(Keys.GHOST, false)
        val hide = running && ghost
        targetView?.let { view ->
            targetParams?.let { params -> setViewTouchable(view, params, touchable) }
            view.alpha = when {
                hide -> 0f
                running -> 0.35f
                else -> 1f
            }
        }
        markers.forEach { holder ->
            setViewTouchable(holder.view, holder.params, touchable)
            holder.view.alpha = when {
                hide -> 0f
                running -> 0.35f
                else -> 1f
            }
        }
    }

    // =====================================================================
    // Recorder overlays (draw path + macro)
    // =====================================================================

    fun startRecorder(type: Int) {
        if (recorderView != null) {
            toast("A recorder is already open")
            return
        }
        stopClicking()
        closePopup()
        recorderType = type
        val container = FrameLayout(this)
        val capture: View
        if (type == RECORDER_DRAW) {
            val v = DrawCaptureView(this)
            capture = v
            container.addView(v, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        } else {
            val v = MacroCaptureView(this)
            capture = v
            container.addView(v, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        }
        val hint = TextView(this).apply {
            text = if (type == RECORDER_DRAW) "Draw your path freely. Add strokes if needed, then tap DONE."
            else "Record taps and swipes with real pauses. Tap DONE when finished."
            textSize = 13f
            setTextColor(Neon.TEXT)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = Neon.card(this@AutoClickService, Color.argb(230, 8, 12, 24), Neon.STROKE, 14f)
        }
        container.addView(hint, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START
        ).apply { setMargins(dp(12), dp(52), dp(12), 0) })

        val done = TextView(this).apply {
            text = "DONE"
            textSize = 15f
            setTextColor(Color.rgb(4, 16, 24))
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = Neon.pill(this@AutoClickService, Neon.CYAN, Neon.GREEN, 16f)
        }
        done.setOnClickListener {
            val p = prefs()
            if (type == RECORDER_DRAW) {
                val dv = capture as? DrawCaptureView
                val pts = dv?.allPoints() ?: emptyList()
                if (pts.size < 2) {
                    toast("Draw at least a short stroke first")
                    return@setOnClickListener
                }
                p.edit().putString(Keys.DRAW_PATH, ConfigUtil.serializePoints(pts)).apply()
                drawPoints = pts
                toast("Draw path saved (${pts.size} points)")
            } else {
                val mv = capture as? MacroCaptureView
                val strokes = mv?.strokes ?: emptyList()
                if (strokes.isEmpty()) {
                    toast("Record at least one tap before DONE")
                    return@setOnClickListener
                }
                p.edit().putString(Keys.MACRO, MacroUtil.serialize(strokes)).apply()
                macroStrokes = strokes
                toast("Macro saved (${strokes.size} strokes)")
            }
            removeRecorder()
        }
        container.addView(done, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ).apply { setMargins(0, dp(44), dp(12), 0) })

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            0, 0,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        windowManager.addView(container, params)
        recorderView = container
        recorderParams = params
    }

    private fun removeRecorder() {
        val v = recorderView ?: return
        runCatching { windowManager.removeView(v) }
        recorderView = null
        recorderParams = null
        recorderType = -1
    }

    // =====================================================================
    // Volume shortcuts
    // =====================================================================

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!prefs().getBoolean(Keys.VOLUME_SHORTCUT, true)) return super.onKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    toggleRunning()
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    if (running) {
                        stopClicking()
                        toast("Stopped (Volume −)")
                        return true
                    }
                }
            }
        }
        return super.onKeyEvent(event)
    }

    // =====================================================================
    // Click engine
    // =====================================================================

    private fun jitteredInterval(base: Long): Long {
        val jitter = currentJitter()
        if (jitter <= 0) return base
        val factor = 1.0 + (Random.nextDouble() * 2.0 - 1.0) * (jitter / 100.0)
        return (base * factor).roundToLong().coerceAtLeast(1L)
    }

    private fun toggleRunning() {
        if (running) stopClicking() else startClicking()
    }

    private fun startClicking() {
        if (running) return
        val p = prefs()
        val mode = currentMode()
        if (mode == Mode.MACRO) {
            macroStrokes = MacroUtil.parse(p.getString(Keys.MACRO, ""))
            macroIndex = 0
            if (macroStrokes.isEmpty()) {
                toast("No macro recorded — use Record live macro first")
                return
            }
        }
        if (mode == Mode.DRAW) {
            drawPoints = ConfigUtil.parsePoints(p.getString(Keys.DRAW_PATH, ""))
            if (drawPoints.size < 2) {
                toast("No draw path recorded — use Record freehand draw path first")
                return
            }
        }
        if (p.getBoolean(Keys.TRIGGER_ENABLED, false) && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            toast("Pixel trigger needs Android 11+ — clicking normally")
        }
        running = true
        cyclesDone = 0
        totalClicks = 0L
        clickTimes.clear()
        pointIndex = 0
        burstBudget = 0.0
        sessionStart = SystemClock.uptimeMillis()
        macroIndex = 0
        pixelBaseline = null
        pixelTriggered = false
        pixelWarned = false
        pixelSampleInFlight = false
        shapePoints = if (mode == Mode.SHAPE) {
            val c = cursorCenter()
            buildShapePoints(p.getInt(Keys.SHAPE, 0), c.x, c.y, p.getInt(Keys.SHAPE_SIZE, 200))
        } else emptyList()
        applyClickThrough(true)
        updateControlLook()
        updateHud()
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacks(pixelSampler)
        val firstDelay = if (mode == Mode.MACRO && macroStrokes.isNotEmpty()) macroStrokes[0].delayMs else 0L
        handler.postDelayed(tickRunnable, firstDelay.coerceAtLeast(0L))
        if (p.getBoolean(Keys.TRIGGER_ENABLED, false) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            handler.post(pixelSampler)
        }
    }

    private fun stopClicking() {
        if (!running) return
        running = false
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacks(pixelSampler)
        burstBudget = 0.0
        applyClickThrough(false)
        updateControlLook()
        updateHud()
    }

    private fun autoStopReached(now: Long): Boolean {
        val maxCycles = currentMaxCycles()
        if (maxCycles > 0 && cyclesDone >= maxCycles) {
            toast("Auto-stop: $maxCycles cycles completed")
            return true
        }
        val maxSeconds = prefs().getInt(Keys.MAX_SECONDS, 0).coerceAtLeast(0)
        if (maxSeconds > 0 && now - sessionStart >= maxSeconds * 1000L) {
            toast("Auto-stop: timer finished")
            return true
        }
        if (prefs().getBoolean(Keys.LOW_BATTERY, true) && batteryLevel in 0..14) {
            toast("Auto-stop: battery below 15%")
            return true
        }
        return false
    }

    private fun isTapLike(mode: Int): Boolean =
        mode == Mode.SINGLE_TAP || mode == Mode.MULTI_POINT || mode == Mode.BURST

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            val now = SystemClock.uptimeMillis()
            if (autoStopReached(now)) {
                stopClicking()
                return
            }
            val mode = currentMode()
            val cps = currentCps()
            if (pixelGateBlocks()) {
                handler.postDelayed(this, 45L)
                return
            }
            if (isTapLike(mode) && cps > 1000) {
                burstBudget += cps / 1000.0
                var n = floor(burstBudget).toInt()
                if (n > 12) n = 12
                burstBudget -= n.toDouble()
                if (n < 1) n = 1
                var i = 0
                while (i < n && running) {
                    performTapLike(mode, highSpeed = true)
                    cyclesDone++
                    i++
                    if (currentMaxCycles() > 0 && cyclesDone >= currentMaxCycles()) break
                }
                if (autoStopReached(SystemClock.uptimeMillis())) {
                    stopClicking()
                    return
                }
                handler.postDelayed(this, 1L)
            } else {
                val interval = jitteredInterval(currentIntervalMs())
                val delay = performMainAction(mode, interval)
                if (autoStopReached(SystemClock.uptimeMillis())) {
                    stopClicking()
                    return
                }
                handler.postDelayed(this, delay.coerceAtLeast(1L))
            }
        }
    }

    private fun performMainAction(mode: Int, interval: Long): Long {
        cyclesDone++
        val delay = when (mode) {
            Mode.SINGLE_TAP, Mode.MULTI_POINT, Mode.BURST -> {
                performTapLike(mode, highSpeed = false)
                interval
            }
            Mode.SWIPE -> {
                dispatchSwipeGesture()
                max(interval, prefs().getLong(Keys.SWIPE_MS, 300L).coerceIn(50L, 5000L) + 40L)
            }
            Mode.DRAW -> {
                val d = dispatchDrawPath()
                max(interval, d + 30L)
            }
            Mode.HOLD -> {
                val d = prefs().getInt(Keys.HOLD_MS, 800).coerceIn(20, 10000).toLong()
                dispatchHoldGesture(d)
                max(interval, d + 30L)
            }
            Mode.PINCH -> {
                dispatchPinch()
                max(interval, PINCH_GESTURE_MS + 40L)
            }
            Mode.AUTO_SCROLL -> {
                dispatchScrollGesture()
                max(interval, SCROLL_GESTURE_MS + 30L)
            }
            Mode.SHAPE -> {
                val d = dispatchShape()
                max(interval, d + 30L)
            }
            Mode.MACRO -> dispatchMacroStep()
            else -> {
                performTapLike(Mode.SINGLE_TAP, highSpeed = false)
                interval
            }
        }
        return maybeMicroPause(delay)
    }

    private fun maybeMicroPause(delay: Long): Long {
        if (!currentMicroPause()) return delay
        if (currentCps() > 1000) return delay
        if (Random.nextInt(100) < 4) {
            return delay + Random.nextLong(60L, 240L)
        }
        return delay
    }

    private fun recordClicks(n: Int) {
        totalClicks += n
        val now = SystemClock.uptimeMillis()
        repeat(n) {
            clickTimes.addLast(now)
            if (clickTimes.size > 3000) clickTimes.removeFirst()
        }
    }

    private fun jitterPoint(base: Pt): Pt {
        val radius = currentTouchRadius()
        if (radius <= 0) return base
        val dm = resources.displayMetrics
        val angle = Random.nextDouble() * Math.PI * 2.0
        val dist = sqrt(Random.nextDouble()) * radius
        val x = (base.x + cos(angle) * dist).roundToInt().coerceIn(1, dm.widthPixels - 2)
        val y = (base.y + sin(angle) * dist).roundToInt().coerceIn(1, dm.heightPixels - 2)
        return Pt(x, y)
    }

    private fun tapDuration(highSpeed: Boolean): Long {
        if (highSpeed || currentCps() > 1000) return 1L
        val base = TAP_GESTURE_MS
        val j = currentDurationJitter()
        if (j <= 0) return base
        val factor = 1.0 + (Random.nextDouble() * 2.0 - 1.0) * (j / 100.0)
        return (base * factor).roundToLong().coerceIn(1L, 500L)
    }

    private fun dispatchTapAt(pt: Pt, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(pt.x.toFloat(), pt.y.toFloat()) }
        val dur = durationMs.coerceAtLeast(1L)
        val stroke = GestureDescription.StrokeDescription(path, 0L, dur)
        return runCatching {
            dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        }.getOrDefault(false)
    }

    private fun dispatchParallelTaps(targets: List<Pt>) {
        if (targets.isEmpty()) return
        val builder = GestureDescription.Builder()
        val dur = tapDuration(false)
        val limit = min(targets.size, 10)
        for (i in 0 until limit) {
            val p = targets[i]
            val path = Path().apply { moveTo(p.x.toFloat(), p.y.toFloat()) }
            builder.addStroke(GestureDescription.StrokeDescription(path, 0L, dur))
        }
        runCatching {
            dispatchGesture(builder.build(), null, null)
        }
    }

    private fun performTapLike(mode: Int, highSpeed: Boolean) {
        val cps = currentCps()
        if (mode == Mode.MULTI_POINT && currentAddMode() == AddMode.SMART && cps > 100 && points.isNotEmpty()) {
            val targets = points.take(10).map { jitterPoint(it) }
            dispatchParallelTaps(targets)
            recordClicks(targets.size)
            return
        }
        when (mode) {
            Mode.SINGLE_TAP -> {
                val t = jitterPoint(cursorCenter())
                dispatchTapAt(t, tapDuration(highSpeed))
                recordClicks(1)
            }
            Mode.MULTI_POINT -> {
                val base = if (points.isNotEmpty()) points[pointIndex % points.size] else cursorCenter()
                if (points.isNotEmpty()) pointIndex = (pointIndex + 1) % points.size
                val t = jitterPoint(base)
                dispatchTapAt(t, tapDuration(highSpeed))
                recordClicks(1)
            }
            Mode.BURST -> {
                if (highSpeed) {
                    val t = jitterPoint(cursorCenter())
                    dispatchTapAt(t, 1L)
                    recordClicks(1)
                } else {
                    val base = if (points.isNotEmpty()) points[pointIndex % points.size] else cursorCenter()
                    if (points.isNotEmpty()) pointIndex = (pointIndex + 1) % points.size
                    val count = prefs().getInt(Keys.BURST_COUNT, 2).coerceIn(2, 3)
                    val dur = tapDuration(false)
                    for (i in 0 until count) {
                        val t = jitterPoint(base)
                        if (i == 0) {
                            dispatchTapAt(t, dur)
                        } else {
                            handler.postDelayed({
                                if (running) {
                                    dispatchTapAt(t, dur)
                                    recordClicks(1)
                                }
                            }, i * 22L)
                        }
                    }
                    recordClicks(1)
                }
            }
        }
    }

    private fun dispatchHoldGesture(durMs: Long) {
        val t = jitterPoint(cursorCenter())
        val path = Path().apply { moveTo(t.x.toFloat(), t.y.toFloat()) }
        val dur = durMs.coerceIn(20L, 10000L)
        val stroke = GestureDescription.StrokeDescription(path, 0L, dur)
        runCatching {
            dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        }
        recordClicks(1)
    }

    private fun swipeEndpoints(c: Pt, dir: Int): Pair<Pt, Pt> {
        val dm = resources.displayMetrics
        val w = dm.widthPixels
        val h = dm.heightPixels
        val dist = dp(SCROLL_DISTANCE_DP)
        val cx = c.x.coerceIn(4, w - 4)
        val cy = c.y.coerceIn(4, h - 4)
        return when (dir) {
            0 -> {
                val lo = (cy - dist / 2).coerceIn(4, h - 4)
                val hi = (cy + dist / 2).coerceIn(4, h - 4)
                Pair(Pt(cx, hi), Pt(cx, lo))
            }
            1 -> {
                val lo = (cy - dist / 2).coerceIn(4, h - 4)
                val hi = (cy + dist / 2).coerceIn(4, h - 4)
                Pair(Pt(cx, lo), Pt(cx, hi))
            }
            2 -> {
                val lo = (cx - dist / 2).coerceIn(4, w - 4)
                val hi = (cx + dist / 2).coerceIn(4, w - 4)
                Pair(Pt(hi, cy), Pt(lo, cy))
            }
            else -> {
                val lo = (cx - dist / 2).coerceIn(4, w - 4)
                val hi = (cx + dist / 2).coerceIn(4, w - 4)
                Pair(Pt(lo, cy), Pt(hi, cy))
            }
        }
    }

    private fun dispatchSwipeGesture() {
        val c = cursorCenter()
        val dir = prefs().getInt(Keys.SCROLL_DIR, 0).coerceIn(0, 3)
        val (start, end) = swipeEndpoints(c, dir)
        val path = Path().apply { moveTo(start.x.toFloat(), start.y.toFloat()) }
        if (prefs().getBoolean(Keys.SWIPE_CURVED, false)) {
            val dx = (end.x - start.x).toDouble()
            val dy = (end.y - start.y).toDouble()
            val len = max(1.0, sqrt(dx * dx + dy * dy))
            val mx = (start.x + end.x) / 2.0
            val my = (start.y + end.y) / 2.0
            val sign = if (Random.nextBoolean()) 1.0 else -1.0
            val bend = len * 0.18 * sign
            val cx = mx + (-dy / len) * bend
            val cy = my + (dx / len) * bend
            path.quadTo(cx.toFloat(), cy.toFloat(), end.x.toFloat(), end.y.toFloat())
        } else {
            path.lineTo(end.x.toFloat(), end.y.toFloat())
        }
        val dur = prefs().getLong(Keys.SWIPE_MS, 300L).coerceIn(50L, 5000L)
        val stroke = GestureDescription.StrokeDescription(path, 0L, dur)
        runCatching {
            dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        }
        recordClicks(1)
    }

    private fun dispatchScrollGesture() {
        val c = cursorCenter()
        val dir = prefs().getInt(Keys.SCROLL_DIR, 0).coerceIn(0, 3)
        val (start, end) = swipeEndpoints(c, dir)
        val path = Path().apply {
            moveTo(start.x.toFloat(), start.y.toFloat())
            lineTo(end.x.toFloat(), end.y.toFloat())
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, SCROLL_GESTURE_MS)
        runCatching {
            dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        }
        recordClicks(1)
    }

    private fun dispatchPinch() {
        val dm = resources.displayMetrics
        val c = cursorCenter()
        val cx = c.x.coerceIn(dp(30), max(dp(31), dm.widthPixels - dp(30)))
        val cy = c.y.coerceIn(8, dm.heightPixels - 8)
        val maxSpread = min(cx - 8, dm.widthPixels - cx - 8).coerceAtLeast(dp(40))
        val endD = min(dp(200), maxSpread)
        val startD = min(dp(50), max(20, (maxSpread * 0.3).toInt()))
        val zoomIn = prefs().getBoolean(Keys.PINCH_IN, true)
        val d1 = if (zoomIn) startD else endD
        val d2 = if (zoomIn) endD else startD
        val leftPath = Path().apply {
            moveTo((cx - d1).toFloat(), cy.toFloat())
            lineTo((cx - d2).toFloat(), cy.toFloat())
        }
        val rightPath = Path().apply {
            moveTo((cx + d1).toFloat(), cy.toFloat())
            lineTo((cx + d2).toFloat(), cy.toFloat())
        }
        val builder = GestureDescription.Builder()
        builder.addStroke(GestureDescription.StrokeDescription(leftPath, 0L, PINCH_GESTURE_MS))
        builder.addStroke(GestureDescription.StrokeDescription(rightPath, 0L, PINCH_GESTURE_MS))
        runCatching { dispatchGesture(builder.build(), null, null) }
        recordClicks(1)
    }

    private fun clampPt(x: Int, y: Int): Pt {
        val dm = resources.displayMetrics
        return Pt(x.coerceIn(2, dm.widthPixels - 2), y.coerceIn(2, dm.heightPixels - 2))
    }

    private fun buildShapePoints(shape: Int, cx: Int, cy: Int, radius: Int): List<Pt> {
        val out = ArrayList<Pt>()
        val r = radius.toDouble().coerceAtLeast(10.0)
        when (shape) {
            ShapeMode.CIRCLE -> {
                val steps = 48
                for (i in 0..steps) {
                    val a = i * 2.0 * Math.PI / steps
                    out.add(clampPt((cx + r * cos(a)).roundToInt(), (cy + r * sin(a)).roundToInt()))
                }
            }
            ShapeMode.SQUARE -> {
                out.add(clampPt(cx - radius, cy - radius))
                out.add(clampPt(cx + radius, cy - radius))
                out.add(clampPt(cx + radius, cy + radius))
                out.add(clampPt(cx - radius, cy + radius))
                out.add(clampPt(cx - radius, cy - radius))
            }
            ShapeMode.TRIANGLE -> {
                for (i in 0 until 3) {
                    val a = Math.toRadians(-90.0 + i * 120.0)
                    out.add(clampPt((cx + r * cos(a)).roundToInt(), (cy + r * sin(a)).roundToInt()))
                }
                out.add(out[0])
            }
            ShapeMode.STAR -> {
                for (i in 0 until 10) {
                    val a = Math.toRadians(-90.0 + i * 36.0)
                    val rr = if (i % 2 == 0) r else r * 0.45
                    out.add(clampPt((cx + rr * cos(a)).roundToInt(), (cy + rr * sin(a)).roundToInt()))
                }
                out.add(out[0])
            }
            ShapeMode.ZIGZAG -> {
                val steps = 8
                for (i in 0..steps) {
                    val x = cx - radius + (2.0 * radius * i / steps).roundToInt()
                    val y = cy + if (i % 2 == 0) -(r * 0.55).roundToInt() else (r * 0.55).roundToInt()
                    out.add(clampPt(x, y))
                }
            }
            ShapeMode.SPIRAL -> {
                val steps = 90
                for (i in 0..steps) {
                    val t = i.toDouble() / steps
                    val a = t * Math.PI * 2.0 * 4.5
                    val rr = r * t
                    out.add(clampPt((cx + rr * cos(a)).roundToInt(), (cy + rr * sin(a)).roundToInt()))
                }
            }
            ShapeMode.RANDOM_AREA -> {
                val n = 12
                for (i in 0 until n) {
                    val x = cx + Random.nextInt(-radius, radius + 1)
                    val y = cy + Random.nextInt(-radius, radius + 1)
                    out.add(clampPt(x, y))
                }
                if (out.isNotEmpty()) out.add(out[0])
            }
            else -> {
                val steps = 48
                for (i in 0..steps) {
                    val a = i * 2.0 * Math.PI / steps
                    out.add(clampPt((cx + r * cos(a)).roundToInt(), (cy + r * sin(a)).roundToInt()))
                }
            }
        }
        return out
    }

    private fun dispatchShape(): Long {
        if (shapePoints.size < 2) {
            val c = cursorCenter()
            shapePoints = buildShapePoints(
                prefs().getInt(Keys.SHAPE, 0), c.x, c.y, prefs().getInt(Keys.SHAPE_SIZE, 200)
            )
        }
        if (shapePoints.size < 2) return 100L
        val path = Path()
        path.moveTo(shapePoints[0].x.toFloat(), shapePoints[0].y.toFloat())
        for (i in 1 until shapePoints.size) {
            path.lineTo(shapePoints[i].x.toFloat(), shapePoints[i].y.toFloat())
        }
        val dur = (shapePoints.size * 12L).coerceIn(160L, 3000L)
        val stroke = GestureDescription.StrokeDescription(path, 0L, dur)
        runCatching {
            dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        }
        recordClicks(1)
        if (prefs().getInt(Keys.SHAPE, 0) == ShapeMode.RANDOM_AREA) {
            val c = cursorCenter()
            shapePoints = buildShapePoints(ShapeMode.RANDOM_AREA, c.x, c.y, prefs().getInt(Keys.SHAPE_SIZE, 200))
        }
        return dur
    }

    private fun dispatchDrawPath(): Long {
        if (drawPoints.size < 2) {
            val t = jitterPoint(cursorCenter())
            dispatchTapAt(t, tapDuration(false))
            recordClicks(1)
            return TAP_GESTURE_MS + 15L
        }
        val path = Path()
        path.moveTo(drawPoints[0].x.toFloat(), drawPoints[0].y.toFloat())
        for (i in 1 until drawPoints.size) {
            path.lineTo(drawPoints[i].x.toFloat(), drawPoints[i].y.toFloat())
        }
        val dur = (drawPoints.size * 6L).coerceIn(150L, 3000L)
        val stroke = GestureDescription.StrokeDescription(path, 0L, dur)
        runCatching {
            dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        }
        recordClicks(1)
        return dur
    }

    private fun dispatchMacroStep(): Long {
        if (macroStrokes.isEmpty()) {
            val t = jitterPoint(cursorCenter())
            dispatchTapAt(t, tapDuration(false))
            recordClicks(1)
            return 60L
        }
        val idx = macroIndex % macroStrokes.size
        val s = macroStrokes[idx]
        val pts = s.points
        if (pts.isEmpty()) {
            macroIndex = (idx + 1) % macroStrokes.size
            return 20L
        }
        val path = Path()
        path.moveTo(pts[0].x.toFloat(), pts[0].y.toFloat())
        if (pts.size > 1) {
            for (i in 1 until pts.size) {
                path.lineTo(pts[i].x.toFloat(), pts[i].y.toFloat())
            }
        }
        val gestureDur = if (pts.size == 1) s.durationMs.coerceIn(20L, 400L)
        else s.durationMs.coerceIn(20L, 30000L)
        val stroke = GestureDescription.StrokeDescription(path, 0L, gestureDur)
        runCatching {
            dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        }
        recordClicks(1)
        macroIndex = (idx + 1) % macroStrokes.size
        val next = macroStrokes[macroIndex]
        return gestureDur + next.delayMs.coerceAtLeast(0L)
    }

    // =====================================================================
    // Pixel color trigger
    // =====================================================================

    private fun pixelGateBlocks(): Boolean {
        if (!currentTriggerEnabled()) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        return !pixelTriggered
    }

    private fun handlePixelColor(color: Int) {
        val base = pixelBaseline
        if (base == null) {
            pixelBaseline = color
            pixelTriggered = false
            return
        }
        val dr = abs(Color.red(color) - Color.red(base))
        val dg = abs(Color.green(color) - Color.green(base))
        val db = abs(Color.blue(color) - Color.blue(base))
        val tolerance = prefs().getInt(Keys.TRIGGER_TOL, 24).coerceIn(0, 100)
        pixelTriggered = maxOf(dr, dg, db) > tolerance
    }

    private val pixelSampler: Runnable = object : Runnable {
        override fun run() {
            if (!running || !currentTriggerEnabled()) return
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                pixelTriggered = true
                return
            }
            if (pixelSampleInFlight) {
                handler.postDelayed(this, 100L)
                return
            }
            pixelSampleInFlight = true
            try {
                takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                        try {
                            val wrapped = Bitmap.wrapHardwareBuffer(screenshot.hardwareBuffer, screenshot.colorSpace)
                            val soft = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                            if (soft != null) {
                                val c = cursorCenter()
                                val sx = c.x.coerceIn(0, soft.width - 1)
                                val sy = c.y.coerceIn(0, soft.height - 1)
                                val color = soft.getPixel(sx, sy)
                                soft.recycle()
                                handlePixelColor(color)
                            } else {
                                pixelTriggered = true
                            }
                        } catch (_: Exception) {
                            pixelTriggered = true
                        } finally {
                            runCatching { screenshot.hardwareBuffer.close() }
                            pixelSampleInFlight = false
                            if (running) handler.postDelayed(pixelSampler, 110L)
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        pixelSampleInFlight = false
                        pixelTriggered = true
                        if (!pixelWarned) {
                            pixelWarned = true
                            toast("Pixel trigger unavailable — clicking normally")
                        }
                        if (running) handler.postDelayed(pixelSampler, 500L)
                    }
                })
            } catch (_: Exception) {
                pixelSampleInFlight = false
                pixelTriggered = true
            }
        }
    }
}
