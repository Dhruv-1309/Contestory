package com.example.contesttracker

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Restores all upcoming contest reminders/alarms and the periodic refresh alarm
 * across reboots, locked boots, app updates, clock/timezone changes, and
 * exact-alarm permission state changes.
 *
 * Uses [goAsync] with an IO coroutine so DataStore reads/writes never block the
 * main thread and always releases [BroadcastReceiver.PendingResult.finish].
 */
class BootAndUpdateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in ALLOWED_ACTIONS) {
            Log.w(TAG, "Ignoring unexpected broadcast action: $action")
            return
        }

        // DataStore and SharedPreferences live in credential-encrypted storage,
        // which is unavailable during LOCKED_BOOT_COMPLETED before user unlock.
        // Android will deliver BOOT_COMPLETED once unlocked.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager
            if (userManager != null && !userManager.isUserUnlocked) {
                Log.d(TAG, "Received $action while device is locked; waiting for BOOT_COMPLETED after unlock.")
                return
            }
        }

        val appContext = context.applicationContext
        val pendingResult = goAsync()

        Log.d(TAG, "Received $action — rescheduling persisted contest alarms.")

        receiverScope.launch {
            try {
                withTimeoutOrNull(RESCHEDULE_TIMEOUT_MS) {
                    NotificationChannelManager.createNotificationChannel(appContext)

                    val scheduler = NotificationScheduler(appContext)
                    scheduler.rescheduleFromPersistedStore(synchronous = true)

                    if (action != AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED ||
                        scheduler.canScheduleExactAlarms()
                    ) {
                        val prefs = appContext.getSharedPreferences(
                            SettingsActivity.PREFS_NAME,
                            Context.MODE_PRIVATE
                        )
                        if (prefs.getBoolean(KEY_ENABLE_NOTIFICATIONS, true)) {
                            DailyRefreshScheduler.schedule(appContext)
                        }
                    }
                } ?: Log.w(TAG, "Reschedule timed out after ${RESCHEDULE_TIMEOUT_MS}ms for $action")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to reschedule alarms for $action", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "BootAndUpdateReceiver"
        private const val KEY_ENABLE_NOTIFICATIONS = "enable_notifications"
        private const val RESCHEDULE_TIMEOUT_MS = 8_000L

        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        internal val ALLOWED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        )
    }
}
