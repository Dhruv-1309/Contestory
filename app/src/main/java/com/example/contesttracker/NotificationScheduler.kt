package com.example.contesttracker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.Objects

class NotificationScheduler(private val context: Context) {

    enum class ScheduleOutcome {
        EXACT_ALARM_CLOCK,
        EXACT_IDLE_FALLBACK,
        INEXACT_FALLBACK,
        FAILED
    }

    private val appContext: Context = context.applicationContext
    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(SettingsActivity.PREFS_NAME, Context.MODE_PRIVATE)

    fun canScheduleExactAlarms(): Boolean = canScheduleExactAlarms(appContext)

    fun getCachedContests(): List<ContestModel> {
        val json = prefs.getString(KEY_CACHED_CONTESTS, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<ContestModel>>() {}.type
            Gson().fromJson(json, type) ?: emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse cached contests", e)
            emptyList()
        }
    }

    fun saveToCache(contests: List<ContestModel>) {
        try {
            val json = Gson().toJson(contests)
            prefs.edit().putString(KEY_CACHED_CONTESTS, json).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save cached contests", e)
        }
    }

    fun scheduleAll(contests: List<ContestModel>, synchronousStoreWrite: Boolean = false) {
        saveToCache(contests)

        if (!prefs.getBoolean(KEY_ENABLE_NOTIFICATIONS, true)) {
            cancelAll(synchronous = synchronousStoreWrite)
            return
        }

        val now = System.currentTimeMillis()
        val previousSnapshot = ScheduledAlarmStore.readSnapshot(appContext)
        val legacyIds = consumeLegacyScheduledIds()
        val previousRequestCodes = previousSnapshot.scheduledRequestCodes + legacyIds

        val newRequestCodes = mutableSetOf<Int>()
        val persistedAlarms = mutableListOf<PersistedContestAlarm>()

        contests.forEach { contest ->
            val startMillis = contest.startMillis
            if (startMillis <= 0L || startMillis <= now) {
                cancelLegacyForContest(contest.id)
                return@forEach
            }

            val platform = contest.platform ?: return@forEach

            if (!PlatformPreferences.isPlatformEnabled(prefs, platform) ||
                !ReminderPreferences.isEnabled(appContext, contest.id)
            ) {
                cancelForContest(contest.id)
                return@forEach
            }

            val validOffsets = computeValidOffsets(startMillis, now)
            // Cancel any legacy alarm types or offsets that are no longer valid.
            cancelLegacyForContest(contest.id)
            (REMINDER_OFFSETS_MINUTES - validOffsets.toSet()).forEach { passedOffset ->
                cancelByRequestCode(alarmRequestCode(contest.id, passedOffset))
            }

            val scheduledOffsets = mutableListOf<Int>()
            val platformName = platform.displayName
            val contestUrl = contest.url ?: ""

            validOffsets.forEach { offsetMinutes ->
                val triggerAtMillis = startMillis - (offsetMinutes * 60_000L)
                val requestCode = alarmRequestCode(contest.id, offsetMinutes)
                val outcome = if (offsetMinutes == AUDIBLE_ALARM_OFFSET_MINUTES) {
                    scheduleContestAlarm(
                        contestId = contest.id,
                        title = contest.name,
                        platform = platformName,
                        contestUrl = contestUrl,
                        triggerAtMillis = triggerAtMillis,
                        requestCode = requestCode
                    )
                } else scheduleReminderAlarm(
                    contestId = contest.id,
                    title = contest.name,
                    platform = platformName,
                    contestUrl = contestUrl,
                    offsetMinutes = offsetMinutes,
                    triggerAtMillis = triggerAtMillis,
                    requestCode = requestCode,
                    isTest = false
                )
                if (outcome != ScheduleOutcome.FAILED) {
                    newRequestCodes.add(requestCode)
                    scheduledOffsets.add(offsetMinutes)
                }
            }

            if (scheduledOffsets.isNotEmpty()) {
                persistedAlarms.add(
                    PersistedContestAlarm(
                        contestId = contest.id,
                        title = contest.name,
                        platform = platformName,
                        contestUrl = contestUrl,
                        startTimeMillis = startMillis,
                        offsetMinutes = scheduledOffsets
                    )
                )
            }
        }

        val staleRequestCodes = previousRequestCodes - newRequestCodes
        staleRequestCodes.forEach { cancelByRequestCode(it) }
        if (staleRequestCodes.isNotEmpty()) {
            Log.d(TAG, "Cancelled ${staleRequestCodes.size} stale alarm(s)")
        }

        val newSnapshot = AlarmSnapshot(
            alarms = persistedAlarms,
            scheduledRequestCodes = newRequestCodes
        )
        if (synchronousStoreWrite) {
            ScheduledAlarmStore.writeSnapshotBlocking(appContext, newSnapshot)
        } else {
            ScheduledAlarmStore.writeSnapshotAsync(appContext, newSnapshot)
        }
    }

