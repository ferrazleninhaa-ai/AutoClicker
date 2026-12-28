package com.example.autoclicker

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin

class MainActivity : Activity() {

    private lateinit var rootScroll: ScrollView
    private lateinit var headerTitle: TextView
    private lateinit var statusText: TextView
    private lateinit var intervalInput: EditText
    private lateinit var unitSpinner: Spinner
    private lateinit var cpsValueText: TextView
    private lateinit var cpsSeekBar: SeekBar
    private lateinit var cpsInput: EditText
    private lateinit var cpsChipRow: LinearLayout
    private lateinit var cpsInfoText: TextView
    private lateinit var advanceStatusText: TextView
    private lateinit var measuredCpsText: TextView
    private lateinit var targetSummaryText: TextView
    private lateinit var targetListContainer: LinearLayout
    private lateinit var targetCard: View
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

    private lateinit var avatarImage: ImageView
    private lateinit var avatarEmojiText: TextView
    private lateinit var profileNameText: TextView
    private lateinit var appNameInput: EditText
    private lateinit var iconSpinner: Spinner
    private lateinit var profileHintText: TextView
    private lateinit var reopenSpinner: Spinner
    private lateinit var reopenInfoText: TextView
    private lateinit var bugDescriptionInput: EditText

    private val burstNames = arrayOf("Double burst (2×)", "Triple burst (3×)")
    private val pinchNames = arrayOf("Zoom in (spread fingers)", "Zoom out (pinch fingers)")

    private var suppressIntervalEvents = false
    private var updatingCpsUi = false
    private var suppressReopenEvents = false
    private var presets: MutableList<Preset> = mutableListOf()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var polling = false
    private val cpsPoller = object : Runnable {
        override fun run() {
            if (!polling) return
            refreshAdvancedUi()
            mainHandler.postDelayed(this, 500L)
        }
    }

    @Volatile
    private var updateCheckInProgress = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        rootScroll = findViewById(R.id.rootBg)
        rootScroll.background = TextureDrawable(resources.displayMetrics.density)

        headerTitle = findViewById(R.id.headerTitle)
        statusText = findViewById(R.id.statusText)
        intervalInput = findViewById(R.id.intervalInput)
        unitSpinner = findViewById(R.id.unitSpinner)
        cpsValueText = findViewById(R.id.cpsValueText)
        cpsSeekBar = findViewById(R.id.cpsSeekBar)
        cpsInput = findViewById(R.id.cpsInput)
        cpsChipRow = findViewById(R.id.cpsChipRow)
        cpsInfoText = findViewById(R.id.cpsInfoText)
        advanceStatusText = findViewById(R.id.advancedStatusText)
        measuredCpsText = findViewById(R.id.measuredCpsText)
        targetSummaryText = findViewById(R.id.targetsSummaryText)
        targetListContainer = findViewById(R.id.targetsListContainer)
        targetCard = findViewById(R.id.targetsCard)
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
        avatarImage = findViewById(R.id.avatarImage)
        avatarEmojiText = findViewById(R.id.avatarEmojiText)
        profileNameText = findViewById(R.id.profileNameText)
        appNameInput = findViewById(R.id.appNameInput)
        iconSpinner = findViewById(R.id.iconSpinner)
        profileHintText = findViewById(R.id.profileHintText)
        reopenSpinner = findViewById(R.id.reopenSpinner)
        reopenInfoText = findViewById(R.id.reopenInfoText)
        bugDescriptionInput = findViewById(R.id.bugDescriptionInput)

