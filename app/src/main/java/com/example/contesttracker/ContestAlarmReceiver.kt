package com.example.contesttracker

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Zero-IO BroadcastReceiver for scheduled contest reminders and the audible
 * five-minute contest alarm scheduled by [NotificationScheduler].
 * Reads all contest metadata directly from Intent extras and posts synchronously.
 */
class ContestAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        NotificationChannelManager.createNotificationChannel(context)

        if (intent.action == NotificationReceiver.ACTION_CONTEST_REMINDER) {
            postReminderNotification(context, intent)
            return
        }

        val contestId = intent.getLongExtra(EXTRA_CONTEST_ID, -1L)
        val contestName = intent.getStringExtra(EXTRA_CONTEST_NAME)
            ?: intent.getStringExtra(EXTRA_CONTEST_TITLE)
            ?: return
        val platform = intent.getStringExtra(EXTRA_PLATFORM) ?: "Contest"
        val alarmId = intent.getIntExtra(EXTRA_ALARM_ID, 0)
            .takeIf { it != 0 }
            ?: intent.getIntExtra(EXTRA_REQUEST_CODE, 0).takeIf { it != 0 }
            ?: AlarmRingingService.FALLBACK_NOTIFICATION_ID
        val url = intent.getStringExtra(EXTRA_URL)
            ?: intent.getStringExtra(EXTRA_CONTEST_URL)
            ?: ""
        val startTimeMillis = intent.getLongExtra(EXTRA_START_TIME_MILLIS, 0L)

        val serviceIntent = Intent(context, AlarmRingingService::class.java).apply {
            action = AlarmRingingService.ACTION_START_ALARM
            putExtra(EXTRA_CONTEST_ID, contestId)
            putExtra(EXTRA_CONTEST_NAME, contestName)
            putExtra(EXTRA_CONTEST_TITLE, contestName)
            putExtra(EXTRA_PLATFORM, platform)
            putExtra(EXTRA_ALARM_ID, alarmId)
            putExtra(EXTRA_URL, url)
            putExtra(EXTRA_CONTEST_URL, url)
            putExtra(EXTRA_START_TIME_MILLIS, startTimeMillis)
        }

        try {
            ContextCompat.startForegroundService(context, serviceIntent)
        } catch (e: Exception) {
            Log.e(TAG, "Cannot start AlarmRingingService in foreground ($e). Showing fallback notification.", e)
            showFallbackNotification(context, contestId, contestName, platform, alarmId, url, startTimeMillis)
        }
    }

    private fun showFallbackNotification(
        context: Context,
        contestId: Long,
        contestName: String,
        platform: String,
        alarmId: Int,
        url: String,
        startTimeMillis: Long
    ) {
        val activeAlarm = ActiveAlarm(
            contestId = contestId,
            title = contestName,
            platform = platform,
            contestUrl = url,
            startTimeMillis = startTimeMillis,
            alarmId = alarmId,
            startedAtMillis = System.currentTimeMillis()
        )
        val notification = AlarmRingingService.buildRingingNotification(
            context = context,
            alarm = activeAlarm,
            channelId = NotificationChannelManager.CHANNEL_ID
        )
        notifyIfPermitted(context, alarmId, notification, contestId)
    }

    companion object {
        private const val TAG = "ContestAlarmReceiver"
        private val REMINDER_VIBRATION_PATTERN = longArrayOf(0L, 300L, 200L, 300L)

        // Audible 5-minute alarm extras (kept stable for ContestAlarmService)
        const val EXTRA_CONTEST_NAME = "contest_alarm_name"
        const val EXTRA_PLATFORM = "contest_alarm_platform"
        const val EXTRA_ALARM_ID = "contest_alarm_id"
        const val EXTRA_URL = "contest_alarm_url"

        // Self-contained zero-IO reminder extras
        const val EXTRA_CONTEST_ID = "contest_id"
        const val EXTRA_CONTEST_TITLE = "contest_title"
        const val EXTRA_START_TIME_MILLIS = "start_time_millis"
        const val EXTRA_LEAD_TIME_LABEL = "lead_time_label"
        const val EXTRA_CONTEST_URL = "contest_url"
        const val EXTRA_OFFSET_MINUTES = "offset_minutes"
        const val EXTRA_REQUEST_CODE = "request_code"
        const val EXTRA_IS_TEST = "is_test"

        // Legacy fallback keys
        private const val LEGACY_EXTRA_TITLE = "title"
        private const val LEGACY_EXTRA_CONTEST_NAME = "contest_name"
        private const val LEGACY_EXTRA_PLATFORM = "platform"
        private const val LEGACY_EXTRA_BODY = "body"
        private const val LEGACY_EXTRA_URL = "url"
        private const val LEGACY_EXTRA_NOTIFICATION_ID = "notification_id"

        internal fun postReminderNotification(context: Context, intent: Intent) {
            NotificationChannelManager.createNotificationChannel(context)

            val isTest = intent.getBooleanExtra(EXTRA_IS_TEST, false)
            val contestId = intent.getLongExtra(EXTRA_CONTEST_ID, -1L)
            val contestTitle = intent.getStringExtra(EXTRA_CONTEST_TITLE)
                ?: intent.getStringExtra(LEGACY_EXTRA_TITLE)
                ?: intent.getStringExtra(LEGACY_EXTRA_CONTEST_NAME)
                ?: intent.getStringExtra(EXTRA_CONTEST_NAME)
                ?: if (isTest) "Contestory Test Alarm" else return
            val platform = intent.getStringExtra(EXTRA_PLATFORM)
                ?: intent.getStringExtra(LEGACY_EXTRA_PLATFORM)
                ?: "Contest"
            val contestUrl = intent.getStringExtra(EXTRA_CONTEST_URL)
                ?: intent.getStringExtra(EXTRA_URL)
                ?: intent.getStringExtra(LEGACY_EXTRA_URL)
                ?: ""
            val startTimeMillis = intent.getLongExtra(EXTRA_START_TIME_MILLIS, 0L)
            val offsetMinutes = intent.getIntExtra(EXTRA_OFFSET_MINUTES, 0)
            val leadTimeLabel = intent.getStringExtra(EXTRA_LEAD_TIME_LABEL)
                ?.takeIf { it.isNotBlank() }
                ?: NotificationScheduler.leadTimeLabel(offsetMinutes)
            val requestCode = if (intent.hasExtra(EXTRA_REQUEST_CODE)) {
                intent.getIntExtra(EXTRA_REQUEST_CODE, 0)
            } else if (intent.hasExtra(LEGACY_EXTRA_NOTIFICATION_ID)) {
                intent.getIntExtra(LEGACY_EXTRA_NOTIFICATION_ID, 0)
            } else {
                NotificationScheduler.alarmRequestCode(contestId, offsetMinutes * 60_000L)
            }.takeIf { it != 0 }
                ?: NotificationScheduler.alarmRequestCode(contestId, offsetMinutes * 60_000L)

            val notificationTitle: String
            val notificationBody: String
            if (isTest) {
                notificationTitle = "Contestory Test Alarm"
                notificationBody = "15-second test notification fired reliably!"
            } else if (offsetMinutes == 0 || leadTimeLabel.equals("now", ignoreCase = true)) {
                notificationTitle = "$platform contest is starting now!"
                notificationBody = intent.getStringExtra(LEGACY_EXTRA_BODY)
                    ?: "$contestTitle is starting now. Good luck!"
            } else {
                notificationTitle = "$platform contest starts in $leadTimeLabel"
                val timeSuffix = if (startTimeMillis > 0L) {
                    " (${ContestTimeUtils.formatLocalClock(context, startTimeMillis)})"
                } else {
                    ""
                }
                notificationBody = intent.getStringExtra(LEGACY_EXTRA_BODY)
                    ?: when (offsetMinutes) {
                        60 -> "$contestTitle starts in 1 hour$timeSuffix. Get ready!"
                        15 -> "$contestTitle starts in 15 minutes$timeSuffix. Join now!"
                        else -> "$contestTitle starts in $leadTimeLabel$timeSuffix. Get ready!"
                    }
            }

            val contentPendingIntent = PendingIntent.getActivity(
                context,
                requestCode,
                buildTapIntent(context, contestUrl),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val defaults = if (soundUri != null) {
                NotificationCompat.DEFAULT_LIGHTS
            } else {
                NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_LIGHTS
            }
            val notification = NotificationCompat.Builder(context, NotificationChannelManager.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(notificationTitle)
                .setContentText(notificationBody)
                .setStyle(NotificationCompat.BigTextStyle().bigText(notificationBody))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .apply {
                    if (soundUri != null) setSound(soundUri)
                }
                .setVibrate(REMINDER_VIBRATION_PATTERN)
                .setDefaults(defaults)
                .setColor(ContextCompat.getColor(context, R.color.accent_purple))
                .setAutoCancel(true)
                .setContentIntent(contentPendingIntent)
                .build()

            val posted = notifyIfPermitted(context, requestCode, notification, contestId)
            if (isTest && posted) {
                context.getSharedPreferences(SettingsActivity.PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putLong(PREF_TEST_POSTED_AT, System.currentTimeMillis())
                    .apply()
            }
        }

        const val PREF_TEST_POSTED_AT = "test_notification_posted_at"

        private fun notifyIfPermitted(
            context: Context,
            notificationId: Int,
            notification: Notification,
            contestId: Long
        ): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                Log.w(TAG, "POST_NOTIFICATIONS not granted; cannot post notification for contestId=$contestId")
                return false
            }

            val notificationManager = NotificationManagerCompat.from(context)
            if (!notificationManager.areNotificationsEnabled()) {
                Log.w(TAG, "Notifications disabled by system settings for contestId=$contestId")
                return false
            }

            return try {
                notificationManager.notify(notificationId, notification)
                true
            } catch (se: SecurityException) {
                Log.e(TAG, "Failed to post notification due to missing permission", se)
                false
            }
        }

        private fun buildTapIntent(context: Context, contestUrl: String): Intent {
            val validated = ContestTimeUtils.validateContestUrl(contestUrl)
            if (validated != null) {
                return Intent(Intent.ACTION_VIEW, Uri.parse(validated)).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
            }
            return Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        }
    }
}