    /**
     * Re-registers all upcoming alarms from the DataStore-backed persistent store
     * (used on boot, app update, time/timezone changes, and exact-alarm permission changes).
     */
    fun rescheduleFromPersistedStore(synchronous: Boolean = true) {
        if (!prefs.getBoolean(KEY_ENABLE_NOTIFICATIONS, true)) {
            cancelAll(synchronous = synchronous)
            return
        }

        val snapshot = ScheduledAlarmStore.readSnapshot(appContext)
        if (snapshot.alarms.isEmpty()) {
            val cached = getCachedContests()
            if (cached.isNotEmpty()) {
                Log.d(TAG, "DataStore empty; migrating schedule from ${cached.size} cached contest(s).")
                scheduleAll(cached, synchronousStoreWrite = synchronous)
            } else {
                Log.d(TAG, "No persisted or cached alarms to reschedule.")
            }
            return
        }

        val now = System.currentTimeMillis()
        val legacyIds = consumeLegacyScheduledIds()
        val previousCodes = snapshot.scheduledRequestCodes + legacyIds

        val newRequestCodes = mutableSetOf<Int>()
        val activeAlarms = mutableListOf<PersistedContestAlarm>()

        snapshot.alarms.forEach { alarm ->
            if (alarm.startTimeMillis <= now) {
                cancelForContest(alarm.contestId)
                return@forEach
            }

            if (!ReminderPreferences.isEnabled(appContext, alarm.contestId)) {
                cancelForContest(alarm.contestId)
                return@forEach
            }

            val matchedPlatform = Platform.entries.firstOrNull {
                it.displayName.equals(alarm.platform, ignoreCase = true)
            }
            if (matchedPlatform != null && !PlatformPreferences.isPlatformEnabled(prefs, matchedPlatform)) {
                cancelForContest(alarm.contestId)
                return@forEach
            }

            val validOffsets = computeValidOffsets(alarm.startTimeMillis, now)
            val scheduledOffsets = mutableListOf<Int>()

            validOffsets.forEach { offsetMinutes ->
                val triggerAtMillis = alarm.startTimeMillis - (offsetMinutes * 60_000L)
                val requestCode = alarmRequestCode(alarm.contestId, offsetMinutes)
                val outcome = if (offsetMinutes == AUDIBLE_ALARM_OFFSET_MINUTES) {
                    scheduleContestAlarm(
                        contestId = alarm.contestId,
                        title = alarm.title,
                        platform = alarm.platform,
                        contestUrl = alarm.contestUrl,
                        triggerAtMillis = triggerAtMillis,
                        requestCode = requestCode
                    )
                } else scheduleReminderAlarm(
                    contestId = alarm.contestId,
                    title = alarm.title,
                    platform = alarm.platform,
                    contestUrl = alarm.contestUrl,
                    offsetMinutes = offsetMinutes,
                    triggerAtMillis = triggerAtMillis,
                    requestCode = requestCode,
                    isTest = false
                )
                if (outcome != ScheduleOutcome.FAILED) {
                    newRequestCodes.add(requestCode)
                    scheduledOffsets.add(offsetMinutes)
                }
            }

            if (scheduledOffsets.isNotEmpty()) {
                activeAlarms.add(alarm.copy(offsetMinutes = scheduledOffsets))
            }
        }

        val staleCodes = previousCodes - newRequestCodes
        staleCodes.forEach { cancelByRequestCode(it) }

        val updatedSnapshot = AlarmSnapshot(
            alarms = activeAlarms,
            scheduledRequestCodes = newRequestCodes
        )
        if (synchronous) {
            ScheduledAlarmStore.writeSnapshotBlocking(appContext, updatedSnapshot)
        } else {
            ScheduledAlarmStore.writeSnapshotAsync(appContext, updatedSnapshot)
        }

        Log.d(TAG, "Rescheduled ${newRequestCodes.size} alarm(s) across ${activeAlarms.size} contest(s).")
    }

