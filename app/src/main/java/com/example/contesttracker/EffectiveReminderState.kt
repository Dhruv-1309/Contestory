package com.example.contesttracker

import android.content.Context

/**
 * Separates saved user reminder preference from actual OS delivery readiness.
 *
 * The pure [resolve] function has no Android framework dependencies so every
 * state transition and edge case can be covered directly by JVM unit tests.
 */
sealed class EffectiveReminderState {

    /** 1. Enabled, permitted, and at least one future reminder trigger exists. */
    data class Scheduled(
        val nextTriggerMillis: Long,
        val nextOffsetMinutes: Int?,
        val futureOffsetsMinutes: List<Int>
    ) : EffectiveReminderState()

    /** 2. User explicitly toggled reminders off for this contest. */
    data object UserDisabled : EffectiveReminderState()

    /** 3. Blocked by global notifications toggle or platform subscription. */
    data class DisabledInSettings(val reason: SettingsReason) : EffectiveReminderState() {
        enum class SettingsReason { MASTER_OFF, PLATFORM_OFF }
    }

    /** 4. Required OS permission is missing for reliable delivery. */
    data class PermissionRequired(
        val missingNotifications: Boolean,
        val missingExactAlarms: Boolean
    ) : EffectiveReminderState()

    /** 5. All reminder offsets (or the contest start) have already elapsed. */
    data object NoUpcomingReminder : EffectiveReminderState()

    /** 6. Confirmed scheduling failure reported by NotificationScheduler. */
    data class SchedulingFailed(val reason: String? = null) : EffectiveReminderState()

    /** 7. Scheduling status could not be verified (e.g., store unavailable or not yet synced). */
    data class StatusUnavailable(val reason: String? = null) : EffectiveReminderState()

    companion object {

        /**
         * Pure state resolver mapping all 6 inputs to the exact 8 visual states.
         *
         * Precedence:
         * 1. Master notifications disabled in settings -> DisabledInSettings(MASTER_OFF)
         * 2. Platform disabled in settings -> DisabledInSettings(PLATFORM_OFF)
         * 3. User disabled reminder for this contest -> UserDisabled
         * 4. Contest start time invalid or already passed / no configured future offsets -> NoUpcomingReminder
         * 5. Required notification or exact-alarm permission missing -> PermissionRequired
         * 6. Confirmed scheduling failure -> SchedulingFailed
         * 7. Store verification error or missing confirmed snapshot entry -> StatusUnavailable
         * 8. Persisted offsets empty / all elapsed -> NoUpcomingReminder
         * 9. Scheduled with strictly future triggers (never lists past offsets)
         */
        fun resolve(
            contestStartMillis: Long,
            nowMillis: Long,
            masterNotificationsEnabled: Boolean,
            platformEnabled: Boolean,
            userReminderEnabled: Boolean,
            notificationsPermissionGranted: Boolean,
            exactAlarmsGranted: Boolean,
            persistedOffsetsMinutes: List<Int>? = null,
            configuredOffsetsMinutes: List<Int> = NotificationScheduler.REMINDER_OFFSETS_MINUTES,
            schedulingFailureReason: String? = null,
            verificationError: String? = null
        ): EffectiveReminderState {
            if (!masterNotificationsEnabled) {
                return DisabledInSettings(DisabledInSettings.SettingsReason.MASTER_OFF)
            }
            if (!platformEnabled) {
                return DisabledInSettings(DisabledInSettings.SettingsReason.PLATFORM_OFF)
            }
            if (!userReminderEnabled) {
                return UserDisabled
            }
            if (contestStartMillis <= 0L || contestStartMillis <= nowMillis) {
                return NoUpcomingReminder
            }

            val configuredFuture = NotificationScheduler.computeValidOffsets(
                startTimeMillis = contestStartMillis,
                nowMillis = nowMillis,
                offsetsMinutes = configuredOffsetsMinutes
            )
            if (configuredFuture.isEmpty()) {
                return NoUpcomingReminder
            }

            if (!notificationsPermissionGranted || !exactAlarmsGranted) {
                return PermissionRequired(
                    missingNotifications = !notificationsPermissionGranted,
                    missingExactAlarms = !exactAlarmsGranted
                )
            }

            if (schedulingFailureReason != null) {
                return SchedulingFailed(schedulingFailureReason)
            }

            if (verificationError != null || persistedOffsetsMinutes == null) {
                return StatusUnavailable(verificationError)
            }

            val futureOffsets = NotificationScheduler.computeValidOffsets(
                startTimeMillis = contestStartMillis,
                nowMillis = nowMillis,
                offsetsMinutes = persistedOffsetsMinutes
            ).sortedDescending()

            if (futureOffsets.isEmpty()) {
                return NoUpcomingReminder
            }

            val nextOffset = futureOffsets.minByOrNull { offset ->
                contestStartMillis - (offset * 60_000L)
            } ?: futureOffsets.last()
            val nextTriggerMillis = contestStartMillis - (nextOffset * 60_000L)

            return Scheduled(
                nextTriggerMillis = nextTriggerMillis,
                nextOffsetMinutes = nextOffset,
                futureOffsetsMinutes = futureOffsets
            )
        }

        /**
         * Resolves effective reminder readiness for [contest] using live OS
         * permission checks and persisted preferences (caller should supply
         * [snapshot] from an IO thread when binding lists).
         */
        fun resolveForContest(
            context: Context,
            contest: ContestModel,
            snapshot: AlarmSnapshot? = null,
            nowMillis: Long = System.currentTimeMillis(),
            verificationError: String? = null
        ): EffectiveReminderState {
            val prefs = context.getSharedPreferences(SettingsActivity.PREFS_NAME, Context.MODE_PRIVATE)
            val masterEnabled = prefs.getBoolean("enable_notifications", true)
            val platformEnabled = contest.platform?.let {
                PlatformPreferences.isPlatformEnabled(prefs, it)
            } ?: false
            val userEnabled = ReminderPreferences.isEnabled(context, contest.id)
            val notifGranted = NotificationReliabilityHelper.isNotificationPermissionGranted(context)
            val exactGranted = NotificationReliabilityHelper.isExactAlarmGranted(context)
            val persistedOffsets = snapshot?.alarms
                ?.firstOrNull { it.contestId == contest.id }
                ?.offsetMinutes
            val schedulingFailure = if (snapshot?.failedContestIds?.contains(contest.id) == true) {
                context.getString(R.string.reminder_state_error)
            } else {
                null
            }

            return resolve(
                contestStartMillis = contest.startMillis,
                nowMillis = nowMillis,
                masterNotificationsEnabled = masterEnabled,
                platformEnabled = platformEnabled,
                userReminderEnabled = userEnabled,
                notificationsPermissionGranted = notifGranted,
                exactAlarmsGranted = exactGranted,
                persistedOffsetsMinutes = persistedOffsets,
                schedulingFailureReason = schedulingFailure,
                verificationError = verificationError
            )
        }
    }
}

