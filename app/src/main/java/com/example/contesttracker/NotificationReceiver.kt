package com.example.contesttracker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Legacy-compatible BroadcastReceiver for scheduled contest reminders.
 * Delegates synchronously to [ContestAlarmReceiver.postReminderNotification]
 * with zero network or database I/O.
 */
class NotificationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        ContestAlarmReceiver.postReminderNotification(context, intent)
    }

    companion object {
        const val ACTION_CONTEST_REMINDER = "com.example.contesttracker.action.CONTEST_REMINDER"
        const val EXTRA_CONTEST_ID = "contest_id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_PLATFORM = "platform"
        const val EXTRA_CONTEST_URL = "contest_url"
        const val EXTRA_OFFSET_MINUTES = "offset_minutes"
        const val EXTRA_REQUEST_CODE = "request_code"
        const val EXTRA_IS_TEST = "is_test"
    }
}
