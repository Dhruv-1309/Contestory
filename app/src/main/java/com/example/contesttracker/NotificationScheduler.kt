package com.example.contesttracker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.work.WorkManager
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Objects

class NotificationScheduler(private val context: Context) {

    enum class ScheduleOutcome {
        EXACT_ALARM_CLOCK,
        EXACT_IDLE_FALLBACK,
        INEXACT_FALLBACK,
        FAILED
    }

    private data class ScheduledDescriptor(
        val contestId: Long,
        val offsetMinutes: Int,
        val requestCode: Int,
        val isAudibleAlarm: Boolean
    ) {
        fun encode(): String = "$contestId|$offsetMinutes|$requestCode|$isAudibleAlarm"

        companion object {
            fun decode(raw: String): ScheduledDescriptor? {
                val parts = raw.split('|')
                if (parts.size != 4) return null
                val contestId = parts[0].toLongOrNull() ?: return null
                val offsetMinutes = parts[1].toIntOrNull() ?: return null
                val requestCode = parts[2].toIntOrNull() ?: return null
                val isAudible = parts[3].toBooleanStrictOrNull() ?: return null
                return ScheduledDescriptor(contestId, offsetMinutes, requestCode, isAudible)
            }
        }
    }

    private val appContext: Context = context.applicationContext
    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(SettingsActivity.PREFS_NAME, Context.MODE_PRIVATE)

    fun canScheduleExactAlarms(): Boolean = canScheduleExactAlarms(appContext)

    fun getCachedContests(): List<ContestModel> {
        val json = prefs.getString(KEY_CACHED_CONTESTS, null) ?: return emptyList()
        return try {
            gson.fromJson(json, CONTEST_LIST_TYPE) ?: emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse cached contests", e)
            emptyList()
        }
    }

    fun saveToCache(contests: List<ContestModel>) {
        try {
            val json = gson.toJson(contests)
            prefs.edit().putString(KEY_CACHED_CONTESTS, json).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save cached contests", e)
        }
    }