/**
 * Pure single-source summary shared by the Reminders top card and Diagnostics
 * screen so alert counts and the earliest scheduled reminder can never diverge.
 */
data class ScheduledAlarmSummary(
    val scheduledAlertCount: Int,
    val earliestAlert: EarliestAlert?
) {
    data class EarliestAlert(
        val contestId: Long,
        val title: String,
        val triggerMillis: Long,
        val startTimeMillis: Long,
        val offsetMinutes: Int
    )

    companion object {
        fun compute(
            snapshot: AlarmSnapshot?,
            nowMillis: Long,
            masterNotificationsEnabled: Boolean,
            notificationsPermissionGranted: Boolean,
            exactAlarmsGranted: Boolean
        ): ScheduledAlarmSummary? {
            if (snapshot == null) return null
            if (!masterNotificationsEnabled || !notificationsPermissionGranted || !exactAlarmsGranted) {
                return ScheduledAlarmSummary(scheduledAlertCount = 0, earliestAlert = null)
            }
            val failedIds = snapshot.failedContestIds.orEmpty()
            var count = 0
            var earliest: EarliestAlert? = null

            for (alarm in snapshot.alarms) {
                // Exclude test alerts and confirmed failed contests
                if (alarm.contestId < 0L || alarm.contestId == NotificationScheduler.TEST_ALARM_CONTEST_ID) continue
                if (alarm.contestId in failedIds) continue
                if (alarm.startTimeMillis <= nowMillis) continue

                for (offset in alarm.offsetMinutes) {
                    if (offset < 0) continue
                    val trigger = alarm.startTimeMillis - (offset * 60_000L)
                    if (trigger > nowMillis) {
                        count++
                        val currentEarliest = earliest
                        if (currentEarliest == null || trigger < currentEarliest.triggerMillis) {
                            earliest = EarliestAlert(
                                contestId = alarm.contestId,
                                title = alarm.title,
                                triggerMillis = trigger,
                                startTimeMillis = alarm.startTimeMillis,
                                offsetMinutes = offset
                            )
                        }
                    }
                }
            }
            return ScheduledAlarmSummary(scheduledAlertCount = count, earliestAlert = earliest)
        }
    }
}

/** Pure Home empty-state classifier matching Section 6 P0 scope copy rules. */
enum class HomeEmptyKind {
    NO_PLATFORMS_SELECTED,
    ALL_SELECTED_NONE_TODAY,
    ALL_SELECTED_ENDED_TODAY,
    SINGLE_PLATFORM_NONE_TODAY,
    SINGLE_PLATFORM_ENDED_TODAY;

    companion object {
        fun resolve(
            hasSelectedPlatforms: Boolean,
            hasSinglePlatformFilter: Boolean,
            hasEndedEligibleToday: Boolean
        ): HomeEmptyKind = when {
            !hasSelectedPlatforms -> NO_PLATFORMS_SELECTED
            hasSinglePlatformFilter && hasEndedEligibleToday -> SINGLE_PLATFORM_ENDED_TODAY
            hasSinglePlatformFilter -> SINGLE_PLATFORM_NONE_TODAY
            hasEndedEligibleToday -> ALL_SELECTED_ENDED_TODAY
            else -> ALL_SELECTED_NONE_TODAY
        }
    }
}
