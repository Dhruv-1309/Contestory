package com.example.contesttracker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build

object NotificationChannelManager {
    const val CHANNEL_ID = "contest_reminders"
    const val ALARM_CHANNEL_ID = "contest_alarms"

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager: NotificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val channel = NotificationChannel(
                CHANNEL_ID,
                "Contest Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "High-priority 1-hour and 15-minute reminders for upcoming coding contests"
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 300L, 200L, 300L)
                enableLights(true)
                setSound(soundUri, audioAttributes)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            notificationManager.createNotificationChannel(channel)

            val alarmChannel = NotificationChannel(
                ALARM_CHANNEL_ID,
                "Contest alarms",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Audible alarms for enabled contests"
                setSound(null, null)
                enableVibration(false)
            }
            notificationManager.createNotificationChannel(alarmChannel)
        }
    }
}
