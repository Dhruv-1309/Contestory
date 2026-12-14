package com.example.contesttracker

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Restores all upcoming dual contest alarms and the daily background refresh
 * after device boot, app update, system clock/timezone change, or exact-alarm
 * permission change — using local DataStore persistence with zero network work.
 */
class RescheduleAlarmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in ALLOWED_ACTIONS) {
            Log.w(TAG, "Ignoring unexpected broadcast action: $action")
            return
        }

        Log.d(TAG, "Received $action — rescheduling persisted contest alarms.")

        val scheduler = NotificationScheduler(context)
        scheduler.rescheduleFromPersistedStore(synchronous = true)

        if (action != AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED ||
            scheduler.canScheduleExactAlarms()
        ) {
            val prefs = context.getSharedPreferences(SettingsActivity.PREFS_NAME, Context.MODE_PRIVATE)
            if (prefs.getBoolean("enable_notifications", true)) {
                DailyRefreshScheduler.schedule(context)
            }
        }
    }

    companion object {
        private const val TAG = "RescheduleAlarmsRx"

        internal val ALLOWED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        )
    }
}
