package com.example.autoclicker

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class Pt(val x: Int, val y: Int)

object Mode {
    const val SINGLE_TAP = 0
    const val MULTI_POINT = 1
    const val SWIPE = 2
    const val DRAW = 3
    const val HOLD = 4
    const val BURST = 5
    const val PINCH = 6
    const val AUTO_SCROLL = 7
    const val SHAPE = 8
    const val MACRO = 9

    val names = arrayOf(
        "Single Tap",
        "Multi-Button Targets",
        "Swipe (straight / curved)",
        "Draw Path (freehand)",
        "Long Press / Hold",
        "Double / Triple Burst",
        "Pinch / Zoom (2 fingers)",
        "Auto-Scroll Directional",
        "Geometric Shape Pattern",
        "Record & Replay Macro"
    )
}

object AddMode {
    const val NORMAL = 0
    const val PLUS = 1
    const val SMART = 2
    val names = arrayOf("Normal — split 1/3", "Plus — proportional", "Smart AI — auto")
}

object ShapeMode {
    const val CIRCLE = 0
    const val SQUARE = 1
    const val TRIANGLE = 2
    const val STAR = 3
    const val ZIGZAG = 4
    const val SPIRAL = 5
    const val RANDOM_AREA = 6
    val names = arrayOf("Circle", "Square", "Triangle", "Star", "Zig-Zag", "Spiral", "Random Area")
}

object OverlayOrient {
    const val HORIZONTAL = 0
    const val VERTICAL = 1
    const val DIAGONAL = 2
    val names = arrayOf("Horizontal", "Vertical", "Diagonal")
}

object PanelSide {
    const val LEFT = 0
    const val RIGHT = 1
    val names = arrayOf("Left", "Right")
}

object OverlaySize {
    const val SMALL = 0
    const val MEDIUM = 1
    const val LARGE = 2
    val names = arrayOf("Small 75%", "Medium 100%", "Large 130%")
    val scales = doubleArrayOf(0.75, 1.0, 1.3)
}

/**
 * Real time units. All conversions are done in nanoseconds (Double), so tiny
 * units (ns / ps / fs) and very long units (weeks) are never rounded to ms
 * until Android's GestureDescription needs a millisecond gesture duration.
 */
object TimeUnits {
    const val NS = 0
    const val US = 1
    const val MS = 2
    const val S = 3
    const val MIN = 4
    const val H = 5
    const val D = 6
    const val WK = 7
    const val PS = 8
    const val FS = 9
    const val COUNT = 10

    val names = arrayOf(
        "Nanoseconds (ns)",
        "Microseconds (µs)",
        "Milliseconds (ms)",
        "Seconds (s)",
        "Minutes (min)",
        "Hours (h)",
        "Days (d)",
        "Weeks (wk)",
        "Picoseconds (ps)",
        "Femtoseconds (fs)"
    )

    val shortNames = arrayOf("ns", "µs", "ms", "s", "min", "h", "d", "wk", "ps", "fs")

    /** Nanoseconds in one unit. */
    val nsPerUnit = doubleArrayOf(
        1.0,
        1_000.0,
        1_000_000.0,
        1_000_000_000.0,
        60_000_000_000.0,
        3_600_000_000_000.0,
        86_400_000_000_000.0,
        604_800_000_000_000.0,
        0.001,
        0.000001
    )

    const val MIN_INTERVAL_NS = 0.000001 // 1 femtosecond
    const val MAX_INTERVAL_NS = 520.0 * 604_800_000_000_000.0 // 520 weeks
    const val MIN_CPS = 0.000001
    const val MAX_CPS = 1_000_000_000_000_000.0

    fun toNs(value: Double, unitIndex: Int): Double {
        val i = unitIndex.coerceIn(0, COUNT - 1)
        return value * nsPerUnit[i]
    }

    fun fromNs(ns: Double, unitIndex: Int): Double {
        val i = unitIndex.coerceIn(0, COUNT - 1)
        return ns / nsPerUnit[i]
    }

    fun label(unitIndex: Int): String = shortNames[unitIndex.coerceIn(0, COUNT - 1)]

    fun cpsFor(intervalNs: Double): Double {
        if (intervalNs <= 0.0 || intervalNs.isNaN() || intervalNs.isInfinite()) return 0.0
        return (1_000_000_000.0 / intervalNs).coerceIn(MIN_CPS, MAX_CPS)
    }

    fun intervalFor(cps: Double): Double {
        if (cps <= 0.0 || cps.isNaN() || cps.isInfinite()) return MAX_INTERVAL_NS
        return (1_000_000_000.0 / cps).coerceIn(MIN_INTERVAL_NS, MAX_INTERVAL_NS)
    }

    fun requiresAdvanced(unitIndex: Int): Boolean {
        val i = unitIndex.coerceIn(0, COUNT - 1)
        return i == NS || i == PS || i == FS
    }

