package com.example.contesttracker

import android.Manifest
import android.app.NotificationManager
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
import androidx.core.content.ContextCompat
import java.util.Objects

/**
 * Self-contained BroadcastReceiver for scheduled contest reminders and the Settings test alarm.
 * Reads all contest metadata directly from Intent extras and posts immediately with zero network/DB I/O.
 */
class NotificationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        NotificationChannelManager.createNotificationChannel(context)

        val isTest = intent.getBooleanExtra(EXTRA_IS_TEST, false)
        val contestId = intent.getLongExtra(EXTRA_CONTEST_ID, -1L)
        val title = intent.getStringExtra(EXTRA_TITLE)
            ?: intent.getStringExtra(LEGACY_EXTRA_CONTEST_NAME)
            ?: if (isTest) "Contestory Test Alarm" else return
        val platform = intent.getStringExtra(EXTRA_PLATFORM) ?: "Contest"
        val contestUrl = intent.getStringExtra(EXTRA_CONTEST_URL)
            ?: intent.getStringExtra(LEGACY_EXTRA_URL)
            ?: ""
        val offsetMinutes = intent.getIntExtra(EXTRA_OFFSET_MINUTES, 0)
        val requestCode = if (intent.hasExtra(EXTRA_REQUEST_CODE)) {
            intent.getIntExtra(EXTRA_REQUEST_CODE, 0)
        } else if (intent.hasExtra(LEGACY_EXTRA_NOTIFICATION_ID)) {
            intent.getIntExtra(LEGACY_EXTRA_NOTIFICATION_ID, 0)
        } else {
            Objects.hash(contestId, offsetMinutes)
        }

        val notificationTitle: String
        val notificationBody: String
        if (isTest) {
            notificationTitle = "Contestory Test Alarm"
            notificationBody = "10-second setAlarmClock() test fired reliably!"
        } else {
            val leadLabel = when (offsetMinutes) {
                60 -> "1 hour"
                15 -> "15 minutes"
                else -> if (offsetMinutes > 0) "$offsetMinutes minutes" else "soon"
            }
            notificationTitle = "$platform contest starts in $leadLabel"
            notificationBody = intent.getStringExtra(LEGACY_EXTRA_BODY)
                ?: when (offsetMinutes) {
                    60 -> "$title starts in 1 hour. Get ready!"
                    15 -> "$title starts in 15 minutes. Join now!"
                    else -> "$title is starting soon!"
                }
        }

        val clickIntent = buildTapIntent(context, contestUrl)

        val contentPendingIntent = PendingIntent.getActivity(
            context,
            requestCode,
            clickIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val builder = NotificationCompat.Builder(context, NotificationChannelManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(notificationTitle)
            .setContentText(notificationBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notificationBody))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSound(soundUri)
            .setVibrate(longArrayOf(0L, 300L, 200L, 300L))
            .setDefaults(NotificationCompat.DEFAULT_LIGHTS)
            .setColor(ContextCompat.getColor(context, R.color.accent_purple))
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "POST_NOTIFICATIONS not granted; cannot post reminder for contestId=$contestId")
            return
        }

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        try {
            notificationManager?.notify(requestCode, builder.build())
        } catch (se: SecurityException) {
            Log.e(TAG, "Failed to post notification due to missing permission", se)
        }
    }

    private fun buildTapIntent(context: Context, contestUrl: String): Intent {
        val trimmed = contestUrl.trim()
        if (trimmed.isNotEmpty()) {
            val candidate = if ("://" in trimmed) trimmed else "https://$trimmed"
            val parsed = Uri.parse(candidate)
            if (parsed.scheme.equals("http", ignoreCase = true) ||
                parsed.scheme.equals("https", ignoreCase = true)
            ) {
                return Intent(Intent.ACTION_VIEW, parsed).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
            }
        }
        return Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
    }

    companion object {
        private const val TAG = "NotificationReceiver"

        const val ACTION_CONTEST_REMINDER = "com.example.contesttracker.action.CONTEST_REMINDER"
        const val EXTRA_CONTEST_ID = "contest_id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_PLATFORM = "platform"
        const val EXTRA_CONTEST_URL = "contest_url"
        const val EXTRA_OFFSET_MINUTES = "offset_minutes"
        const val EXTRA_REQUEST_CODE = "request_code"
        const val EXTRA_IS_TEST = "is_test"

        private const val LEGACY_EXTRA_CONTEST_NAME = "contest_name"
        private const val LEGACY_EXTRA_URL = "url"
        private const val LEGACY_EXTRA_BODY = "body"
        private const val LEGACY_EXTRA_NOTIFICATION_ID = "notification_id"
    }
}
