package com.example.autoclicker

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.ArrayDeque

object ProfileStore {
    const val DEFAULT_APP_NAME = "Auto Clicker Pro"
    const val DEFAULT_PROFILE_NAME = "Player"
    const val DEFAULT_EMOJI = "🎯"
    val emojis = arrayOf("🎯", "⚡", "🔥", "🎮", "🤖", "👾", "🚀", "💎")

    fun appName(prefs: SharedPreferences): String {
        val s = prefs.getString(Keys.APP_NAME, null)?.trim()
        return if (s.isNullOrEmpty()) DEFAULT_APP_NAME else s.take(28)
    }

    fun profileName(prefs: SharedPreferences): String {
        val s = prefs.getString(Keys.PROFILE_NAME, null)?.trim()
        return if (s.isNullOrEmpty()) DEFAULT_PROFILE_NAME else s.take(24)
    }

    fun avatarUri(prefs: SharedPreferences): String =
        prefs.getString(Keys.PROFILE_AVATAR_URI, "") ?: ""

    fun avatarEmoji(prefs: SharedPreferences): String {
        val s = prefs.getString(Keys.PROFILE_AVATAR_EMOJI, null)
        return if (s.isNullOrEmpty()) DEFAULT_EMOJI else s
    }

    fun iconStyle(prefs: SharedPreferences): Int =
        prefs.getInt(Keys.ICON_STYLE, 0).coerceIn(0, IconPresets.names.size - 1)
}

object IconPresets {
    val names = arrayOf("Neon Crosshair", "Neon Bolt", "Pulse Ring", "Target Pro")
    val drawableRes = intArrayOf(
        R.drawable.ic_launcher,
        R.drawable.ic_launcher_bolt,
        R.drawable.ic_launcher_pulse,
        R.drawable.ic_launcher_target
    )
    val aliasNames = arrayOf("IconDefault", "IconBolt", "IconPulse", "IconTarget")