    fun scheduleAll(contests: List<ContestModel>, synchronousStoreWrite: Boolean = false) {
        synchronized(scheduleLock) {
            saveToCache(contests)

            if (!prefs.getBoolean(KEY_ENABLE_NOTIFICATIONS, true)) {
                cancelAllLocked(synchronous = synchronousStoreWrite)
                return
            }

            val now = System.currentTimeMillis()
            val previousSnapshot = ScheduledAlarmStore.readSnapshot(appContext)
            val previousDescriptors = readScheduledDescriptors()
            val legacyIds = consumeLegacyScheduledIds()
            val previousRequestCodes = previousSnapshot.scheduledRequestCodes + legacyIds

            val codeMap = readRequestCodeMap()
            val usedCodes = codeMap.values.toMutableSet()
            val activeKeys = mutableSetOf<String>()
            val newDescriptors = mutableSetOf<ScheduledDescriptor>()
            val newRequestCodes = mutableSetOf<Int>()
            val persistedAlarms = mutableListOf<PersistedContestAlarm>()
            val failedContestIds = mutableSetOf<Long>()

            contests.forEach { contest ->
                val startTimeMillis = contest.startMillis
                if (startTimeMillis <= 0L || startTimeMillis <= now) {
                    cancelLegacyForContest(contest.id)
                    return@forEach
                }

                val platform = contest.platform ?: return@forEach

                if (!PlatformPreferences.isPlatformEnabled(prefs, platform) ||
                    !ReminderPreferences.isEnabled(appContext, contest.id)
                ) {
                    cancelForContestLocked(contest.id)
                    return@forEach
                }

                val validOffsets = computeValidOffsets(startTimeMillis, now)
                cancelLegacyForContest(contest.id)
                (REMINDER_OFFSETS_MINUTES - validOffsets.toSet()).forEach { passedOffset ->
                    cancelReminder(contest.id, passedOffset, codeMap)
                    cancelContestAlarmIfOffset(contest.id, passedOffset, codeMap)
                }

                val scheduledOffsets = mutableListOf<Int>()
                var hadScheduleFailure = false
                val platformName = platform.displayName
                val contestUrl = contest.url ?: ""

                validOffsets.forEach { offsetMinutes ->
                    val leadTimeMillis = offsetMinutes * 60_000L
                    val triggerAtMillis = startTimeMillis - leadTimeMillis
                    if (triggerAtMillis <= now) {
                        cancelReminder(contest.id, offsetMinutes, codeMap)
                        cancelContestAlarmIfOffset(contest.id, offsetMinutes, codeMap)
                        return@forEach
                    }

                    val key = alarmKey(contest.id, leadTimeMillis)
                    val requestCode = resolveRequestCode(contest.id, offsetMinutes, leadTimeMillis, codeMap, usedCodes)
                    val isAudibleAlarm = offsetMinutes == AUDIBLE_ALARM_OFFSET_MINUTES
                    val outcome = if (isAudibleAlarm) {
                        cancelWorkFallback(contest.id, offsetMinutes)
                        scheduleContestAlarm(
                            contestId = contest.id,
                            title = contest.name,
                            platform = platformName,
                            contestUrl = contestUrl,
                            startTimeMillis = startTimeMillis,
                            triggerAtMillis = triggerAtMillis,
                            requestCode = requestCode
                        )
                    } else {
                        cancelWorkFallback(contest.id, offsetMinutes)
                        scheduleReminderAlarm(
                            contestId = contest.id,
                            title = contest.name,
                            platform = platformName,
                            contestUrl = contestUrl,
                            startTimeMillis = startTimeMillis,
                            offsetMinutes = offsetMinutes,
                            triggerAtMillis = triggerAtMillis,
                            requestCode = requestCode,
                            isTest = false,
                            useAlarmClock = false
                        )
                    }

                    if (outcome != ScheduleOutcome.FAILED) {
                        activeKeys.add(key)
                        newRequestCodes.add(requestCode)
                        scheduledOffsets.add(offsetMinutes)
                        newDescriptors.add(ScheduledDescriptor(contest.id, offsetMinutes, requestCode, isAudibleAlarm))
                    } else if (triggerAtMillis > System.currentTimeMillis()) {
                        hadScheduleFailure = true
                    }
                }

                if (hadScheduleFailure) {
                    failedContestIds.add(contest.id)
                }

                if (scheduledOffsets.isNotEmpty()) {
                    persistedAlarms.add(
                        PersistedContestAlarm(
                            contestId = contest.id,
                            title = contest.name,
                            platform = platformName,
                            contestUrl = contestUrl,
                            startTimeMillis = startTimeMillis,
                            offsetMinutes = scheduledOffsets
                        )
                    )
                }
            }

            // Cancel any previously tracked alarm descriptor that is no longer active.
            val staleDescriptors = previousDescriptors - newDescriptors
            staleDescriptors.forEach { cancelDescriptor(it) }

            val currentPairs = persistedAlarms.flatMap { alarm -> alarm.offsetMinutes.map { alarm.contestId to it } }.toSet()
            previousSnapshot.alarms.forEach { alarm ->
                alarm.offsetMinutes
                    .filter { (alarm.contestId to it) !in currentPairs }
                    .forEach {
                        cancelReminder(alarm.contestId, it, codeMap)
                        cancelContestAlarmIfOffset(alarm.contestId, it, codeMap)
                    }
            }

            val staleRequestCodes = previousRequestCodes - newRequestCodes
            staleRequestCodes.forEach { cancelByRequestCode(it) }
            if (staleDescriptors.isNotEmpty() || staleRequestCodes.isNotEmpty()) {
                Log.d(TAG, "Cancelled ${staleDescriptors.size} stale descriptor(s) / ${staleRequestCodes.size} legacy code(s)")
            }

            // Retain only active request code mappings so registry stays bounded.
            val prunedCodeMap = codeMap.filterKeys { it in activeKeys }
            writeRequestCodeMap(prunedCodeMap)
            writeScheduledDescriptors(newDescriptors)

            val newSnapshot = AlarmSnapshot(
                alarms = persistedAlarms,
                scheduledRequestCodes = newRequestCodes,
                failedContestIds = failedContestIds
            )
            if (synchronousStoreWrite) {
                ScheduledAlarmStore.writeSnapshotBlocking(appContext, newSnapshot)
            } else {
                ScheduledAlarmStore.writeSnapshotAsync(appContext, newSnapshot)
            }
        }
    }