    /** Picks the unit that displays this interval with a readable number. */
    fun bestUnitForNs(ns: Double): Int {
        return when {
            ns >= nsPerUnit[WK] -> WK
            ns >= nsPerUnit[D] -> D
            ns >= nsPerUnit[H] -> H
            ns >= nsPerUnit[MIN] -> MIN
            ns >= nsPerUnit[S] -> S
            ns >= nsPerUnit[MS] -> MS
            ns >= nsPerUnit[US] -> US
            ns >= nsPerUnit[NS] -> NS
            ns >= nsPerUnit[PS] -> PS
            else -> FS
        }
    }

    fun formatUnit(ns: Double, unitIndex: Int): String {
        val v = fromNs(ns, unitIndex)
        return ConfigUtil.formatValue(v) + " " + label(unitIndex)
    }

    fun describeConversions(ns: Double): String {
        val sb = StringBuilder()
        sb.append("ms ")
        sb.append(ConfigUtil.formatValue(ns / 1_000_000.0))
        sb.append(" · µs ")
        sb.append(ConfigUtil.formatValue(ns / 1_000.0))
        sb.append(" · ns ")
        sb.append(ConfigUtil.formatValue(ns))
        return sb.toString()
    }
}

object ReopenMethod {
    const val BUBBLE = 0
    const val VOLUME = 1
    const val NOTIFICATION = 2
    const val SHAKE = 3
    val names = arrayOf(
        "Floating bubble",
        "Volume button",
        "Notification",
        "Shake phone"
    )
    val descriptions = arrayOf(
        "A small draggable bubble stays on screen. Tap it to restore.",
        "Press Volume + or Volume − to restore the floating UI.",
        "An ongoing notification stays in the shade. Tap it to restore.",
        "Shake the phone to restore the floating UI (sensors required)."
    )
}

object TargetAction {
    const val TAP = 0
    const val SCROLL_UP = 1
    const val SCROLL_DOWN = 2
    const val SCROLL_LEFT = 3
    const val SCROLL_RIGHT = 4
    val names = arrayOf("Tap", "Scroll finger ↑", "Scroll finger ↓", "Scroll finger ←", "Scroll finger →")
    val shortNames = arrayOf("Tap", "Scroll ↑", "Scroll ↓", "Scroll ←", "Scroll →")

    fun name(action: Int): String = names[action.coerceIn(0, names.size - 1)]
    fun shortName(action: Int): String = shortNames[action.coerceIn(0, shortNames.size - 1)]

    /** Maps a target scroll action to the legacy swipe direction (0 up,1 down,2 left,3 right). */
    fun scrollDirection(action: Int): Int = when (action) {
        SCROLL_UP -> 0
        SCROLL_DOWN -> 1
        SCROLL_LEFT -> 2
        SCROLL_RIGHT -> 3
        else -> 0
    }
}

data class ClickTarget(
    val x: Int,
    val y: Int,
    /** 0 or less means "use the global CPS". */
    val cps: Double = 0.0,
    val action: Int = TargetAction.TAP
)

object TargetStore {
    const val MAX_TARGETS = 20

    fun load(prefs: SharedPreferences, defaultCps: Double): MutableList<ClickTarget> {
        val out = parse(prefs.getString(Keys.TARGETS, "")).toMutableList()
        if (out.isEmpty()) {
            val legacy = ConfigUtil.parsePoints(prefs.getString(Keys.POINTS, ""))
            if (legacy.isNotEmpty()) {
                legacy.take(MAX_TARGETS).forEach {
                    out.add(ClickTarget(it.x, it.y, defaultCps, TargetAction.TAP))
                }
                save(prefs, out)
            }
        }
        return out.take(MAX_TARGETS).toMutableList()
    }

