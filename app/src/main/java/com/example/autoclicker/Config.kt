package com.example.autoclicker

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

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
        "Multi-Point Sequence",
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

object Keys {
    const val PREFS = "autoclicker_prefs"
    const val INTERVAL_MS = "interval_ms"
    const val VALUE_TEXT = "value_text"
    const val UNIT_INDEX = "unit_index"
    const val CPS = "cps_value"
    const val MODE = "mode"
    const val SCROLL_DIR = "scroll_dir"
    const val SWIPE_MS = "swipe_ms"
    const val SWIPE_CURVED = "swipe_curved"
    const val SHAPE = "shape_index"
    const val SHAPE_SIZE = "shape_size"
    const val POINTS = "points"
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
}

data class AppConfig(
    val intervalMs: Long = 100L,
    val valueText: String = "100",
    val unitIndex: Int = 1,
    val cps: Int = 10,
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
    val drawPathRaw: String = "",
    val macroRaw: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("intervalMs", intervalMs)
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
        put("drawPathRaw", drawPathRaw)
    }

    fun applyTo(prefs: SharedPreferences) {
        prefs.edit()
            .putLong(Keys.INTERVAL_MS, intervalMs)
            .putString(Keys.VALUE_TEXT, valueText)
            .putInt(Keys.UNIT_INDEX, unitIndex)
            .putInt(Keys.CPS, cps.coerceIn(1, 9000))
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
            .putString(Keys.POINTS, pointsRaw)
            .putString(Keys.DRAW_PATH, drawPathRaw)
            .putString(Keys.MACRO, macroRaw)
            .apply()
    }

    companion object {
        fun from(prefs: SharedPreferences): AppConfig {
            val interval = prefs.getLong(Keys.INTERVAL_MS, 100L).coerceIn(1L, 604800000L)
            val fallbackCps = (1000.0 / interval.toDouble()).toInt().coerceIn(1, 9000)
            return AppConfig(
                intervalMs = interval,
                valueText = prefs.getString(Keys.VALUE_TEXT, null) ?: interval.toString(),
                unitIndex = prefs.getInt(Keys.UNIT_INDEX, 1).coerceIn(0, 6),
                cps = prefs.getInt(Keys.CPS, fallbackCps).coerceIn(1, 9000),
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
                drawPathRaw = prefs.getString(Keys.DRAW_PATH, "") ?: "",
                macroRaw = prefs.getString(Keys.MACRO, "") ?: ""
            )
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
        var s = String.format(java.util.Locale.US, "%.${maxDecimals}f", v)
        if (s.contains('.')) s = s.trimEnd('0').trimEnd('.')
        return s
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
        return AppConfig(
            intervalMs = o.optLong("intervalMs", d.intervalMs).coerceIn(1L, 604800000L),
            valueText = o.optString("valueText", d.valueText),
            unitIndex = o.optInt("unitIndex", d.unitIndex).coerceIn(0, 6),
            cps = o.optInt("cps", d.cps).coerceIn(1, 9000),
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
            pointsRaw = o.optString("pointsRaw", d.pointsRaw),
            drawPathRaw = o.optString("drawPathRaw", d.drawPathRaw),
            macroRaw = o.optString("macroRaw", d.macroRaw)
        )
    }
}
