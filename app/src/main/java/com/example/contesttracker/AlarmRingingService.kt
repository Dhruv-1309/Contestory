package com.example.contesttracker

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Snapshot of the currently ringing 5-minute contest alarm. */
data class ActiveAlarm(
    val contestId: Long,
    val title: String,
    val platform: String,
    val contestUrl: String,
    val startTimeMillis: Long,
    val alarmId: Int,
    val startedAtMillis: Long
)

/** Shared singleton state holder observed by [AlarmRingingActivity] and [MainActivity]. */
object ActiveAlarmState {
    private val _activeAlarm = MutableStateFlow<ActiveAlarm?>(null)
    val activeAlarm: StateFlow<ActiveAlarm?> = _activeAlarm.asStateFlow()

    internal fun setActive(alarm: ActiveAlarm) {
        _activeAlarm.value = alarm
    }

    internal fun clear() {
        _activeAlarm.value = null
    }
}

/**
 * Centralized single-source-of-truth foreground service for the audible five-minute
 * contest alarm.
 *
 * - Owns the single [MediaPlayer] and [Vibrator] instance (stops any previous alarm
 *   before starting a new one so overlapping audio cannot occur).
 * - Enforces a 2-minute auto-stop safety timeout.
 * - Publishes [ActiveAlarmState.activeAlarm] so UI layers stay synchronized.
 * - Exposes an idempotent [stop] path triggered via [StopAlarmReceiver] broadcast,
 *   notification swipe/delete intent, full-screen activity, or in-app banner.
 */
class AlarmRingingService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val autoStopRunnable = Runnable {
        Log.d(TAG, "Auto-stop safety timeout (${ALARM_TIMEOUT_MS}ms) reached.")
        stop(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val safeIntent = intent ?: run {
            stop(this)
            return START_NOT_STICKY
        }
        if (safeIntent.action == ACTION_STOP_ALARM) {
            stop(this)
            return START_NOT_STICKY
        }

        val title = safeIntent.getStringExtra(ContestAlarmReceiver.EXTRA_CONTEST_TITLE)
            ?: safeIntent.getStringExtra(ContestAlarmReceiver.EXTRA_CONTEST_NAME)
            ?: run {
                stop(this)
                return START_NOT_STICKY
            }
        val contestId = safeIntent.getLongExtra(ContestAlarmReceiver.EXTRA_CONTEST_ID, -1L)
        val platform = safeIntent.getStringExtra(ContestAlarmReceiver.EXTRA_PLATFORM) ?: "Contest"
        val contestUrl = safeIntent.getStringExtra(ContestAlarmReceiver.EXTRA_CONTEST_URL)
            ?: safeIntent.getStringExtra(ContestAlarmReceiver.EXTRA_URL)
            ?: ""
        val startTimeMillis = safeIntent.getLongExtra(ContestAlarmReceiver.EXTRA_START_TIME_MILLIS, 0L)
        val alarmId = safeIntent.getIntExtra(ContestAlarmReceiver.EXTRA_ALARM_ID, 0)
            .takeIf { it != 0 }
            ?: safeIntent.getIntExtra(ContestAlarmReceiver.EXTRA_REQUEST_CODE, 0).takeIf { it != 0 }
            ?: FALLBACK_NOTIFICATION_ID

        // Stop any previously ringing alarm audio/vibration/timeout before starting a new one.
        stopMediaAndTimeoutOnly()

        val previousNotificationId = lastNotificationId
        if (previousNotificationId != null && previousNotificationId != alarmId) {
            runCatching { NotificationManagerCompat.from(this).cancel(previousNotificationId) }
        }

        val activeAlarm = ActiveAlarm(
            contestId = contestId,
            title = title,
            platform = platform,
            contestUrl = contestUrl,
            startTimeMillis = startTimeMillis,
            alarmId = alarmId,
            startedAtMillis = System.currentTimeMillis()
        )

        currentInstance = this
        lastNotificationId = alarmId
        ActiveAlarmState.setActive(activeAlarm)

        NotificationChannelManager.createNotificationChannel(this)

        // Acquire WakeLock to keep CPU active while the alarm rings.
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Contestory:AlarmWakeLock")?.apply {
            setReferenceCounted(false)
            acquire(ALARM_TIMEOUT_MS + 10_000L)
        }