    /**
     * Re-registers all upcoming alarms from the cached contest list (preferred,
     * since it is written synchronously in SharedPreferences) with fallback to
     * the DataStore-backed alarm snapshot.
     */
    fun rescheduleFromPersistedStore(synchronous: Boolean = true) {
        synchronized(scheduleLock) {
            if (!prefs.getBoolean(KEY_ENABLE_NOTIFICATIONS, true)) {
                cancelAllLocked(synchronous = synchronous)
                return
            }

            val cached = getCachedContests()
            if (cached.isNotEmpty()) {
                Log.d(TAG, "Rescheduling from ${cached.size} cached contest(s).")
                scheduleAll(cached, synchronousStoreWrite = synchronous)
                return
            }

            val snapshot = ScheduledAlarmStore.readSnapshot(appContext)
            if (snapshot.alarms.isEmpty()) {
                Log.d(TAG, "No persisted or cached alarms to reschedule.")
                return
            }

            val now = System.currentTimeMillis()
            val previousDescriptors = readScheduledDescriptors()
            val legacyIds = consumeLegacyScheduledIds()
            val previousCodes = snapshot.scheduledRequestCodes + legacyIds

            val codeMap = readRequestCodeMap()
            val usedCodes = codeMap.values.toMutableSet()
            val activeKeys = mutableSetOf<String>()
            val newDescriptors = mutableSetOf<ScheduledDescriptor>()
            val newRequestCodes = mutableSetOf<Int>()
            val activeAlarms = mutableListOf<PersistedContestAlarm>()
            val failedContestIds = mutableSetOf<Long>()

            snapshot.alarms.forEach { alarm ->
                if (alarm.startTimeMillis <= now) {
                    cancelForContestLocked(alarm.contestId)
                    return@forEach
                }

                if (!ReminderPreferences.isEnabled(appContext, alarm.contestId)) {
                    cancelForContestLocked(alarm.contestId)
                    return@forEach
                }

                val matchedPlatform = Platform.entries.firstOrNull {
                    it.displayName.equals(alarm.platform, ignoreCase = true)
                }
                if (matchedPlatform != null && !PlatformPreferences.isPlatformEnabled(prefs, matchedPlatform)) {
                    cancelForContestLocked(alarm.contestId)
                    return@forEach
                }

                val validOffsets = computeValidOffsets(alarm.startTimeMillis, now)
                val scheduledOffsets = mutableListOf<Int>()
                var hadScheduleFailure = false

                validOffsets.forEach { offsetMinutes ->
                    val leadTimeMillis = offsetMinutes * 60_000L
                    val triggerAtMillis = alarm.startTimeMillis - leadTimeMillis
                    if (triggerAtMillis <= now) {
                        cancelReminder(alarm.contestId, offsetMinutes, codeMap)
                        cancelContestAlarmIfOffset(alarm.contestId, offsetMinutes, codeMap)
                        return@forEach
                    }

                    val key = alarmKey(alarm.contestId, leadTimeMillis)
                    val requestCode = resolveRequestCode(alarm.contestId, offsetMinutes, leadTimeMillis, codeMap, usedCodes)
                    val isAudibleAlarm = offsetMinutes == AUDIBLE_ALARM_OFFSET_MINUTES
                    val outcome = if (isAudibleAlarm) {
                        cancelWorkFallback(alarm.contestId, offsetMinutes)
                        scheduleContestAlarm(
                            contestId = alarm.contestId,
                            title = alarm.title,
                            platform = alarm.platform,
                            contestUrl = alarm.contestUrl,
                            startTimeMillis = alarm.startTimeMillis,
                            triggerAtMillis = triggerAtMillis,
                            requestCode = requestCode
                        )
                    } else {
                        cancelWorkFallback(alarm.contestId, offsetMinutes)
                        scheduleReminderAlarm(
                            contestId = alarm.contestId,
                            title = alarm.title,
                            platform = alarm.platform,
                            contestUrl = alarm.contestUrl,
                            startTimeMillis = alarm.startTimeMillis,
                            offsetMinutes = offsetMinutes,
                            triggerAtMillis = triggerAtMillis,
                            requestCode = requestCode,
                            isTest = false,
                            useAlarmClock = false
                        )
                    }

                    if (outcome != ScheduleOutcome.FAILED) {
                        activeKeys.add(key)
                        newRequestCodes.add(requestCode)
                        scheduledOffsets.add(offsetMinutes)
                        newDescriptors.add(ScheduledDescriptor(alarm.contestId, offsetMinutes, requestCode, isAudibleAlarm))
                    } else if (triggerAtMillis > System.currentTimeMillis()) {
                        hadScheduleFailure = true
                    }
                }

                if (hadScheduleFailure) {
                    failedContestIds.add(alarm.contestId)
                }

                if (scheduledOffsets.isNotEmpty()) {
                    activeAlarms.add(alarm.copy(offsetMinutes = scheduledOffsets))
                }
            }

            val staleDescriptors = previousDescriptors - newDescriptors
            staleDescriptors.forEach { cancelDescriptor(it) }

            val activePairs = activeAlarms.flatMap { alarm -> alarm.offsetMinutes.map { alarm.contestId to it } }.toSet()
            snapshot.alarms.forEach { alarm ->
                alarm.offsetMinutes
                    .filter { (alarm.contestId to it) !in activePairs }
                    .forEach {
                        cancelReminder(alarm.contestId, it, codeMap)
                        cancelContestAlarmIfOffset(alarm.contestId, it, codeMap)
                    }
            }

            val staleCodes = previousCodes - newRequestCodes
            staleCodes.forEach { cancelByRequestCode(it) }

            val prunedCodeMap = codeMap.filterKeys { it in activeKeys }
            writeRequestCodeMap(prunedCodeMap)
            writeScheduledDescriptors(newDescriptors)

            val updatedSnapshot = AlarmSnapshot(
                alarms = activeAlarms,
                scheduledRequestCodes = newRequestCodes,
                failedContestIds = failedContestIds
            )
            if (synchronous) {
                ScheduledAlarmStore.writeSnapshotBlocking(appContext, updatedSnapshot)
            } else {
                ScheduledAlarmStore.writeSnapshotAsync(appContext, updatedSnapshot)
            }

            Log.d(TAG, "Rescheduled ${newRequestCodes.size} alarm(s) across ${activeAlarms.size} contest(s).")
        }
    }

