package com.example.contesttracker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Handles [AlarmRingingService.ACTION_STOP_ALARM] broadcasts from the notification
 * STOP button and swipe/delete intent without triggering background service-start errors.
 */
class StopAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AlarmRingingService.ACTION_STOP_ALARM) return
        val alarmId = intent.getIntExtra(ContestAlarmReceiver.EXTRA_ALARM_ID, 0).takeIf { it != 0 }
        Log.d(TAG, "Received ACTION_STOP_ALARM — stopping ringing alarm (alarmId=$alarmId).")
        AlarmRingingService.stop(context, fallbackNotificationId = alarmId)
    }

    companion object {
        private const val TAG = "StopAlarmReceiver"
    }
}