        val notification = buildRingingNotification(this, activeAlarm)
        val startedForeground = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    alarmId,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(alarmId, notification)
            }
            true
        }.onFailure { e ->
            Log.e(TAG, "startForeground failed for alarmId=$alarmId; posting fallback notification.", e)
        }.getOrDefault(false)

        if (!startedForeground) {
            val fallbackNotification = buildRingingNotification(
                context = this,
                alarm = activeAlarm,
                channelId = NotificationChannelManager.CHANNEL_ID
            )
            runCatching { NotificationManagerCompat.from(this).notify(alarmId, fallbackNotification) }
            stopMediaAndTimeoutOnly()
            ActiveAlarmState.clear()
            lastNotificationId = null
            stopSelf()
            return START_NOT_STICKY
        }

        startSoundAndVibration()
        handler.postDelayed(autoStopRunnable, ALARM_TIMEOUT_MS)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopRingingInternal(callStopSelf = false)
        if (currentInstance === this) {
            currentInstance = null
        }
        super.onDestroy()
    }

    private fun stopRingingInternal(callStopSelf: Boolean) {
        stopMediaAndTimeoutOnly()
        ActiveAlarmState.clear()

        val notificationId = lastNotificationId
        lastNotificationId = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }

        if (notificationId != null) {
            runCatching { NotificationManagerCompat.from(this).cancel(notificationId) }
        }

        if (callStopSelf) {
            stopSelf()
        }
    }

    private fun stopMediaAndTimeoutOnly() {
        handler.removeCallbacks(autoStopRunnable)
        releasePlayer()
        cancelVibrator()
        releaseWakeLock()
    }

    private fun startSoundAndVibration() {
        val candidateUris = listOfNotNull(
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        ).distinct()

        val alarmAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        for (uri in candidateUris) {
            val started = runCatching {
                mediaPlayer = MediaPlayer().apply {
                    setAudioAttributes(alarmAttributes)
                    setDataSource(this@AlarmRingingService, uri)
                    isLooping = true
                    prepare()
                    start()
                }
                true
            }.onFailure {
                releasePlayer()
            }.getOrDefault(false)
            if (started) break
        }

        // Repeating vibration with ALARM audio attributes.
        val pattern = longArrayOf(0, 700, 500)
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator ?: (getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = VibrationEffect.createWaveform(pattern, 0)
                vibrator?.vibrate(effect, alarmAttributes)
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(pattern, 0)
            }
        }
    }

    private fun cancelVibrator() {
        runCatching { vibrator?.cancel() }
        vibrator = null
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { if (it.isHeld) it.release() }
        }
        wakeLock = null
    }

    private fun releasePlayer() {
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
    }

    companion object {
        private const val TAG = "AlarmRingingService"

        const val ACTION_START_ALARM = "com.example.contesttracker.action.START_ALARM"
        const val ACTION_STOP_ALARM = "com.example.contesttracker.action.STOP_ALARM"

        private const val STOP_REQUEST_CODE = 42_001
        private const val CONTENT_REQUEST_CODE = 42_002
        private const val FULL_SCREEN_REQUEST_CODE = 42_003

        const val ALARM_TIMEOUT_MS = 2 * 60 * 1000L
        const val FALLBACK_NOTIFICATION_ID = 9_001

        @Volatile
        private var currentInstance: AlarmRingingService? = null

        @Volatile
        private var lastNotificationId: Int? = null

        /**
         * Single idempotent stop path callable safely from BroadcastReceivers,
         * Activities, notifications, and timeouts without triggering background
         * foreground-service start restrictions.
         */
        fun stop(context: Context, fallbackNotificationId: Int? = null) {
            val appContext = context.applicationContext
            val activeId = ActiveAlarmState.activeAlarm.value?.alarmId
            val trackedId = lastNotificationId

            ActiveAlarmState.clear()

            currentInstance?.let { service ->
                service.stopRingingInternal(callStopSelf = true)
            } ?: run {
                runCatching {
                    appContext.stopService(Intent(appContext, AlarmRingingService::class.java))
                }
            }

            val nm = NotificationManagerCompat.from(appContext)
            listOfNotNull(activeId, trackedId, fallbackNotificationId).distinct().forEach { id ->
                runCatching { nm.cancel(id) }
            }
        }

        fun buildStopBroadcastPendingIntent(
            context: Context,
            alarmId: Int = FALLBACK_NOTIFICATION_ID
        ): PendingIntent {
            val stopIntent = Intent(context, StopAlarmReceiver::class.java).apply {
                action = ACTION_STOP_ALARM
                putExtra(ContestAlarmReceiver.EXTRA_ALARM_ID, alarmId)
            }
            return PendingIntent.getBroadcast(
                context,
                STOP_REQUEST_CODE,
                stopIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        fun buildRingingActivityPendingIntent(
            context: Context,
            alarm: ActiveAlarm,
            requestCode: Int
        ): PendingIntent {
            val activityIntent = Intent(context, AlarmRingingActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(ContestAlarmReceiver.EXTRA_CONTEST_ID, alarm.contestId)
                putExtra(ContestAlarmReceiver.EXTRA_CONTEST_TITLE, alarm.title)
                putExtra(ContestAlarmReceiver.EXTRA_PLATFORM, alarm.platform)
                putExtra(ContestAlarmReceiver.EXTRA_CONTEST_URL, alarm.contestUrl)
                putExtra(ContestAlarmReceiver.EXTRA_START_TIME_MILLIS, alarm.startTimeMillis)
                putExtra(ContestAlarmReceiver.EXTRA_ALARM_ID, alarm.alarmId)
            }
            return PendingIntent.getActivity(
                context,
                requestCode,
                activityIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        fun buildRingingNotification(
            context: Context,
            alarm: ActiveAlarm,
            channelId: String = NotificationChannelManager.ALARM_CHANNEL_ID
        ): Notification {
            val stopPendingIntent = buildStopBroadcastPendingIntent(context, alarm.alarmId)
            val contentPendingIntent = buildRingingActivityPendingIntent(context, alarm, CONTENT_REQUEST_CODE)
            val fullScreenPendingIntent = buildRingingActivityPendingIntent(context, alarm, FULL_SCREEN_REQUEST_CODE)

            val subtitleText = "${alarm.platform} · Starts in 5 minutes"

            val collapsedView = RemoteViews(context.packageName, R.layout.notification_alarm_collapsed).apply {
                setTextViewText(R.id.notifAlarmTitle, alarm.title)
                setTextViewText(R.id.notifAlarmSubtitle, subtitleText)
                setOnClickPendingIntent(R.id.btnNotificationStop, stopPendingIntent)
            }

            val expandedView = RemoteViews(context.packageName, R.layout.notification_alarm_expanded).apply {
                setTextViewText(R.id.notifAlarmTitle, alarm.title)
                setTextViewText(R.id.notifAlarmSubtitle, subtitleText)
                setOnClickPendingIntent(R.id.btnNotificationStop, stopPendingIntent)
            }

            return NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("${alarm.platform} contest starts in 5 minutes")
                .setContentText(alarm.title)
                .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .setCustomContentView(collapsedView)
                .setCustomBigContentView(expandedView)
                .setCustomHeadsUpContentView(expandedView)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(false)
                .setDeleteIntent(stopPendingIntent)
                .setContentIntent(contentPendingIntent)
                .setFullScreenIntent(fullScreenPendingIntent, true)
                .build()
        }
    }
}