    /**
     * Schedules a one-off test notification alarm via AlarmManager.setAlarmClock()
     * (falling back to setExactAndAllowWhileIdle / setAndAllowWhileIdle).
     */
    fun scheduleTestAlarm(delayMillis: Long = 10_000L): ScheduleOutcome {
        val triggerAtMillis = System.currentTimeMillis() + delayMillis
        val requestCode = synchronized(scheduleLock) {
            val codeMap = readRequestCodeMap()
            val usedCodes = codeMap.values.toMutableSet()
            val code = resolveRequestCode(TEST_ALARM_CONTEST_ID, TEST_ALARM_OFFSET_MINUTES, 0L, codeMap, usedCodes)
            writeRequestCodeMap(codeMap)
            code
        }

        return scheduleReminderAlarm(
            contestId = TEST_ALARM_CONTEST_ID,
            title = "Contestory Test Alarm",
            platform = "Contestory",
            contestUrl = "",
            startTimeMillis = triggerAtMillis,
            offsetMinutes = TEST_ALARM_OFFSET_MINUTES,
            triggerAtMillis = triggerAtMillis,
            requestCode = requestCode,
            isTest = true,
            useAlarmClock = true
        )
    }

    fun cancelForContest(contestId: Long) {
        synchronized(scheduleLock) {
            cancelForContestLocked(contestId)
        }
    }

    private fun cancelForContestLocked(contestId: Long) {
        val codeMap = readRequestCodeMap()
        val descriptors = readScheduledDescriptors().toMutableSet()
        val matchingDescriptors = descriptors.filter { it.contestId == contestId }
        matchingDescriptors.forEach { desc ->
            cancelDescriptor(desc)
            descriptors.remove(desc)
            codeMap.remove(alarmKey(desc.contestId, desc.offsetMinutes * 60_000L))
        }

        REMINDER_OFFSETS_MINUTES.forEach { offset ->
            cancelReminder(contestId, offset, codeMap)
            cancelContestAlarmIfOffset(contestId, offset, codeMap)
            codeMap.remove(alarmKey(contestId, offset * 60_000L))
        }
        cancelLegacyForContest(contestId)

        writeScheduledDescriptors(descriptors)
        writeRequestCodeMap(codeMap)
    }

    /**
     * Cancels every alarm registered by this scheduler using tracked descriptors and persisted requestCodes.
     */
    fun cancelAll(synchronous: Boolean = false) {
        synchronized(scheduleLock) {
            cancelAllLocked(synchronous)
        }
    }

    private fun cancelAllLocked(synchronous: Boolean) {
        val snapshot = ScheduledAlarmStore.readSnapshot(appContext)
        val descriptors = readScheduledDescriptors()
        val legacyIds = consumeLegacyScheduledIds()
        val allCodes = snapshot.scheduledRequestCodes + legacyIds

        descriptors.forEach { cancelDescriptor(it) }
        snapshot.alarms.forEach { alarm ->
            alarm.offsetMinutes.forEach {
                cancelReminder(alarm.contestId, it)
                cancelContestAlarmIfOffset(alarm.contestId, it)
            }
        }
        allCodes.forEach { cancelByRequestCode(it) }

        writeScheduledDescriptors(emptySet())
        writeRequestCodeMap(emptyMap())

        if (synchronous) {
            ScheduledAlarmStore.clearBlocking(appContext)
        } else {
            ScheduledAlarmStore.writeSnapshotAsync(appContext, AlarmSnapshot())
        }
        Log.d(TAG, "Cancelled all ${descriptors.size} tracked descriptor(s) / ${allCodes.size} code(s).")
    }

