package com.example.autoclicker

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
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
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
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

    @Volatile
    private var updateCheckInProgress = false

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

        findViewById<Button>(R.id.checkUpdateButton).setOnClickListener {
            checkForUpdates(silent = false)
        }

        checkForUpdates(silent = true)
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
                            val assetName = asset.optString("name")
                            if (assetName.lowercase().endsWith(".apk")) {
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

    companion object {
        private const val RELEASES_API =
            "https://api.github.com/repos/ferrazleninhaa-ai/AutoClicker/releases/latest"
    }
}
