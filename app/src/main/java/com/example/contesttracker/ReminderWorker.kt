package com.example.contesttracker

import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/** Inexact fallback used only when Android does not grant exact alarm access. */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val isAudibleAlarm = inputData.getBoolean(EXTRA_IS_AUDIBLE_ALARM, false)
        val contestId = inputData.getLong(ContestAlarmReceiver.EXTRA_CONTEST_ID, -1L)
        val contestTitle = inputData.getString(ContestAlarmReceiver.EXTRA_CONTEST_TITLE)
            ?: inputData.getString(NotificationReceiver.EXTRA_TITLE)
        val platform = inputData.getString(ContestAlarmReceiver.EXTRA_PLATFORM)
            ?: inputData.getString(NotificationReceiver.EXTRA_PLATFORM)
        val contestUrl = inputData.getString(ContestAlarmReceiver.EXTRA_CONTEST_URL)
            ?: inputData.getString(NotificationReceiver.EXTRA_CONTEST_URL)
        val startTimeMillis = inputData.getLong(ContestAlarmReceiver.EXTRA_START_TIME_MILLIS, 0L)
        val leadTimeLabel = inputData.getString(ContestAlarmReceiver.EXTRA_LEAD_TIME_LABEL)
        val offsetMinutes = inputData.getInt(ContestAlarmReceiver.EXTRA_OFFSET_MINUTES, 0)
        val requestCode = inputData.getInt(ContestAlarmReceiver.EXTRA_REQUEST_CODE, 0)
        val isTest = inputData.getBoolean(ContestAlarmReceiver.EXTRA_IS_TEST, false)

        val intent = if (isAudibleAlarm) {
            Intent(applicationContext, ContestAlarmReceiver::class.java).apply {
                action = NotificationScheduler.ACTION_CONTEST_ALARM
                putExtra(ContestAlarmReceiver.EXTRA_CONTEST_ID, contestId)
                putExtra(ContestAlarmReceiver.EXTRA_CONTEST_NAME, contestTitle)
                putExtra(ContestAlarmReceiver.EXTRA_CONTEST_TITLE, contestTitle)
                putExtra(ContestAlarmReceiver.EXTRA_PLATFORM, platform)
                putExtra(ContestAlarmReceiver.EXTRA_START_TIME_MILLIS, startTimeMillis)
                putExtra(ContestAlarmReceiver.EXTRA_LEAD_TIME_LABEL, leadTimeLabel)
                putExtra(ContestAlarmReceiver.EXTRA_ALARM_ID, requestCode)
                putExtra(ContestAlarmReceiver.EXTRA_URL, contestUrl)
                putExtra(ContestAlarmReceiver.EXTRA_CONTEST_URL, contestUrl)
                putExtra(ContestAlarmReceiver.EXTRA_OFFSET_MINUTES, offsetMinutes)
                putExtra(ContestAlarmReceiver.EXTRA_REQUEST_CODE, requestCode)
            }
        } else {
            Intent(applicationContext, ContestAlarmReceiver::class.java).apply {
                action = NotificationReceiver.ACTION_CONTEST_REMINDER
                putExtra(ContestAlarmReceiver.EXTRA_CONTEST_ID, contestId)
                putExtra(ContestAlarmReceiver.EXTRA_CONTEST_TITLE, contestTitle)
                putExtra(ContestAlarmReceiver.EXTRA_PLATFORM, platform)
                putExtra(ContestAlarmReceiver.EXTRA_START_TIME_MILLIS, startTimeMillis)
                putExtra(ContestAlarmReceiver.EXTRA_LEAD_TIME_LABEL, leadTimeLabel)
                putExtra(ContestAlarmReceiver.EXTRA_CONTEST_URL, contestUrl)
                putExtra(ContestAlarmReceiver.EXTRA_OFFSET_MINUTES, offsetMinutes)
                putExtra(ContestAlarmReceiver.EXTRA_REQUEST_CODE, requestCode)
                putExtra(ContestAlarmReceiver.EXTRA_IS_TEST, isTest)
            }
        }

        ContestAlarmReceiver().onReceive(applicationContext, intent)
        return Result.success()
    }

    companion object {
        const val EXTRA_IS_AUDIBLE_ALARM = "is_audible_alarm"
    }
}