    private fun scheduleReminderAlarm(
        contestId: Long,
        title: String,
        platform: String,
        contestUrl: String,
        startTimeMillis: Long,
        offsetMinutes: Int,
        triggerAtMillis: Long,
        requestCode: Int,
        isTest: Boolean,
        useAlarmClock: Boolean
    ): ScheduleOutcome {
        if (triggerAtMillis <= System.currentTimeMillis()) return ScheduleOutcome.FAILED

        val leadLabel = leadTimeLabel(offsetMinutes)
        val body = if (isTest) {
            "15-second test notification fired reliably!"
        } else when (offsetMinutes) {
            60 -> "$title starts in 1 hour. Get ready!"
            15 -> "$title starts in 15 minutes. Join now!"
            0 -> "$title is starting now! Open and join."
            else -> "$title starts in $leadLabel. Get ready!"
        }

        val intent = Intent(appContext, NotificationReceiver::class.java).apply {
            action = NotificationReceiver.ACTION_CONTEST_REMINDER
            putExtra(NotificationReceiver.EXTRA_CONTEST_ID, contestId)
            putExtra(NotificationReceiver.EXTRA_TITLE, title)
            putExtra(NotificationReceiver.EXTRA_PLATFORM, platform)
            putExtra(NotificationReceiver.EXTRA_CONTEST_URL, contestUrl)
            putExtra(NotificationReceiver.EXTRA_OFFSET_MINUTES, offsetMinutes)
            putExtra(NotificationReceiver.EXTRA_REQUEST_CODE, requestCode)
            putExtra(NotificationReceiver.EXTRA_IS_TEST, isTest)
            putExtra(ContestAlarmReceiver.EXTRA_CONTEST_TITLE, title)
            putExtra(ContestAlarmReceiver.EXTRA_START_TIME_MILLIS, startTimeMillis)
            putExtra(ContestAlarmReceiver.EXTRA_LEAD_TIME_LABEL, leadLabel)
            // Legacy extras for compatibility with older receivers
            putExtra("contest_name", title)
            putExtra("url", contestUrl)
            putExtra("body", body)
            putExtra("notification_id", requestCode)
        }

        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return if (useAlarmClock) {
            val showIntent = buildShowIntent(requestCode)
            scheduleAlarmClockTrigger(triggerAtMillis, pendingIntent, showIntent)
        } else {
            scheduleExactOrFallbackTrigger(triggerAtMillis, pendingIntent)
        }
    }

    /** Starts the audible alarm service five minutes before a contest. */
    private fun scheduleContestAlarm(
        contestId: Long,
        title: String,
        platform: String,
        contestUrl: String,
        startTimeMillis: Long,
        triggerAtMillis: Long,
        requestCode: Int
    ): ScheduleOutcome {
        if (triggerAtMillis <= System.currentTimeMillis()) return ScheduleOutcome.FAILED

        val leadLabel = leadTimeLabel(AUDIBLE_ALARM_OFFSET_MINUTES)
        val intent = Intent(appContext, ContestAlarmReceiver::class.java).apply {
            action = ACTION_CONTEST_ALARM
            putExtra(ContestAlarmReceiver.EXTRA_CONTEST_ID, contestId)
            putExtra(ContestAlarmReceiver.EXTRA_CONTEST_NAME, title)
            putExtra(ContestAlarmReceiver.EXTRA_CONTEST_TITLE, title)
            putExtra(ContestAlarmReceiver.EXTRA_PLATFORM, platform)
            putExtra(ContestAlarmReceiver.EXTRA_START_TIME_MILLIS, startTimeMillis)
            putExtra(ContestAlarmReceiver.EXTRA_LEAD_TIME_LABEL, leadLabel)
            putExtra(ContestAlarmReceiver.EXTRA_ALARM_ID, requestCode)
            putExtra(ContestAlarmReceiver.EXTRA_URL, contestUrl)
            putExtra(ContestAlarmReceiver.EXTRA_CONTEST_URL, contestUrl)
            putExtra(ContestAlarmReceiver.EXTRA_OFFSET_MINUTES, AUDIBLE_ALARM_OFFSET_MINUTES)
            putExtra(ContestAlarmReceiver.EXTRA_REQUEST_CODE, requestCode)
        }

        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val showIntent = buildShowIntent(requestCode)
        return scheduleAlarmClockTrigger(triggerAtMillis, pendingIntent, showIntent)
    }