    fun apply(ctx: Context, index: Int) {
        val idx = index.coerceIn(0, names.size - 1)
        val pm = ctx.packageManager
        val pkg = ctx.packageName
        try {
            // Enable the selected alias first so the app never loses its launcher entry.
            pm.setComponentEnabledSetting(
                ComponentName(pkg, pkg + "." + aliasNames[idx]),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            for (i in aliasNames.indices) {
                if (i == idx) continue
                pm.setComponentEnabledSetting(
                    ComponentName(pkg, pkg + "." + aliasNames[i]),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        } catch (_: Exception) {
        }
        ctx.getSharedPreferences(Keys.PREFS, Context.MODE_PRIVATE)
            .edit().putInt(Keys.ICON_STYLE, idx).apply()
    }

    /** Re-applies the saved launcher icon after an app update if needed. */
    fun syncIfNeeded(ctx: Context) {
        val idx = ProfileStore.iconStyle(ctx.getSharedPreferences(Keys.PREFS, Context.MODE_PRIVATE))
        if (idx == 0) return
        try {
            val state = ctx.packageManager.getComponentEnabledSetting(
                ComponentName(ctx.packageName, ctx.packageName + "." + aliasNames[idx])
            )
            if (state != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) apply(ctx, idx)
        } catch (_: Exception) {
        }
    }
}

object ExtrasUtil {
    /** Decodes a gallery image to a square bitmap, sampled to avoid large memory use. */
    fun decodeAvatar(ctx: Context, uriText: String, size: Int): Bitmap? {
        if (uriText.isBlank()) return null
        return try {
            val uri = Uri.parse(uriText)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / sample > size * 2 || bounds.outHeight / sample > size * 2) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val src = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return null
            val side = minOf(src.width, src.height)
            val sx = (src.width - side) / 2
            val sy = (src.height - side) / 2
            val square = Bitmap.createBitmap(src, sx, sy, side, side)
            val scaled = Bitmap.createScaledBitmap(square, size, size, true)
            if (square !== scaled) square.recycle()
            if (src !== square && src !== scaled) src.recycle()
            scaled
        } catch (_: Exception) {
            null
        }
    }

    fun presetIconBitmap(ctx: Context, iconStyle: Int, size: Int): Bitmap {
        val safe = iconStyle.coerceIn(0, IconPresets.drawableRes.size - 1)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val d = ctx.getDrawable(IconPresets.drawableRes[safe])
        if (d != null) {
            d.setBounds(0, 0, size, size)
            d.draw(canvas)
        } else {
            canvas.drawColor(Neon.CARD)
        }
        return bmp
    }
}

object ShortcutPinner {
    fun pin(ctx: Context, labelIn: String, avatarUri: String, iconStyle: Int, onResult: (Boolean, String) -> Unit) {
        val label = labelIn.trim().ifEmpty { ProfileStore.DEFAULT_APP_NAME }.take(24)
        val sm = ctx.getSystemService(Context.SHORTCUT_SERVICE) as? ShortcutManager
        if (sm == null || !sm.isRequestPinShortcutSupported) {
            onResult(false, "This launcher does not support pinned shortcuts")
            return
        }
        val appCtx = ctx.applicationContext
        Thread {
            val bitmap = if (avatarUri.isNotBlank()) {
                ExtrasUtil.decodeAvatar(appCtx, avatarUri, 192) ?: ExtrasUtil.presetIconBitmap(appCtx, iconStyle, 192)
            } else {
                ExtrasUtil.presetIconBitmap(appCtx, iconStyle, 192)
            }
            Handler(Looper.getMainLooper()).post {
                try {
                    val launch = Intent(appCtx, MainActivity::class.java).apply {
                        action = Intent.ACTION_MAIN
                        addCategory(Intent.CATEGORY_LAUNCHER)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    val shortcut = ShortcutInfo.Builder(appCtx, "autoclicker_custom_" + (System.currentTimeMillis() % 1000000L))
                        .setShortLabel(label.take(12))
                        .setLongLabel(label)
                        .setIcon(Icon.createWithBitmap(bitmap))
                        .setIntent(launch)
                        .build()
                    val callback = android.app.PendingIntent.getActivity(
                        appCtx,
                        4107,
                        Intent(appCtx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                    )
                    val ok = sm.requestPinShortcut(shortcut, callback.intentSender)
                    if (ok) onResult(true, "Shortcut request sent — confirm it on your home screen")
                    else onResult(false, "Launcher refused the pinned shortcut")
                } catch (e: Exception) {
                    onResult(false, "Could not pin shortcut: ${e.message ?: "unknown error"}")
                }
            }
        }.start()
    }
}

object LogTail {
    private const val LIMIT = 80
    private val lines = ArrayDeque<String>()

    @Synchronized
    fun add(message: String) {
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        lines.addLast("$stamp $message")
        while (lines.size > LIMIT) lines.removeFirst()
    }

    @Synchronized
    fun dump(max: Int = 45): String {
        if (lines.isEmpty()) return "(no events logged yet)"
        return lines.toList().takeLast(max).joinToString("\n")
    }
}

object BugReport {
    fun build(ctx: Context, description: String): String {
        val prefs = ctx.getSharedPreferences(Keys.PREFS, Context.MODE_PRIVATE)
        val cfg = AppConfig.from(prefs)
        val targets = TargetStore.parse(prefs.getString(Keys.TARGETS, ""))
        val pkgInfo = try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        } catch (_: Exception) {
            null
        }
        val version = pkgInfo?.versionName ?: "?"
        val code = if (Build.VERSION.SDK_INT >= 28) pkgInfo?.longVersionCode ?: 0L else (pkgInfo?.versionCode ?: 0).toLong()
        val dm = ctx.resources.displayMetrics
        val accessibilityOn = try {
            val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
            enabled.contains(ctx.packageName + "/" + AutoClickService::class.java.name) ||
                enabled.contains(ctx.packageName + "/." + AutoClickService::class.java.simpleName)
        } catch (_: Exception) {
            false
        }
        val sb = StringBuilder()
        sb.append("### Description\n")
        sb.append(description.trim().ifEmpty { "(describe what happened)" })
        sb.append("\n\n### Device & app\n")
        sb.append("App: AutoClicker v$version ($code)\n")
        sb.append("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})\n")
        sb.append("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
        sb.append("Display: ${dm.widthPixels}×${dm.heightPixels} @ ${dm.densityDpi}dpi\n")
        sb.append("Accessibility service enabled: $accessibilityOn\n")
        sb.append("Advanced phone: ${Advanced.isAdvancedPhone(ctx)} · verified: ${prefs.getBoolean(Keys.ADVANCED_VERIFIED, false)}\n")
        sb.append("Timing: ${TimeUnits.formatUnit(cfg.intervalNs, cfg.unitIndex)} · target ${ConfigUtil.formatCps(cfg.cps)} CPS\n")
        sb.append("Mode: ${Mode.names[cfg.mode]} · targets: ${targets.size}\n")
        sb.append("Targets: ${TargetStore.shortSummary(targets, cfg.cps)}\n")
        sb.append("Reopen method: ${ReopenMethod.names[prefs.getInt(Keys.REOPEN_METHOD, 0).coerceIn(0, ReopenMethod.names.size - 1)]}\n")
        sb.append("Panel: ${PanelSide.names[prefs.getInt(Keys.PANEL_SIDE, 1).coerceIn(0, 1)]}, y=${prefs.getInt(Keys.PANEL_Y, -1)}\n")
        sb.append("Rotation: orientation=${ctx.resources.configuration.orientation}, size=${dm.widthPixels}x${dm.heightPixels}\n")
        sb.append("\n### Recent events\n```\n")
        sb.append(LogTail.dump())
        sb.append("\n```\n")
        return sb.toString()
    }

    fun issueUrl(description: String, body: String): String {
        val titleLine = description.trim().lineSequence().firstOrNull()?.take(70).orEmpty().ifBlank { "Bug report" }
        val title = "Bug: $titleLine"
        val encodedTitle = URLEncoder.encode(title, "UTF-8").replace("+", "%20")
        val encodedBody = URLEncoder.encode(body.take(4200), "UTF-8").replace("+", "%20")
        return "https://github.com/ferrazleninhaa-ai/AutoClicker/issues/new?title=$encodedTitle&body=$encodedBody"
    }
}

class ReopenReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent?.action != AutoClickService.ACTION_REOPEN) return
        val svc = AutoClickService.instance
        if (svc != null) {
            svc.restoreUiFromOutside()
        } else if (context != null) {
            try {
                context.startActivity(
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                )
            } catch (_: Exception) {
            }
        }
    }
}