    /**
     * Schedules a one-off test alarm 10 seconds from now via setAlarmClock()
     * (with exact/inexact fallback if exact alarm permission is disabled).
     */
    fun scheduleTestAlarm(delayMillis: Long = 10_000L): ScheduleOutcome {
        val triggerAtMillis = System.currentTimeMillis() + delayMillis
        val requestCode = alarmRequestCode(TEST_ALARM_CONTEST_ID, TEST_ALARM_OFFSET_MINUTES)
        return scheduleReminderAlarm(
            contestId = TEST_ALARM_CONTEST_ID,
            title = "Contestory Test Alarm",
            platform = "Contestory",
            contestUrl = "",
            offsetMinutes = TEST_ALARM_OFFSET_MINUTES,
            triggerAtMillis = triggerAtMillis,
            requestCode = requestCode,
            isTest = true
        )
    }

    fun cancelForContest(contestId: Long) {
        REMINDER_OFFSETS_MINUTES.forEach { offset ->
            cancelByRequestCode(alarmRequestCode(contestId, offset))
        }
        cancelLegacyForContest(contestId)
    }

    /**
     * Cancels every alarm registered by this scheduler using persisted requestCodes.
     */
    fun cancelAll(synchronous: Boolean = false) {
        val snapshot = ScheduledAlarmStore.readSnapshot(appContext)
        val legacyIds = consumeLegacyScheduledIds()
        val allCodes = snapshot.scheduledRequestCodes + legacyIds

        allCodes.forEach { cancelByRequestCode(it) }
        if (synchronous) {
            ScheduledAlarmStore.clearBlocking(appContext)
        } else {
            ScheduledAlarmStore.writeSnapshotAsync(appContext, AlarmSnapshot())
        }
        Log.d(TAG, "Cancelled all ${allCodes.size} scheduled alarm(s).")
    }

