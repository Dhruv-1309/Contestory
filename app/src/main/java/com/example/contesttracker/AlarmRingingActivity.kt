package com.example.contesttracker

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Full-screen lock-screen alarm UI displaying contest details, live countdown,
 * optional Open Contest action, and a large Material 3 STOP ALARM button.
 *
 * Automatically closes as soon as [ActiveAlarmState.activeAlarm] clears.
 */
class AlarmRingingActivity : AppCompatActivity() {

    private lateinit var tvPlatform: TextView
    private lateinit var tvContestTitle: TextView
    private lateinit var tvCountdown: TextView
    private lateinit var tvStartTime: TextView
    private lateinit var btnOpenContest: MaterialButton
    private lateinit var btnStopAlarm: MaterialButton

    private var displayedAlarm: ActiveAlarm? = null
    private var hasObservedActiveAlarm = false
    private var hasIntentFallback = false

    private val countdownHandler = Handler(Looper.getMainLooper())
    private val countdownRunnable = object : Runnable {
        override fun run() {
            updateCountdown()
            countdownHandler.postDelayed(this, COUNTDOWN_INTERVAL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val barStyle = if (isDark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        configureLockScreenWindow()

        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_alarm_ringing)

        val root = findViewById<View>(R.id.alarmRoot)
        val padL = root.paddingLeft
        val padT = root.paddingTop
        val padR = root.paddingRight
        val padB = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.updatePadding(
                left = padL + bars.left,
                top = padT + bars.top,
                right = padR + bars.right,
                bottom = padB + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)

        tvPlatform = findViewById(R.id.tvAlarmPlatform)
        tvContestTitle = findViewById(R.id.tvAlarmContestTitle)
        tvCountdown = findViewById(R.id.tvAlarmCountdown)
        tvStartTime = findViewById(R.id.tvAlarmStartTime)
        ContestoryTypography.applyTabularNumerals(tvCountdown, tvStartTime)
        btnOpenContest = findViewById(R.id.btnAlarmOpenContest)
        btnStopAlarm = findViewById(R.id.btnAlarmStop)

        btnStopAlarm.setOnClickListener {
            stopAlarmAndFinish()
        }

        // Render immediately from Intent extras to avoid a blank flash if opened before
        // onStartCommand() finishes publishing StateFlow.
        val intentAlarm = alarmFromIntent(intent)
        if (intentAlarm != null) {
            hasIntentFallback = true
            bindAlarm(intentAlarm)
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                ActiveAlarmState.activeAlarm.collect { activeAlarm ->
                    if (activeAlarm != null) {
                        hasObservedActiveAlarm = true
                        bindAlarm(activeAlarm)
                    } else if (hasObservedActiveAlarm || !hasIntentFallback) {
                        finish()
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        alarmFromIntent(intent)?.let {
            hasIntentFallback = true
            bindAlarm(it)
        }
    }

    override fun onStart() {
        super.onStart()
        countdownHandler.post(countdownRunnable)
    }

    override fun onStop() {
        super.onStop()
        countdownHandler.removeCallbacks(countdownRunnable)
    }

    private fun configureLockScreenWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun bindAlarm(alarm: ActiveAlarm) {
        displayedAlarm = alarm
        tvPlatform.text = alarm.platform
        tvContestTitle.text = alarm.title

        if (alarm.startTimeMillis > 0L) {
            tvStartTime.isVisible = true
            tvStartTime.text = getString(
                R.string.starts_at,
                ContestTimeUtils.formatLocalClock(this, alarm.startTimeMillis)
            )
        } else {
            tvStartTime.isVisible = false
        }

        val url = alarm.contestUrl.trim()
        if (url.isNotEmpty()) {
            btnOpenContest.isVisible = true
            btnOpenContest.setOnClickListener {
                openContestAfterUnlock(url)
            }
        } else {
            btnOpenContest.isVisible = false
            btnOpenContest.setOnClickListener(null)
        }

        updateCountdown()
    }

    private fun updateCountdown() {
        val startMillis = displayedAlarm?.startTimeMillis ?: 0L
        if (startMillis <= 0L) {
            tvCountdown.text = getString(R.string.alarm_starting_soon_fallback)
            return
        }
        val remaining = startMillis - System.currentTimeMillis()
        if (remaining <= 0L) {
            tvCountdown.text = getString(R.string.alarm_starting_now)
            return
        }
        val totalSeconds = TimeUnit.MILLISECONDS.toSeconds(remaining)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        val formatted = if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
        tvCountdown.text = getString(R.string.alarm_starts_in_format, formatted)
    }

    private fun openContestAfterUnlock(url: String) {
        AlarmRingingService.stop(this, displayedAlarm?.alarmId)
        val validated = ContestTimeUtils.validateContestUrl(url) ?: run {
            finish()
            return
        }
        val parsed = Uri.parse(validated)

        val launch = {
            runCatching {
                startActivity(
                    Intent(Intent.ACTION_VIEW, parsed).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                )
            }.onFailure {
                Toast.makeText(this, getString(R.string.error_browser), Toast.LENGTH_SHORT).show()
            }
            finish()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            if (km != null && km.isKeyguardLocked) {
                km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() = launch()
                    override fun onDismissCancelled() = finish()
                    override fun onDismissError() = finish()
                })
                return
            }
        }
        launch()
    }

    private fun stopAlarmAndFinish() {
        AlarmRingingService.stop(this, displayedAlarm?.alarmId)
        finish()
    }

    private fun alarmFromIntent(intent: Intent?): ActiveAlarm? {
        if (intent == null) return null
        val title = intent.getStringExtra(ContestAlarmReceiver.EXTRA_CONTEST_TITLE)
            ?: intent.getStringExtra(ContestAlarmReceiver.EXTRA_CONTEST_NAME)
            ?: return null
        return ActiveAlarm(
            contestId = intent.getLongExtra(ContestAlarmReceiver.EXTRA_CONTEST_ID, -1L),
            title = title,
            platform = intent.getStringExtra(ContestAlarmReceiver.EXTRA_PLATFORM) ?: "Contest",
            contestUrl = intent.getStringExtra(ContestAlarmReceiver.EXTRA_CONTEST_URL)
                ?: intent.getStringExtra(ContestAlarmReceiver.EXTRA_URL)
                ?: "",
            startTimeMillis = intent.getLongExtra(ContestAlarmReceiver.EXTRA_START_TIME_MILLIS, 0L),
            alarmId = intent.getIntExtra(ContestAlarmReceiver.EXTRA_ALARM_ID, AlarmRingingService.FALLBACK_NOTIFICATION_ID)
                .takeIf { it != 0 } ?: AlarmRingingService.FALLBACK_NOTIFICATION_ID,
            startedAtMillis = System.currentTimeMillis()
        )
    }

    companion object {
        private const val COUNTDOWN_INTERVAL_MS = 1_000L
    }
}