    fun parse(raw: String?): List<ClickTarget> {
        val out = mutableListOf<ClickTarget>()
        if (raw.isNullOrBlank()) return out
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val x = o.optInt("x", -1)
                val y = o.optInt("y", -1)
                if (x < 0 || y < 0) continue
                val cps = o.optDouble("cps", 0.0)
                val safeCps = if (cps.isNaN() || cps.isInfinite() || cps < 0.0) 0.0 else cps.coerceAtMost(TimeUnits.MAX_CPS)
                out.add(ClickTarget(x, y, safeCps, o.optInt("action", TargetAction.TAP).coerceIn(0, TargetAction.names.size - 1)))
                if (out.size >= MAX_TARGETS) break
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun serialize(list: List<ClickTarget>): String {
        val arr = JSONArray()
        for (t in list.take(MAX_TARGETS)) {
            arr.put(
                JSONObject()
                    .put("x", t.x)
                    .put("y", t.y)
                    .put("cps", t.cps)
                    .put("action", t.action.coerceIn(0, TargetAction.names.size - 1))
            )
        }
        return arr.toString()
    }

    fun legacyPoints(raw: String?): String {
        val pts = parse(raw).map { Pt(it.x, it.y) }
        return ConfigUtil.serializePoints(pts)
    }

    fun save(prefs: SharedPreferences, list: List<ClickTarget>) {
        prefs.edit()
            .putString(Keys.TARGETS, serialize(list))
            .putString(Keys.POINTS, legacyPoints(serialize(list)))
            .apply()
    }

    fun cpsOf(t: ClickTarget, defaultCps: Double): Double =
        if (t.cps > 0.0) t.cps.coerceIn(TimeUnits.MIN_CPS, TimeUnits.MAX_CPS) else defaultCps

    fun totalCps(list: List<ClickTarget>, defaultCps: Double): Double {
        if (list.isEmpty()) return defaultCps
        var sum = 0.0
        for (t in list) sum += cpsOf(t, defaultCps)
        return sum
    }

    fun maxTargetCps(list: List<ClickTarget>, defaultCps: Double): Double {
        var m = 0.0
        for (t in list) m = maxOf(m, cpsOf(t, defaultCps))
        return m
    }

    fun shortSummary(list: List<ClickTarget>, defaultCps: Double): String {
        if (list.isEmpty()) return "0 buttons"
        val total = totalCps(list, defaultCps)
        val counts = LinkedHashMap<Double, Int>()
        for (t in list) {
            val c = ConfigUtil.roundCps(cpsOf(t, defaultCps))
            counts[c] = (counts[c] ?: 0) + 1
        }
        val parts = counts.entries.joinToString(" + ") { (c, n) ->
            "$n×${ConfigUtil.formatCps(c)} CPS"
        }
        return "${list.size} button${if (list.size == 1) "" else "s"} · $parts · total ${ConfigUtil.formatCps(total)} CPS"
    }
}

object Keys {
    const val PREFS = "autoclicker_prefs"
    const val INTERVAL_MS = "interval_ms"
    const val INTERVAL_NS = "interval_ns"
    const val UNITS_V2 = "units_v2"
    const val VALUE_TEXT = "value_text"
    const val UNIT_INDEX = "unit_index"
    const val CPS = "cps_value"
    const val CPS_D = "cps_double"
    const val MODE = "mode"
    const val SCROLL_DIR = "scroll_dir"
    const val SWIPE_MS = "swipe_ms"
    const val SWIPE_CURVED = "swipe_curved"
    const val SHAPE = "shape_index"
    const val SHAPE_SIZE = "shape_size"
    const val POINTS = "points"
    const val TARGETS = "targets_json"
    const val DRAW_PATH = "draw_path"
    const val MACRO = "macro_json"
    const val JITTER = "jitter_percent"
    const val MAX_CYCLES = "max_cycles"
    const val MAX_SECONDS = "max_seconds"
    const val LOW_BATTERY = "low_battery_stop"
    const val VOLUME_SHORTCUT = "volume_shortcut"
    const val ADD_MODE = "add_mode"
    const val TOUCH_RADIUS = "touch_radius"
    const val DURATION_JITTER = "duration_jitter"
    const val MICRO_PAUSE = "micro_pause"
    const val HOLD_MS = "hold_ms"
    const val BURST_COUNT = "burst_count"
    const val PINCH_IN = "pinch_in"
    const val TRIGGER_ENABLED = "trigger_enabled"
    const val TRIGGER_TOL = "trigger_tolerance"
    const val ORIENT = "overlay_orientation"
    const val PANEL_SIDE = "panel_side"
    const val PANEL_Y = "panel_y"
    const val OVERLAY_SIZE = "overlay_size"
    const val OPACITY = "overlay_opacity"
    const val GHOST = "ghost_mode"
    const val HUD = "hud_enabled"
    const val TARGET_X = "target_x"
    const val TARGET_Y = "target_y"
    const val PRESETS = "presets_json"
    const val PROFILE_NAME = "profile_name"
    const val APP_NAME = "app_display_name"
    const val PROFILE_AVATAR_URI = "profile_avatar_uri"
    const val PROFILE_AVATAR_EMOJI = "profile_avatar_emoji"
    const val ICON_STYLE = "icon_style"
    const val ADVANCED_VERIFIED = "advanced_verified"
    const val REOPEN_METHOD = "reopen_method"
    const val UI_CLOSED = "ui_closed"
    const val PANEL_RESET_VERSION = "panel_reset_version"
}

data class AppConfig(
    val intervalNs: Double = 100_000_000.0,
    val valueText: String = "100",
    val unitIndex: Int = TimeUnits.MS,
    val cps: Double = 10.0,
    val mode: Int = 0,
    val scrollDir: Int = 0,
    val swipeMs: Long = 300L,
    val swipeCurved: Boolean = false,
    val shape: Int = 0,
    val shapeSize: Int = 200,
    val jitter: Int = 0,
    val maxCycles: Int = 0,
    val maxSeconds: Int = 0,
    val lowBatteryStop: Boolean = true,
    val volumeShortcut: Boolean = true,
    val addMode: Int = 0,
    val touchRadius: Int = 0,
    val durationJitter: Int = 0,
    val microPause: Boolean = false,
    val holdMs: Int = 800,
    val burstCount: Int = 2,
    val pinchIn: Boolean = true,
    val triggerEnabled: Boolean = false,
    val triggerTolerance: Int = 24,
    val overlayOrientation: Int = 0,
    val overlaySize: Int = 1,
    val overlayOpacity: Int = 100,
    val ghostMode: Boolean = false,
    val hudEnabled: Boolean = true,
    val pointsRaw: String = "",
    val targetsRaw: String = "",
    val drawPathRaw: String = "",
    val macroRaw: String = ""
) {
    val intervalMs: Double get() = intervalNs / 1_000_000.0

    fun toJson(): JSONObject = JSONObject().apply {
        put("version", 2)
        put("intervalNs", intervalNs)
        put("intervalMs", intervalMs) // legacy readers
        put("valueText", valueText)
        put("unitIndex", unitIndex)
        put("cps", cps)
        put("mode", mode)
        put("scrollDir", scrollDir)
        put("swipeMs", swipeMs)
        put("swipeCurved", swipeCurved)
        put("shape", shape)
        put("shapeSize", shapeSize)
        put("jitter", jitter)
        put("maxCycles", maxCycles)
        put("maxSeconds", maxSeconds)
        put("lowBatteryStop", lowBatteryStop)
        put("volumeShortcut", volumeShortcut)
        put("addMode", addMode)
        put("touchRadius", touchRadius)
        put("durationJitter", durationJitter)
        put("microPause", microPause)
        put("holdMs", holdMs)
        put("burstCount", burstCount)
        put("pinchIn", pinchIn)
        put("triggerEnabled", triggerEnabled)
        put("triggerTolerance", triggerTolerance)
        put("overlayOrientation", overlayOrientation)
        put("overlaySize", overlaySize)
        put("overlayOpacity", overlayOpacity)
        put("ghostMode", ghostMode)
        put("hudEnabled", hudEnabled)
        put("pointsRaw", pointsRaw)
        put("targetsRaw", targetsRaw)
        put("drawPathRaw", drawPathRaw)
        put("macroRaw", macroRaw)
    }

    fun applyTo(prefs: SharedPreferences) {
        val safeNs = intervalNs.coerceIn(TimeUnits.MIN_INTERVAL_NS, TimeUnits.MAX_INTERVAL_NS)
        val derivedCps = TimeUnits.cpsFor(safeNs)
        val safeCps = if (cps > 0.0) TimeUnits.cpsFor(safeNs) else derivedCps
        val safeTargets = if (targetsRaw.isBlank() && pointsRaw.isNotBlank()) {
            val legacy = ConfigUtil.parsePoints(pointsRaw)
            val arr = JSONArray()
            for (p in legacy) {
                arr.put(JSONObject().put("x", p.x).put("y", p.y).put("cps", 0.0).put("action", TargetAction.TAP))
            }
            arr.toString()
        } else targetsRaw
        prefs.edit()
            .putLong(Keys.INTERVAL_MS, (safeNs / 1_000_000.0).roundToLong().coerceAtLeast(1L))
            .putString(Keys.INTERVAL_NS, safeNs.toString())
            .putBoolean(Keys.UNITS_V2, true)
            .putString(Keys.VALUE_TEXT, valueText)
            .putInt(Keys.UNIT_INDEX, unitIndex.coerceIn(0, TimeUnits.COUNT - 1))
            .putInt(Keys.CPS, safeCps.roundToInt().coerceIn(1, 100_000))
            .putString(Keys.CPS_D, safeCps.toString())
            .putInt(Keys.MODE, mode.coerceIn(0, Mode.names.size - 1))
            .putInt(Keys.SCROLL_DIR, scrollDir.coerceIn(0, 3))
            .putLong(Keys.SWIPE_MS, swipeMs.coerceIn(50, 5000))
            .putBoolean(Keys.SWIPE_CURVED, swipeCurved)
            .putInt(Keys.SHAPE, shape.coerceIn(0, ShapeMode.names.size - 1))
            .putInt(Keys.SHAPE_SIZE, shapeSize.coerceIn(20, 2000))
            .putInt(Keys.JITTER, jitter.coerceIn(0, 50))
            .putInt(Keys.MAX_CYCLES, maxCycles.coerceAtLeast(0))
            .putInt(Keys.MAX_SECONDS, maxSeconds.coerceAtLeast(0))
            .putBoolean(Keys.LOW_BATTERY, lowBatteryStop)
            .putBoolean(Keys.VOLUME_SHORTCUT, volumeShortcut)
            .putInt(Keys.ADD_MODE, addMode.coerceIn(0, 2))
            .putInt(Keys.TOUCH_RADIUS, touchRadius.coerceIn(0, 30))
            .putInt(Keys.DURATION_JITTER, durationJitter.coerceIn(0, 50))
            .putBoolean(Keys.MICRO_PAUSE, microPause)
            .putInt(Keys.HOLD_MS, holdMs.coerceIn(20, 10000))
            .putInt(Keys.BURST_COUNT, burstCount.coerceIn(2, 3))
            .putBoolean(Keys.PINCH_IN, pinchIn)
            .putBoolean(Keys.TRIGGER_ENABLED, triggerEnabled)
            .putInt(Keys.TRIGGER_TOL, triggerTolerance.coerceIn(0, 100))
            .putInt(Keys.ORIENT, overlayOrientation.coerceIn(0, 2))
            .putInt(Keys.OVERLAY_SIZE, overlaySize.coerceIn(0, 2))
            .putInt(Keys.OPACITY, overlayOpacity.coerceIn(20, 100))
            .putBoolean(Keys.GHOST, ghostMode)
            .putBoolean(Keys.HUD, hudEnabled)
            .putString(Keys.POINTS, if (pointsRaw.isBlank() && safeTargets.isNotBlank()) TargetStore.legacyPoints(safeTargets) else pointsRaw)
            .putString(Keys.TARGETS, safeTargets)
            .putString(Keys.DRAW_PATH, drawPathRaw)
            .putString(Keys.MACRO, macroRaw)
            .apply()
    }

    companion object {
        fun from(prefs: SharedPreferences): AppConfig {
            migrateUnits(prefs)
            val ns = prefs.getString(Keys.INTERVAL_NS, null)?.toDoubleOrNull()
                ?: (prefs.getLong(Keys.INTERVAL_MS, 100L).coerceAtLeast(1L) * 1_000_000.0)
            val safeNs = ns.coerceIn(TimeUnits.MIN_INTERVAL_NS, TimeUnits.MAX_INTERVAL_NS)
            val derivedCps = TimeUnits.cpsFor(safeNs)
            val cps = prefs.getString(Keys.CPS_D, null)?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: derivedCps
            val unitIndex = prefs.getInt(Keys.UNIT_INDEX, TimeUnits.MS).coerceIn(0, TimeUnits.COUNT - 1)
            val valueText = prefs.getString(Keys.VALUE_TEXT, null)
                ?: ConfigUtil.formatValue(TimeUnits.fromNs(safeNs, unitIndex))
            return AppConfig(
                intervalNs = safeNs,
                valueText = valueText,
                unitIndex = unitIndex,
                cps = cps.coerceIn(TimeUnits.MIN_CPS, TimeUnits.MAX_CPS),
                mode = prefs.getInt(Keys.MODE, Mode.SINGLE_TAP).coerceIn(0, Mode.names.size - 1),
                scrollDir = prefs.getInt(Keys.SCROLL_DIR, 0).coerceIn(0, 3),
                swipeMs = prefs.getLong(Keys.SWIPE_MS, 300L).coerceIn(50L, 5000L),
                swipeCurved = prefs.getBoolean(Keys.SWIPE_CURVED, false),
                shape = prefs.getInt(Keys.SHAPE, ShapeMode.CIRCLE).coerceIn(0, ShapeMode.names.size - 1),
                shapeSize = prefs.getInt(Keys.SHAPE_SIZE, 200).coerceIn(20, 2000),
                jitter = prefs.getInt(Keys.JITTER, 0).coerceIn(0, 50),
                maxCycles = prefs.getInt(Keys.MAX_CYCLES, 0).coerceAtLeast(0),
                maxSeconds = prefs.getInt(Keys.MAX_SECONDS, 0).coerceAtLeast(0),
                lowBatteryStop = prefs.getBoolean(Keys.LOW_BATTERY, true),
                volumeShortcut = prefs.getBoolean(Keys.VOLUME_SHORTCUT, true),
                addMode = prefs.getInt(Keys.ADD_MODE, AddMode.NORMAL).coerceIn(0, 2),
                touchRadius = prefs.getInt(Keys.TOUCH_RADIUS, 0).coerceIn(0, 30),
                durationJitter = prefs.getInt(Keys.DURATION_JITTER, 0).coerceIn(0, 50),
                microPause = prefs.getBoolean(Keys.MICRO_PAUSE, false),
                holdMs = prefs.getInt(Keys.HOLD_MS, 800).coerceIn(20, 10000),
                burstCount = prefs.getInt(Keys.BURST_COUNT, 2).coerceIn(2, 3),
                pinchIn = prefs.getBoolean(Keys.PINCH_IN, true),
                triggerEnabled = prefs.getBoolean(Keys.TRIGGER_ENABLED, false),
                triggerTolerance = prefs.getInt(Keys.TRIGGER_TOL, 24).coerceIn(0, 100),
                overlayOrientation = prefs.getInt(Keys.ORIENT, OverlayOrient.HORIZONTAL).coerceIn(0, 2),
                overlaySize = prefs.getInt(Keys.OVERLAY_SIZE, OverlaySize.MEDIUM).coerceIn(0, 2),
                overlayOpacity = prefs.getInt(Keys.OPACITY, 100).coerceIn(20, 100),
                ghostMode = prefs.getBoolean(Keys.GHOST, false),
                hudEnabled = prefs.getBoolean(Keys.HUD, true),
                pointsRaw = prefs.getString(Keys.POINTS, "") ?: "",
                targetsRaw = prefs.getString(Keys.TARGETS, "") ?: "",
                drawPathRaw = prefs.getString(Keys.DRAW_PATH, "") ?: "",
                macroRaw = prefs.getString(Keys.MACRO, "") ?: ""
            )
        }

        /** Converts v1.2.x prefs (7 units, index 0=µs…6=wk) to the 10-unit schema. */
        fun migrateUnits(prefs: SharedPreferences) {
            if (prefs.getBoolean(Keys.UNITS_V2, false)) return
            val oldUnit = prefs.getInt(Keys.UNIT_INDEX, 1).coerceIn(0, 6)
            val newUnit = (oldUnit + 1).coerceIn(0, TimeUnits.COUNT - 1)
            val oldValue = prefs.getString(Keys.VALUE_TEXT, null)?.toDoubleOrNull()
            val oldMs = prefs.getLong(Keys.INTERVAL_MS, 100L).coerceAtLeast(1L)
            val ns = if (oldValue != null && oldValue > 0.0) {
                oldValue * TimeUnits.nsPerUnit[newUnit]
            } else {
                oldMs * 1_000_000.0
            }.coerceIn(TimeUnits.MIN_INTERVAL_NS, TimeUnits.MAX_INTERVAL_NS)
            val cps = TimeUnits.cpsFor(ns)
            prefs.edit()
                .putBoolean(Keys.UNITS_V2, true)
                .putInt(Keys.UNIT_INDEX, newUnit)
                .putString(Keys.INTERVAL_NS, ns.toString())
                .putString(Keys.CPS_D, cps.toString())
                .apply()
        }
    }
}

object ConfigUtil {
    fun parsePoints(raw: String?): List<Pt> {
        val out = mutableListOf<Pt>()
        if (raw.isNullOrBlank()) return out
        for (part in raw.split(';')) {
            val bits = part.split(',')
            if (bits.size == 2) {
                val x = bits[0].trim().toIntOrNull()
                val y = bits[1].trim().toIntOrNull()
                if (x != null && y != null) out.add(Pt(x, y))
            }
        }
        return out
    }