    private fun scheduleReminderAlarm(
        contestId: Long,
        title: String,
        platform: String,
        contestUrl: String,
        offsetMinutes: Int,
        triggerAtMillis: Long,
        requestCode: Int,
        isTest: Boolean
    ): ScheduleOutcome {
        val intent = Intent(appContext, NotificationReceiver::class.java).apply {
            action = NotificationReceiver.ACTION_CONTEST_REMINDER
            putExtra(NotificationReceiver.EXTRA_CONTEST_ID, contestId)
            putExtra(NotificationReceiver.EXTRA_TITLE, title)
            putExtra(NotificationReceiver.EXTRA_PLATFORM, platform)
            putExtra(NotificationReceiver.EXTRA_CONTEST_URL, contestUrl)
            putExtra(NotificationReceiver.EXTRA_OFFSET_MINUTES, offsetMinutes)
            putExtra(NotificationReceiver.EXTRA_REQUEST_CODE, requestCode)
            putExtra(NotificationReceiver.EXTRA_IS_TEST, isTest)
        }

        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val showActivityIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val showIntent = PendingIntent.getActivity(
            appContext,
            requestCode,
            showActivityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return scheduleAlarmTrigger(triggerAtMillis, pendingIntent, showIntent)
    }

    /** Starts the audible alarm service five minutes before a contest. */
    private fun scheduleContestAlarm(
        contestId: Long,
        title: String,
        platform: String,
        contestUrl: String,
        triggerAtMillis: Long,
        requestCode: Int
    ): ScheduleOutcome {
        val intent = Intent(appContext, ContestAlarmReceiver::class.java).apply {
            putExtra(ContestAlarmReceiver.EXTRA_CONTEST_NAME, title)
            putExtra(ContestAlarmReceiver.EXTRA_PLATFORM, platform)
            putExtra(ContestAlarmReceiver.EXTRA_ALARM_ID, requestCode)
            putExtra(ContestAlarmReceiver.EXTRA_URL, contestUrl)
            putExtra(NotificationReceiver.EXTRA_CONTEST_ID, contestId)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val showIntent = PendingIntent.getActivity(
            appContext,
            requestCode,
            Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return scheduleAlarmTrigger(triggerAtMillis, pendingIntent, showIntent)
    }

    private fun scheduleAlarmTrigger(
        triggerAtMillis: Long,
        pendingIntent: PendingIntent,
        showIntent: PendingIntent
    ): ScheduleOutcome {
        if (canScheduleExactAlarms()) {
            try {
                val info = AlarmManager.AlarmClockInfo(triggerAtMillis, showIntent)
                alarmManager.setAlarmClock(info, pendingIntent)
                return ScheduleOutcome.EXACT_ALARM_CLOCK
            } catch (e: Exception) {
                Log.w(TAG, "setAlarmClock failed, falling back to setExactAndAllowWhileIdle", e)
            }
            try {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
                return ScheduleOutcome.EXACT_IDLE_FALLBACK
            } catch (se: SecurityException) {
                Log.w(TAG, "setExactAndAllowWhileIdle SecurityException, falling back to inexact", se)
            } catch (e: Exception) {
                Log.w(TAG, "setExactAndAllowWhileIdle failed, falling back to inexact", e)
            }
        } else {
            try {
                // Pre-S devices may still allow setExactAndAllowWhileIdle; API 31+ throws SecurityException.
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
                return ScheduleOutcome.EXACT_IDLE_FALLBACK
            } catch (se: SecurityException) {
                Log.w(TAG, "Exact alarm permission disabled; falling back to setAndAllowWhileIdle", se)
            } catch (e: Exception) {
                Log.w(TAG, "Fallback exact alarm failed; falling back to setAndAllowWhileIdle", e)
            }
        }

        return try {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            ScheduleOutcome.INEXACT_FALLBACK
        } catch (e: Exception) {
            Log.e(TAG, "All alarm scheduling attempts failed", e)
            ScheduleOutcome.FAILED
        }
    }

    private fun cancelLegacyForContest(contestId: Long) {
        LEGACY_TYPE_OFFSETS.forEach { legacyOffset ->
            val legacyId = Objects.hash(contestId, legacyOffset).and(0x7FFF_FFFF)
            cancelLegacyReceiver(NotificationReceiver::class.java, legacyId)
            cancelLegacyReceiver(ContestAlarmReceiver::class.java, legacyId)
        }
    }

    private fun cancelByRequestCode(requestCode: Int) {
        val actionIntent = Intent(appContext, NotificationReceiver::class.java).apply {
            action = NotificationReceiver.ACTION_CONTEST_REMINDER
        }
        val pi = PendingIntent.getBroadcast(
            appContext,
            requestCode,
            actionIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            alarmManager.cancel(pi)
            pi.cancel()
        }

        // Also clean up any legacy PendingIntent registered without an explicit action.
        cancelLegacyReceiver(NotificationReceiver::class.java, requestCode)
        cancelLegacyReceiver(ContestAlarmReceiver::class.java, requestCode)
    }

    private fun cancelLegacyReceiver(receiver: Class<*>, requestCode: Int) {
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            requestCode,
            Intent(appContext, receiver),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    private fun consumeLegacyScheduledIds(): Set<Int> {
        val legacy = prefs.getStringSet(LEGACY_KEY_SCHEDULED_IDS, emptySet())
            ?.mapNotNull { it.toIntOrNull() }
            ?.toSet()
            ?: emptySet()
        if (legacy.isNotEmpty()) {
            prefs.edit().remove(LEGACY_KEY_SCHEDULED_IDS).apply()
        }
        return legacy
    }

    companion object {
        private const val TAG = "NotificationScheduler"
        private const val KEY_CACHED_CONTESTS = "cached_contests"
        private const val KEY_ENABLE_NOTIFICATIONS = "enable_notifications"
        private const val LEGACY_KEY_SCHEDULED_IDS = "scheduled_notification_ids"

        const val AUDIBLE_ALARM_OFFSET_MINUTES = 5
        val REMINDER_OFFSETS_MINUTES = listOf(60, 15, AUDIBLE_ALARM_OFFSET_MINUTES, 0)
        private val LEGACY_TYPE_OFFSETS = listOf(1, 2, 3, 4)

        const val TEST_ALARM_CONTEST_ID = -1L
        const val TEST_ALARM_OFFSET_MINUTES = 0

        /**
         * Derives a unique, collision-free requestCode per (contestId, offsetMinutes).
         */
        fun alarmRequestCode(contestId: Long, offsetMinutes: Int): Int =
            Objects.hash(contestId, offsetMinutes)

        /**
         * Returns each reminder/alarm offset whose trigger time is still in the future.
         */
        fun computeValidOffsets(
            startTimeMillis: Long,
            nowMillis: Long,
            offsetsMinutes: List<Int> = REMINDER_OFFSETS_MINUTES
        ): List<Int> = offsetsMinutes.filter { offsetMinutes ->
            val triggerAt = startTimeMillis - (offsetMinutes * 60_000L)
            triggerAt > nowMillis
        }

        fun canScheduleExactAlarms(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
            return am.canScheduleExactAlarms()
        }
    }
}
