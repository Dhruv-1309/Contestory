package com.example.contesttracker

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale

/**
 * Centralizes live OS-verified notification reliability checks, system settings
 * navigation, OEM background-restriction guidance, and the exact-alarm prompt.
 */
object NotificationReliabilityHelper {

    const val REQUEST_POST_NOTIFICATIONS = 1001

    data class OemGuidance(
        val manufacturerLabel: String,
        val steps: String,
        val isKnownAggressiveOem: Boolean
    )

    /**
     * Returns true if notification permission and app notifications are enabled,
     * false if denied/disabled, or null if status could not be read reliably.
     */
    fun getNotificationPermissionStatus(context: Context): Boolean? = runCatching {
        val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        runtimeGranted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }.getOrNull()

    fun isNotificationPermissionGranted(context: Context): Boolean =
        getNotificationPermissionStatus(context) == true

    fun isExactAlarmRequired(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    /**
     * Returns true if exact alarms are allowed (or not required on Android < 12),
     * false if denied, or null if AlarmManager is unavailable/throws.
     */
    fun getExactAlarmStatus(context: Context): Boolean? {
        if (!isExactAlarmRequired()) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as? android.app.AlarmManager
            ?: return null
        return runCatching { am.canScheduleExactAlarms() }.getOrNull()
    }

    fun isExactAlarmGranted(context: Context): Boolean =
        getExactAlarmStatus(context) == true

    /**
     * Returns true if battery optimization is unrestricted (ignored),
     * false if restricted, or null if the system service is unavailable.
     * Never reports unknown status as unrestricted/allowed.
     */
    fun getBatteryOptimizationStatus(context: Context): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = context.getSystemService(PowerManager::class.java) ?: return null
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrNull()
    }

    fun isBatteryOptimizationIgnored(context: Context): Boolean =
        getBatteryOptimizationStatus(context) == true

    fun isFullScreenIntentGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return true
        return nm.canUseFullScreenIntent()
    }

    fun openFullScreenIntentSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                Uri.parse("package:${context.packageName}")
            )
            launchSettingsIntent(context, intent)
        }
    }

    fun requestOrOpenNotificationSettings(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            openAppNotificationSettings(activity)
            return
        }
        val runtimeGranted = ContextCompat.checkSelfPermission(
            activity,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (runtimeGranted) {
            // Runtime permission is granted, so system-level app notifications are toggled off.
            openAppNotificationSettings(activity)
            return
        }
        val shouldShowRationale = ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.POST_NOTIFICATIONS
        )
        if (shouldShowRationale) {
            openAppNotificationSettings(activity)
        } else {
            ActivityCompat.requestPermissions(
                activity,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_POST_NOTIFICATIONS
            )
        }
    }

    fun openAppNotificationSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            )
        }
        launchSettingsIntent(context, intent)
    }

    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:${context.packageName}")
            )
            launchSettingsIntent(context, intent)
        }
    }

    fun openBatteryOptimizationSettings(context: Context): Boolean {
        val requestIntent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        )
        if (tryLaunch(context, requestIntent)) return true

        val listIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        if (tryLaunch(context, listIntent)) return true

        return openAppDetailsSettings(context)
    }

    fun openAppDetailsSettings(context: Context): Boolean {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        )
        val launched = tryLaunch(context, intent)
        if (!launched) {
            Toast.makeText(context, R.string.error_open_settings, Toast.LENGTH_SHORT).show()
        }
        return launched
    }

    fun getOemBackgroundGuidance(): OemGuidance {
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase(Locale.US)
        return when {
            manufacturer.contains("vivo") || manufacturer.contains("iqoo") -> OemGuidance(
                manufacturerLabel = "Vivo / iQOO",
                steps = "• Enable Autostart for Contestory\n" +
                    "• Set Background power consumption management to Don't restrict / High\n" +
                    "• Lock Contestory in Recent Apps so it isn't cleared overnight",
                isKnownAggressiveOem = true
            )
            manufacturer.contains("xiaomi") || manufacturer.contains("redmi") || manufacturer.contains("poco") -> OemGuidance(
                manufacturerLabel = "Xiaomi / Redmi / POCO",
                steps = "• Enable Autostart in App info\n" +
                    "• Set Battery saver to No restrictions\n" +
                    "• Lock Contestory in Recent Apps (swipe down or tap lock icon)",
                isKnownAggressiveOem = true
            )
            manufacturer.contains("oppo") || manufacturer.contains("realme") || manufacturer.contains("oneplus") -> OemGuidance(
                manufacturerLabel = "Oppo / Realme / OnePlus",
                steps = "• Enable Auto-launch / Allow background activity\n" +
                    "• Set Battery optimization to Don't optimize / Unrestricted\n" +
                    "• Lock Contestory in Recent Apps",
                isKnownAggressiveOem = true
            )
            manufacturer.contains("samsung") -> OemGuidance(
                manufacturerLabel = "Samsung",
                steps = "• Set Battery usage to Unrestricted in App info\n" +
                    "• Remove Contestory from Sleeping and Deep sleeping apps",
                isKnownAggressiveOem = true
            )
            else -> OemGuidance(
                manufacturerLabel = Build.MANUFACTURER?.replaceFirstChar {
                    if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString()
                }.takeUnless { it.isNullOrBlank() } ?: "Device",
                steps = "• Set Battery usage to Unrestricted in App info\n" +
                    "• Allow background activity / Autostart if offered by your phone settings",
                isKnownAggressiveOem = false
            )
        }
    }

    fun promptExactAlarmIfNeeded(context: Context) {
        if (isExactAlarmGranted(context)) return
        if (context is Activity && !context.isFinishing && !context.isDestroyed) {
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.exact_alarm_dialog_title)
                .setMessage(R.string.exact_alarm_dialog_message)
                .setPositiveButton(R.string.exact_alarm_dialog_action) { _, _ ->
                    openExactAlarmSettings(context)
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        } else {
            Toast.makeText(context, R.string.exact_alarm_prompt_toast, Toast.LENGTH_LONG).show()
        }
    }

    private fun tryLaunch(context: Context, intent: Intent): Boolean =
        runCatching {
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)

    private fun launchSettingsIntent(context: Context, intent: Intent): Boolean {
        if (tryLaunch(context, intent)) return true
        return openAppDetailsSettings(context)
    }
}