    private fun buildShowIntent(requestCode: Int): PendingIntent {
        val showActivityIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            appContext,
            requestCode,
            showActivityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun scheduleAlarmClockTrigger(
        triggerAtMillis: Long,
        pendingIntent: PendingIntent,
        showIntent: PendingIntent
    ): ScheduleOutcome {
        if (triggerAtMillis <= System.currentTimeMillis()) return ScheduleOutcome.FAILED

        if (canScheduleExactAlarms()) {
            try {
                val alarmClockInfo = AlarmManager.AlarmClockInfo(triggerAtMillis, showIntent)
                alarmManager.setAlarmClock(alarmClockInfo, pendingIntent)
                return ScheduleOutcome.EXACT_ALARM_CLOCK
            } catch (se: SecurityException) {
                Log.w(TAG, "setAlarmClock SecurityException, falling back to setAndAllowWhileIdle", se)
                return scheduleInexactFallback(triggerAtMillis, pendingIntent)
            } catch (e: Exception) {
                Log.w(TAG, "setAlarmClock failed, trying setExactAndAllowWhileIdle", e)
                return scheduleExactOrFallbackTrigger(triggerAtMillis, pendingIntent)
            }
        }

        return scheduleInexactFallback(triggerAtMillis, pendingIntent)
    }

    private fun scheduleExactOrFallbackTrigger(
        triggerAtMillis: Long,
        pendingIntent: PendingIntent
    ): ScheduleOutcome {
        if (triggerAtMillis <= System.currentTimeMillis()) return ScheduleOutcome.FAILED

        if (canScheduleExactAlarms()) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
                return ScheduleOutcome.EXACT_IDLE_FALLBACK
            } catch (se: SecurityException) {
                Log.w(TAG, "setExactAndAllowWhileIdle SecurityException, falling back to inexact", se)
            } catch (e: Exception) {
                Log.w(TAG, "setExactAndAllowWhileIdle failed, falling back to inexact", e)
            }
        }

