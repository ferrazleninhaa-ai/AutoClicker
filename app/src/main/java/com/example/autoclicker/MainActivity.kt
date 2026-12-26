package com.example.autoclicker

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.roundToLong

class MainActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var intervalInput: EditText
    private lateinit var unitSpinner: Spinner
    private lateinit var cpsValueText: TextView
    private lateinit var cpsSeekBar: SeekBar
    private lateinit var cpsInput: EditText
    private lateinit var cpsChipRow: LinearLayout
    private lateinit var cpsInfoText: TextView
    private lateinit var jitterInput: EditText
    private lateinit var maxCyclesInput: EditText
    private lateinit var maxSecondsInput: EditText
    private lateinit var lowBatteryCheck: CheckBox
    private lateinit var volumeShortcutCheck: CheckBox
    private lateinit var touchRadiusInput: EditText
    private lateinit var durationJitterInput: EditText
    private lateinit var microPauseCheck: CheckBox
    private lateinit var modeSpinner: Spinner
    private lateinit var directionSection: View
    private lateinit var directionGroup: android.widget.RadioGroup
    private lateinit var radioScrollUp: RadioButton
    private lateinit var radioScrollDown: RadioButton
    private lateinit var radioScrollLeft: RadioButton
    private lateinit var radioScrollRight: RadioButton
    private lateinit var swipeDurationInput: EditText
    private lateinit var swipeCurvedCheck: CheckBox
    private lateinit var shapeSection: View
    private lateinit var shapeSpinner: Spinner
    private lateinit var shapeSizeInput: EditText
    private lateinit var holdSection: View
    private lateinit var holdMsInput: EditText
    private lateinit var burstSection: View
    private lateinit var burstSpinner: Spinner
    private lateinit var pinchSection: View
    private lateinit var pinchSpinner: Spinner
    private lateinit var drawSection: View
    private lateinit var recordDrawButton: Button
    private lateinit var drawStatusText: TextView
    private lateinit var macroSection: View
    private lateinit var recordMacroButton: Button
    private lateinit var clearMacroButton: Button
    private lateinit var macroStatusText: TextView
    private lateinit var addModeSpinner: Spinner
    private lateinit var pixelTriggerCheck: CheckBox
    private lateinit var triggerToleranceInput: EditText
    private lateinit var presetSpinner: Spinner
    private lateinit var savePresetButton: Button
    private lateinit var loadPresetButton: Button
    private lateinit var renamePresetButton: Button
    private lateinit var deletePresetButton: Button
    private lateinit var exportPresetButton: Button
    private lateinit var importPresetButton: Button

    private val unitNames = arrayOf(
        "Microseconds (µs)",
        "Milliseconds (ms)",
        "Seconds (s)",
        "Minutes (min)",
        "Hours (h)",
        "Days (d)",
        "Weeks (wk)"
    )
    private val unitFactorMs = doubleArrayOf(
        0.001,
        1.0,
        1000.0,
        60_000.0,
        3_600_000.0,
        86_400_000.0,
        604_800_000.0
    )
    private val burstNames = arrayOf("Double burst (2×)", "Triple burst (3×)")
    private val pinchNames = arrayOf("Zoom in (spread fingers)", "Zoom out (pinch fingers)")

    private var suppressIntervalEvents = false
    private var updatingCpsUi = false
    private var presets: MutableList<Preset> = mutableListOf()

    @Volatile
    private var updateCheckInProgress = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        val root = findViewById<View>(R.id.rootBg)
        root.background = TextureDrawable(resources.displayMetrics.density)

        statusText = findViewById(R.id.statusText)
        intervalInput = findViewById(R.id.intervalInput)
        unitSpinner = findViewById(R.id.unitSpinner)
        cpsValueText = findViewById(R.id.cpsValueText)
        cpsSeekBar = findViewById(R.id.cpsSeekBar)
        cpsInput = findViewById(R.id.cpsInput)
        cpsChipRow = findViewById(R.id.cpsChipRow)
        cpsInfoText = findViewById(R.id.cpsInfoText)
        jitterInput = findViewById(R.id.jitterInput)
        maxCyclesInput = findViewById(R.id.maxCyclesInput)
        maxSecondsInput = findViewById(R.id.maxSecondsInput)
        lowBatteryCheck = findViewById(R.id.lowBatteryCheck)
        volumeShortcutCheck = findViewById(R.id.volumeShortcutCheck)
        touchRadiusInput = findViewById(R.id.touchRadiusInput)
        durationJitterInput = findViewById(R.id.durationJitterInput)
        microPauseCheck = findViewById(R.id.microPauseCheck)
        modeSpinner = findViewById(R.id.modeSpinner)
        directionSection = findViewById(R.id.directionSection)
        directionGroup = findViewById(R.id.directionGroup)
        radioScrollUp = findViewById(R.id.radioScrollUp)
        radioScrollDown = findViewById(R.id.radioScrollDown)
        radioScrollLeft = findViewById(R.id.radioScrollLeft)
        radioScrollRight = findViewById(R.id.radioScrollRight)
        swipeDurationInput = findViewById(R.id.swipeDurationInput)
        swipeCurvedCheck = findViewById(R.id.swipeCurvedCheck)
        shapeSection = findViewById(R.id.shapeSection)
        shapeSpinner = findViewById(R.id.shapeSpinner)
        shapeSizeInput = findViewById(R.id.shapeSizeInput)
        holdSection = findViewById(R.id.holdSection)
        holdMsInput = findViewById(R.id.holdMsInput)
        burstSection = findViewById(R.id.burstSection)
        burstSpinner = findViewById(R.id.burstSpinner)
        pinchSection = findViewById(R.id.pinchSection)
        pinchSpinner = findViewById(R.id.pinchSpinner)
        drawSection = findViewById(R.id.drawSection)
        recordDrawButton = findViewById(R.id.recordDrawButton)
        drawStatusText = findViewById(R.id.drawStatusText)
        macroSection = findViewById(R.id.macroSection)
        recordMacroButton = findViewById(R.id.recordMacroButton)
        clearMacroButton = findViewById(R.id.clearMacroButton)
        macroStatusText = findViewById(R.id.macroStatusText)
        addModeSpinner = findViewById(R.id.addModeSpinner)
        pixelTriggerCheck = findViewById(R.id.pixelTriggerCheck)
        triggerToleranceInput = findViewById(R.id.triggerToleranceInput)
        presetSpinner = findViewById(R.id.presetSpinner)
        savePresetButton = findViewById(R.id.savePresetButton)
        loadPresetButton = findViewById(R.id.loadPresetButton)
        renamePresetButton = findViewById(R.id.renamePresetButton)
        deletePresetButton = findViewById(R.id.deletePresetButton)
        exportPresetButton = findViewById(R.id.exportPresetButton)
        importPresetButton = findViewById(R.id.importPresetButton)

        styleNeon()
        setupSpinners()
        setupCpsPanel()
        setupListeners()
        ensureDefaultPresets()
        populateFromPrefs()
        refreshPresets(0)

        checkForUpdates(silent = true)
    }

    private fun styleNeon() {
        val cards = listOf(
            R.id.cpsCard, R.id.timingCard, R.id.humanCard, R.id.modeCard,
            R.id.smartAddCard, R.id.pixelCard, R.id.presetCard
        )
        for (id in cards) {
            findViewById<View>(id).background = Neon.card(this)
        }
        cpsValueText.setTextColor(Neon.GREEN)
        val cpsTitle = findViewById<TextView>(R.id.cpsValueText)
        cpsTitle.setTextColor(Neon.GREEN)
        val cpsSeek = cpsSeekBar
        cpsSeek.progressTintList = android.content.res.ColorStateList.valueOf(Neon.CYAN)
        cpsSeek.thumbTintList = android.content.res.ColorStateList.valueOf(Neon.MAGENTA)
        buildCpsChips()
    }

    private fun buildCpsChips() {
        cpsChipRow.removeAllViews()
        val presets = intArrayOf(10, 50, 100, 500, 1000, 5000, 9000)
        val density = resources.displayMetrics.density
        for (v in presets) {
            val chip = TextView(this).apply {
                text = if (v >= 1000) "${v / 1000}.${(v % 1000) / 100}K" else v.toString()
                if (v == 1000 || v == 5000 || v == 9000) text = v.toString()
                textSize = 12f
                setTextColor(Neon.CYAN)
                gravity = android.view.Gravity.CENTER
                setPadding(
                    (10 * density).toInt(), (5 * density).toInt(),
                    (10 * density).toInt(), (5 * density).toInt()
                )
                background = Neon.card(this@MainActivity, ColorUtil.DARK_CHIP, Neon.STROKE, 18f)
                setOnClickListener {
                    updatingCpsUi = true
                    cpsInput.setText(v.toString())
                    updatingCpsUi = false
                    setCpsFromControl(v, updateInputField = false)
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.marginEnd = (6 * density).toInt()
            cpsChipRow.addView(chip, lp)
        }
    }

    private object ColorUtil {
        val DARK_CHIP = android.graphics.Color.parseColor("#0B1224")
    }

    private fun setupSpinners() {
        setupSpinner(unitSpinner, unitNames)
        setupSpinner(modeSpinner, Mode.names)
        setupSpinner(shapeSpinner, ShapeMode.names)
        setupSpinner(burstSpinner, burstNames)
        setupSpinner(pinchSpinner, pinchNames)
        setupSpinner(addModeSpinner, AddMode.names)

        modeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                applyModeVisibility(position)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        unitSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (!suppressIntervalEvents) recalcCpsFromInterval()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun setupSpinner(spinner: Spinner, items: Array<String>) {
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, items)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
    }

    private fun setupCpsPanel() {
        cpsSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser || updatingCpsUi) return
                val cps = cpsFromSeek(progress)
                setCpsFromControl(cps, updateInputField = true)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        intervalInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (!suppressIntervalEvents && !updatingCpsUi) recalcCpsFromInterval()
            }
        })

        cpsInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (updatingCpsUi) return
                val text = s?.toString()?.trim() ?: return
                if (text.isEmpty()) return
                val v = text.toIntOrNull() ?: return
                if (v in 1..9000) {
                    setCpsFromControl(v, updateInputField = false)
                }
            }
        })
    }

    private fun cpsFromSeek(progress: Int): Int {
        val p = progress.coerceIn(0, 1000)
        if (p <= 0) return 1
        val v = exp(ln(9000.0) * p / 1000.0)
        return v.roundToInt().coerceIn(1, 9000)
    }

    private fun seekFromCps(cps: Int): Int {
        if (cps <= 1) return 0
        val p = ln(cps.toDouble().coerceIn(1.0, 9000.0)) / ln(9000.0) * 1000.0
        return p.roundToInt().coerceIn(0, 1000)
    }

    private fun setCpsFromControl(cps: Int, updateInputField: Boolean) {
        val c = cps.coerceIn(1, 9000)
        updatingCpsUi = true
        if (updateInputField) {
            cpsInput.setText(c.toString())
            cpsInput.setSelection(cpsInput.text.length)
        }
        cpsValueText.text = "$c CPS"
        val targetProgress = seekFromCps(c)
        if (cpsSeekBar.progress != targetProgress) cpsSeekBar.progress = targetProgress
        updatingCpsUi = false

        val ms = 1000.0 / c
        suppressIntervalEvents = true
        unitSpinner.setSelection(1)
        intervalInput.setText(ConfigUtil.formatNumber(ms, 3))
        suppressIntervalEvents = false
        updateCpsInfo(c)
    }

    private fun recalcCpsFromInterval() {
        val raw = intervalInput.text.toString().trim().replace(',', '.')
        val value = raw.toDoubleOrNull() ?: return
        if (value <= 0.0) return
        val idx = unitSpinner.selectedItemPosition.coerceIn(0, unitNames.size - 1)
        val ms = value * unitFactorMs[idx]
        if (ms <= 0.0) return
        val cps = (1000.0 / ms).roundToInt().coerceIn(1, 9000)
        updatingCpsUi = true
        cpsInput.setText(cps.toString())
        cpsValueText.text = "$cps CPS"
        val p = seekFromCps(cps)
        if (cpsSeekBar.progress != p) cpsSeekBar.progress = p
        updatingCpsUi = false
        updateCpsInfo(cps)
    }

    private fun updateCpsInfo(cps: Int) {
        val ms = 1000.0 / cps.coerceIn(1, 9000)
        val b = StringBuilder()
        if (cps > 1000) {
            b.append("Turbo burst: ")
            b.append(ConfigUtil.formatNumber(cps / 1000.0, 2))
            b.append(" taps per 1 ms tick · ")
            b.append(cps).append(" CPS")
        } else {
            b.append("Interval: ")
            b.append(ConfigUtil.formatNumber(ms, 3))
            b.append(" ms · 1 tap per cycle")
        }
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val pts = ConfigUtil.parsePoints(prefs.getString(Keys.POINTS, "")).size
        if (pts > 0) {
            b.append("\nTargets: ").append(pts).append(" · loop ")
            b.append(ConfigUtil.formatNumber(ms * pts, 1)).append(" ms (")
            b.append(pts).append(" taps/loop)")
        }
        cpsInfoText.text = b.toString()
    }

    private fun setupListeners() {
        findViewById<Button>(R.id.enableButton).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<Button>(R.id.saveButton).setOnClickListener {
            persistSettings(showToast = true)
        }
        findViewById<Button>(R.id.checkUpdateButton).setOnClickListener {
            checkForUpdates(silent = false)
        }
        recordDrawButton.setOnClickListener {
            val svc = AutoClickService.instance
            if (svc == null) {
                Toast.makeText(this, "Enable the accessibility service first", Toast.LENGTH_SHORT).show()
            } else {
                svc.startRecorder(AutoClickService.RECORDER_DRAW)
            }
        }
        recordMacroButton.setOnClickListener {
            val svc = AutoClickService.instance
            if (svc == null) {
                Toast.makeText(this, "Enable the accessibility service first", Toast.LENGTH_SHORT).show()
            } else {
                svc.startRecorder(AutoClickService.RECORDER_MACRO)
            }
        }
        clearMacroButton.setOnClickListener {
            getSharedPreferences(Keys.PREFS, MODE_PRIVATE).edit().putString(Keys.MACRO, "").apply()
            updateDrawMacroStatus()
            Toast.makeText(this, "Recorded macro cleared", Toast.LENGTH_SHORT).show()
        }

        savePresetButton.setOnClickListener {
            val defaultName = "Preset ${presets.size + 1}"
            showTextDialog("Save profile", "Profile name", defaultName) { name ->
                if (name.isBlank()) return@showTextDialog
                if (!persistSettings(showToast = false)) return@showTextDialog
                val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
                val list = PresetStore.load(prefs)
                val cfg = AppConfig.from(prefs)
                val idx = list.indexOfFirst { it.name.equals(name, ignoreCase = true) }
                if (idx >= 0) list[idx] = Preset(name, cfg) else list.add(Preset(name, cfg))
                PresetStore.saveAll(prefs, list)
                refreshPresets((if (idx >= 0) idx else list.size - 1).coerceAtLeast(0))
                Toast.makeText(this, "Profile saved: $name", Toast.LENGTH_SHORT).show()
            }
        }
        loadPresetButton.setOnClickListener {
            val pos = presetSpinner.selectedItemPosition
            val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
            val list = PresetStore.load(prefs)
            if (pos !in list.indices) {
                Toast.makeText(this, "No profile selected", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val p = list[pos]
            p.config.applyTo(prefs)
            AutoClickService.instance?.onPrefsChanged()
            populateFromPrefs()
            Toast.makeText(this, "Loaded: ${p.name}", Toast.LENGTH_SHORT).show()
        }
        renamePresetButton.setOnClickListener {
            val pos = presetSpinner.selectedItemPosition
            val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
            val list = PresetStore.load(prefs)
            if (pos !in list.indices) {
                Toast.makeText(this, "No profile selected", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            showTextDialog("Rename profile", "New name", list[pos].name) { newName ->
                if (newName.isBlank()) return@showTextDialog
                list[pos] = list[pos].copy(name = newName)
                PresetStore.saveAll(prefs, list)
                refreshPresets(pos)
                Toast.makeText(this, "Renamed to $newName", Toast.LENGTH_SHORT).show()
            }
        }
        deletePresetButton.setOnClickListener {
            val pos = presetSpinner.selectedItemPosition
            val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
            val list = PresetStore.load(prefs)
            if (pos !in list.indices) {
                Toast.makeText(this, "No profile selected", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            AlertDialog.Builder(this)
                .setTitle("Delete profile?")
                .setMessage("Delete \"${list[pos].name}\"?")
                .setPositiveButton("Delete") { _, _ ->
                    val removed = list.removeAt(pos)
                    PresetStore.saveAll(prefs, list)
                    refreshPresets(pos.coerceAtMost((list.size - 1).coerceAtLeast(0)))
                    Toast.makeText(this, "Deleted: ${removed.name}", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        exportPresetButton.setOnClickListener {
            val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
            val json = PresetStore.exportJson(prefs)
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("AutoClicker presets", json))
            Toast.makeText(this, "Exported ${PresetStore.load(prefs).size} profile(s) to clipboard", Toast.LENGTH_LONG).show()
        }
        importPresetButton.setOnClickListener {
            val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip
            val raw = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(this).toString() else ""
            if (raw.isBlank()) {
                Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            try {
                val obj = JSONObject(raw)
                val arr = JSONArray().put(obj)
                val n = PresetStore.importJson(prefs, arr.toString())
                refreshPresets(0)
                Toast.makeText(this, "Imported $n profile(s)", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                try {
                    val n = PresetStore.importJson(prefs, raw)
                    refreshPresets(0)
                    Toast.makeText(this, "Imported $n profile(s)", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                    Toast.makeText(this, "Clipboard does not contain valid preset JSON", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun showTextDialog(title: String, hint: String, initial: String, onOk: (String) -> Unit) {
        val edit = EditText(this).apply {
            this.hint = hint
            setText(initial)
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(edit)
            .setPositiveButton("OK") { _, _ -> onOk(edit.text.toString().trim()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun ensureDefaultPresets() {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        if (prefs.contains(Keys.PRESETS)) return
        val turbo = AppConfig(
            intervalMs = 1L, valueText = "0.111", unitIndex = 1, cps = 9000,
            mode = Mode.SINGLE_TAP, touchRadius = 2, maxCycles = 0
        )
        val farm = AppConfig(
            intervalMs = 100L, valueText = "100", unitIndex = 1, cps = 10,
            mode = Mode.MULTI_POINT, jitter = 8, touchRadius = 8,
            durationJitter = 12, microPause = true, addMode = AddMode.SMART
        )
        val scroll = AppConfig(
            intervalMs = 200L, valueText = "200", unitIndex = 1, cps = 5,
            mode = Mode.AUTO_SCROLL, scrollDir = 0
        )
        PresetStore.saveAll(
            prefs,
            listOf(Preset("Turbo 9000 CPS", turbo), Preset("Farm AFK", farm), Preset("Leitura Auto-Scroll", scroll))
        )
    }

    private fun refreshPresets(selectIndex: Int) {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        presets = PresetStore.load(prefs)
        val names = presets.map { it.name }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, names)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        presetSpinner.adapter = adapter
        if (names.isNotEmpty()) {
            presetSpinner.setSelection(selectIndex.coerceIn(0, names.size - 1))
        }
    }

    private fun populateFromPrefs() {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val cfg = AppConfig.from(prefs)
        suppressIntervalEvents = true
        updatingCpsUi = true
        intervalInput.setText(cfg.valueText)
        unitSpinner.setSelection(cfg.unitIndex.coerceIn(0, unitNames.size - 1))
        jitterInput.setText(cfg.jitter.toString())
        maxCyclesInput.setText(cfg.maxCycles.toString())
        maxSecondsInput.setText(cfg.maxSeconds.toString())
        lowBatteryCheck.isChecked = cfg.lowBatteryStop
        volumeShortcutCheck.isChecked = cfg.volumeShortcut
        touchRadiusInput.setText(cfg.touchRadius.toString())
        durationJitterInput.setText(cfg.durationJitter.toString())
        microPauseCheck.isChecked = cfg.microPause
        modeSpinner.setSelection(cfg.mode.coerceIn(0, Mode.names.size - 1))
        when (cfg.scrollDir) {
            1 -> radioScrollDown.isChecked = true
            2 -> radioScrollLeft.isChecked = true
            3 -> radioScrollRight.isChecked = true
            else -> radioScrollUp.isChecked = true
        }
        swipeDurationInput.setText(cfg.swipeMs.toString())
        swipeCurvedCheck.isChecked = cfg.swipeCurved
        shapeSpinner.setSelection(cfg.shape.coerceIn(0, ShapeMode.names.size - 1))
        shapeSizeInput.setText(cfg.shapeSize.toString())
        holdMsInput.setText(cfg.holdMs.toString())
        burstSpinner.setSelection((cfg.burstCount - 2).coerceIn(0, 1))
        pinchSpinner.setSelection(if (cfg.pinchIn) 0 else 1)
        addModeSpinner.setSelection(cfg.addMode.coerceIn(0, 2))
        pixelTriggerCheck.isChecked = cfg.triggerEnabled
        triggerToleranceInput.setText(cfg.triggerTolerance.toString())
        cpsValueText.text = "${cfg.cps} CPS"
        cpsInput.setText(cfg.cps.toString())
        cpsSeekBar.progress = seekFromCps(cfg.cps)
        updatingCpsUi = false
        suppressIntervalEvents = false
        applyModeVisibility(cfg.mode)
        updateCpsInfo(cfg.cps)
        updateDrawMacroStatus()
    }

    private fun updateDrawMacroStatus() {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val drawPts = ConfigUtil.parsePoints(prefs.getString(Keys.DRAW_PATH, "")).size
        drawStatusText.text = if (drawPts >= 2) "Draw path recorded: $drawPts points" else "No draw path recorded"
        val macro = MacroUtil.parse(prefs.getString(Keys.MACRO, ""))
        macroStatusText.text = if (macro.isNotEmpty()) "Macro recorded: ${macro.size} stroke(s)" else "No macro recorded"
    }

    private fun applyModeVisibility(modePosition: Int) {
        directionSection.visibility = if (modePosition == Mode.SWIPE || modePosition == Mode.AUTO_SCROLL) View.VISIBLE else View.GONE
        shapeSection.visibility = if (modePosition == Mode.SHAPE) View.VISIBLE else View.GONE
        holdSection.visibility = if (modePosition == Mode.HOLD) View.VISIBLE else View.GONE
        burstSection.visibility = if (modePosition == Mode.BURST) View.VISIBLE else View.GONE
        pinchSection.visibility = if (modePosition == Mode.PINCH) View.VISIBLE else View.GONE
        drawSection.visibility = if (modePosition == Mode.DRAW) View.VISIBLE else View.GONE
        macroSection.visibility = if (modePosition == Mode.MACRO) View.VISIBLE else View.GONE
    }

    private fun persistSettings(showToast: Boolean): Boolean {
        val rawValue = intervalInput.text.toString().trim().replace(',', '.')
        val value = rawValue.toDoubleOrNull()
        if (value == null || value <= 0.0) {
            Toast.makeText(this, "Enter a valid interval value", Toast.LENGTH_SHORT).show()
            return false
        }
        val unitIndex = unitSpinner.selectedItemPosition.coerceIn(0, unitNames.size - 1)
        val msDouble = value * unitFactorMs[unitIndex]
        if (msDouble <= 0.0) {
            Toast.makeText(this, "Interval must be above zero", Toast.LENGTH_SHORT).show()
            return false
        }
        val intervalMs = msDouble.roundToLong().coerceAtLeast(1L)
        val cps = (1000.0 / msDouble).roundToInt().coerceIn(1, 9000)

        val sizeValue = shapeSizeInput.text.toString().trim().toIntOrNull()
        if (sizeValue == null || sizeValue < 20 || sizeValue > 2000) {
            Toast.makeText(this, "Shape size must be 20–2000 px", Toast.LENGTH_SHORT).show()
            return false
        }
        val jitterValue = parseIntOrZero(jitterInput, "Jitter must be 0–50 %", 0, 50) ?: return false
        val cyclesValue = parseIntOrZero(maxCyclesInput, "Auto-stop cycles must be 0 or more", 0, 999999999) ?: return false
        val secondsValue = parseIntOrZero(maxSecondsInput, "Timer must be 0 or more seconds", 0, 86400) ?: return false
        val touchRadius = parseIntOrZero(touchRadiusInput, "Touch radius must be 0–30 px", 0, 30) ?: return false
        val durationJitter = parseIntOrZero(durationJitterInput, "Duration jitter must be 0–50 %", 0, 50) ?: return false
        val holdMs = parseIntOrZero(holdMsInput, "Hold duration must be 20–10000 ms", 20, 10000) ?: return false
        val swipeMsLong = swipeDurationInput.text.toString().trim().toLongOrNull()
        if (swipeMsLong == null || swipeMsLong < 50 || swipeMsLong > 5000) {
            Toast.makeText(this, "Swipe duration must be 50–5000 ms", Toast.LENGTH_SHORT).show()
            return false
        }
        val tolerance = parseIntOrZero(triggerToleranceInput, "Pixel tolerance must be 0–100", 0, 100) ?: return false

        val dir = when {
            radioScrollDown.isChecked -> 1
            radioScrollLeft.isChecked -> 2
            radioScrollRight.isChecked -> 3
            else -> 0
        }

        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val old = AppConfig.from(prefs)
        val cfg = old.copy(
            intervalMs = intervalMs,
            valueText = rawValue,
            unitIndex = unitIndex,
            cps = cps,
            mode = modeSpinner.selectedItemPosition.coerceIn(0, Mode.names.size - 1),
            scrollDir = dir,
            swipeMs = swipeMsLong,
            swipeCurved = swipeCurvedCheck.isChecked,
            shape = shapeSpinner.selectedItemPosition.coerceIn(0, ShapeMode.names.size - 1),
            shapeSize = sizeValue,
            jitter = jitterValue,
            maxCycles = cyclesValue,
            maxSeconds = secondsValue,
            lowBatteryStop = lowBatteryCheck.isChecked,
            volumeShortcut = volumeShortcutCheck.isChecked,
            addMode = addModeSpinner.selectedItemPosition.coerceIn(0, 2),
            touchRadius = touchRadius,
            durationJitter = durationJitter,
            microPause = microPauseCheck.isChecked,
            holdMs = holdMs,
            burstCount = burstSpinner.selectedItemPosition + 2,
            pinchIn = pinchSpinner.selectedItemPosition == 0,
            triggerEnabled = pixelTriggerCheck.isChecked,
            triggerTolerance = tolerance,
            pointsRaw = old.pointsRaw,
            drawPathRaw = old.drawPathRaw,
            macroRaw = old.macroRaw
        )
        cfg.applyTo(prefs)
        AutoClickService.instance?.onPrefsChanged()
        if (showToast) {
            val note = if (cps > 1000) {
                "Saved: $cps CPS burst (${ConfigUtil.formatNumber(cps / 1000.0, 2)}/ms)"
            } else {
                "Saved: ${ConfigUtil.formatNumber(1000.0 / cps, 3)} ms · $cps CPS"
            }
            Toast.makeText(this, note, Toast.LENGTH_LONG).show()
        }
        updateCpsInfo(cps)
        return true
    }

    private fun parseIntOrZero(input: EditText, error: String, min: Int, max: Int): Int? {
        val text = input.text.toString().trim()
        val v = if (text.isEmpty()) 0 else text.toIntOrNull()
        if (v == null || v < min || v > max) {
            Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
            return null
        }
        return v
    }

    // ---------- update checker ----------

    private data class UpdateInfo(
        val version: String,
        val htmlUrl: String,
        val apkUrl: String?,
        val notes: String
    )

    private fun checkForUpdates(silent: Boolean) {
        if (updateCheckInProgress) return
        updateCheckInProgress = true
        if (!silent) {
            Toast.makeText(this, "Checking for updates…", Toast.LENGTH_SHORT).show()
        }
        thread(name = "update-check") {
            var info: UpdateInfo? = null
            var failed = false
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "AutoClicker-Android")
                }
                val code = connection.responseCode
                if (code in 200..299) {
                    val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val json = JSONObject(body)
                    val tag = json.optString("tag_name").trim()
                    val title = json.optString("name").trim()
                    val version = cleanVersion(tag).ifBlank { cleanVersion(title) }
                    val htmlUrl = json.optString("html_url")
                    val notes = json.optString("body")
                    var apkUrl: String? = null
                    val assets = json.optJSONArray("assets")
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.optJSONObject(i) ?: continue
                            if (asset.optString("name").lowercase().endsWith(".apk")) {
                                apkUrl = asset.optString("browser_download_url").takeIf { it.isNotBlank() }
                                if (apkUrl != null) break
                            }
                        }
                    }
                    if (version.isNotBlank()) {
                        info = UpdateInfo(version, htmlUrl, apkUrl, notes)
                    } else {
                        failed = true
                    }
                } else {
                    failed = true
                }
            } catch (e: Exception) {
                failed = true
            } finally {
                connection?.disconnect()
            }

            runOnUiThread {
                updateCheckInProgress = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                val current = cleanVersion(currentVersionName())
                val update = info
                when {
                    update != null && isNewerVersion(update.version, current) -> showUpdateDialog(update, current)
                    update != null && !silent -> {
                        Toast.makeText(this, "You're on the latest version (v$current)", Toast.LENGTH_SHORT).show()
                    }
                    failed && !silent -> {
                        Toast.makeText(this, "Could not check for updates. Try again later.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun currentVersionName(): String {
        return try {
            val info = packageManager.getPackageInfo(packageName, 0)
            info.versionName ?: "0"
        } catch (e: Exception) {
            "0"
        }
    }

    private fun cleanVersion(raw: String): String {
        return raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .trim()
    }

    private fun versionParts(version: String): List<Int> {
        return cleanVersion(version)
            .split(Regex("[^0-9]+"))
            .filter { it.isNotEmpty() }
            .mapNotNull { it.toIntOrNull() }
    }

    private fun isNewerVersion(remote: String, current: String): Boolean {
        val r = versionParts(remote)
        val c = versionParts(current)
        if (r.isEmpty()) return false
        val count = maxOf(r.size, c.size)
        for (i in 0 until count) {
            val rv = r.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }

    private fun showUpdateDialog(info: UpdateInfo, currentVersion: String) {
        if (isFinishing || isDestroyed) return
        val message = buildString {
            append("A new version v${info.version} is available.\n")
            append("You are on v$currentVersion.\n")
            val notes = info.notes.trim()
            if (notes.isNotEmpty()) {
                append("\n")
                append(notes.take(600))
                if (notes.length > 600) append("…")
            }
        }
        val builder = AlertDialog.Builder(this)
            .setTitle("Update available")
            .setMessage(message)
            .setPositiveButton("Update") { _, _ ->
                val url = info.apkUrl ?: info.htmlUrl
                openUrl(url)
            }
            .setNegativeButton("Later", null)
        if (info.apkUrl != null && info.htmlUrl.isNotBlank()) {
            builder.setNeutralButton("GitHub") { _, _ -> openUrl(info.htmlUrl) }
        }
        builder.show()
    }

    private fun openUrl(url: String) {
        if (url.isBlank()) return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "No browser found to open the download link", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Could not open the download link", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
        populateFromPrefs()
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val fullName = packageName + "/" + AutoClickService::class.java.name
        val shortName = packageName + "/." + AutoClickService::class.java.simpleName
        return enabled.split(':').any {
            it.equals(fullName, ignoreCase = true) || it.equals(shortName, ignoreCase = true)
        }
    }

    private fun updateStatus() {
        if (isAccessibilityServiceEnabled()) {
            statusText.text = "Accessibility service: ON\nNeon overlay, HUD and floating controls are active."
            statusText.setTextColor(Neon.GREEN)
        } else {
            statusText.text = "Accessibility service: OFF\nTap the button below, then enable \"Auto Clicker\" in Settings."
            statusText.setTextColor(Neon.RED)
        }
    }

    companion object {
        private const val RELEASES_API =
            "https://api.github.com/repos/ferrazleninhaa-ai/AutoClicker/releases/latest"
    }
}
