package com.example.autoclicker

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
import kotlin.math.roundToLong
import kotlin.math.roundToInt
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
        const val POPUP_ADD_TARGET = 4
        const val POPUP_TARGET_EDIT = 5
        const val POPUP_REOPEN = 6
        const val POPUP_VERIFY = 7

        const val ACTION_REOPEN = "com.example.autoclicker.ACTION_REOPEN_UI"
        const val RESTORE_CHANNEL_ID = "autoclicker_restore_ui"
        const val RESTORE_NOTIFICATION_ID = 4201

        const val TIKTOK_URL = "https://www.tiktok.com/@eduardoferraz903"
        const val ANDROIDCODE_URL = "https://github.com/androidcode-app/androidcode"
        const val GITHUB_URL = "https://github.com/ferrazleninhaa-ai/AutoClicker"
    }

    private lateinit var windowManager: WindowManager

    private var targetView: View? = null
    private var targetParams: WindowManager.LayoutParams? = null
    private var targetSize = 0
    private var markerSize = 0

    private data class MarkerHolder(val view: View, val params: WindowManager.LayoutParams)
    private val markers = mutableListOf<MarkerHolder>()
    private val targets = mutableListOf<ClickTarget>()
    private val targetNextDueNs = DoubleArray(TargetStore.MAX_TARGETS)
    private var targetDueValid = false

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

    // Nanosecond scheduler state
    private var nextDeadlineNs = 0.0
    private var lastBatchNs = 0L
    private var batchCarry = 0.0
    private var gestureBusyUntilNs = 0L

    // Rotation tracking
    private var lastWidth = 0
    private var lastHeight = 0

    // Closed UI / reopen affordance
    private var uiClosed = false
    private var bubbleView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var sensorManager: SensorManager? = null
    private var shakeListener: SensorEventListener? = null
    private var lastShakeAt = 0L
    private var lastAccel = 0f
    private var restoreNotificationShown = false
    private var verifyAction: (() -> Unit)? = null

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
        AppConfig.migrateUnits(prefs())
        val cfg = AppConfig.from(prefs())
        targets.clear()
        targets.addAll(TargetStore.load(prefs(), cfg.cps))
        drawPoints = ConfigUtil.parsePoints(prefs().getString(Keys.DRAW_PATH, ""))
        macroStrokes = MacroUtil.parse(prefs().getString(Keys.MACRO, ""))
        computeSizes()
        val dm = resources.displayMetrics
        lastWidth = dm.widthPixels
        lastHeight = dm.heightPixels
        addTargetOverlay()
        rebuildMarkers()
        rebuildControlPanel()
        addHudOverlay()
        applyOverlayAlpha()
        uiClosed = prefs().getBoolean(Keys.UI_CLOSED, false)
        if (uiClosed) {
            hideMainUiForClosed()
            applyClickThrough(false)
            showRestoreAffordance(true)
        } else {
            applyClickThrough(false)
            updateHudVisibility()
        }
        updateControlLook()
        updateHud()
        runCatching { registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }
        handler.post(hudUpdater)
        LogTail.add("Service connected · targets=${targets.size} · closed=$uiClosed")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {
        stopClicking()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::windowManager.isInitialized) return
        handleConfigurationChanged()
    }

    private fun handleConfigurationChanged() {
        val dm = resources.displayMetrics
        val newW = dm.widthPixels
        val newH = dm.heightPixels
        if (newW == lastWidth && newH == lastHeight) return
        val oldW = if (lastWidth > 0) lastWidth else newW
        val oldH = if (lastHeight > 0) lastHeight else newH
        LogTail.add("Configuration change ${oldW}x$oldH -> ${newW}x$newH")
        if (recorderView != null) {
            removeRecorder()
            toast("Recorder closed after rotation")
        }
        stopClicking()
        closePopup()
        verifyAction = null
        scaleOverlayPositions(oldW, oldH, newW, newH)
        removeAllOverlayViews()
        computeSizes()
        addTargetOverlay()
        rebuildMarkers()
        rebuildControlPanel()
        addHudOverlay()
        applyOverlayAlpha()
        lastWidth = newW
        lastHeight = newH
        if (uiClosed) {
            hideMainUiForClosed()
            applyClickThrough(false)
            showRestoreAffordance(true)
        } else {
            applyClickThrough(false)
            updateHudVisibility()
        }
        updateControlLook()
        updateHud()
    }

    private fun scaleOverlayPositions(oldW: Int, oldH: Int, newW: Int, newH: Int) {
        fun sx(v: Int): Int = if (oldW <= 0) v else (v.toDouble() * newW / oldW).roundToInt()
        fun sy(v: Int): Int = if (oldH <= 0) v else (v.toDouble() * newH / oldH).roundToInt()
        val p = prefs()
        val half = max(targetSize / 2, 1)
        val tx = sx(p.getInt(Keys.TARGET_X, oldW / 2)).coerceIn(half, max(half, newW - half))
        val ty = sy(p.getInt(Keys.TARGET_Y, oldH / 2)).coerceIn(half, max(half, newH - half))
        p.edit()
            .putInt(Keys.TARGET_X, tx)
            .putInt(Keys.TARGET_Y, ty)
            .putInt(Keys.PANEL_Y, sy(p.getInt(Keys.PANEL_Y, defaultPanelY())))
            .apply()
        if (targets.isNotEmpty()) {
            for (i in targets.indices) {
                val t = targets[i]
                targets[i] = t.copy(
                    x = sx(t.x).coerceIn(4, max(4, newW - 4)),
                    y = sy(t.y).coerceIn(4, max(4, newH - 4))
                )
            }
            TargetStore.save(p, targets)
        }
    }

    override fun onDestroy() {
        stopClicking()
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacks(pixelSampler)
        handler.removeCallbacks(hudUpdater)
        runCatching { unregisterReceiver(batteryReceiver) }
        removeRecorder()
        closePopup()
        clearRestoreAffordance()
        if (::windowManager.isInitialized) removeAllOverlayViews()
        verifyAction = null
        instance = null
        super.onDestroy()
    }

    private fun removeAllOverlayViews() {
        if (!::windowManager.isInitialized) return
        targetView?.let { runCatching { windowManager.removeView(it) } }
        targetView = null
        targetParams = null
        markers.forEach { holder -> runCatching { windowManager.removeView(holder.view) } }
        markers.clear()
        controlPanel?.let { runCatching { windowManager.removeView(it) } }
        controlPanel = null
        controlParams = null
        playButton = null
        addButton = null
        removeButton = null
        settingsButton = null
        hudView?.let { runCatching { windowManager.removeView(it) } }
        hudView = null
        hudParams = null
        bubbleView?.let { runCatching { windowManager.removeView(it) } }
        bubbleView = null
        bubbleParams = null
    }

    // =====================================================================
    // Preferences / helpers
    // =====================================================================

    private fun prefs() = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)

    private fun currentMode(): Int = prefs().getInt(Keys.MODE, Mode.SINGLE_TAP).coerceIn(0, Mode.names.size - 1)
    private fun currentCps(): Double = AppConfig.from(prefs()).cps
    private fun currentIntervalNs(): Double = AppConfig.from(prefs()).intervalNs
    private fun currentUnitIndex(): Int = AppConfig.from(prefs()).unitIndex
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

    private fun openExternalUrl(url: String) {
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
            toast("No browser found")
        }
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
        val cfg = AppConfig.from(prefs())
        targets.clear()
        targets.addAll(TargetStore.load(prefs(), cfg.cps))
        drawPoints = ConfigUtil.parsePoints(prefs().getString(Keys.DRAW_PATH, ""))
        macroStrokes = MacroUtil.parse(prefs().getString(Keys.MACRO, ""))
        closePopup()
        computeSizes()
        applySizeChange()
        rebuildMarkers()
        rebuildControlPanel()
        applyOverlayAlpha()
        updateControlLook()
        updateHud()
        if (uiClosed) {
            hideMainUiForClosed()
            applyClickThrough(false)
            showRestoreAffordance(true)
        } else {
            applyClickThrough(false)
            updateHudVisibility()
        }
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
    // Multi-button targets (per-target CPS + tap/scroll action)
    // =====================================================================

    private fun saveTargets() {
        TargetStore.save(prefs(), targets)
    }

    private fun clampTargetPoint(x: Int, y: Int): Pt {
        val dm = resources.displayMetrics
        return Pt(x.coerceIn(6, max(6, dm.widthPixels - 6)), y.coerceIn(6, max(6, dm.heightPixels - 6)))
    }

    private fun ringPositions(center: Pt, count: Int): List<Pt> {
        if (count <= 1) return listOf(clampTargetPoint(center.x, center.y))
        val dm = resources.displayMetrics
        val scale = currentScale()
        val radius = dp((72f * scale).roundToInt()).coerceAtLeast(dp(42))
        val minDim = min(dm.widthPixels, dm.heightPixels)
        val rad = min(radius, max(dp(36), minDim / 3))
        val out = ArrayList<Pt>()
        for (i in 0 until count) {
            val angle = -Math.PI / 2.0 + i * 2.0 * Math.PI / count
            out.add(clampTargetPoint(
                (center.x + rad * cos(angle)).roundToInt(),
                (center.y + rad * sin(angle)).roundToInt()
            ))
        }
        return out
    }

    private fun nextAddPosition(center: Pt): Pt {
        if (targets.isEmpty()) return clampTargetPoint(center.x, center.y)
        val dm = resources.displayMetrics
        val scale = currentScale()
        val baseR = dp((68f * scale).roundToInt()).coerceAtLeast(dp(42))
        val n = targets.size
        val ring = baseR * (1 + (n / 7))
        val maxR = min(dm.widthPixels, dm.heightPixels) * 0.36
        val r = min(ring.toFloat(), maxR.toFloat())
        val angle = -Math.PI / 2.0 + n * 2.399963229728653
        return clampTargetPoint(
            (center.x + r * cos(angle)).roundToInt(),
            (center.y + r * sin(angle)).roundToInt()
        )
    }

    private fun rebuildMarkers() {
        markers.forEach { holder -> runCatching { windowManager.removeView(holder.view) } }
        markers.clear()
        if (currentMode() != Mode.MULTI_POINT || targets.isEmpty()) {
            applyClickThrough(running)
            return
        }
        val half = markerSize / 2
        targets.forEachIndexed { index, target ->
            val isScroll = target.action != TargetAction.TAP
            val view = TextView(this).apply {
                text = (index + 1).toString()
                textSize = (11f * currentScale()).coerceIn(9f, 18f)
                setTextColor(Color.WHITE)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = if (isScroll) {
                    Neon.oval(this@AutoClickService, Neon.CYAN, Color.rgb(10, 82, 120))
                } else {
                    Neon.oval(this@AutoClickService, Neon.MAGENTA, Color.rgb(90, 20, 140))
                }
                setOnLongClickListener {
                    showTargetEditorPopup(index)
                    true
                }
            }
            val params = overlayParams(markerSize, markerSize, target.x - half, target.y - half, touchable = true)
            makeClickableDraggable(
                view = view,
                params = params,
                onTap = { showTargetEditorPopup(index) },
                onMoved = {
                    if (index < targets.size) {
                        val moved = clampTargetPoint(params.x + half, params.y + half)
                        targets[index] = targets[index].copy(x = moved.x, y = moved.y)
                        saveTargets()
                    }
                }
            )
            runCatching { windowManager.addView(view, params) }
            markers.add(MarkerHolder(view, params))
        }
        applyClickThrough(running)
    }

    private fun switchToMultiButtonMode() {
        if (currentMode() != Mode.MULTI_POINT) {
            prefs().edit().putInt(Keys.MODE, Mode.MULTI_POINT).apply()
        }
    }

    private fun addOneTarget() {
        if (targets.size >= TargetStore.MAX_TARGETS) {
            toast("Maximum ${TargetStore.MAX_TARGETS} buttons reached")
            return
        }
        val cps = currentCps()
        ensureAdvancedGate(
            cps, currentIntervalNs(), currentUnitIndex(),
            "Adding a button at ${ConfigUtil.formatCps(cps)} CPS"
        ) {
            val pos = nextAddPosition(cursorCenter())
            targets.add(ClickTarget(pos.x, pos.y, cps, TargetAction.TAP))
            saveTargets()
            switchToMultiButtonMode()
            rebuildMarkers()
            updateHud()
            LogTail.add("Added target #${targets.size} at ${pos.x},${pos.y} · ${ConfigUtil.formatCps(cps)} CPS")
            toast("Added button ${targets.size} · ${ConfigUtil.formatCps(cps)} CPS · total ${ConfigUtil.formatCps(TargetStore.totalCps(targets, currentCps()))} CPS")
        }
    }

    private fun addTargetsPreset(count: Int, perCps: Double, action: Int, actionLabel: String = "") {
        val safeCount = count.coerceIn(1, TargetStore.MAX_TARGETS)
        if (targets.size + safeCount > TargetStore.MAX_TARGETS) {
            toast("Only ${TargetStore.MAX_TARGETS - targets.size} button slot(s) left")
            return
        }
        val safeCps = perCps.coerceIn(TimeUnits.MIN_CPS, TimeUnits.MAX_CPS)
        ensureAdvancedGate(
            safeCps, TimeUnits.intervalFor(safeCps), currentUnitIndex(),
            "Adding $safeCount button(s) at ${ConfigUtil.formatCps(safeCps)} CPS each"
        ) {
            val positions = ringPositions(cursorCenter(), safeCount)
            for (p in positions) {
                if (targets.size >= TargetStore.MAX_TARGETS) break
                targets.add(ClickTarget(p.x, p.y, safeCps, action))
            }
            saveTargets()
            switchToMultiButtonMode()
            closePopup()
            rebuildMarkers()
            updateHud()
            val total = TargetStore.totalCps(targets, currentCps())
            val act = if (actionLabel.isNotBlank()) actionLabel else TargetAction.shortName(action)
            LogTail.add("Preset added: x$safeCount $action at ${ConfigUtil.formatCps(safeCps)} CPS")
            toast("Added $safeCount × ${ConfigUtil.formatCps(safeCps)} CPS ($act) · total ${ConfigUtil.formatCps(total)} CPS")
        }
    }

    private fun changeTargetCps(index: Int, newCps: Double) {
        if (index !in targets.indices) return
        val useGlobal = newCps <= 0.0
        val safe = if (useGlobal) 0.0 else newCps.coerceIn(TimeUnits.MIN_CPS, TimeUnits.MAX_CPS)
        val gateCps = if (useGlobal) currentCps() else safe
        ensureAdvancedGate(
            gateCps, TimeUnits.intervalFor(gateCps), currentUnitIndex(),
            if (useGlobal) "Using global ${ConfigUtil.formatCps(gateCps)} CPS for button ${index + 1}"
            else "Setting button ${index + 1} to ${ConfigUtil.formatCps(safe)} CPS"
        ) {
            if (index !in targets.indices) return@ensureAdvancedGate
            val old = targets[index]
            targets[index] = old.copy(cps = safe)
            saveTargets()
            if (running) initTargetSchedule(SystemClock.elapsedRealtimeNanos().toDouble())
            rebuildMarkers()
            updateHud()
            showTargetEditorPopup(index)
        }
    }

    private fun removeTargetAt(index: Int) {
        if (index !in targets.indices) return
        targets.removeAt(index)
        saveTargets()
        if (running) initTargetSchedule(SystemClock.elapsedRealtimeNanos().toDouble())
        rebuildMarkers()
        updateHud()
        closePopup()
        toast("Button removed · ${targets.size} left")
    }

    private fun removeLastPoint() {
        if (targets.isEmpty()) {
            toast("No buttons to remove")
            return
        }
        targets.removeAt(targets.size - 1)
        saveTargets()
        rebuildMarkers()
        updateHud()
        toast("Button removed (${targets.size} left)")
    }

    private fun clearPoints() {
        if (targets.isEmpty()) {
            toast("No buttons to clear")
            return
        }
        targets.clear()
        saveTargets()
        rebuildMarkers()
        updateHud()
        toast("All buttons cleared")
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
        controlPanel = null
        controlParams = null
        val p = prefs()
        val side = currentPanelSide()
        val scale = currentScale()
        val panelWidth = panelButtonWidth(scale)
        val buttonHeight = panelButtonHeight(scale)
        val pad = dp((5f * scale).roundToInt()).coerceAtLeast(dp(2))
        val gap = dp((3f * scale).roundToInt()).coerceAtLeast(dp(1))
        val handleHeight = dp((20f * scale).roundToInt()).coerceAtLeast(dp(15))
        val footerHeight = dp((30f * scale).roundToInt()).coerceAtLeast(dp(22))
        val panelHeightEstimate = pad * 2 + handleHeight + 7 * (buttonHeight + gap) + footerHeight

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
            addOneTarget()
        }
        add.setOnLongClickListener {
            showAddTargetPopup()
            true
        }
        val quickAdd = makeMenuButton("＋", Neon.AMBER, Color.rgb(160, 86, 14), scale)
        quickAdd.setOnClickListener { v ->
            tapFeedback(v)
            showAddTargetPopup()
        }
        quickAdd.setOnLongClickListener {
            showAddTargetPopup()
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
        val closeUi = makeMenuButton("✕ Close UI", Color.rgb(78, 86, 112), Color.rgb(34, 40, 62), scale)
        closeUi.setOnClickListener { v ->
            tapFeedback(v)
            closeUiWithPicker()
        }

        fun addChild(v: View, h: Int, topMargin: Int) {
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, h)
            lp.topMargin = topMargin
            panel.addView(v, lp)
        }
        addChild(handle, handleHeight, 0)
        addChild(play, buttonHeight, gap)
        val addRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val addLp = LinearLayout.LayoutParams(0, buttonHeight, 1f)
        addRow.addView(add, addLp)
        val quickLp = LinearLayout.LayoutParams(buttonHeight, buttonHeight).apply { marginStart = gap }
        addRow.addView(quickAdd, quickLp)
        addChild(addRow, buttonHeight, gap)
        addChild(move, buttonHeight, gap)
        addChild(remove, buttonHeight, gap)
        addChild(settings, buttonHeight, gap)
        addChild(more, buttonHeight, gap)
        addChild(closeUi, buttonHeight, gap)

        val creditSize = (8.2f * scale).coerceIn(7f, 10.5f)
        val creditTikTok = TextView(this).apply {
            text = "TikTok @eduardoferraz903"
            textSize = creditSize
            setTextColor(Neon.CYAN)
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(0, dp(2), 0, 0)
            isClickable = true
            setOnClickListener { openExternalUrl(TIKTOK_URL) }
        }
        val creditMade = TextView(this).apply {
            text = "Made with AndroidCode"
            textSize = creditSize
            setTextColor(Color.argb(220, 255, 43, 214))
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(0, 0, 0, dp(1))
            isClickable = true
            setOnClickListener { openExternalUrl(ANDROIDCODE_URL) }
            setOnLongClickListener {
                openExternalUrl(GITHUB_URL)
                true
            }
        }
        addChild(creditTikTok, LinearLayout.LayoutParams.WRAP_CONTENT, gap)
        addChild(creditMade, LinearLayout.LayoutParams.WRAP_CONTENT, 0)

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
            handler.postDelayed(this, 400L)
        }
    }

    private fun addHudOverlay() {
        val view = TextView(this).apply {
            textSize = 11.5f
            setTextColor(Neon.CYAN)
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            maxWidth = resources.displayMetrics.widthPixels - dp(24)
            background = Neon.card(this@AutoClickService, Color.argb(220, 8, 12, 24), Color.argb(130, 0, 229, 255), 12f)
            isClickable = true
            setOnClickListener {
                tapFeedback(it)
                showQuickTimingPopup()
            }
        }
        val params = overlayParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            dp(12), dp(84),
            touchable = true
        )
        runCatching { windowManager.addView(view, params) }
        hudView = view
        hudParams = params
        updateHudVisibility()
        updateHud()
    }

    private fun updateHudVisibility() {
        val visible = !uiClosed && prefs().getBoolean(Keys.HUD, true)
        hudView?.visibility = if (visible) View.VISIBLE else View.GONE
    }

    private fun hudTargetCps(): Double {
        return if (currentMode() == Mode.MULTI_POINT && targets.isNotEmpty()) {
            TargetStore.totalCps(targets, currentCps())
        } else {
            currentCps()
        }
    }

    private fun realCps(): Double {
        if (!running) return 0.0
        val now = SystemClock.elapsedRealtimeNanos()
        while (clickTimes.isNotEmpty() && now - clickTimes.peekFirst() > 1_000_000_000L) {
            clickTimes.removeFirst()
        }
        val recent = clickTimes.size
        if (recent <= 0) return 0.0
        val elapsed = (now - sessionStart).coerceIn(1L, 1_000_000_000L)
        return recent * 1_000_000_000.0 / elapsed
    }

    private fun updateHud() {
        val hud = hudView ?: return
        val target = hudTargetCps()
        val targetText = ConfigUtil.formatCps(target)
        if (!running) {
            val buttonNote = if (currentMode() == Mode.MULTI_POINT && targets.isNotEmpty()) " · ${targets.size} buttons" else ""
            hud.text = "READY · Target $targetText CPS · Real 0.0 CPS$buttonNote"
            return
        }
        val elapsed = (SystemClock.elapsedRealtimeNanos() - sessionStart).coerceAtLeast(0L) / 1_000_000_000L
        val mm = (elapsed / 60).toString().padStart(2, '0')
        val ss = (elapsed % 60).toString().padStart(2, '0')
        val real = realCps()
        hud.text = "● REC · Target $targetText · Real ${ConfigUtil.formatCps(real)} CPS\nClicks $totalClicks · $mm:$ss"
    }

    fun isRunningPublic(): Boolean = running

    fun measuredCpsPublic(): Double = realCps()

    fun targetCpsPublic(): Double = hudTargetCps()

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
        btnS.setOnClickListener { p.edit().putInt(Keys.OVERLAY_SIZE, OverlaySize.SMALL).apply(); applySizeChange(); rebuildMarkers(); rebuildControlPanel() }
        btnM.setOnClickListener { p.edit().putInt(Keys.OVERLAY_SIZE, OverlaySize.MEDIUM).apply(); applySizeChange(); rebuildMarkers(); rebuildControlPanel() }
        btnL.setOnClickListener { p.edit().putInt(Keys.OVERLAY_SIZE, OverlaySize.LARGE).apply(); applySizeChange(); rebuildMarkers(); rebuildControlPanel() }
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

        val timingBtn = popupButton("⏱ Quick timing…")
        timingBtn.setOnClickListener { showQuickTimingPopup() }
        val addBtn = popupButton("＋ Multi-button presets…")
        addBtn.setOnClickListener { showAddTargetPopup() }
        addRow(timingBtn, addBtn)

        val closeUiBtn = popupButton("✕ Close Floating UI…")
        closeUiBtn.setOnClickListener { closeUiWithPicker() }
        addRow(closeUiBtn)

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

        val clearBtn = popupButton("Clear All Targets (${targets.size})")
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

    private fun showAddTargetPopup() {
        closePopup()
        val p = prefs()
        val current = currentCps()
        val existingTargets = if (targets.isEmpty()) {
            if (currentMode() == Mode.MULTI_POINT) 0.0 else 0.0
        } else {
            TargetStore.totalCps(targets, current)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = Neon.card(this@AutoClickService, Color.argb(250, 9, 13, 28), Neon.MAGENTA, 20f)
            elevation = dp(10).toFloat()
        }
        box.addView(TextView(this).apply {
            text = "Add Click Buttons"
            textSize = 15.5f
            setTextColor(Neon.MAGENTA)
            setTypeface(typeface, Typeface.BOLD)
        })
        box.addView(popupLabel("Tap presets below. Every button can tap or scroll at its own CPS. Tap a numbered marker to edit it."))

        fun addWide(v: TextView) {
            box.addView(v, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) })
        }

        fun addTwo(a: TextView, b: TextView) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            val lp1 = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            lp1.marginEnd = dp(4)
            row.addView(a, lp1)
            val lp2 = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            row.addView(b, lp2)
            box.addView(row)
        }

        fun presetLabel(count: Int, cps: Double, action: String = "Tap"): String {
            val add = count * cps
            val all = existingTargets + add
            return "$count × ${ConfigUtil.formatCps(cps)} CPS ($action)\n+${ConfigUtil.formatCps(add)} · all ${ConfigUtil.formatCps(all)} CPS"
        }

        fun presetButton(count: Int, cps: Double, action: Int = TargetAction.TAP, actionLabel: String = "Tap"): TextView {
            val b = popupButton(presetLabel(count, cps, actionLabel))
            b.setOnClickListener { addTargetsPreset(count, cps, action, actionLabel) }
            return b
        }

        addTwo(
            presetButton(1, 100.0),
            presetButton(1, 500.0)
        )
        addTwo(
            presetButton(5, 100.0),
            presetButton(5, 500.0)
        )
        addTwo(
            presetButton(1, current, TargetAction.TAP, "Tap"),
            presetButton(1, current, TargetAction.SCROLL_DOWN, "Scroll ↓")
        )

        box.addView(popupLabel("Custom buttons / per-button CPS / action"))
        val custom = popupButton("Open custom button editor in app…")
        custom.setOnClickListener { openMainCustomTargets() }
        addWide(custom)

        val close = popupButton("Close")
        close.setOnClickListener { closePopup() }
        addWide(close)

        val params = createPopupParams(dp(100))
        windowManager.addView(box, params)
        popupView = box
        popupParams = params
        popupKind = POPUP_ADD_TARGET
    }

    private fun openMainCustomTargets() {
        closePopup()
        try {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .putExtra("open_targets", true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        } catch (_: Exception) {
            toast("Open the Auto Clicker app to edit custom buttons")
        }
    }

    private fun showTargetEditorPopup(index: Int) {
        if (index !in targets.indices) {
            closePopup()
            toast("That button no longer exists")
            return
        }
        closePopup()
        val target = targets[index]
        val defaultCps = currentCps()
        val effective = TargetStore.cpsOf(target, defaultCps)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = Neon.card(this@AutoClickService, Color.argb(250, 9, 13, 28), Neon.CYAN, 20f)
            elevation = dp(10).toFloat()
        }
        box.addView(TextView(this).apply {
            text = "Button ${index + 1} · (${target.x}, ${target.y})"
            textSize = 15f
            setTextColor(Neon.CYAN)
            setTypeface(typeface, Typeface.BOLD)
        })
        box.addView(popupLabel("${TargetAction.name(target.action)} · ${ConfigUtil.formatCps(effective)} CPS" +
            (if (target.cps <= 0.0) " (follows global)" else "")))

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

        fun setAction(action: Int) {
            if (index !in targets.indices) return
            targets[index] = targets[index].copy(action = action)
            saveTargets()
            rebuildMarkers()
            updateHud()
            showTargetEditorPopup(index)
        }

        box.addView(popupLabel("Action for this button"))
        val tapBtn = popupButton("Tap", target.action == TargetAction.TAP)
        val upBtn = popupButton("Scroll ↑", target.action == TargetAction.SCROLL_UP)
        val downBtn = popupButton("Scroll ↓", target.action == TargetAction.SCROLL_DOWN)
        tapBtn.setOnClickListener { setAction(TargetAction.TAP) }
        upBtn.setOnClickListener { setAction(TargetAction.SCROLL_UP) }
        downBtn.setOnClickListener { setAction(TargetAction.SCROLL_DOWN) }
        addRow(tapBtn, upBtn, downBtn)
        val leftBtn = popupButton("Scroll ←", target.action == TargetAction.SCROLL_LEFT)
        val rightBtn = popupButton("Scroll →", target.action == TargetAction.SCROLL_RIGHT)
        leftBtn.setOnClickListener { setAction(TargetAction.SCROLL_LEFT) }
        rightBtn.setOnClickListener { setAction(TargetAction.SCROLL_RIGHT) }
        addRow(leftBtn, rightBtn)

        box.addView(popupLabel("CPS for this button (tap to adjust)"))
        val q1 = popupButton("100")
        val q2 = popupButton("300")
        val q3 = popupButton("500")
        val q4 = popupButton("1000", ConfigUtil.formatCps(effective) == "1000")
        q1.setOnClickListener { changeTargetCps(index, 100.0) }
        q2.setOnClickListener { changeTargetCps(index, 300.0) }
        q3.setOnClickListener { changeTargetCps(index, 500.0) }
        q4.setOnClickListener { changeTargetCps(index, 1000.0) }
        addRow(q1, q2, q3, q4)

        val d1 = popupButton("-100")
        val d2 = popupButton("-10")
        val d3 = popupButton("+10")
        val d4 = popupButton("+100")
        d1.setOnClickListener { changeTargetCps(index, (effective - 100.0).coerceAtLeast(0.1)) }
        d2.setOnClickListener { changeTargetCps(index, (effective - 10.0).coerceAtLeast(0.1)) }
        d3.setOnClickListener { changeTargetCps(index, effective + 10.0) }
        d4.setOnClickListener { changeTargetCps(index, effective + 100.0) }
        addRow(d1, d2, d3, d4)

        val globalBtn = popupButton("Use global CPS (${ConfigUtil.formatCps(defaultCps)})")
        val deleteBtn = popupButton("Delete button", false)
        deleteBtn.setTextColor(Neon.RED)
        globalBtn.setOnClickListener { changeTargetCps(index, 0.0) }
        deleteBtn.setOnClickListener { removeTargetAt(index) }
        addRow(globalBtn, deleteBtn)

        val close = popupButton("Close")
        close.setOnClickListener { closePopup() }
        box.addView(close, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })

        val params = createPopupParams(dp(100))
        windowManager.addView(box, params)
        popupView = box
        popupParams = params
        popupKind = POPUP_TARGET_EDIT
    }

    private fun ensureAdvancedGate(
        cps: Double,
        intervalNs: Double,
        unitIndex: Int,
        reason: String,
        onPass: () -> Unit
    ) {
        val needs = Advanced.needsVerification(cps, intervalNs, unitIndex, cps)
        if (!needs || Advanced.isAllowed(this, prefs())) {
            onPass()
            return
        }
        showVerificationPopup(reason, onPass)
    }

    private fun showVerificationPopup(reason: String, onPass: () -> Unit) {
        closePopup()
        verifyAction = onPass
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = Neon.card(this@AutoClickService, Color.argb(250, 10, 14, 30), Neon.AMBER, 20f)
            elevation = dp(10).toFloat()
        }
        box.addView(TextView(this).apply {
            text = "⚠ Advanced verification"
            textSize = 16f
            setTextColor(Neon.AMBER)
            setTypeface(typeface, Typeface.BOLD)
        })
        box.addView(popupLabel(reason))
        box.addView(popupLabel("This phone was not detected as an advanced high-refresh device. High CPS and ns / ps / fs units need your confirmation.\n\nAndroid may ignore or queue gestures; use Target vs Real CPS to judge what your phone actually does. You can stop at any time."))
        val ok = popupButton("✓ Verify & continue", true)
        ok.setOnClickListener {
            val action = verifyAction
            verifyAction = null
            prefs().edit().putBoolean(Keys.ADVANCED_VERIFIED, true).apply()
            LogTail.add("Advanced verification completed")
            closePopup()
            toast("Advanced timing verified")
            action?.invoke()
        }
        val cancel = popupButton("Cancel")
        cancel.setOnClickListener {
            verifyAction = null
            closePopup()
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val lp1 = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        lp1.marginEnd = dp(4)
        row.addView(cancel, lp1)
        row.addView(ok, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(row)
        val params = createPopupParams(dp(100))
        windowManager.addView(box, params)
        popupView = box
        popupParams = params
        popupKind = POPUP_VERIFY
    }

    // =====================================================================
    // Close UI + remembered reopen affordance
    // =====================================================================

    fun closeUiWithPicker() {
        if (uiClosed) return
        stopClicking()
        closePopup()
        val current = prefs().getInt(Keys.REOPEN_METHOD, ReopenMethod.BUBBLE)
            .coerceIn(0, ReopenMethod.names.size - 1)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = Neon.card(this@AutoClickService, Color.argb(252, 9, 13, 28), Neon.CYAN, 20f)
            elevation = dp(10).toFloat()
        }
        box.addView(TextView(this).apply {
            text = "Close floating UI"
            textSize = 16f
            setTextColor(Neon.CYAN)
            setTypeface(typeface, Typeface.BOLD)
        })
        box.addView(popupLabel("How should the menu come back? Your choice is remembered. Start/Stop also stops before closing."))
        for (i in ReopenMethod.names.indices) {
            val b = popupButton("${ReopenMethod.names[i]}${if (i == current) "  ✓" else ""}\n${ReopenMethod.descriptions[i]}", i == current)
            b.setOnClickListener {
                prefs().edit().putInt(Keys.REOPEN_METHOD, i).apply()
                closePopup()
                closeUi()
            }
            box.addView(b, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) })
        }
        val cancel = popupButton("Cancel")
        cancel.setOnClickListener { closePopup() }
        box.addView(cancel, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })
        val params = createPopupParams(dp(80))
        windowManager.addView(box, params)
        popupView = box
        popupParams = params
        popupKind = POPUP_REOPEN
    }

    private fun closeUi() {
        if (uiClosed) return
        stopClicking()
        if (recorderView != null) removeRecorder()
        closePopup()
        uiClosed = true
        prefs().edit().putBoolean(Keys.UI_CLOSED, true).apply()
        hideMainUiForClosed()
        applyClickThrough(false)
        showRestoreAffordance(false)
        val m = prefs().getInt(Keys.REOPEN_METHOD, ReopenMethod.BUBBLE).coerceIn(0, ReopenMethod.names.size - 1)
        LogTail.add("UI closed · reopen method=${ReopenMethod.names[m]}")
    }

    private fun hideMainUiForClosed() {
        targetView?.visibility = View.GONE
        markers.forEach { it.view.visibility = View.GONE }
        controlPanel?.visibility = View.GONE
        hudView?.visibility = View.GONE
    }

    fun restoreUiFromOutside() {
        if (uiClosed) restoreUi()
    }

    private fun restoreUi() {
        if (!uiClosed) return
        uiClosed = false
        prefs().edit().putBoolean(Keys.UI_CLOSED, false).apply()
        clearRestoreAffordance()
        val dm = resources.displayMetrics
        if (targetView == null) {
            computeSizes()
            addTargetOverlay()
        } else {
            targetView?.visibility = View.VISIBLE
            targetParams?.let { params ->
                val half = targetSize / 2
                params.x = params.x.coerceIn(0, max(0, dm.widthPixels - targetSize))
                params.y = params.y.coerceIn(0, max(0, dm.heightPixels - targetSize))
                targetView?.let { runCatching { windowManager.updateViewLayout(it, params) } }
            }
        }
        if (controlPanel == null) rebuildControlPanel() else {
            controlPanel?.visibility = View.VISIBLE
            controlParams?.let { params ->
                val w = if (controlPanel!!.width > 0) controlPanel!!.width else params.width
                params.x = if (currentPanelSide() == PanelSide.LEFT) panelEdge() else max(panelEdge(), dm.widthPixels - w - panelEdge())
                params.y = params.y.coerceIn(panelEdge(), max(panelEdge(), dm.heightPixels - dp(120)))
                controlPanel?.let { runCatching { windowManager.updateViewLayout(it, params) } }
            }
        }
        rebuildMarkers()
        if (hudView == null) addHudOverlay() else updateHudVisibility()
        applyOverlayAlpha()
        applyClickThrough(false)
        updateControlLook()
        updateHud()
        toast("Floating UI restored")
        LogTail.add("UI restored")
    }

    private fun showRestoreAffordance(silent: Boolean) {
        val method = prefs().getInt(Keys.REOPEN_METHOD, ReopenMethod.BUBBLE)
            .coerceIn(0, ReopenMethod.names.size - 1)
        when (method) {
            ReopenMethod.BUBBLE -> {
                showBubble()
                if (!silent) toast("UI closed — tap the floating AC bubble to restore")
            }
            ReopenMethod.VOLUME -> {
                if (!silent) toast("UI closed — press Volume + or − to restore")
            }
            ReopenMethod.NOTIFICATION -> {
                val canNotify = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                } else true
                if (canNotify) {
                    showRestoreNotification()
                    if (!silent) toast("UI closed — tap the notification to restore")
                } else {
                    showBubble()
                    if (!silent) toast("Notification permission missing — floating bubble used instead")
                    LogTail.add("Notification reopen unavailable (permission) — bubble fallback")
                }
            }
            ReopenMethod.SHAKE -> {
                if (startShakeListener()) {
                    if (!silent) toast("UI closed — shake phone to restore")
                } else {
                    showBubble()
                    if (!silent) toast("No accelerometer — floating bubble used instead")
                    LogTail.add("Shake reopen unavailable — bubble fallback")
                }
            }
        }
    }

    private fun showBubble() {
        if (bubbleView != null) return
        val size = dp(54)
        val dm = resources.displayMetrics
        val view = TextView(this).apply {
            text = "AC"
            textSize = 13f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = Neon.oval(this@AutoClickService, Neon.CYAN, Color.rgb(0, 82, 122))
            elevation = dp(8).toFloat()
        }
        val x = (dm.widthPixels - size - dp(8)).coerceAtLeast(0)
        val y = (dm.heightPixels * 0.32).toInt().coerceIn(0, max(0, dm.heightPixels - size))
        val params = overlayParams(size, size, x, y, touchable = true)
        makeClickableDraggable(
            view = view,
            params = params,
            onTap = { restoreUi() },
            onMoved = {
                val d = resources.displayMetrics
                params.x = params.x.coerceIn(0, max(0, d.widthPixels - size))
                params.y = params.y.coerceIn(0, max(0, d.heightPixels - size))
                runCatching { windowManager.updateViewLayout(view, params) }
            }
        )
        runCatching { windowManager.addView(view, params) }
        bubbleView = view
        bubbleParams = params
    }

    private fun removeBubbleView() {
        bubbleView?.let { runCatching { windowManager.removeView(it) } }
        bubbleView = null
        bubbleParams = null
    }

    private fun showRestoreNotification() {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                RESTORE_CHANNEL_ID,
                "Hidden AutoClicker controls",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "Tap to restore the floating AutoClicker UI" }
            nm.createNotificationChannel(channel)
            val intent = Intent(this, ReopenReceiver::class.java).setAction(ACTION_REOPEN)
            val pi = PendingIntent.getBroadcast(
                this,
                4202,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = Notification.Builder(this, RESTORE_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("AutoClicker controls hidden")
                .setContentText("Tap to restore the floating menu")
                .setContentIntent(pi)
                .setOngoing(true)
                .setAutoCancel(false)
                .build()
            nm.notify(RESTORE_NOTIFICATION_ID, notif)
            restoreNotificationShown = true
        } catch (_: Exception) {
            showBubble()
        }
    }

    private fun cancelRestoreNotification() {
        if (!restoreNotificationShown) return
        restoreNotificationShown = false
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(RESTORE_NOTIFICATION_ID)
        } catch (_: Exception) {
        }
    }

    private fun startShakeListener(): Boolean {
        val sm = getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return false
        val sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return false
        stopShakeListener()
        lastAccel = 0f
        lastShakeAt = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                if (!uiClosed || event == null) return
                val x = event.values.getOrElse(0) { 0f }
                val y = event.values.getOrElse(1) { 0f }
                val z = event.values.getOrElse(2) { 0f }
                val g = sqrt(x * x + y * y + z * z)
                if (lastAccel == 0f) {
                    lastAccel = g
                    return
                }
                val delta = abs(g - lastAccel)
                lastAccel = g
                if (delta > 10.5f) {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastShakeAt > 900L) {
                        lastShakeAt = now
                        LogTail.add("Shake detected — restoring UI")
                        restoreUi()
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        return try {
            sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
            sensorManager = sm
            shakeListener = listener
            true
        } catch (_: Exception) {
            false
        }
    }


    private fun stopShakeListener() {
        shakeListener?.let { l -> runCatching { sensorManager?.unregisterListener(l) } }
        shakeListener = null
        sensorManager = null
    }

    private fun clearRestoreAffordance() {
        removeBubbleView()
        cancelRestoreNotification()
        stopShakeListener()
    }

    private fun showQuickTimingPopup() {
        closePopup()
        val cfg = AppConfig.from(prefs())
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = Neon.card(this@AutoClickService, Color.argb(250, 9, 13, 28), Neon.CYAN, 20f)
            elevation = dp(10).toFloat()
        }
        box.addView(TextView(this).apply {
            text = "⏱ Quick timing"
            textSize = 15.5f
            setTextColor(Neon.CYAN)
            setTypeface(typeface, Typeface.BOLD)
        })
        box.addView(popupLabel(
            "Now: ${TimeUnits.formatUnit(cfg.intervalNs, cfg.unitIndex)} · ${ConfigUtil.formatCps(cfg.cps)} CPS\n" +
                TimeUnits.describeConversions(cfg.intervalNs)
        ))
        fun addWide(v: TextView) {
            box.addView(v, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) })
        }
        fun row2(a: TextView, b: TextView) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            val lp1 = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            lp1.marginEnd = dp(4)
            row.addView(a, lp1)
            row.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(row)
        }
        fun cpsButton(c: Double): TextView {
            val b = popupButton("${ConfigUtil.formatCps(c)} CPS")
            b.setOnClickListener { applyQuickTimingCps(c) }
            return b
        }
        row2(cpsButton(10.0), cpsButton(100.0))
        row2(cpsButton(500.0), cpsButton(1000.0))
        val custom = popupButton("Type a custom value in the app…")
        custom.setOnClickListener {
            closePopup()
            try {
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .putExtra("open_timing", true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
            } catch (_: Exception) {
                toast("Open the Auto Clicker app to type a custom timing")
            }
        }
        addWide(custom)
        val close = popupButton("Close")
        close.setOnClickListener { closePopup() }
        addWide(close)
        val params = createPopupParams(dp(100))
        windowManager.addView(box, params)
        popupView = box
        popupParams = params
        popupKind = POPUP_ADD_TARGET
    }

    private fun applyQuickTimingCps(cps: Double) {
        val safeCps = cps.coerceIn(TimeUnits.MIN_CPS, TimeUnits.MAX_CPS)
        val ns = TimeUnits.intervalFor(safeCps)
        val unit = TimeUnits.bestUnitForNs(ns)
        val value = ConfigUtil.formatValue(TimeUnits.fromNs(ns, unit))
        ensureAdvancedGate(
            safeCps, ns, unit,
            "Set timing to ${ConfigUtil.formatCps(safeCps)} CPS"
        ) {
            val p = prefs()
            val cfg = AppConfig.from(p)
            cfg.copy(
                intervalNs = ns,
                valueText = value,
                unitIndex = unit,
                cps = safeCps
            ).applyTo(p)
            closePopup()
            updateHud()
            updateControlLook()
            LogTail.add("Quick timing set: ${ConfigUtil.formatCps(safeCps)} CPS")
            toast("Timing: ${TimeUnits.formatUnit(ns, unit)} · ${ConfigUtil.formatCps(safeCps)} CPS")
        }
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
        if (uiClosed) {
            val method = prefs().getInt(Keys.REOPEN_METHOD, ReopenMethod.BUBBLE)
                .coerceIn(0, ReopenMethod.names.size - 1)
            if (method == ReopenMethod.VOLUME && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
                (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
                LogTail.add("Volume button pressed — restoring UI")
                restoreUi()
                return true
            }
            return super.onKeyEvent(event)
        }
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
    // Click engine (nanosecond deadlines, per-target schedules)
    // =====================================================================

    private fun jitteredIntervalNs(baseNs: Double): Double {
        val safe = baseNs.coerceIn(TimeUnits.MIN_INTERVAL_NS, TimeUnits.MAX_INTERVAL_NS)
        val jitter = currentJitter()
        if (jitter <= 0) return safe
        val factor = 1.0 + (Random.nextDouble() * 2.0 - 1.0) * (jitter / 100.0)
        return (safe * factor).coerceAtLeast(TimeUnits.MIN_INTERVAL_NS)
    }

    private fun toggleRunning() {
        if (running) stopClicking() else startClicking()
    }

    private fun startClicking() {
        if (running) return
        val p = prefs()
        val cfg = AppConfig.from(p)
        val mode = currentMode()
        val maxTargetCps = if (mode == Mode.MULTI_POINT && targets.isNotEmpty()) {
            TargetStore.maxTargetCps(targets, cfg.cps)
        } else 0.0
        val peakCps = maxOf(cfg.cps, maxTargetCps)
        if (Advanced.needsVerification(peakCps, cfg.intervalNs, cfg.unitIndex, maxTargetCps) &&
            !Advanced.isAllowed(this, p)) {
            showVerificationPopup(Advanced.reason(peakCps, cfg.intervalNs, cfg.unitIndex, maxTargetCps)) {
                startClicking()
            }
            return
        }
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
        val nowNs = SystemClock.elapsedRealtimeNanos()
        sessionStart = nowNs
        macroIndex = 0
        pixelBaseline = null
        pixelTriggered = false
        pixelWarned = false
        pixelSampleInFlight = false
        shapePoints = if (mode == Mode.SHAPE) {
            val c = cursorCenter()
            buildShapePoints(p.getInt(Keys.SHAPE, 0), c.x, c.y, p.getInt(Keys.SHAPE_SIZE, 200))
        } else emptyList()
        nextDeadlineNs = nowNs.toDouble()
        lastBatchNs = nowNs
        batchCarry = 0.0
        gestureBusyUntilNs = 0L
        targetDueValid = false
        if (mode == Mode.MULTI_POINT && targets.isNotEmpty()) {
            initTargetSchedule(nowNs.toDouble())
        }
        applyClickThrough(true)
        updateControlLook()
        updateHud()
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacks(pixelSampler)
        val firstDelay = if (mode == Mode.MACRO && macroStrokes.isNotEmpty()) {
            macroStrokes[0].delayMs.coerceAtLeast(0L)
        } else 0L
        if (firstDelay > 0L) {
            nextDeadlineNs = nowNs.toDouble() + firstDelay * 1_000_000.0
        }
        handler.postDelayed(tickRunnable, firstDelay)
        if (p.getBoolean(Keys.TRIGGER_ENABLED, false) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            handler.post(pixelSampler)
        }
        LogTail.add("Clicking started · ${Mode.names[mode]} · target ${ConfigUtil.formatCps(peakCps)} CPS")
    }

    private fun stopClicking() {
        if (!running) return
        running = false
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacks(pixelSampler)
        burstBudget = 0.0
        targetDueValid = false
        applyClickThrough(false)
        updateControlLook()
        updateHud()
        LogTail.add("Clicking stopped · clicks=$totalClicks")
    }

    private fun autoStopReached(nowNs: Long): Boolean {
        val maxCycles = currentMaxCycles()
        if (maxCycles > 0 && cyclesDone >= maxCycles) {
            toast("Auto-stop: $maxCycles cycles completed")
            return true
        }
        val maxSeconds = prefs().getInt(Keys.MAX_SECONDS, 0).coerceAtLeast(0)
        if (maxSeconds > 0 && (nowNs - sessionStart).toDouble() >= maxSeconds * 1_000_000_000.0) {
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

    private fun scheduleWaitMs(deadlineNs: Double): Long {
        val now = SystemClock.elapsedRealtimeNanos().toDouble()
        val wait = kotlin.math.ceil((deadlineNs - now) / 1_000_000.0).toLong()
        return wait.coerceIn(1L, 60_000L)
    }

    private fun maybeMicroPauseNs(nextNs: Double): Double {
        if (!currentMicroPause()) return nextNs
        if (currentCps() > 1000.0) return nextNs
        if (Random.nextInt(100) < 4) {
            return nextNs + Random.nextLong(60L, 240L) * 1_000_000.0
        }
        return nextNs
    }

    private fun initTargetSchedule(nowNs: Double) {
        if (targets.isEmpty()) {
            targetDueValid = false
            return
        }
        val cfgCps = currentCps()
        val count = min(safeTargetCount(), TargetStore.MAX_TARGETS)
        for (i in 0 until count) {
            val cps = TargetStore.cpsOf(targets[i], cfgCps)
            targetNextDueNs[i] = nowNs
        }
        targetDueValid = true
        gestureBusyUntilNs = 0L
    }

    private fun safeTargetCount(): Int = min(targets.size, TargetStore.MAX_TARGETS)

    private fun runTargetTick(nowNs: Double): Long {
        if (targets.isEmpty()) {
            targetDueValid = false
            return 100L
        }
        if (!targetDueValid) initTargetSchedule(nowNs)
        val cfgCps = currentCps()
        var dispatched = 0
        val maxPerTick = 64
        while (running && dispatched < maxPerTick) {
            var best = -1
            var bestDue = Double.MAX_VALUE
            val count = safeTargetCount()
            for (i in 0 until count) {
                val due = targetNextDueNs[i]
                if (due < bestDue) {
                    bestDue = due
                    best = i
                }
            }
            if (best < 0 || bestDue > nowNs) break
            val target = targets[best]
            val cps = TargetStore.cpsOf(target, cfgCps)
            val interval = TimeUnits.intervalFor(cps)
            if (bestDue < nowNs - max(interval * 32.0, 30_000_000.0)) {
                targetNextDueNs[best] = nowNs + interval
                continue
            }
            dispatchTargetAction(target, cps)
            cyclesDone++
            dispatched++
            targetNextDueNs[best] = bestDue + jitteredIntervalNs(interval)
            if (currentMaxCycles() > 0 && cyclesDone >= currentMaxCycles()) break
        }
        var earliest = Double.MAX_VALUE
        val count = safeTargetCount()
        for (i in 0 until count) {
            if (targetNextDueNs[i] < earliest) earliest = targetNextDueNs[i]
        }
        if (earliest == Double.MAX_VALUE) return 100L
        return scheduleWaitMs(earliest)
    }

    private fun dispatchTargetAction(target: ClickTarget, cps: Double) {
        val base = jitterPoint(clampPt(target.x, target.y))
        if (target.action == TargetAction.TAP) {
            dispatchTapAt(base, tapDuration(cps > 1000.0))
        } else {
            dispatchSwipeAt(base, TargetAction.scrollDirection(target.action), SCROLL_GESTURE_MS, false)
        }
        recordClicks(1)
    }

    private fun dispatchSwipeAt(c: Pt, dir: Int, durMs: Long, curved: Boolean) {
        val (start, end) = swipeEndpoints(c, dir)
        val path = Path().apply { moveTo(start.x.toFloat(), start.y.toFloat()) }
        if (curved) {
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
        val dur = durMs.coerceIn(1L, 30000L)
        val stroke = GestureDescription.StrokeDescription(path, 0L, dur)
        runCatching {
            dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        }
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            val nowNs = SystemClock.elapsedRealtimeNanos()
            if (autoStopReached(nowNs)) {
                stopClicking()
                return
            }
            if (pixelGateBlocks()) {
                handler.postDelayed(this, 45L)
                return
            }
            val nowD = nowNs.toDouble()
            val mode = currentMode()
            val waitMs = if (mode == Mode.MULTI_POINT && targets.isNotEmpty()) {
                runTargetTick(nowD)
            } else {
                runSingleTick(mode, nowD)
            }
            if (!running) return
            if (autoStopReached(SystemClock.elapsedRealtimeNanos())) {
                stopClicking()
                return
            }
            handler.postDelayed(this, waitMs.coerceAtLeast(1L))
        }
    }

    private fun runSingleTick(mode: Int, nowNs: Double): Long {
        val p = prefs()
        val intervalNs = currentIntervalNs().coerceIn(TimeUnits.MIN_INTERVAL_NS, TimeUnits.MAX_INTERVAL_NS)
        val tapLike = isTapLike(mode)
        val cps = currentCps()
        if (tapLike) {
            if (nextDeadlineNs < nowNs - max(intervalNs * 32.0, 25_000_000.0)) {
                nextDeadlineNs = nowNs + intervalNs
            }
            var dispatched = 0
            val maxPerTick = 64
            while (running && dispatched < maxPerTick && nextDeadlineNs <= nowNs) {
                performTapLike(mode, cps > 1000.0)
                cyclesDone++
                dispatched++
                if (currentMaxCycles() > 0 && cyclesDone >= currentMaxCycles()) break
                nextDeadlineNs += jitteredIntervalNs(intervalNs)
            }
            if (dispatched > 0) nextDeadlineNs = maybeMicroPauseNs(nextDeadlineNs)
            if (nextDeadlineNs <= nowNs) {
                nextDeadlineNs = nowNs + intervalNs
            }
            return scheduleWaitMs(nextDeadlineNs)
        }
        // Gesture modes: swipe, draw, hold, pinch, scroll, shape, macro.
        if (nextDeadlineNs <= nowNs) {
            val stepMs = performModeStep(mode)
            cyclesDone++
            if (mode == Mode.MACRO) {
                val delay = max(1L, stepMs)
                nextDeadlineNs = nowNs + delay * 1_000_000.0
            } else {
                val busyUntil = nowNs + max(0L, stepMs + 2L) * 1_000_000.0
                val byInterval = nextDeadlineNs + jitteredIntervalNs(intervalNs)
                nextDeadlineNs = maybeMicroPauseNs(max(byInterval, busyUntil))
            }
        }
        return scheduleWaitMs(nextDeadlineNs)
    }

    private fun performModeStep(mode: Int): Long {
        val p = prefs()
        return when (mode) {
            Mode.SWIPE -> {
                dispatchSwipeGesture()
                p.getLong(Keys.SWIPE_MS, 300L).coerceIn(50L, 5000L)
            }
            Mode.DRAW -> dispatchDrawPath()
            Mode.HOLD -> {
                val d = p.getInt(Keys.HOLD_MS, 800).coerceIn(20, 10000).toLong()
                dispatchHoldGesture(d)
                d
            }
            Mode.PINCH -> {
                dispatchPinch()
                PINCH_GESTURE_MS
            }
            Mode.AUTO_SCROLL -> {
                dispatchScrollGesture()
                SCROLL_GESTURE_MS
            }
            Mode.SHAPE -> dispatchShape()
            Mode.MACRO -> dispatchMacroStep()
            else -> {
                performTapLike(Mode.SINGLE_TAP, false)
                0L
            }
        }
    }

    private fun recordClicks(n: Int) {
        totalClicks += n
        val now = SystemClock.elapsedRealtimeNanos()
        repeat(n) {
            clickTimes.addLast(now)
            while (clickTimes.size > 100000) clickTimes.removeFirst()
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
        if (highSpeed || currentCps() > 1000.0) return 1L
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

    private fun performTapLike(mode: Int, highSpeed: Boolean) {
        when (mode) {
            Mode.SINGLE_TAP -> {
                val t = jitterPoint(cursorCenter())
                dispatchTapAt(t, tapDuration(highSpeed))
                recordClicks(1)
            }
            Mode.MULTI_POINT -> {
                // Reached only when no targets exist: tap the crosshair.
                val t = jitterPoint(cursorCenter())
                dispatchTapAt(t, tapDuration(highSpeed))
                recordClicks(1)
            }
            Mode.BURST -> {
                val base = cursorCenter()
                if (highSpeed) {
                    val t = jitterPoint(base)
                    dispatchTapAt(t, 1L)
                    recordClicks(1)
                } else {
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