        return scheduleInexactFallback(triggerAtMillis, pendingIntent)
    }

    private fun scheduleInexactFallback(
        triggerAtMillis: Long,
        pendingIntent: PendingIntent
    ): ScheduleOutcome {
        return try {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent
            )
            ScheduleOutcome.INEXACT_FALLBACK
        } catch (e: Exception) {
            Log.e(TAG, "setAndAllowWhileIdle fallback failed", e)
            ScheduleOutcome.FAILED
        }
    }

    private fun cancelWorkFallback(contestId: Long, offsetMinutes: Int) {
        runCatching {
            WorkManager.getInstance(appContext).cancelUniqueWork(workName(contestId, offsetMinutes))
        }
    }

    private fun cancelDescriptor(descriptor: ScheduledDescriptor) {
        cancelWorkFallback(descriptor.contestId, descriptor.offsetMinutes)

        if (descriptor.isAudibleAlarm) {
            cancelPendingIntent(ContestAlarmReceiver::class.java, descriptor.requestCode, ACTION_CONTEST_ALARM, null)
            cancelPendingIntent(
                ContestAlarmReceiver::class.java,
                descriptor.requestCode,
                ACTION_CONTEST_ALARM,
                alarmDataUri(descriptor.contestId, descriptor.offsetMinutes)
            )
        } else {
            cancelPendingIntent(NotificationReceiver::class.java, descriptor.requestCode, NotificationReceiver.ACTION_CONTEST_REMINDER, null)
            cancelPendingIntent(ContestAlarmReceiver::class.java, descriptor.requestCode, NotificationReceiver.ACTION_CONTEST_REMINDER, null)
            cancelPendingIntent(
                ContestAlarmReceiver::class.java,
                descriptor.requestCode,
                NotificationReceiver.ACTION_CONTEST_REMINDER,
                reminderDataUri(descriptor.contestId, descriptor.offsetMinutes)
            )
        }
    }

    private fun cancelPendingIntent(receiver: Class<*>, requestCode: Int, action: String?, data: Uri?) {
        val intent = Intent(appContext, receiver).apply {
            if (action != null) this.action = action
            if (data != null) this.data = data
        }
        val pi = PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        alarmManager.cancel(pi)
        pi.cancel()
    }

    private fun cancelLegacyForContest(contestId: Long) {
        LEGACY_TYPE_OFFSETS.forEach { legacyOffset ->
            val legacyId = Objects.hash(contestId, legacyOffset).and(0x7FFF_FFFF)
            cancelLegacyReceiver(NotificationReceiver::class.java, legacyId)
            cancelLegacyReceiver(ContestAlarmReceiver::class.java, legacyId)
        }
    }

    private fun cancelReminder(
        contestId: Long,
        offsetMinutes: Int,
        cachedCodeMap: Map<String, Int>? = null
    ) {
        val codeMap = cachedCodeMap ?: readRequestCodeMap()
        val storedCode = codeMap[alarmKey(contestId, offsetMinutes * 60_000L)]
        val currentCode = alarmRequestCode(contestId, offsetMinutes)
        val legacyCode = (contestId xor (contestId ushr 32)).toInt() * 31 + offsetMinutes
        val shaLegacyCode = sha256RequestCode(contestId, offsetMinutes * 60_000L)

        cancelWorkFallback(contestId, offsetMinutes)

        val candidateCodes = listOfNotNull(storedCode, currentCode, legacyCode, shaLegacyCode).distinct()
        val dataUri = reminderDataUri(contestId, offsetMinutes)
        candidateCodes.forEach { code ->
            cancelPendingIntent(NotificationReceiver::class.java, code, NotificationReceiver.ACTION_CONTEST_REMINDER, null)
            cancelPendingIntent(ContestAlarmReceiver::class.java, code, NotificationReceiver.ACTION_CONTEST_REMINDER, null)
            cancelPendingIntent(ContestAlarmReceiver::class.java, code, NotificationReceiver.ACTION_CONTEST_REMINDER, dataUri)
            cancelLegacyReceiver(NotificationReceiver::class.java, code)
        }
    }

    private fun cancelContestAlarmIfOffset(
        contestId: Long,
        offsetMinutes: Int,
        cachedCodeMap: Map<String, Int>? = null
    ) {
        if (offsetMinutes == AUDIBLE_ALARM_OFFSET_MINUTES) {
            cancelContestAlarm(contestId, cachedCodeMap)
        }
    }

    private fun cancelContestAlarm(
        contestId: Long,
        cachedCodeMap: Map<String, Int>? = null
    ) {
        val codeMap = cachedCodeMap ?: readRequestCodeMap()
        val storedCode = codeMap[alarmKey(contestId, AUDIBLE_ALARM_OFFSET_MINUTES * 60_000L)]
        val currentCode = alarmRequestCode(contestId, AUDIBLE_ALARM_OFFSET_MINUTES)
        val legacyCode = (contestId xor (contestId ushr 32)).toInt() * 31 + AUDIBLE_ALARM_OFFSET_MINUTES
        val shaLegacyCode = sha256RequestCode(contestId, AUDIBLE_ALARM_OFFSET_MINUTES * 60_000L)

        cancelWorkFallback(contestId, AUDIBLE_ALARM_OFFSET_MINUTES)

        val candidateCodes = listOfNotNull(storedCode, currentCode, legacyCode, shaLegacyCode).distinct()
        val dataUri = alarmDataUri(contestId, AUDIBLE_ALARM_OFFSET_MINUTES)
        candidateCodes.forEach { code ->
            cancelPendingIntent(ContestAlarmReceiver::class.java, code, ACTION_CONTEST_ALARM, null)
            cancelPendingIntent(ContestAlarmReceiver::class.java, code, ACTION_CONTEST_ALARM, dataUri)
            cancelLegacyReceiver(ContestAlarmReceiver::class.java, code)
        }
    }

    private fun workName(contestId: Long, offsetMinutes: Int) = "contest-reminder-$contestId-$offsetMinutes"

    private fun reminderDataUri(contestId: Long, offsetMinutes: Int): Uri =
        Uri.parse("contestory://reminder/$contestId/$offsetMinutes")

    private fun alarmDataUri(contestId: Long, offsetMinutes: Int): Uri =
        Uri.parse("contestory://alarm/$contestId/$offsetMinutes")

    private fun cancelByRequestCode(requestCode: Int) {
        cancelPendingIntent(NotificationReceiver::class.java, requestCode, NotificationReceiver.ACTION_CONTEST_REMINDER, null)
        cancelPendingIntent(ContestAlarmReceiver::class.java, requestCode, NotificationReceiver.ACTION_CONTEST_REMINDER, null)
        cancelPendingIntent(ContestAlarmReceiver::class.java, requestCode, ACTION_CONTEST_ALARM, null)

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

    private fun readRequestCodeMap(): MutableMap<String, Int> {
        val json = prefs.getString(KEY_REQUEST_CODE_MAP, null) ?: return mutableMapOf()
        return try {
            gson.fromJson<MutableMap<String, Int>>(json, REQUEST_CODE_MAP_TYPE) ?: mutableMapOf()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse alarm requestCode map", e)
            mutableMapOf()
        }
    }

    private fun writeRequestCodeMap(map: Map<String, Int>) {
        try {
            prefs.edit().putString(KEY_REQUEST_CODE_MAP, gson.toJson(map)).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist alarm requestCode map", e)
        }
    }

    private fun readScheduledDescriptors(): Set<ScheduledDescriptor> {
        val raw = prefs.getStringSet(KEY_SCHEDULED_DESCRIPTORS, emptySet()) ?: emptySet()
        return raw.mapNotNull { ScheduledDescriptor.decode(it) }.toSet()
    }

    private fun writeScheduledDescriptors(descriptors: Set<ScheduledDescriptor>) {
        prefs.edit()
            .putStringSet(KEY_SCHEDULED_DESCRIPTORS, descriptors.map { it.encode() }.toSet())
            .apply()
    }

    private fun resolveRequestCode(
        contestId: Long,
        offsetMinutes: Int,
        leadTimeMillis: Long,
        codeMap: MutableMap<String, Int>,
        usedCodes: MutableSet<Int>
    ): Int {
        val key = alarmKey(contestId, leadTimeMillis)
        codeMap[key]?.let { existing ->
            if (existing != 0) return existing
        }

        var candidate = alarmRequestCode(contestId, offsetMinutes)
        while (candidate == 0 || candidate in usedCodes) {
            candidate = (candidate + 1) and 0x7FFF_FFFF
            if (candidate == 0) candidate = 1
        }
        codeMap[key] = candidate
        usedCodes.add(candidate)
        return candidate
    }

    companion object {
        private const val TAG = "NotificationScheduler"
        private val scheduleLock = Any()
        private val gson = Gson()
        private val CONTEST_LIST_TYPE = object : TypeToken<List<ContestModel>>() {}.type
        private val REQUEST_CODE_MAP_TYPE = object : TypeToken<MutableMap<String, Int>>() {}.type
        private const val KEY_CACHED_CONTESTS = "cached_contests"
        private const val KEY_ENABLE_NOTIFICATIONS = "enable_notifications"
        private const val KEY_REQUEST_CODE_MAP = "alarm_request_code_map"
        private const val KEY_SCHEDULED_DESCRIPTORS = "scheduled_alarm_descriptors"
        private const val LEGACY_KEY_SCHEDULED_IDS = "scheduled_notification_ids"
        internal const val ACTION_CONTEST_ALARM = "com.example.contesttracker.action.CONTEST_ALARM"

        const val AUDIBLE_ALARM_OFFSET_MINUTES = 5
        val REMINDER_OFFSETS_MINUTES = listOf(60, 15, AUDIBLE_ALARM_OFFSET_MINUTES, 0)
        private val LEGACY_TYPE_OFFSETS = listOf(1, 2, 3, 4)

        const val TEST_ALARM_CONTEST_ID = -1L
        const val TEST_ALARM_OFFSET_MINUTES = 0

        fun alarmKey(contestId: Long, leadTimeMillis: Long): String = "$contestId:$leadTimeMillis"

        fun leadTimeLabel(offsetMinutes: Int): String = when (offsetMinutes) {
            60 -> "1 hour"
            15 -> "15 minutes"
            5 -> "5 minutes"
            0 -> "now"
            else -> if (offsetMinutes > 0) "$offsetMinutes minutes" else "now"
        }

        /**
         * Deterministic requestCode derived from `(contestId, offsetMinutes)` using
         * [Objects.hash] (matching v1.2.15 behavior and unit tests). Active schedules
         * further probe for zero/collisions in [resolveRequestCode].
         */
        fun alarmRequestCode(contestId: Long, offsetMinutes: Int): Int =
            Objects.hash(contestId, offsetMinutes)

        fun alarmRequestCode(contestId: Long, leadTimeMillis: Long): Int =
            alarmRequestCode(contestId, (leadTimeMillis / 60_000L).toInt())

        private fun sha256RequestCode(contestId: Long, leadTimeMillis: Long): Int {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(alarmKey(contestId, leadTimeMillis).toByteArray(StandardCharsets.UTF_8))
            val value = ((digest[0].toInt() and 0xFF) shl 24) or
                ((digest[1].toInt() and 0xFF) shl 16) or
                ((digest[2].toInt() and 0xFF) shl 8) or
                (digest[3].toInt() and 0xFF)
            val positive = value and 0x7FFF_FFFF
            return if (positive == 0) 1 else positive
        }

        /**
         * Returns each reminder/alarm offset whose trigger time is still in the future
         * (computed strictly in UTC epoch milliseconds).
         */
        fun computeValidOffsets(
            startTimeMillis: Long,
            nowMillis: Long,
            offsetsMinutes: List<Int> = REMINDER_OFFSETS_MINUTES
        ): List<Int> = offsetsMinutes.filter { offsetMinutes ->
            val leadTimeMillis = offsetMinutes * 60_000L
            val triggerAtMillis = startTimeMillis - leadTimeMillis
            triggerAtMillis > nowMillis
        }

        fun canScheduleExactAlarms(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
            return am.canScheduleExactAlarms()
        }
    }
}