        styleNeon()
        setupSpinners()
        setupCpsPanel()
        setupListeners()
        IconPresets.syncIfNeeded(this)
        ensureDefaultPresets()
        populateFromPrefs()
        refreshPresets(0)
        refreshProfileUi()
        refreshReopenUi()
        refreshAdvancedUi()
        refreshVersionText()
        checkForUpdates(silent = true)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra("open_targets", false) == true) {
            rootScroll.post {
                val top = maxOf(0, targetCard.top - dp(12))
                rootScroll.smoothScrollTo(0, top)
            }
        }
        if (intent?.getBooleanExtra("open_timing", false) == true) {
            mainHandler.post { showQuickTimingDialog() }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun stylePrimary(button: Button) {
        try {
            button.background = getDrawable(R.drawable.btn_primary)
            button.backgroundTintList = null
            button.setTextColor(Color.parseColor("#041018"))
        } catch (_: Exception) {
        }
    }

    private fun styleNeon() {
        val cards = listOf(
            R.id.advancedCard, R.id.cpsCard, R.id.targetsCard, R.id.timingCard,
            R.id.humanCard, R.id.modeCard, R.id.smartAddCard, R.id.pixelCard,
            R.id.profileCard, R.id.reopenCard, R.id.presetCard, R.id.bugCard,
            R.id.creditsCard
        )
        for (id in cards) {
            findViewById<View>(id).background = Neon.card(this)
        }
        cpsValueText.setTextColor(Neon.GREEN)
        cpsSeekBar.progressTintList = android.content.res.ColorStateList.valueOf(Neon.CYAN)
        cpsSeekBar.thumbTintList = android.content.res.ColorStateList.valueOf(Neon.MAGENTA)
        stylePrimary(findViewById(R.id.enableButton))
        stylePrimary(findViewById(R.id.quickTimingButton))
        stylePrimary(findViewById(R.id.addTargetButton))
        stylePrimary(findViewById(R.id.applyIconButton))
        stylePrimary(findViewById(R.id.openBugIssueButton))
        stylePrimary(findViewById(R.id.saveButton))
        stylePrimary(findViewById(R.id.checkUpdateButton))
        buildCpsChips()
    }

    private fun buildCpsChips() {
        cpsChipRow.removeAllViews()
        val presets = doubleArrayOf(10.0, 50.0, 100.0, 300.0, 500.0, 1000.0, 5000.0, 9000.0)
        val density = resources.displayMetrics.density
        for (v in presets) {
            val chip = TextView(this).apply {
                text = ConfigUtil.formatCps(v)
                textSize = 12f
                setTextColor(Neon.CYAN)
                gravity = Gravity.CENTER
                setPadding(
                    (10 * density).toInt(), (5 * density).toInt(),
                    (10 * density).toInt(), (5 * density).toInt()
                )
                background = Neon.card(this@MainActivity, Color.parseColor("#0B1224"), Neon.STROKE, 18f)
                setOnClickListener {
                    updatingCpsUi = true
                    cpsInput.setText(ConfigUtil.formatCps(v))
                    updatingCpsUi = false
                    updateCpsFromTarget(v, updateInputField = false)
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

    private fun setupSpinners() {
        setupSpinner(unitSpinner, TimeUnits.names)
        setupSpinner(modeSpinner, Mode.names)
        setupSpinner(shapeSpinner, ShapeMode.names)
        setupSpinner(burstSpinner, burstNames)
        setupSpinner(pinchSpinner, pinchNames)
        setupSpinner(addModeSpinner, AddMode.names)
        setupSpinner(iconSpinner, IconPresets.names)
        setupSpinner(reopenSpinner, ReopenMethod.names)

        modeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                applyModeVisibility(position)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        unitSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (!suppressIntervalEvents) recalcCpsFromInterval()
                refreshAdvancedUi()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        reopenSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (suppressReopenEvents) return
                val idx = position.coerceIn(0, ReopenMethod.names.size - 1)
                getSharedPreferences(Keys.PREFS, MODE_PRIVATE).edit()
                    .putInt(Keys.REOPEN_METHOD, idx).apply()
                updateReopenInfo(idx)
                if (idx == ReopenMethod.NOTIFICATION && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 8101)
                }
                AutoClickService.instance?.onPrefsChanged()
                Toast.makeText(this@MainActivity, "Reopen method: ${ReopenMethod.names[idx]}", Toast.LENGTH_SHORT).show()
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
                updatingCpsUi = true
                cpsInput.setText(ConfigUtil.formatCps(cps))
                updatingCpsUi = false
                updateCpsFromTarget(cps, updateInputField = false)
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
                val text = s?.toString()?.trim()?.replace(',', '.') ?: return
                if (text.isEmpty() || text == ".") return
                val v = text.toDoubleOrNull() ?: return
                if (v > 0.0 && !v.isNaN() && !v.isInfinite()) {
                    updateCpsFromTarget(v, updateInputField = false)
                }
            }
        })
    }

    private fun cpsFromSeek(progress: Int): Double {
        val p = progress.coerceIn(0, 1000)
        if (p <= 0) return 1.0
        val v = exp(ln(9000.0) * p / 1000.0)
        return v.coerceIn(1.0, 9000.0)
    }

    private fun seekFromCps(cps: Double): Int {
        if (cps <= 1.0) return 0
        val p = ln(cps.coerceIn(1.0, 9000.0)) / ln(9000.0) * 1000.0
        return p.roundToInt().coerceIn(0, 1000)
    }

    /** Applies a target CPS to the CPS controls and interval input (uses the best real unit). */
    private fun updateCpsFromTarget(cpsIn: Double, updateInputField: Boolean) {
        val cps = cpsIn.coerceIn(TimeUnits.MIN_CPS, TimeUnits.MAX_CPS)
        val ns = TimeUnits.intervalFor(cps)
        val bestUnit = TimeUnits.bestUnitForNs(ns)
        val bestValue = TimeUnits.fromNs(ns, bestUnit)
        updatingCpsUi = true
        if (updateInputField) {
            cpsInput.setText(ConfigUtil.formatCps(cps))
            cpsInput.setSelection(cpsInput.text.length)
        }
        cpsValueText.text = "Target ${ConfigUtil.formatCps(cps)} CPS"
        cpsSeekBar.progress = seekFromCps(cps)
        suppressIntervalEvents = true
        unitSpinner.setSelection(bestUnit)
        intervalInput.setText(ConfigUtil.formatValue(bestValue))
        suppressIntervalEvents = false
        updatingCpsUi = false
        updateCpsInfo(ns, cps)
        refreshAdvancedUi()
    }

    private fun recalcCpsFromInterval() {
        val raw = intervalInput.text.toString().trim().replace(',', '.')
        val value = raw.toDoubleOrNull() ?: return
        if (value <= 0.0) return
        val idx = unitSpinner.selectedItemPosition.coerceIn(0, TimeUnits.COUNT - 1)
        val ns = TimeUnits.toNs(value, idx)
        if (ns <= 0.0 || ns.isNaN() || ns.isInfinite()) return
        val safeNs = ns.coerceIn(TimeUnits.MIN_INTERVAL_NS, TimeUnits.MAX_INTERVAL_NS)
        val cps = TimeUnits.cpsFor(safeNs)
        updatingCpsUi = true
        cpsInput.setText(ConfigUtil.formatCps(cps))
        cpsValueText.text = "Target ${ConfigUtil.formatCps(cps)} CPS"
        cpsSeekBar.progress = seekFromCps(cps)
        updatingCpsUi = false
        updateCpsInfo(safeNs, cps)
        refreshAdvancedUi()
    }

    private fun updateCpsInfo(intervalNs: Double, cps: Double) {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val targets = TargetStore.parse(prefs.getString(Keys.TARGETS, ""))
        val b = StringBuilder()
        b.append("Interval: ").append(TimeUnits.formatUnit(intervalNs, TimeUnits.bestUnitForNs(intervalNs)))
        b.append(" · Target ").append(ConfigUtil.formatCps(cps)).append(" CPS")
        b.append("\n").append(TimeUnits.describeConversions(intervalNs))
        if (targets.isNotEmpty()) {
            b.append("\n").append(TargetStore.shortSummary(targets, cps))
        }
        cpsInfoText.text = b.toString()
    }

    private fun updateCpsInfoFromInputs() {
        val raw = intervalInput.text.toString().trim().replace(',', '.')
        val value = raw.toDoubleOrNull() ?: return
        if (value <= 0.0) return
        val idx = unitSpinner.selectedItemPosition.coerceIn(0, TimeUnits.COUNT - 1)
        val ns = TimeUnits.toNs(value, idx).coerceIn(TimeUnits.MIN_INTERVAL_NS, TimeUnits.MAX_INTERVAL_NS)
        updateCpsInfo(ns, TimeUnits.cpsFor(ns))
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
        findViewById<Button>(R.id.quickTimingButton).setOnClickListener { showQuickTimingDialog() }
        findViewById<Button>(R.id.verifyAdvancedButton).setOnClickListener { requestManualAdvancedVerification() }
        cpsValueText.setOnClickListener { showQuickTimingDialog() }
        cpsInfoText.setOnClickListener { showQuickTimingDialog() }

        // Targets
        findViewById<Button>(R.id.preset1x100Button).setOnClickListener {
            addTargetsPreset(1, 100.0, TargetAction.TAP, "Tap")
        }
        findViewById<Button>(R.id.preset1x500Button).setOnClickListener {
            addTargetsPreset(1, 500.0, TargetAction.TAP, "Tap")
        }
        findViewById<Button>(R.id.preset5x100Button).setOnClickListener {
            addTargetsPreset(5, 100.0, TargetAction.TAP, "Tap")
        }
        findViewById<Button>(R.id.preset5x500Button).setOnClickListener {
            addTargetsPreset(5, 500.0, TargetAction.TAP, "Tap")
        }
        findViewById<Button>(R.id.addTargetButton).setOnClickListener {
            showAddTargetDialog(TargetAction.TAP)
        }
        findViewById<Button>(R.id.addScrollTargetButton).setOnClickListener {
            showAddTargetDialog(TargetAction.SCROLL_DOWN)
        }

        // Mode recorders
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

        // Profile / customization
        findViewById<Button>(R.id.editProfileNameButton).setOnClickListener { editProfileName() }
        findViewById<Button>(R.id.pickAvatarButton).setOnClickListener { pickAvatarFromGallery() }
        findViewById<Button>(R.id.chooseEmojiButton).setOnClickListener { chooseEmojiAvatar() }
        findViewById<Button>(R.id.applyAppNameButton).setOnClickListener { applyAppDisplayName() }
        findViewById<Button>(R.id.applyIconButton).setOnClickListener { applyLauncherIcon() }
        findViewById<Button>(R.id.pinShortcutButton).setOnClickListener { pinCustomShortcut() }

        // Close UI / reopen
        findViewById<Button>(R.id.closeUiButton).setOnClickListener {
            val svc = AutoClickService.instance
            if (svc == null) {
                Toast.makeText(this, "Enable the accessibility service and open the floating overlay first", Toast.LENGTH_SHORT).show()
            } else {
                svc.closeUiWithPicker()
            }
        }

        // Bug report
        findViewById<Button>(R.id.copyBugButton).setOnClickListener { copyBugReport() }
        findViewById<Button>(R.id.openBugIssueButton).setOnClickListener { openBugIssue() }

        // Credits
        findViewById<TextView>(R.id.creditTikTokText).setOnClickListener {
            openUrl("https://www.tiktok.com/@eduardoferraz903")
        }
        findViewById<TextView>(R.id.creditAndroidCodeText).setOnClickListener {
            openUrl("https://github.com/androidcode-app/androidcode")
        }
        findViewById<TextView>(R.id.creditGitHubText).setOnClickListener {
            openUrl("https://github.com/ferrazleninhaa-ai/AutoClicker")
        }

        // Presets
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
            refreshTargetsUi()
            refreshAdvancedUi()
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

    // =====================================================================
    // Quick timing / advanced verification
    // =====================================================================

    private fun showQuickTimingDialog() {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val cfg = AppConfig.from(prefs)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(4))
        }
        val hint = TextView(this).apply {
            text = "Current target: ${ConfigUtil.formatCps(cfg.cps)} CPS · ${TimeUnits.formatUnit(cfg.intervalNs, cfg.unitIndex)}"
            setTextColor(Neon.CYAN)
            textSize = 13f
        }
        box.addView(hint)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        val valueEdit = EditText(this).apply {
            setHint("100")
            setText(cfg.valueText)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSelection(text.length)
        }
        row.addView(valueEdit, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val unitSpin = Spinner(this)
        setupSpinner(unitSpin, TimeUnits.names)
        unitSpin.setSelection(cfg.unitIndex.coerceIn(0, TimeUnits.COUNT - 1))
        row.addView(unitSpin, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.35f))
        box.addView(row)

        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        val quickCps = doubleArrayOf(10.0, 100.0, 500.0, 1000.0)
        for (c in quickCps) {
            val chip = Button(this).apply {
                text = ConfigUtil.formatCps(c)
                textSize = 11f
                setTextColor(Neon.CYAN)
                setOnClickListener {
                    val ns = TimeUnits.intervalFor(c)
                    val bestUnit = TimeUnits.bestUnitForNs(ns)
                    unitSpin.setSelection(bestUnit)
                    valueEdit.setText(ConfigUtil.formatValue(TimeUnits.fromNs(ns, bestUnit)))
                    valueEdit.setSelection(valueEdit.text.length)
                }
            }
            chipRow.addView(chip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        box.addView(chipRow)
        val note = TextView(this).apply {
            text = "Real units: ns, µs, ms, s, min, h, d, wk, ps, fs. >300 CPS and ns/ps/fs need advanced verification."
            setTextColor(Neon.MUTED)
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        box.addView(note)

        AlertDialog.Builder(this)
            .setTitle("Quick timing")
            .setView(box)
            .setPositiveButton("Apply") { _, _ ->
                val raw = valueEdit.text.toString().trim().replace(',', '.')
                val unitIdx = unitSpin.selectedItemPosition.coerceIn(0, TimeUnits.COUNT - 1)
                applyTiming(raw, unitIdx, showToast = true)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun applyTiming(rawValue: String, unitIndex: Int, showToast: Boolean): Boolean {
        val value = rawValue.toDoubleOrNull()
        if (value == null || value <= 0.0 || value.isNaN() || value.isInfinite()) {
            Toast.makeText(this, "Enter a valid interval above zero", Toast.LENGTH_SHORT).show()
            return false
        }
        val unitIdx = unitIndex.coerceIn(0, TimeUnits.COUNT - 1)
        val ns = TimeUnits.toNs(value, unitIdx).coerceIn(TimeUnits.MIN_INTERVAL_NS, TimeUnits.MAX_INTERVAL_NS)
        val cps = TimeUnits.cpsFor(ns)
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val targets = TargetStore.parse(prefs.getString(Keys.TARGETS, ""))
        val maxTarget = if (targets.isEmpty()) 0.0 else TargetStore.maxTargetCps(targets, cps)
        val retry: () -> Unit = { applyTiming(rawValue, unitIdx, showToast) }
        if (!ensureAdvancedOrRetry(cps, ns, unitIdx, maxTarget, retry)) return false
        val cfg = AppConfig.from(prefs)
        val canonical = ConfigUtil.formatValue(TimeUnits.fromNs(ns, unitIdx))
        cfg.copy(intervalNs = ns, valueText = canonical, unitIndex = unitIdx, cps = cps).applyTo(prefs)
        AutoClickService.instance?.onPrefsChanged()
        populateFromPrefs()
        if (showToast) {
            Toast.makeText(
                this,
                "Timing: ${TimeUnits.formatUnit(ns, unitIdx)} · ${ConfigUtil.formatCps(cps)} CPS",
                Toast.LENGTH_SHORT
            ).show()
        }
        return true
    }

    private fun requestManualAdvancedVerification() {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        if (Advanced.isAllowed(this, prefs)) {
            Toast.makeText(this, Advanced.statusLine(this, prefs), Toast.LENGTH_SHORT).show()
            return
        }
        pendingAfterVerify = null
        val cfg = AppConfig.from(prefs)
        val reason = Advanced.reason(cfg.cps, cfg.intervalNs, cfg.unitIndex, 0.0)
        showAdvancedDialog(reason, retryHint = "Manual verification confirms that you understand Android may queue or skip gestures at very high rates and that the Real CPS readout can be lower than the target.")
    }

    private fun showAdvancedDialog(reason: String, retryHint: String) {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        AlertDialog.Builder(this)
            .setTitle("⚠ Advanced verification")
            .setMessage("$reason\n\n$retryHint")
            .setPositiveButton("Verify & continue") { _, _ ->
                prefs.edit().putBoolean(Keys.ADVANCED_VERIFIED, true).apply()
                LogTail.add("Advanced verification completed in app")
                refreshAdvancedUi()
                Toast.makeText(this, "Advanced timing verified", Toast.LENGTH_SHORT).show()
                val action = pendingAfterVerify
                pendingAfterVerify = null
                action?.invoke()
            }
            .setNegativeButton("Cancel") { _, _ -> pendingAfterVerify = null }
            .show()
    }

    private var pendingAfterVerify: (() -> Unit)? = null

    private fun ensureAdvancedOrRetry(
        cps: Double,
        intervalNs: Double,
        unitIndex: Int,
        maxTargetCps: Double,
        retry: () -> Unit
    ): Boolean {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val needs = Advanced.needsVerification(cps, intervalNs, unitIndex, maxTargetCps) ||
            TimeUnits.requiresAdvanced(unitIndex) ||
            maxOf(cps, maxTargetCps) > Advanced.CPS_LIMIT
        if (!needs) return true
        if (Advanced.isAllowed(this, prefs)) return true
        val reason = Advanced.reason(maxOf(cps, maxTargetCps), intervalNs, unitIndex, 0.0)
        pendingAfterVerify = retry
        showAdvancedDialog(reason, retryHint = "Confirm to allow this timing.")
        return false
    }

    // =====================================================================
    // Multi-button targets
    // =====================================================================

    private fun currentTargetsList(): MutableList<ClickTarget> {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val cfg = AppConfig.from(prefs)
        return TargetStore.load(prefs, cfg.cps)
    }

    private fun refreshTargetsUi() {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val cfg = AppConfig.from(prefs)
        val list = TargetStore.load(prefs, cfg.cps)
        targetSummaryText.text = TargetStore.shortSummary(list, cfg.cps)
        targetListContainer.removeAllViews()
        if (list.isEmpty()) {
            val empty = TextView(this).apply {
                text = "No buttons yet. Tap a preset or add a custom button. All floating targets run one-at-a-time with their own position, CPS and action."
                setTextColor(Neon.MUTED)
                textSize = 11f
                setPadding(0, dp(4), 0, dp(4))
            }
            targetListContainer.addView(empty)
            return
        }
        for (i in list.indices) {
            val t = list[i]
            val eff = TargetStore.cpsOf(t, cfg.cps)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(5), dp(4), dp(5))
                background = Neon.card(this@MainActivity, Color.parseColor("#0E162A"), Color.argb(90, 0, 229, 255), 10f)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(3) }
            }
            val label = TextView(this).apply {
                text = "${i + 1}. (${t.x}, ${t.y}) · ${ConfigUtil.formatCps(eff)} CPS" +
                    (if (t.cps <= 0.0) " (global)" else "") + " · ${TargetAction.name(t.action)}"
                setTextColor(if (t.action == TargetAction.TAP) Neon.CYAN else Neon.AMBER)
                textSize = 12f
                isClickable = true
                setOnClickListener { showEditTargetDialog(i) }
            }
            row.addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val del = Button(this).apply {
                text = "✕"
                textSize = 11f
                setTextColor(Neon.RED)
                setPadding(dp(6), 0, dp(6), 0)
                setOnClickListener { removeTargetAt(i) }
            }
            row.addView(del, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            targetListContainer.addView(row)
        }
    }

    private fun saveTargetsAndRefresh(list: List<ClickTarget>) {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        TargetStore.save(prefs, list)
        if (list.isNotEmpty()) {
            prefs.edit().putInt(Keys.MODE, Mode.MULTI_POINT).apply()
            modeSpinner.setSelection(Mode.MULTI_POINT)
            applyModeVisibility(Mode.MULTI_POINT)
        }
        AutoClickService.instance?.onPrefsChanged()
        refreshTargetsUi()
        updateCpsInfoFromInputs()
        refreshAdvancedUi()
    }

    private fun targetRingPositions(count: Int): List<Pt> {
        val dm = resources.displayMetrics
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val cx = prefs.getInt(Keys.TARGET_X, dm.widthPixels / 2).coerceIn(16, dm.widthPixels - 16)
        val cy = prefs.getInt(Keys.TARGET_Y, dm.heightPixels / 2).coerceIn(16, dm.heightPixels - 16)
        fun clamp(x: Int, y: Int): Pt = Pt(
            x.coerceIn(8, (dm.widthPixels - 8).coerceAtLeast(8)),
            y.coerceIn(8, (dm.heightPixels - 8).coerceAtLeast(8))
        )
        if (count <= 1) return listOf(clamp(cx, cy))
        val radius = minOf(dp(82), (minOf(dm.widthPixels, dm.heightPixels) / 3).coerceAtLeast(dp(48)))
        val out = ArrayList<Pt>()
        for (i in 0 until count) {
            val angle = -Math.PI / 2.0 + i * 2.0 * Math.PI / count
            out.add(clamp((cx + radius * cos(angle)).roundToInt(), (cy + radius * sin(angle)).roundToInt()))
        }
        return out
    }

    private fun addTargetsPreset(count: Int, perCps: Double, action: Int, actionLabel: String) {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val cfg = AppConfig.from(prefs)
        val list = currentTargetsList()
        val safeCount = count.coerceIn(1, TargetStore.MAX_TARGETS)
        val room = TargetStore.MAX_TARGETS - list.size
        if (room <= 0) {
            Toast.makeText(this, "Maximum ${TargetStore.MAX_TARGETS} buttons reached", Toast.LENGTH_SHORT).show()
            return
        }
        if (room < safeCount) {
            Toast.makeText(this, "Only $room button slot(s) left", Toast.LENGTH_SHORT).show()
            return
        }
        val actionIdx = action.coerceIn(0, TargetAction.names.size - 1)
        val retry = { addTargetsPreset(count, perCps, action, actionLabel) }
        if (!ensureAdvancedOrRetry(cfg.cps, cfg.intervalNs, cfg.unitIndex, perCps, retry)) return
        val positions = targetRingPositions(safeCount)
        for (p in positions) {
            if (list.size >= TargetStore.MAX_TARGETS) break
            list.add(ClickTarget(p.x, p.y, perCps, actionIdx))
        }
        saveTargetsAndRefresh(list)
        val total = TargetStore.totalCps(list, cfg.cps)
        val act = actionLabel.ifBlank { TargetAction.shortName(actionIdx) }
        Toast.makeText(
            this,
            "Added $safeCount × ${ConfigUtil.formatCps(perCps)} CPS ($act) · total ${ConfigUtil.formatCps(total)} CPS",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun showAddTargetDialog(defaultAction: Int) {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val cfg = AppConfig.from(prefs)
        val existing = currentTargetsList()
        val room = TargetStore.MAX_TARGETS - existing.size
        if (room <= 0) {
            Toast.makeText(this, "Maximum ${TargetStore.MAX_TARGETS} buttons reached", Toast.LENGTH_SHORT).show()
            return
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(4))
        }
        box.addView(TextView(this).apply {
            text = "Add custom button(s) · $room slot(s) left"
            setTextColor(Neon.CYAN)
            textSize = 13f
        })
        box.addView(TextView(this).apply {
            text = "How many buttons (1–$room)"
            setTextColor(Neon.TEXT)
            textSize = 12f
            setPadding(0, dp(6), 0, 0)
        })
        val countEdit = EditText(this).apply {
            hint = "1"
            setText("1")
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        box.addView(countEdit)
        box.addView(TextView(this).apply {
            text = "CPS for each new button (0 = follow global ${ConfigUtil.formatCps(cfg.cps)})"
            setTextColor(Neon.TEXT)
            textSize = 12f
            setPadding(0, dp(4), 0, 0)
        })
        val cpsEdit = EditText(this).apply {
            hint = ConfigUtil.formatCps(cfg.cps)
            setText(ConfigUtil.formatCps(cfg.cps))
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSelection(text.length)
        }
        box.addView(cpsEdit)
        box.addView(TextView(this).apply {
            text = "Action for each new button"
            setTextColor(Neon.TEXT)
            textSize = 12f
            setPadding(0, dp(4), 0, 0)
        })
        val actionSpinner = Spinner(this)
        setupSpinner(actionSpinner, TargetAction.names)
        actionSpinner.setSelection(defaultAction.coerceIn(0, TargetAction.names.size - 1))
        box.addView(actionSpinner)
        box.addView(TextView(this).apply {
            text = "Tip: add them, then tap each row to give every button its own CPS/action."
            setTextColor(Neon.MUTED)
            textSize = 11f
            setPadding(0, dp(4), 0, 0)
        })

        AlertDialog.Builder(this)
            .setTitle("Add custom button")
            .setView(box)
            .setPositiveButton("Add") { _, _ ->
                val n = countEdit.text.toString().trim().toIntOrNull()?.coerceIn(1, room) ?: 1
                val rawCps = cpsEdit.text.toString().trim().replace(',', '.')
                val cpsVal = rawCps.toDoubleOrNull()
                if (cpsVal == null || cpsVal < 0.0 || cpsVal.isNaN() || cpsVal.isInfinite()) {
                    Toast.makeText(this, "Enter a valid CPS value", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val action = actionSpinner.selectedItemPosition.coerceIn(0, TargetAction.names.size - 1)
                addCustomTargets(n, cpsVal, action)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun addCustomTargets(count: Int, cpsForTarget: Double, action: Int) {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val cfg = AppConfig.from(prefs)
        val list = currentTargetsList()
        val room = TargetStore.MAX_TARGETS - list.size
        if (room <= 0) {
            Toast.makeText(this, "Maximum ${TargetStore.MAX_TARGETS} buttons reached", Toast.LENGTH_SHORT).show()
            return
        }
        val safeCount = count.coerceIn(1, room)
        val targetCps = if (cpsForTarget <= 0.0) 0.0 else cpsForTarget.coerceIn(TimeUnits.MIN_CPS, TimeUnits.MAX_CPS)
        val gateCps = if (targetCps <= 0.0) cfg.cps else targetCps
        val retry = { addCustomTargets(count, cpsForTarget, action) }
        if (!ensureAdvancedOrRetry(cfg.cps, cfg.intervalNs, cfg.unitIndex, gateCps, retry)) return
        val positions = targetRingPositions(safeCount)
        for (p in positions) {
            if (list.size >= TargetStore.MAX_TARGETS) break
            list.add(ClickTarget(p.x, p.y, targetCps, action.coerceIn(0, TargetAction.names.size - 1)))
        }
        saveTargetsAndRefresh(list)
        val eff = if (targetCps <= 0.0) cfg.cps else targetCps
        Toast.makeText(
            this,
            "Added $safeCount × ${ConfigUtil.formatCps(eff)} CPS (${TargetAction.shortName(action)}) · total ${ConfigUtil.formatCps(TargetStore.totalCps(list, cfg.cps))} CPS",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun showEditTargetDialog(index: Int) {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val cfg = AppConfig.from(prefs)
        val list = currentTargetsList()
        if (index !in list.indices) {
            refreshTargetsUi()
            return
        }
        val t = list[index]
        val effective = TargetStore.cpsOf(t, cfg.cps)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(4))
        }
        box.addView(TextView(this).apply {
            text = "Button ${index + 1} · position (${t.x}, ${t.y})"
            setTextColor(Neon.CYAN)
            textSize = 13f
        })
        box.addView(TextView(this).apply {
            text = "CPS (0 = follow global ${ConfigUtil.formatCps(cfg.cps)})"
            setTextColor(Neon.TEXT)
            textSize = 12f
            setPadding(0, dp(6), 0, 0)
        })
        val cpsEdit = EditText(this).apply {
            hint = ConfigUtil.formatCps(effective)
            setText(ConfigUtil.formatCps(effective))
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSelection(text.length)
        }
        box.addView(cpsEdit)
        box.addView(TextView(this).apply {
            text = "Action"
            setTextColor(Neon.TEXT)
            textSize = 12f
            setPadding(0, dp(4), 0, 0)
        })
        val actionSpinner = Spinner(this)
        setupSpinner(actionSpinner, TargetAction.names)
        actionSpinner.setSelection(t.action.coerceIn(0, TargetAction.names.size - 1))
        box.addView(actionSpinner)

        AlertDialog.Builder(this)
            .setTitle("Edit button ${index + 1}")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val raw = cpsEdit.text.toString().trim().replace(',', '.')
                val newCps = if (raw.isEmpty()) 0.0 else raw.toDoubleOrNull()
                if (newCps == null || newCps < 0.0 || newCps.isNaN() || newCps.isInfinite()) {
                    Toast.makeText(this, "Enter 0 for global or a positive CPS", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val action = actionSpinner.selectedItemPosition.coerceIn(0, TargetAction.names.size - 1)
                updateTarget(index, newCps, action)
            }
            .setNeutralButton("Delete") { _, _ -> removeTargetAt(index) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun updateTarget(index: Int, newCps: Double, action: Int) {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val cfg = AppConfig.from(prefs)
        val storeCps = if (newCps <= 0.0) 0.0 else newCps.coerceIn(TimeUnits.MIN_CPS, TimeUnits.MAX_CPS)
        val gateCps = if (storeCps <= 0.0) cfg.cps else storeCps
        val retry = { updateTarget(index, newCps, action) }
        if (!ensureAdvancedOrRetry(cfg.cps, cfg.intervalNs, cfg.unitIndex, gateCps, retry)) return
        val list = currentTargetsList()
        if (index !in list.indices) {
            refreshTargetsUi()
            return
        }
        val old = list[index]
        list[index] = old.copy(cps = storeCps, action = action.coerceIn(0, TargetAction.names.size - 1))
        saveTargetsAndRefresh(list)
        Toast.makeText(this, "Button ${index + 1} updated", Toast.LENGTH_SHORT).show()
    }

    private fun removeTargetAt(index: Int) {
        val list = currentTargetsList()
        if (index !in list.indices) return
        list.removeAt(index)
        saveTargetsAndRefresh(list)
        Toast.makeText(this, "Button removed · ${list.size} left", Toast.LENGTH_SHORT).show()
    }

    // =====================================================================
    // Profile / customization
    // =====================================================================

    private fun refreshProfileUi() {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val appName = ProfileStore.appName(prefs)
        headerTitle.text = appName.uppercase(Locale.US)
        profileNameText.text = ProfileStore.profileName(prefs)
        avatarEmojiText.text = ProfileStore.avatarEmoji(prefs)
        if (appNameInput.text.toString() != appName) {
            appNameInput.setText(appName)
        }
        val iconIdx = ProfileStore.iconStyle(prefs)
        iconSpinner.setSelection(iconIdx.coerceIn(0, IconPresets.names.size - 1), false)
        val uri = ProfileStore.avatarUri(prefs)
        if (uri.isBlank()) {
            avatarImage.setImageDrawable(null)
            avatarEmojiText.visibility = View.VISIBLE
            profileHintText.text = "The pinned shortcut uses your chosen name, avatar/gallery photo and icon where the launcher supports it."
        } else {
            profileHintText.text = "Loading gallery avatar…"
            val token = uri
            Thread {
                val bmp = ExtrasUtil.decodeAvatar(applicationContext, token, 192)
                mainHandler.post {
                    val still = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
                        .getString(Keys.PROFILE_AVATAR_URI, "") ?: ""
                    if (still == token && !isFinishing && !isDestroyed) {
                        if (bmp != null) {
                            avatarImage.setImageBitmap(bmp)
                            avatarEmojiText.visibility = View.GONE
                            profileHintText.text = "Gallery avatar active. Pin a shortcut to use it on your home screen."
                        } else {
                            avatarImage.setImageDrawable(null)
                            avatarEmojiText.visibility = View.VISIBLE
                            profileHintText.text = "Could not read the gallery photo — using emoji avatar instead."
                        }
                    }
                }
            }.start()
        }
    }

    private fun editProfileName() {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        showTextDialog("Profile name", "Your name", ProfileStore.profileName(prefs)) { name ->
            if (name.isBlank()) {
                Toast.makeText(this, "Profile name cannot be empty", Toast.LENGTH_SHORT).show()
                return@showTextDialog
            }
            prefs.edit().putString(Keys.PROFILE_NAME, name.take(24)).apply()
            refreshProfileUi()
            Toast.makeText(this, "Profile name saved", Toast.LENGTH_SHORT).show()
        }
    }

    private fun chooseEmojiAvatar() {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        AlertDialog.Builder(this)
            .setTitle("Choose emoji avatar")
            .setItems(ProfileStore.emojis) { _, which ->
                val emoji = ProfileStore.emojis[which.coerceIn(0, ProfileStore.emojis.size - 1)]
                prefs.edit()
                    .putString(Keys.PROFILE_AVATAR_EMOJI, emoji)
                    .putString(Keys.PROFILE_AVATAR_URI, "")
                    .apply()
                refreshProfileUi()
                Toast.makeText(this, "Emoji avatar saved: $emoji", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickAvatarFromGallery() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, REQUEST_PICK_AVATAR)
        } catch (_: ActivityNotFoundException) {
            try {
                val fallback = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivityForResult(Intent.createChooser(fallback, "Choose profile photo"), REQUEST_PICK_AVATAR)
            } catch (_: Exception) {
                Toast.makeText(this, "No gallery app found", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_PICK_AVATAR && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
            val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
            prefs.edit().putString(Keys.PROFILE_AVATAR_URI, uri.toString()).apply()
            refreshProfileUi()
            Toast.makeText(this, "Gallery avatar saved", Toast.LENGTH_SHORT).show()
        }
    }

    private fun applyAppDisplayName() {
        val name = appNameInput.text.toString().trim()
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        if (name.isEmpty()) {
            prefs.edit().remove(Keys.APP_NAME).apply()
        } else {
            prefs.edit().putString(Keys.APP_NAME, name.take(28)).apply()
        }
        refreshProfileUi()
        Toast.makeText(this, "Display name saved: ${ProfileStore.appName(prefs)}", Toast.LENGTH_SHORT).show()
    }

    private fun applyLauncherIcon() {
        val idx = iconSpinner.selectedItemPosition.coerceIn(0, IconPresets.names.size - 1)
        IconPresets.apply(this, idx)
        refreshProfileUi()
        Toast.makeText(this, "Launcher icon: ${IconPresets.names[idx]} (check your home screen)", Toast.LENGTH_LONG).show()
    }

    private fun pinCustomShortcut() {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val label = appNameInput.text.toString().trim().ifEmpty { ProfileStore.appName(prefs) }
        profileHintText.text = "Building shortcut icon…"
        ShortcutPinner.pin(this, label, ProfileStore.avatarUri(prefs), ProfileStore.iconStyle(prefs)) { ok, msg ->
            runOnUiThread {
                profileHintText.text = msg
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    // =====================================================================
    // Reopen method / close UI
    // =====================================================================

    private fun updateReopenInfo(idx: Int) {
        val safe = idx.coerceIn(0, ReopenMethod.names.size - 1)
        reopenInfoText.text = ReopenMethod.descriptions[safe]
    }

    private fun refreshReopenUi() {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val idx = prefs.getInt(Keys.REOPEN_METHOD, ReopenMethod.BUBBLE)
            .coerceIn(0, ReopenMethod.names.size - 1)
        suppressReopenEvents = true
        reopenSpinner.setSelection(idx, false)
        suppressReopenEvents = false
        updateReopenInfo(idx)
    }

    // =====================================================================
    // Advanced status / measured CPS / credits
    // =====================================================================

    private fun refreshAdvancedUi() {
        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        advanceStatusText.text = Advanced.statusLine(this, prefs)
        val cfg = AppConfig.from(prefs)
        val svc = AutoClickService.instance
        if (svc != null) {
            val running = svc.isRunningPublic()
            val target = svc.targetCpsPublic()
            val real = svc.measuredCpsPublic()
            measuredCpsText.text = if (running) {
                "● RUNNING · Target ${ConfigUtil.formatCps(target)} CPS\nReal measured ${ConfigUtil.formatCps(real)} CPS"
            } else {
                "READY · Target ${ConfigUtil.formatCps(target)} CPS\nReal measured 0 CPS"
            }
            measuredCpsText.setTextColor(if (running) Neon.GREEN else Neon.CYAN)
        } else {
            measuredCpsText.text = "SERVICE OFF · Target ${ConfigUtil.formatCps(cfg.cps)} CPS\nEnable accessibility to see Real CPS"
            measuredCpsText.setTextColor(Neon.MUTED)
        }
    }

    private fun refreshVersionText() {
        val version = currentVersionName()
        val code = try {
            val info = packageManager.getPackageInfo(packageName, 0)
            if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        } catch (_: Exception) {
            0L
        }
        findViewById<TextView>(R.id.versionText).text = "AutoClicker v$version ($code) · tap credits above"
    }

    // =====================================================================
    // Bug report
    // =====================================================================

    private fun copyBugReport() {
        val desc = bugDescriptionInput.text.toString()
        val body = BugReport.build(this, desc)
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("AutoClicker bug report", body))
        Toast.makeText(this, "Bug report copied (${body.length} chars)", Toast.LENGTH_LONG).show()
    }

    private fun openBugIssue() {
        val desc = bugDescriptionInput.text.toString().trim()
        if (desc.isEmpty()) {
            Toast.makeText(this, "Please describe the bug first", Toast.LENGTH_SHORT).show()
            return
        }
        val body = BugReport.build(this, desc)
        openUrl(BugReport.issueUrl(desc, body))
    }

    // =====================================================================
    // Settings persistence
    // =====================================================================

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
        val turboNs = TimeUnits.intervalFor(9000.0)
        val turbo = AppConfig(
            intervalNs = turboNs,
            valueText = ConfigUtil.formatValue(TimeUnits.fromNs(turboNs, TimeUnits.MS)),
            unitIndex = TimeUnits.MS,
            cps = 9000.0,
            mode = Mode.SINGLE_TAP,
            touchRadius = 2,
            maxCycles = 0
        )
        val farm = AppConfig(
            intervalNs = 100_000_000.0,
            valueText = "100",
            unitIndex = TimeUnits.MS,
            cps = 10.0,
            mode = Mode.MULTI_POINT,
            jitter = 8,
            touchRadius = 8,
            durationJitter = 12,
            microPause = true,
            addMode = AddMode.SMART
        )
        val scroll = AppConfig(
            intervalNs = 200_000_000.0,
            valueText = "200",
            unitIndex = TimeUnits.MS,
            cps = 5.0,
            mode = Mode.AUTO_SCROLL,
            scrollDir = 0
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
        unitSpinner.setSelection(cfg.unitIndex.coerceIn(0, TimeUnits.COUNT - 1))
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
        cpsValueText.text = "Target ${ConfigUtil.formatCps(cfg.cps)} CPS"
        cpsInput.setText(ConfigUtil.formatCps(cfg.cps))
        cpsSeekBar.progress = seekFromCps(cfg.cps)
        updatingCpsUi = false
        suppressIntervalEvents = false
        applyModeVisibility(cfg.mode)
        updateCpsInfo(cfg.intervalNs, cfg.cps)
        updateDrawMacroStatus()
        refreshTargetsUi()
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
        if (value == null || value <= 0.0 || value.isNaN() || value.isInfinite()) {
            Toast.makeText(this, "Enter a valid interval value", Toast.LENGTH_SHORT).show()
            return false
        }
        val unitIndex = unitSpinner.selectedItemPosition.coerceIn(0, TimeUnits.COUNT - 1)
        val rawNs = TimeUnits.toNs(value, unitIndex)
        if (rawNs <= 0.0 || rawNs.isNaN() || rawNs.isInfinite()) {
            Toast.makeText(this, "Interval must be above zero", Toast.LENGTH_SHORT).show()
            return false
        }
        val intervalNs = rawNs.coerceIn(TimeUnits.MIN_INTERVAL_NS, TimeUnits.MAX_INTERVAL_NS)
        val cps = TimeUnits.cpsFor(intervalNs)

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

        val prefs = getSharedPreferences(Keys.PREFS, MODE_PRIVATE)
        val targets = TargetStore.parse(prefs.getString(Keys.TARGETS, ""))
        val maxTarget = if (targets.isEmpty()) 0.0 else TargetStore.maxTargetCps(targets, cps)
        val retry: () -> Unit = { persistSettings(showToast) }
        if (!ensureAdvancedOrRetry(cps, intervalNs, unitIndex, maxTarget, retry)) return false

        val dir = when {
            radioScrollDown.isChecked -> 1
            radioScrollLeft.isChecked -> 2
            radioScrollRight.isChecked -> 3
            else -> 0
        }
        val old = AppConfig.from(prefs)
        val canonicalValue = ConfigUtil.formatValue(TimeUnits.fromNs(intervalNs, unitIndex))
        val cfg = old.copy(
            intervalNs = intervalNs,
            valueText = canonicalValue,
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
            targetsRaw = old.targetsRaw,
            drawPathRaw = old.drawPathRaw,
            macroRaw = old.macroRaw
        )
        cfg.applyTo(prefs)
        AutoClickService.instance?.onPrefsChanged()
        if (showToast) {
            val note = "Saved: ${TimeUnits.formatUnit(intervalNs, unitIndex)} · ${ConfigUtil.formatCps(cps)} CPS"
            Toast.makeText(this, note, Toast.LENGTH_LONG).show()
        }
        updateCpsInfo(intervalNs, cps)
        refreshAdvancedUi()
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
            } catch (_: Exception) {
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
        } catch (_: Exception) {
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
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "No browser found to open the link", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, "Could not open the link", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
        populateFromPrefs()
        refreshProfileUi()
        refreshReopenUi()
        refreshAdvancedUi()
        refreshVersionText()
        polling = true
        mainHandler.removeCallbacks(cpsPoller)
        mainHandler.post(cpsPoller)
    }

    override fun onPause() {
        super.onPause()
        polling = false
        mainHandler.removeCallbacks(cpsPoller)
    }

    override fun onDestroy() {
        super.onDestroy()
        polling = false
        mainHandler.removeCallbacks(cpsPoller)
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
        private const val REQUEST_PICK_AVATAR = 7001
        private const val RELEASES_API =
            "https://api.github.com/repos/ferrazleninhaa-ai/AutoClicker/releases/latest"
    }
}
