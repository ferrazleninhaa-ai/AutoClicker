package com.example.autoclicker

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.RadioButton
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToLong

class MainActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var intervalInput: EditText
    private lateinit var unitSpinner: Spinner
    private lateinit var modeSpinner: Spinner
    private lateinit var scrollSection: View
    private lateinit var shapeSection: View
    private lateinit var radioSwipeUp: RadioButton
    private lateinit var radioSwipeDown: RadioButton
    private lateinit var shapeSpinner: Spinner
    private lateinit var shapeSizeInput: EditText
    private lateinit var jitterInput: EditText
    private lateinit var maxCyclesInput: EditText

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
    private val modeNames = arrayOf(
        "Tap — point(s) sequence",
        "Scroll swipe at cursor",
        "Shape drawing at cursor"
    )
    private val shapeNames = arrayOf(
        "Circle",
        "Square",
        "Triangle",
        "Star"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<View>(R.id.rootBg).background = TextureDrawable(resources.displayMetrics.density)

        statusText = findViewById(R.id.statusText)
        intervalInput = findViewById(R.id.intervalInput)
        unitSpinner = findViewById(R.id.unitSpinner)
        modeSpinner = findViewById(R.id.modeSpinner)
        scrollSection = findViewById(R.id.scrollSection)
        shapeSection = findViewById(R.id.shapeSection)
        radioSwipeUp = findViewById(R.id.radioSwipeUp)
        radioSwipeDown = findViewById(R.id.radioSwipeDown)
        shapeSpinner = findViewById(R.id.shapeSpinner)
        shapeSizeInput = findViewById(R.id.shapeSizeInput)
        jitterInput = findViewById(R.id.jitterInput)
        maxCyclesInput = findViewById(R.id.maxCyclesInput)

        setupSpinner(unitSpinner, unitNames)
        setupSpinner(modeSpinner, modeNames)
        setupSpinner(shapeSpinner, shapeNames)

        modeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                applyModeVisibility(position)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        val prefs = getSharedPreferences(AutoClickService.PREFS, MODE_PRIVATE)
        val savedValue = prefs.getString("value_text", null)
        if (savedValue != null) {
            intervalInput.setText(savedValue)
        } else {
            val savedMs = prefs.getLong(AutoClickService.KEY_INTERVAL_MS, AutoClickService.DEFAULT_INTERVAL_MS)
            intervalInput.setText(savedMs.toString())
        }
        unitSpinner.setSelection(prefs.getInt("unit_index", 1).coerceIn(0, unitNames.size - 1))
        modeSpinner.setSelection(prefs.getInt(AutoClickService.KEY_MODE, AutoClickService.MODE_TAP).coerceIn(0, modeNames.size - 1))
        val swipeUp = prefs.getBoolean(AutoClickService.KEY_SCROLL_UP, true)
        if (swipeUp) radioSwipeUp.isChecked = true else radioSwipeDown.isChecked = true
        shapeSpinner.setSelection(prefs.getInt(AutoClickService.KEY_SHAPE, AutoClickService.SHAPE_CIRCLE).coerceIn(0, shapeNames.size - 1))
        shapeSizeInput.setText(prefs.getInt(AutoClickService.KEY_SHAPE_SIZE, 200).toString())
        jitterInput.setText(prefs.getInt(AutoClickService.KEY_JITTER, 0).toString())
        maxCyclesInput.setText(prefs.getInt(AutoClickService.KEY_MAX_CYCLES, 0).toString())
        applyModeVisibility(modeSpinner.selectedItemPosition)

        findViewById<Button>(R.id.enableButton).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        findViewById<Button>(R.id.saveButton).setOnClickListener {
            saveSettings()
        }
    }

    private fun setupSpinner(spinner: Spinner, items: Array<String>) {
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, items)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
    }

    private fun applyModeVisibility(modePosition: Int) {
        scrollSection.visibility = if (modePosition == AutoClickService.MODE_SCROLL) View.VISIBLE else View.GONE
        shapeSection.visibility = if (modePosition == AutoClickService.MODE_SHAPE) View.VISIBLE else View.GONE
    }

    private fun saveSettings() {
        val rawValue = intervalInput.text.toString().trim().replace(',', '.')
        val value = rawValue.toDoubleOrNull()
        if (value == null || value <= 0.0) {
            Toast.makeText(this, "Enter a valid interval value", Toast.LENGTH_SHORT).show()
            return
        }
        val unitIndex = unitSpinner.selectedItemPosition.coerceIn(0, unitNames.size - 1)
        val ms = (value * unitFactorMs[unitIndex]).roundToLong().coerceAtLeast(1L)

        val sizeText = shapeSizeInput.text.toString().trim()
        val sizeValue = sizeText.toIntOrNull()
        if (sizeValue == null || sizeValue < 20 || sizeValue > 2000) {
            Toast.makeText(this, "Shape size must be 20–2000 px", Toast.LENGTH_SHORT).show()
            return
        }

        val jitterText = jitterInput.text.toString().trim()
        val jitterValue = if (jitterText.isEmpty()) 0 else jitterText.toIntOrNull()
        if (jitterValue == null || jitterValue < 0 || jitterValue > 50) {
            Toast.makeText(this, "Jitter must be 0–50 %", Toast.LENGTH_SHORT).show()
            return
        }

        val cyclesText = maxCyclesInput.text.toString().trim()
        val cyclesValue = if (cyclesText.isEmpty()) 0 else cyclesText.toIntOrNull()
        if (cyclesValue == null || cyclesValue < 0) {
            Toast.makeText(this, "Auto-stop cycles must be 0 or more", Toast.LENGTH_SHORT).show()
            return
        }

        val prefs = getSharedPreferences(AutoClickService.PREFS, MODE_PRIVATE)
        prefs.edit()
            .putLong(AutoClickService.KEY_INTERVAL_MS, ms)
            .putString("value_text", rawValue)
            .putInt("unit_index", unitIndex)
            .putInt(AutoClickService.KEY_MODE, modeSpinner.selectedItemPosition)
            .putBoolean(AutoClickService.KEY_SCROLL_UP, radioSwipeUp.isChecked)
            .putInt(AutoClickService.KEY_SHAPE, shapeSpinner.selectedItemPosition)
            .putInt(AutoClickService.KEY_SHAPE_SIZE, sizeValue)
            .putInt(AutoClickService.KEY_JITTER, jitterValue)
            .putInt(AutoClickService.KEY_MAX_CYCLES, cyclesValue)
            .apply()

        AutoClickService.instance?.onPrefsChanged()

        val note = if (ms < AutoClickService.MIN_INTERVAL_MS) {
            "Android runs it at the ~${AutoClickService.MIN_INTERVAL_MS} ms minimum"
        } else {
            "$ms ms"
        }
        Toast.makeText(this, "Saved: $note", Toast.LENGTH_LONG).show()
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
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
            statusText.text = "Accessibility service: ON\nCrosshair, markers and the control bar should be visible on screen."
            statusText.setTextColor(0xFF66BB6A.toInt())
        } else {
            statusText.text = "Accessibility service: OFF\nTap the button below, then enable \"Auto Clicker\" in Settings."
            statusText.setTextColor(0xFFEF5350.toInt())
        }
    }
}
