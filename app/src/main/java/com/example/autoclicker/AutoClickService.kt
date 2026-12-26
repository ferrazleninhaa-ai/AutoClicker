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

    private fun makeRoundButton(label: String, top: Int, bottom: Int, scale: Float): TextView {
        val size = dp((44f * scale).roundToInt()).coerceAtLeast(dp(30))
        return TextView(this).apply {
            text = label
            textSize = (20f * scale).coerceIn(13f, 28f)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            width = size
            height = size
            elevation = dp(3).toFloat()
            background = Neon.oval(this@AutoClickService, top, bottom)
        }
    }

    private fun rebuildControlPanel() {
        controlPanel?.let { runCatching { windowManager.removeView(it) } }
        val oldX = controlParams?.x ?: dp(24)
        val oldY = controlParams?.y ?: dp(140)
        val orient = prefs().getInt(Keys.ORIENT, OverlayOrient.HORIZONTAL).coerceIn(0, 2)
        val scale = currentScale()
        val pad = dp((5f * scale).roundToInt()).coerceAtLeast(dp(2))

        val panel = LinearLayout(this).apply {
            orientation = if (orient == OverlayOrient.VERTICAL) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad)
            background = Neon.card(this@AutoClickService, Color.argb(238, 12, 18, 34), Color.argb(170, 0, 229, 255), 22f)
            elevation = dp(8).toFloat()
            clipChildren = false
            clipToPadding = false
        }

        val handle = TextView(this).apply {
            text = if (orient == OverlayOrient.VERTICAL) "⋯" else "⋮⋮"
            textSize = (16f * scale).coerceIn(11f, 22f)
            setTextColor(Neon.MUTED)
            gravity = Gravity.CENTER
            width = if (orient == OverlayOrient.VERTICAL) dp((70f * scale).roundToInt()) else dp((26f * scale).roundToInt())
            height = if (orient == OverlayOrient.VERTICAL) dp((22f * scale).roundToInt()) else dp((44f * scale).roundToInt())
        }

        val play = makeRoundButton("▶", Neon.GREEN, Color.rgb(0, 110, 74), scale)
        play.setOnClickListener { v ->
            runCatching { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
            toggleRunning()
        }
        val add = makeRoundButton("＋", Neon.CYAN, Color.rgb(0, 110, 170), scale)
        add.setOnClickListener { v ->
            runCatching { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
            addSmartTargets()
        }
        add.setOnLongClickListener {
            showAddModePicker()
            true
        }
        val remove = makeRoundButton("－", Neon.MAGENTA, Color.rgb(120, 20, 110), scale)
        remove.setOnClickListener { v ->
            runCatching { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
            removeLastPoint()
        }
        remove.setOnLongClickListener {
            clearPoints()
            true
        }
        val settings = makeRoundButton("⚙", Color.rgb(70, 90, 140), Color.rgb(24, 34, 64), scale)
        settings.setOnClickListener { toggleSettingsPopup() }

        val margin = dp((3f * scale).roundToInt()).coerceAtLeast(dp(1))
        fun addChild(v: View, w: Int, h: Int) {
            val lp = LinearLayout.LayoutParams(w, h)
            if (orient == OverlayOrient.VERTICAL) lp.topMargin = margin else lp.marginStart = margin
            panel.addView(v, lp)
        }
        addChild(handle, handle.layoutParams?.width ?: handle.width, handle.layoutParams?.height ?: handle.height)
        addChild(play, play.width, play.height)
        addChild(add, add.width, add.height)
        addChild(remove, remove.width, remove.height)
        addChild(settings, settings.width, settings.height)

        if (orient == OverlayOrient.DIAGONAL) {
            val extra = dp((10f * scale).roundToInt()).coerceAtLeast(dp(4))
            panel.setPadding(pad, pad, pad + extra * 5, pad + extra * 5)
            val children = ArrayList<View>()
            for (i in 0 until panel.childCount) children.add(panel.getChildAt(i))
            children.forEachIndexed { i, v ->
                v.translationX = (i * extra).toFloat()
                v.translationY = (i * extra).toFloat()
            }
        }

        val dm = resources.displayMetrics
        val params = overlayParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            oldX.coerceIn(-dp(20), max(0, dm.widthPixels - dp(70))),
  