    fun serializePoints(points: List<Pt>): String =
        points.joinToString(";") { "${it.x},${it.y}" }

    fun formatNumber(v: Double, maxDecimals: Int): String {
        if (v.isNaN() || v.isInfinite()) return "0"
        var s = String.format(Locale.US, "%.${maxDecimals}f", v)
        if (s.contains('.')) s = s.trimEnd('0').trimEnd('.')
        return s
    }

    fun formatValue(v: Double): String {
        if (v.isNaN() || v.isInfinite()) return "0"
        if (v == 0.0) return "0"
        val a = kotlin.math.abs(v)
        if (a >= 1_000_000_000.0 || a < 0.000001) {
            var s = String.format(Locale.US, "%.4e", v)
            s = s.replace("e+0", "e").replace("e-0", "e-").replace("e+", "e")
            return s
        }
        return formatNumber(v, 9)
    }

    fun roundCps(v: Double): Double {
        return when {
            v >= 1000.0 -> kotlin.math.round(v)
            v >= 100.0 -> (kotlin.math.round(v * 10.0) / 10.0)
            v >= 1.0 -> (kotlin.math.round(v * 100.0) / 100.0)
            else -> (kotlin.math.round(v * 10000.0) / 10000.0)
        }
    }

    fun formatCps(v: Double): String {
        if (v.isNaN() || v.isInfinite()) return "0"
        val a = kotlin.math.abs(v)
        if (a >= 1_000_000.0 || (a > 0.0 && a < 0.0001)) return formatValue(v)
        return when {
            a >= 1000.0 -> formatNumber(v, 1)
            a >= 100.0 -> formatNumber(v, 2)
            a >= 1.0 -> formatNumber(v, 3)
            else -> formatNumber(v, 4)
        }
    }
}

data class RecStroke(val points: List<Pt>, val delayMs: Long, val durationMs: Long)

object MacroUtil {
    fun parse(raw: String?): List<RecStroke> {
        val out = mutableListOf<RecStroke>()
        if (raw.isNullOrBlank()) return out
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val pa = o.optJSONArray("points") ?: continue
                val pts = mutableListOf<Pt>()
                for (j in 0 until pa.length()) {
                    val p = pa.optJSONArray(j) ?: continue
                    pts.add(Pt(p.optInt(0), p.optInt(1)))
                }
                if (pts.isNotEmpty()) {
                    out.add(
                        RecStroke(
                            pts,
                            o.optLong("delay", 0L).coerceAtLeast(0L),
                            o.optLong("duration", 60L).coerceAtLeast(1L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun serialize(strokes: List<RecStroke>): String {
        val arr = JSONArray()
        for (s in strokes) {
            val o = JSONObject()
            o.put("delay", s.delayMs)
            o.put("duration", s.durationMs)
            val pa = JSONArray()
            for (p in s.points) pa.put(JSONArray().put(p.x).put(p.y))
            o.put("points", pa)
            arr.put(o)
        }
        return arr.toString()
    }
}

data class Preset(val name: String, val config: AppConfig)

object PresetStore {
    fun load(prefs: SharedPreferences): MutableList<Preset> {
        val out = mutableListOf<Preset>()
        val raw = prefs.getString(Keys.PRESETS, "") ?: ""
        if (raw.isBlank()) return out
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name").ifBlank { "Preset ${i + 1}" }
                val cfg = o.optJSONObject("config") ?: continue
                out.add(Preset(name, jsonToConfig(cfg)))
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun saveAll(prefs: SharedPreferences, list: List<Preset>) {
        val arr = JSONArray()
        for (p in list) {
            val o = JSONObject()
            o.put("name", p.name)
            o.put("config", p.config.toJson())
            arr.put(o)
        }
        prefs.edit().putString(Keys.PRESETS, arr.toString()).apply()
    }

    fun exportJson(prefs: SharedPreferences): String {
        val arr = JSONArray()
        for (p in load(prefs)) {
            val o = JSONObject()
            o.put("name", p.name)
            o.put("config", p.config.toJson())
            arr.put(o)
        }
        return arr.toString(2)
    }

    fun importJson(prefs: SharedPreferences, raw: String): Int {
        val existing = load(prefs)
        var added = 0
        val arr = JSONArray(raw)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val cfgObj = o.optJSONObject("config") ?: continue
            val name = o.optString("name").ifBlank { "Imported ${existing.size + 1}" }
            val cfg = jsonToConfig(cfgObj)
            val idx = existing.indexOfFirst { it.name.equals(name, ignoreCase = true) }
            if (idx >= 0) existing[idx] = Preset(name, cfg)
            else existing.add(Preset(name, cfg))
            added++
        }
        saveAll(prefs, existing)
        return added
    }

    private fun jsonToConfig(o: JSONObject): AppConfig {
        val d = AppConfig()
        val hasNewTiming = o.has("intervalNs")
        // Legacy presets used 7 units: 0=µs,1=ms,2=s,3=min,4=h,5=d,6=wk.
        val unitIndex = if (hasNewTiming) {
            o.optInt("unitIndex", d.unitIndex).coerceIn(0, TimeUnits.COUNT - 1)
        } else {
            (o.optInt("unitIndex", 1).coerceIn(0, 6) + 1).coerceIn(0, TimeUnits.COUNT - 1)
        }
        val legacyValue = o.optString("valueText", "").toDoubleOrNull()
        val intervalNs = if (hasNewTiming) {
            o.optDouble("intervalNs", d.intervalNs)
        } else if (legacyValue != null && legacyValue > 0.0) {
            TimeUnits.toNs(legacyValue, unitIndex)
        } else {
            o.optDouble("intervalMs", 100.0) * 1_000_000.0
        }.coerceIn(TimeUnits.MIN_INTERVAL_NS, TimeUnits.MAX_INTERVAL_NS)
        val cps = o.optDouble("cps", TimeUnits.cpsFor(intervalNs)).let {
            if (it.isNaN() || it <= 0.0) TimeUnits.cpsFor(intervalNs) else it
        }
        val valueText = o.optString("valueText", "").ifBlank {
            ConfigUtil.formatValue(TimeUnits.fromNs(intervalNs, unitIndex))
        }
        return AppConfig(
            intervalNs = intervalNs,
            valueText = valueText,
            unitIndex = unitIndex,
            cps = cps.coerceIn(TimeUnits.MIN_CPS, TimeUnits.MAX_CPS),
            mode = o.optInt("mode", d.mode).coerceIn(0, Mode.names.size - 1),
            scrollDir = o.optInt("scrollDir", d.scrollDir).coerceIn(0, 3),
            swipeMs = o.optLong("swipeMs", d.swipeMs).coerceIn(50L, 5000L),
            swipeCurved = o.optBoolean("swipeCurved", d.swipeCurved),
            shape = o.optInt("shape", d.shape).coerceIn(0, ShapeMode.names.size - 1),
            shapeSize = o.optInt("shapeSize", d.shapeSize).coerceIn(20, 2000),
            jitter = o.optInt("jitter", d.jitter).coerceIn(0, 50),
            maxCycles = o.optInt("maxCycles", d.maxCycles).coerceAtLeast(0),
            maxSeconds = o.optInt("maxSeconds", d.maxSeconds).coerceAtLeast(0),
            lowBatteryStop = o.optBoolean("lowBatteryStop", d.lowBatteryStop),
            volumeShortcut = o.optBoolean("volumeShortcut", d.volumeShortcut),
            addMode = o.optInt("addMode", d.addMode).coerceIn(0, 2),
            touchRadius = o.optInt("touchRadius", d.touchRadius).coerceIn(0, 30),
            durationJitter = o.optInt("durationJitter", d.durationJitter).coerceIn(0, 50),
            microPause = o.optBoolean("microPause", d.microPause),
            holdMs = o.optInt("holdMs", d.holdMs).coerceIn(20, 10000),
            burstCount = o.optInt("burstCount", d.burstCount).coerceIn(2, 3),
            pinchIn = o.optBoolean("pinchIn", d.pinchIn),
            triggerEnabled = o.optBoolean("triggerEnabled", d.triggerEnabled),
            triggerTolerance = o.optInt("triggerTolerance", d.triggerTolerance).coerceIn(0, 100),
            overlayOrientation = o.optInt("overlayOrientation", d.overlayOrientation).coerceIn(0, 2),
            overlaySize = o.optInt("overlaySize", d.overlaySize).coerceIn(0, 2),
            overlayOpacity = o.optInt("overlayOpacity", d.overlayOpacity).coerceIn(20, 100),
            ghostMode = o.optBoolean("ghostMode", d.ghostMode),
            hudEnabled = o.optBoolean("hudEnabled", d.hudEnabled),
            pointsRaw = o.optString("pointsRaw", ""),
            targetsRaw = o.optString("targetsRaw", ""),
            drawPathRaw = o.optString("drawPathRaw", ""),
            macroRaw = o.optString("macroRaw", "")
        )
    }
}

/** Advanced verification for >300 CPS and ns / ps / fs timing. */
object Advanced {
    const val CPS_LIMIT = 300.0

    fun needsVerification(cps: Double, intervalNs: Double, unitIndex: Int, targetCps: Double = 0.0): Boolean {
        val peak = maxOf(cps, targetCps)
        if (peak > CPS_LIMIT) return true
        if (TimeUnits.requiresAdvanced(unitIndex)) return true
        return false
    }

    fun isAdvancedPhone(ctx: Context): Boolean {
        return try {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
            val cores = Runtime.getRuntime().availableProcessors()
            var refresh = 60f
            try {
                val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
                val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
                if (display != null) refresh = display.refreshRate
            } catch (_: Exception) {
            }
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val ramGb = mi.totalMem.toDouble() / (1024.0 * 1024.0 * 1024.0)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.isLowRamDevice &&
                cores >= 8 && refresh >= 90f && ramGb >= 5.0
        } catch (_: Exception) {
            false
        }
    }

    fun isAllowed(ctx: Context, prefs: SharedPreferences): Boolean =
        prefs.getBoolean(Keys.ADVANCED_VERIFIED, false) || isAdvancedPhone(ctx)

    fun statusLine(ctx: Context, prefs: SharedPreferences): String {
        val adv = isAdvancedPhone(ctx)
        val manual = prefs.getBoolean(Keys.ADVANCED_VERIFIED, false)
        val state = when {
            adv -> "AUTO — advanced phone detected"
            manual -> "VERIFIED — manual check completed"
            else -> "REQUIRED for >300 CPS and ns / ps / fs"
        }
        return "Advanced mode: $state"
    }

    fun reason(cps: Double, intervalNs: Double, unitIndex: Int, targetCps: Double = 0.0): String {
        val reasons = mutableListOf<String>()
        if (maxOf(cps, targetCps) > CPS_LIMIT) reasons.add("CPS above 300 (${ConfigUtil.formatCps(maxOf(cps, targetCps))} CPS)")
        if (TimeUnits.requiresAdvanced(unitIndex)) reasons.add("sub-microsecond unit (${TimeUnits.label(unitIndex)})")
        if (reasons.isEmpty()) reasons.add("advanced timing")
        val interval = TimeUnits.formatUnit(intervalNs, TimeUnits.bestUnitForNs(intervalNs))
        return reasons.joinToString(" + ") + " · interval $interval. " +
            "Android accessibility gestures are queued by the system, so measured Real CPS can be lower than the target."
    }
}
