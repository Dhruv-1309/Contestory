package com.example.contesttracker

import android.content.SharedPreferences
import com.example.contesttracker.update.VersionComparator
import org.junit.Assert.*
import org.junit.Test

class ContestTrackerTest {

    @Test
    fun testStartTimeMillisParsing() {
        val isoZ = "2026-10-29T10:00:00Z"
        val millisZ = ContestTimeUtils.startTimeMillis(isoZ)
        assertNotNull(millisZ)

        val isoOffset = "2026-10-29T10:00:00+00:00"
        val millisOffset = ContestTimeUtils.startTimeMillis(isoOffset)
        assertEquals(millisZ, millisOffset)

        val invalid = "not-a-date"
        assertNull(ContestTimeUtils.startTimeMillis(invalid))
    }

    @Test
    fun testFormatDuration() {
        val duration2h15m = 2 * 3600L + 15 * 60L
        assertEquals("2h 15m", ContestTimeUtils.formatDuration(duration2h15m))

        val duration1d2h = 24 * 3600L + 2 * 3600L
        assertEquals("1d 2h 0m", ContestTimeUtils.formatDuration(duration1d2h))
    }

    @Test
    fun testPlatformResolution() {
        assertEquals(Platform.CODEFORCES, Platform.fromResourceId(1))
        assertEquals(Platform.CODECHEF, Platform.fromResourceId(2))
        assertEquals(Platform.LEETCODE, Platform.fromResourceId(102))
        assertEquals(Platform.ATCODER, Platform.fromResourceId(93))
        assertNull(Platform.fromResourceId(99999))
    }

    @Test
    fun testContestModelCachedMillis() {
        val contest = ContestModel(
            id = 12345L,
            name = "Test Contest",
            resourceId = 1,
            start = "2026-10-29T10:00:00Z",
            end = "2026-10-29T12:00:00Z",
            durationSeconds = 7200L,
            url = "https://codeforces.com/contest/12345"
        )

        assertEquals(Platform.CODEFORCES, contest.platform)
        assertTrue(contest.startMillis > 0)
        assertEquals(contest.startMillis + 7200_000L, contest.endMillis)
        // Verify caching returns same value
        assertEquals(contest.startMillis, contest.startMillis)
    }

    @Test
    fun testVersionComparator() {
        assertTrue(VersionComparator.isNewerVersion("1.2.11", "1.2.12"))
        assertTrue(VersionComparator.isNewerVersion("1.9.9", "2.0.0"))
        assertFalse(VersionComparator.isNewerVersion("1.2.11", "1.2.11"))
        assertFalse(VersionComparator.isNewerVersion("1.2.11", "1.2.10"))
    }

    @Test
    fun testPlatformPreferencesKeys() {
        assertEquals("platform_CODEFORCES", PlatformPreferences.key(Platform.CODEFORCES))
        assertEquals("platform_LEETCODE", PlatformPreferences.key(Platform.LEETCODE))
        assertEquals("platform_CODECHEF", PlatformPreferences.key(Platform.CODECHEF))
        assertEquals("platform_ATCODER", PlatformPreferences.key(Platform.ATCODER))
    }

    @Test
    fun testPlatformPreferencesAreAllPlatformsSelected() {
        assertTrue(PlatformPreferences.areAllPlatformsSelected(Platform.entries.toSet()))
        assertFalse(PlatformPreferences.areAllPlatformsSelected(setOf(Platform.CODEFORCES, Platform.LEETCODE)))
        assertFalse(PlatformPreferences.areAllPlatformsSelected(emptySet()))
    }

    @Test
    fun testPlatformPreferencesGetAndSet() {
        val fakePrefs = FakeSharedPreferences()

        // By default, all platforms are enabled
        Platform.entries.forEach { platform ->
            assertTrue(PlatformPreferences.isPlatformEnabled(fakePrefs, platform))
        }
        assertEquals(Platform.entries.toSet(), PlatformPreferences.getSelectedPlatforms(fakePrefs))
        assertTrue(PlatformPreferences.areAllPlatformsSelected(PlatformPreferences.getSelectedPlatforms(fakePrefs)))

        // Disable LEETCODE
        PlatformPreferences.setPlatformEnabled(fakePrefs, Platform.LEETCODE, false)
        assertFalse(PlatformPreferences.isPlatformEnabled(fakePrefs, Platform.LEETCODE))
        assertTrue(PlatformPreferences.isPlatformEnabled(fakePrefs, Platform.CODEFORCES))

        val currentSelected = PlatformPreferences.getSelectedPlatforms(fakePrefs)
        assertEquals(setOf(Platform.CODEFORCES, Platform.CODECHEF, Platform.ATCODER), currentSelected)
        assertFalse(PlatformPreferences.areAllPlatformsSelected(currentSelected))

        // Re-enable LEETCODE
        PlatformPreferences.setPlatformEnabled(fakePrefs, Platform.LEETCODE, true)
        assertTrue(PlatformPreferences.isPlatformEnabled(fakePrefs, Platform.LEETCODE))
        assertEquals(Platform.entries.toSet(), PlatformPreferences.getSelectedPlatforms(fakePrefs))
        assertTrue(PlatformPreferences.areAllPlatformsSelected(PlatformPreferences.getSelectedPlatforms(fakePrefs)))
    }

    @Test
    fun testPlatformPreferencesSetAllPlatforms() {
        val fakePrefs = FakeSharedPreferences()

        // Disable all
        PlatformPreferences.setAllPlatforms(fakePrefs, false)
        assertTrue(PlatformPreferences.getSelectedPlatforms(fakePrefs).isEmpty())
        assertFalse(PlatformPreferences.areAllPlatformsSelected(PlatformPreferences.getSelectedPlatforms(fakePrefs)))
        Platform.entries.forEach { platform ->
            assertFalse(PlatformPreferences.isPlatformEnabled(fakePrefs, platform))
        }

        // Enable all
        PlatformPreferences.setAllPlatforms(fakePrefs, true)
        assertEquals(Platform.entries.toSet(), PlatformPreferences.getSelectedPlatforms(fakePrefs))
        assertTrue(PlatformPreferences.areAllPlatformsSelected(PlatformPreferences.getSelectedPlatforms(fakePrefs)))
        Platform.entries.forEach { platform ->
            assertTrue(PlatformPreferences.isPlatformEnabled(fakePrefs, platform))
        }
    }

    @Test
    fun testHomeFilterAndSettingsSubscriptionConnection() {
        val fakePrefs = FakeSharedPreferences()

        // Create sample contests across all 4 platforms
        val codeforcesContest = ContestModel(
            id = 1L, name = "CF Round", resourceId = 1,
            start = "2026-10-29T10:00:00Z", end = "2026-10-29T12:00:00Z",
            durationSeconds = 7200L, url = "https://codeforces.com"
        )
        val leetcodeContest = ContestModel(
            id = 2L, name = "LC Weekly", resourceId = 102,
            start = "2026-10-29T10:00:00Z", end = "2026-10-29T11:30:00Z",
            durationSeconds = 5400L, url = "https://leetcode.com"
        )
        val codechefContest = ContestModel(
            id = 3L, name = "CC Starters", resourceId = 2,
            start = "2026-10-29T14:00:00Z", end = "2026-10-29T16:00:00Z",
            durationSeconds = 7200L, url = "https://codechef.com"
        )
        val atcoderContest = ContestModel(
            id = 4L, name = "ABC Contest", resourceId = 93,
            start = "2026-10-29T12:00:00Z", end = "2026-10-29T13:40:00Z",
            durationSeconds = 6000L, url = "https://atcoder.jp"
        )

        val allContests = listOf(codeforcesContest, leetcodeContest, codechefContest, atcoderContest)

        // 1. Initial state: All platforms selected in settings
        var selected = PlatformPreferences.getSelectedPlatforms(fakePrefs)
        var filtered = allContests.filter { it.platform?.let { p -> p in selected } == true }
        assertEquals(4, filtered.size)

        // 2. User deselects Codeforces (via Home chip or Settings switch)
        PlatformPreferences.setPlatformEnabled(fakePrefs, Platform.CODEFORCES, false)
        selected = PlatformPreferences.getSelectedPlatforms(fakePrefs)
        filtered = allContests.filter { it.platform?.let { p -> p in selected } == true }
        assertEquals(3, filtered.size)
        assertFalse(filtered.contains(codeforcesContest))
        assertTrue(filtered.contains(leetcodeContest))
        assertTrue(filtered.contains(codechefContest))
        assertTrue(filtered.contains(atcoderContest))

        // 3. User deselects LeetCode
        PlatformPreferences.setPlatformEnabled(fakePrefs, Platform.LEETCODE, false)
        selected = PlatformPreferences.getSelectedPlatforms(fakePrefs)
        filtered = allContests.filter { it.platform?.let { p -> p in selected } == true }
        assertEquals(2, filtered.size)
        assertFalse(filtered.contains(codeforcesContest))
        assertFalse(filtered.contains(leetcodeContest))
        assertTrue(filtered.contains(codechefContest))
        assertTrue(filtered.contains(atcoderContest))

        // 4. User deselects All
        PlatformPreferences.setAllPlatforms(fakePrefs, false)
        selected = PlatformPreferences.getSelectedPlatforms(fakePrefs)
        filtered = allContests.filter { it.platform?.let { p -> p in selected } == true }
        assertTrue(filtered.isEmpty())

        // 5. User selects All
        PlatformPreferences.setAllPlatforms(fakePrefs, true)
        selected = PlatformPreferences.getSelectedPlatforms(fakePrefs)
        filtered = allContests.filter { it.platform?.let { p -> p in selected } == true }
        assertEquals(4, filtered.size)
    }

    @Test
    fun testNotificationOffsetsAndTiming() {
        val startMillis = 1_700_000_000_000L
        val oneHourBefore = startMillis - (60 * 60 * 1000L)
        val fifteenMinsBefore = startMillis - (15 * 60 * 1000L)
        val fiveMinutesBefore = startMillis - (5 * 60 * 1000L)

        assertEquals(3_600_000L, startMillis - oneHourBefore)
        assertEquals(900_000L, startMillis - fifteenMinsBefore)
        assertEquals(300_000L, startMillis - fiveMinutesBefore)

        assertTrue(oneHourBefore < fifteenMinsBefore)
        assertTrue(fifteenMinsBefore < fiveMinutesBefore)
        assertTrue(fiveMinutesBefore < startMillis)
    }

    @Test
    fun testNotificationIdUniqueness() {
        val contestId1 = 12345L
        val contestId2 = 12346L

        val id60mContest1 = NotificationScheduler.alarmRequestCode(contestId1, 60)
        val id15mContest1 = NotificationScheduler.alarmRequestCode(contestId1, 15)
        val idTestAlarm = NotificationScheduler.alarmRequestCode(
            NotificationScheduler.TEST_ALARM_CONTEST_ID,
            NotificationScheduler.TEST_ALARM_OFFSET_MINUTES
        )

        assertEquals(java.util.Objects.hash(contestId1, 60), id60mContest1)
        assertEquals(java.util.Objects.hash(contestId1, 15), id15mContest1)

        // All IDs for the same contest and test alarm must be distinct
        assertEquals(3, setOf(id60mContest1, id15mContest1, idTestAlarm).size)

        // Different contest produces distinct IDs
        assertNotEquals(id60mContest1, NotificationScheduler.alarmRequestCode(contestId2, 60))
        assertNotEquals(id15mContest1, NotificationScheduler.alarmRequestCode(contestId2, 15))
    }

    @Test
    fun testComputeValidOffsetsSkipsPastTriggers() {
        val now = 1_700_000_000_000L
        // 2 hours in the future -> all reminder and alarm offsets remain
        assertEquals(
            listOf(60, 15, 5, 0),
            NotificationScheduler.computeValidOffsets(now + 120 * 60_000L, now)
        )
        // 45 minutes in the future -> the 15m, 5m, and start reminders remain
        assertEquals(
            listOf(15, 5, 0),
            NotificationScheduler.computeValidOffsets(now + 45 * 60_000L, now)
        )
        // Exactly 15 minutes in the future -> 15m trigger has passed
        assertEquals(
            listOf(5, 0),
            NotificationScheduler.computeValidOffsets(now + 15 * 60_000L, now)
        )
        // 10 minutes in the future -> the 5m and start reminders remain
        assertEquals(
            listOf(5, 0),
            NotificationScheduler.computeValidOffsets(now + 10 * 60_000L, now)
        )
    }

    @Test
    fun testScheduledAlarmSnapshotSerializationRoundTrip() {
        val snapshot = AlarmSnapshot(
            alarms = listOf(
                PersistedContestAlarm(
                    contestId = 987654L,
                    title = "Codeforces Round 999",
                    platform = "Codeforces",
                    contestUrl = "https://codeforces.com/contest/999",
                    startTimeMillis = 1_800_000_000_000L,
                    offsetMinutes = listOf(60, 15)
                )
            ),
            scheduledRequestCodes = setOf(
                NotificationScheduler.alarmRequestCode(987654L, 60),
                NotificationScheduler.alarmRequestCode(987654L, 15)
            )
        )

        val json = ScheduledAlarmStore.serializeSnapshot(snapshot)
        val restored = ScheduledAlarmStore.deserializeSnapshot(json)

        assertEquals(snapshot, restored)
    }

    @Test
    fun testRescheduleReceiverHandlesRequiredActions() {
        val expected = setOf(
            android.content.Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
            android.content.Intent.ACTION_MY_PACKAGE_REPLACED,
            android.content.Intent.ACTION_TIME_CHANGED,
            android.content.Intent.ACTION_TIMEZONE_CHANGED,
            android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        )
        assertTrue(RescheduleAlarmsReceiver.ALLOWED_ACTIONS.containsAll(expected))
    }

    @Test
    fun testHeroCountdownFormatting() {
        val multiDayMillis = ((10L * 24 + 16L) * 3600L + 44L * 60L + 21L) * 1000L
        assertEquals("10d 16h 44m left", ContestAdapter.formatHeroCountdown(multiDayMillis))

        val subDayMillis = (2L * 3600L + 45L * 60L + 12L) * 1000L
        assertEquals("02h 45m 12s left", ContestAdapter.formatHeroCountdown(subDayMillis))

        assertEquals("00h 00m 00s left", ContestAdapter.formatHeroCountdown(-5000L))
    }

    @Test
    fun testHeroDurationFormatting() {
        assertEquals("14d duration", ContestAdapter.formatHeroDuration(14L * 86_400L))
        assertEquals("2h 15m duration", ContestAdapter.formatHeroDuration(2L * 3_600L + 15L * 60L))
    }

    @Test
    fun testDeduplicateContests() {
        val c1 = ContestModel(
            id = 101L,
            name = "HACK TO THE FUTURE 2027",
            resourceId = 93,
            start = "2026-12-12T03:00:00Z",
            end = "2026-12-26T11:00:00Z",
            durationSeconds = 1238400L,
            url = "https://atcoder.jp/contests/future2027/"
        )
        val c1DuplicateUrl = ContestModel(
            id = 102L,
            name = "HACK TO THE FUTURE 2027 (Mirror)",
            resourceId = 93,
            start = "2026-12-12T03:00:00Z",
            end = "2026-12-26T11:00:00Z",
            durationSeconds = 1238400L,
            url = "https://atcoder.jp/contests/future2027"
        )
        val c1DuplicateMeta = ContestModel(
            id = 103L,
            name = "  hack to the future 2027 ",
            resourceId = 93,
            start = "2026-12-12T03:00:00Z",
            end = "2026-12-26T11:00:00Z",
            durationSeconds = 1238400L,
            url = "https://atcoder.jp/contests/future2027-alt"
        )
        val distinct = ContestModel(
            id = 104L,
            name = "Codeforces Round 1024",
            resourceId = 1,
            start = "2026-12-13T14:35:00Z",
            end = "2026-12-13T16:35:00Z",
            durationSeconds = 7200L,
            url = "https://codeforces.com/contest/2024"
        )

        val deduped = ContestTimeUtils.deduplicateContests(listOf(c1, c1DuplicateUrl, c1DuplicateMeta, distinct))
        assertEquals(listOf(c1, distinct), deduped)
    }

    @Test
    fun testEffectiveReminderStateAllEightStatesAndTenAcceptanceCases() {
        val now = 1_700_000_000_000L
        val twoHoursLater = now + 120 * 60_000L
        val fullOffsets = listOf(60, 15, 5, 0)

        // Acceptance Case 1: master + platform + individual ON, permissions granted, confirmed scheduled
        val case1 = EffectiveReminderState.resolve(
            contestStartMillis = twoHoursLater,
            nowMillis = now,
            masterNotificationsEnabled = true,
            platformEnabled = true,
            userReminderEnabled = true,
            notificationsPermissionGranted = true,
            exactAlarmsGranted = true,
            persistedOffsetsMinutes = fullOffsets
        )
        assertTrue(case1 is EffectiveReminderState.Scheduled)
        case1 as EffectiveReminderState.Scheduled
        assertEquals(listOf(60, 15, 5, 0), case1.futureOffsetsMinutes)
        assertEquals(60, case1.nextOffsetMinutes)
        assertEquals(twoHoursLater - 60 * 60_000L, case1.nextTriggerMillis)

        // Past offsets excluded from scheduled state
        val partial = EffectiveReminderState.resolve(
            contestStartMillis = now + 40 * 60_000L,
            nowMillis = now,
            masterNotificationsEnabled = true,
            platformEnabled = true,
            userReminderEnabled = true,
            notificationsPermissionGranted = true,
            exactAlarmsGranted = true,
            persistedOffsetsMinutes = fullOffsets
        ) as EffectiveReminderState.Scheduled
        assertEquals(listOf(15, 5, 0), partial.futureOffsetsMinutes)
        assertEquals(15, partial.nextOffsetMinutes)

        // Acceptance Case 2: master + platform ON, individual OFF -> UserDisabled (Reminder off)
        val case2 = EffectiveReminderState.resolve(
            contestStartMillis = twoHoursLater,
            nowMillis = now,
            masterNotificationsEnabled = true,
            platformEnabled = true,
            userReminderEnabled = false,
            notificationsPermissionGranted = true,
            exactAlarmsGranted = true,
            persistedOffsetsMinutes = null
        )
        assertEquals(EffectiveReminderState.UserDisabled, case2)

        // Individual OFF stays UserDisabled even when permissions are denied
        val case2NoPerms = EffectiveReminderState.resolve(
            contestStartMillis = twoHoursLater,
            nowMillis = now,
            masterNotificationsEnabled = true,
            platformEnabled = true,
            userReminderEnabled = false,
            notificationsPermissionGranted = false,
            exactAlarmsGranted = false,
            persistedOffsetsMinutes = null
        )
        assertEquals(EffectiveReminderState.UserDisabled, case2NoPerms)

        // Acceptance Case 3: master ON, platform OFF, individual ON -> PlatformDisabled
        val case3 = EffectiveReminderState.resolve(
            contestStartMillis = twoHoursLater,
            nowMillis = now,
            masterNotificationsEnabled = true,
            platformEnabled = false,
            userReminderEnabled = true,
            notificationsPermissionGranted = true,
            exactAlarmsGranted = true,
            persistedOffsetsMinutes = fullOffsets
        )
        assertEquals(
            EffectiveReminderState.DisabledInSettings(
                EffectiveReminderState.DisabledInSettings.SettingsReason.PLATFORM_OFF
            ),
            case3
        )

        // Acceptance Case 4: master OFF with saved individual reminders -> MasterDisabled
        val case4 = EffectiveReminderState.resolve(
            contestStartMillis = twoHoursLater,
            nowMillis = now,
            masterNotificationsEnabled = false,
            platformEnabled = true,
            userReminderEnabled = true,
            notificationsPermissionGranted = true,
            exactAlarmsGranted = true,
            persistedOffsetsMinutes = fullOffsets
        )
        assertEquals(
            EffectiveReminderState.DisabledInSettings(
                EffectiveReminderState.DisabledInSettings.SettingsReason.MASTER_OFF
            ),
            case4
        )

        // Acceptance Case 5: permissions denied -> PermissionRequired (never blue bell even if persisted offsets exist)
        val case5 = EffectiveReminderState.resolve(
            contestStartMillis = twoHoursLater,
            nowMillis = now,
            masterNotificationsEnabled = true,
            platformEnabled = true,
            userReminderEnabled = true,
            notificationsPermissionGranted = false,
            exactAlarmsGranted = false,
            persistedOffsetsMinutes = fullOffsets
        )
        assertEquals(
            EffectiveReminderState.PermissionRequired(
                missingNotifications = true,
                missingExactAlarms = true
            ),
            case5
        )

        // Acceptance Case 6: permission restored after returning from settings -> Scheduled
        val case6 = EffectiveReminderState.resolve(
            contestStartMillis = twoHoursLater,
            nowMillis = now,
            masterNotificationsEnabled = true,
            platformEnabled = true,
            userReminderEnabled = true,
            notificationsPermissionGranted = true,
            exactAlarmsGranted = true,
            persistedOffsetsMinutes = fullOffsets
        )
        assertTrue(case6 is EffectiveReminderState.Scheduled)

        // Acceptance Case 7: confirmed scheduling failure -> SchedulingFailed
        val case7 = EffectiveReminderState.resolve(
            contestStartMillis = twoHoursLater,
            nowMillis = now,
            masterNotificationsEnabled = true,
            platformEnabled = true,
            userReminderEnabled = true,
            notificationsPermissionGranted = true,
            exactAlarmsGranted = true,
            persistedOffsetsMinutes = null,
            schedulingFailureReason = "AlarmManager failed"
        )
        assertEquals(EffectiveReminderState.SchedulingFailed("AlarmManager failed"), case7)

        // Acceptance Case 8: contest already started -> NoUpcomingReminder
        val case8 = EffectiveReminderState.resolve(
            contestStartMillis = now - 60_000L,
            nowMillis = now,
            masterNotificationsEnabled = true,
            platformEnabled = true,
            userReminderEnabled = true,
            notificationsPermissionGranted = true,
            exactAlarmsGranted = true,
            persistedOffsetsMinutes = fullOffsets
        )
        assertEquals(EffectiveReminderState.NoUpcomingReminder, case8)

        // Acceptance Case 9: no remaining future offsets -> NoUpcomingReminder
        val case9Configured = EffectiveReminderState.resolve(
            contestStartMillis = now + 2 * 60_000L,
            nowMillis = now,
            masterNotificationsEnabled = true,
            platformEnabled = true,
            userReminderEnabled = true,
            notificationsPermissionGranted = true,
            exactAlarmsGranted = true,
            persistedOffsetsMinutes = null,
            configuredOffsetsMinutes = listOf(60, 15, 5)
        )
        assertEquals(EffectiveReminderState.NoUpcomingReminder, case9Configured)

        val case9PersistedEmpty = EffectiveReminderState.resolve(
            contestStartMillis = twoHoursLater,
            nowMillis = now,
            masterNotificationsEnabled = true,
            platformEnabled = true,
            userReminderEnabled = true,
            notificationsPermissionGranted = true,
            exactAlarmsGranted = true,
            persistedOffsetsMinutes = emptyList()
        )
        assertEquals(EffectiveReminderState.NoUpcomingReminder, case9PersistedEmpty)

        // Acceptance Case 10: platform re-enabled after being disabled (saved individual pref preserved)
        val fakePrefs = FakeSharedPreferences()
        PlatformPreferences.setPlatformEnabled(fakePrefs, Platform.CODEFORCES, false)
        val savedUserPref = true
        val whilePlatformOff = EffectiveReminderState.resolve(
            contestStartMillis = twoHoursLater,
            nowMillis = now,
            masterNotificationsEnabled = true,
            platformEnabled = PlatformPreferences.isPlatformEnabled(fakePrefs, Platform.CODEFORCES),
            userReminderEnabled = savedUserPref,
            notificationsPermissionGranted = true,
            exactAlarmsGranted = true,
            persistedOffsetsMinutes = null
        )
        assertEquals(
            EffectiveReminderState.DisabledInSettings(
                EffectiveReminderState.DisabledInSettings.SettingsReason.PLATFORM_OFF
            ),
            whilePlatformOff
        )
        PlatformPreferences.setPlatformEnabled(fakePrefs, Platform.CODEFORCES, true)
        val afterPlatformReenabled = EffectiveReminderState.resolve(
            contestStartMillis = twoHoursLater,
            nowMillis = now,
            masterNotificationsEnabled = true,
            platformEnabled = PlatformPreferences.isPlatformEnabled(fakePrefs, Platform.CODEFORCES),
            userReminderEnabled = savedUserPref,
            notificationsPermissionGranted = true,
            exactAlarmsGranted = true,
            persistedOffsetsMinutes = fullOffsets
        )
        assertTrue(afterPlatformReenabled is EffectiveReminderState.Scheduled)

        // State 8: Unverified scheduling state (store error or missing confirmed persisted entry)
        val storeError = EffectiveReminderState.resolve(
            contestStartMillis = twoHoursLater,
            nowMillis = now,
            masterNotificationsEnabled = true,
            platformEnabled = true,
            userReminderEnabled = true,
            notificationsPermissionGranted = true,
            exactAlarmsGranted = true,
            persistedOffsetsMinutes = null,
            verificationError = "DataStore unavailable"
        )
        assertEquals(EffectiveReminderState.StatusUnavailable("DataStore unavailable"), storeError)

        val unconfirmed = EffectiveReminderState.resolve(
            contestStartMillis = twoHoursLater,
            nowMillis = now,
            masterNotificationsEnabled = true,
            platformEnabled = true,
            userReminderEnabled = true,
            notificationsPermissionGranted = true,
            exactAlarmsGranted = true,
            persistedOffsetsMinutes = null
        )
        assertEquals(EffectiveReminderState.StatusUnavailable(null), unconfirmed)
    }

    @Test
    fun testAlarmSnapshotBackwardsCompatibleDeserialization() {
        val legacyJson = """{"alarms":[],"scheduledRequestCodes":[101,102]}"""
        val restored = ScheduledAlarmStore.deserializeSnapshot(legacyJson)
        assertEquals(setOf(101, 102), restored.scheduledRequestCodes)
        assertEquals(emptySet<Long>(), restored.failedContestIds)
    }

    @Test
    fun testValidateContestUrl() {
        assertEquals("https://codeforces.com/contest/100", ContestTimeUtils.validateContestUrl("https://codeforces.com/contest/100"))
        assertEquals("https://atcoder.jp/contests/abc123", ContestTimeUtils.validateContestUrl("atcoder.jp/contests/abc123"))
        assertNull(ContestTimeUtils.validateContestUrl(null))
        assertNull(ContestTimeUtils.validateContestUrl("   "))
        assertNull(ContestTimeUtils.validateContestUrl("javascript:alert(1)"))
        assertNull(ContestTimeUtils.validateContestUrl("file:///etc/passwd"))
        assertNull(ContestTimeUtils.validateContestUrl("not a url"))
    }

    @Test
    fun testTimezoneLabelFormatting() {
        val ist = java.util.TimeZone.getTimeZone("Asia/Kolkata")
        val label = ContestTimeUtils.formatTimezoneLabel(1_700_000_000_000L, ist)
        assertTrue("Expected UTC+5:30 in '$label'", label.contains("UTC+5:30"))
    }

    @Test
    fun testScheduleExcludesPastDatesAndKeepsMultiDayLiveUnderLiveNow() {
        val now = 1_700_000_000_000L
        val isoNow = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        val pastContest = ContestModel(3L, "Past Round", 2, isoNow.format(java.util.Date(now - 90_000_000L)), null, 7200L, "https://codechef.com/3")
        val multiDayLive = ContestModel(1L, "Long Challenge", 1, isoNow.format(java.util.Date(now - 5 * 86_400_000L)), null, 14 * 86_400L, "https://codeforces.com/1")
        val upcomingTomorrow = ContestModel(2L, "Upcoming Round", 102, isoNow.format(java.util.Date(now + 86_400_000L)), null, 5400L, "https://leetcode.com/2")

        val ePast = ScheduleAdapter.ScheduleEntry(
            pastContest,
            ContestTimeUtils.formatScheduleDateKey(now - 90_000_000L),
            true
        )
        val eLive = ScheduleAdapter.ScheduleEntry(
            multiDayLive,
            ContestTimeUtils.formatScheduleDateKey(now - 5 * 86_400_000L),
            true
        )
        val eUp = ScheduleAdapter.ScheduleEntry(
            upcomingTomorrow,
            ContestTimeUtils.formatScheduleDateKey(now + 86_400_000L),
            true
        )

        val built = ScheduleAdapter.buildScheduleItems(
            entries = listOf(ePast, eLive, eUp),
            collapsed = emptySet(),
            todayLabel = "Today",
            tomorrowLabel = "Tomorrow",
            nowMillis = now
        )
        // Multi-day live contest sits under Live now, NOT under a past start-date header
        val firstHeader = built.first() as ScheduleAdapter.ScheduleItem.Header
        assertEquals(ScheduleAdapter.LIVE_GROUP_KEY, firstHeader.dateKey)
        assertTrue(firstHeader.isLive)
        assertTrue(built.any { it is ScheduleAdapter.ScheduleItem.Contest && it.contest.id == 1L })
        assertTrue(built.any { it is ScheduleAdapter.ScheduleItem.Contest && it.contest.id == 2L })
        // Past contest & past headers are completely excluded
        assertTrue(built.none { it is ScheduleAdapter.ScheduleItem.Contest && it.contest.id == 3L })
        assertTrue(built.none { it is ScheduleAdapter.ScheduleItem.Header && it.dateKey == ScheduleAdapter.PAST_GROUP_KEY })
        assertTrue(built.none { it is ScheduleAdapter.ScheduleItem.Header && it.dateKey == eLive.dateKey })

        // Selecting a past date key yields empty
        val pastDayOnly = ScheduleAdapter.buildScheduleItems(
            entries = listOf(ePast, eLive, eUp),
            collapsed = emptySet(),
            todayLabel = "Today",
            tomorrowLabel = "Tomorrow",
            selectedDateKey = ePast.dateKey,
            nowMillis = now
        )
        assertTrue(pastDayOnly.isEmpty())

        // Selecting Today includes multi-day live contest under Live now
        val todayKey = ContestTimeUtils.formatScheduleDateKey(now)
        val todayOnly = ScheduleAdapter.buildScheduleItems(
            entries = listOf(ePast, eLive, eUp),
            collapsed = emptySet(),
            todayLabel = "Today",
            tomorrowLabel = "Tomorrow",
            selectedDateKey = todayKey,
            nowMillis = now
        )
        assertTrue(todayOnly.any { it is ScheduleAdapter.ScheduleItem.Contest && it.contest.id == 1L })
        assertTrue(todayOnly.none { it is ScheduleAdapter.ScheduleItem.Contest && it.contest.id == 2L })
        assertTrue(todayOnly.none { it is ScheduleAdapter.ScheduleItem.Contest && it.contest.id == 3L })
    }

    @Test
    fun testFormatRemaining() {
        assertEquals("2d 5h left", ContestCardBinder.formatRemaining((2L * 24 + 5L) * 3_600_000L))
        assertEquals("3d left", ContestCardBinder.formatRemaining(3L * 24 * 3_600_000L))
        assertEquals("1h 15m left", ContestCardBinder.formatRemaining(75 * 60_000L))
        assertEquals("2h left", ContestCardBinder.formatRemaining(120 * 60_000L))
        assertEquals("42m left", ContestCardBinder.formatRemaining(42 * 60_000L))
        assertEquals("<1m left", ContestCardBinder.formatRemaining(20_000L))
    }

    @Test
    fun testReminderSummaryDateNoDuplicationAndCrossMidnight() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val locale = java.util.Locale.US
        val now = ContestTimeUtils.startTimeMillis("2026-12-23T18:00:00Z")!!

        // Same day in future (not today/tomorrow): must NOT duplicate "Sun, Dec 27 · Sun, Dec 27"
        val contestFuture = ContestTimeUtils.startTimeMillis("2026-12-27T08:00:00Z")!!
        val reminderFuture = contestFuture - 60 * 60_000L
        assertEquals(
            "Sun, Dec 27",
            ContestTimeUtils.formatReminderSummaryDate(
                reminderMillis = reminderFuture,
                contestStartMillis = contestFuture,
                todayLabel = "Today",
                tomorrowLabel = "Tomorrow",
                nowMillis = now,
                locale = locale,
                timeZone = utc
            )
        )

        // Same day tomorrow: "Tomorrow · Dec 24" (not duplicated)
        val contestTomorrow = ContestTimeUtils.startTimeMillis("2026-12-24T12:00:00Z")!!
        val reminderTomorrow = contestTomorrow - 60 * 60_000L
        assertEquals(
            "Tomorrow \u00B7 Dec 24",
            ContestTimeUtils.formatReminderSummaryDate(
                reminderMillis = reminderTomorrow,
                contestStartMillis = contestTomorrow,
                todayLabel = "Today",
                tomorrowLabel = "Tomorrow",
                nowMillis = now,
                locale = locale,
                timeZone = utc
            )
        )

        // Same day today: "Today · Dec 23"
        val contestToday = ContestTimeUtils.startTimeMillis("2026-12-23T22:00:00Z")!!
        val reminderToday = contestToday - 60 * 60_000L
        assertEquals(
            "Today \u00B7 Dec 23",
            ContestTimeUtils.formatReminderSummaryDate(
                reminderMillis = reminderToday,
                contestStartMillis = contestToday,
                todayLabel = "Today",
                tomorrowLabel = "Tomorrow",
                nowMillis = now,
                locale = locale,
                timeZone = utc
            )
        )

        // Cross-midnight / previous-day reminder: both dates labeled explicitly
        val contestAfterMidnight = ContestTimeUtils.startTimeMillis("2026-12-27T00:30:00Z")!!
        val reminderPrevDay = contestAfterMidnight - 60 * 60_000L // Sat, Dec 26 23:30 UTC
        assertEquals(
            "Reminder: Sat, Dec 26 \u00B7 Contest: Sun, Dec 27",
            ContestTimeUtils.formatReminderSummaryDate(
                reminderMillis = reminderPrevDay,
                contestStartMillis = contestAfterMidnight,
                todayLabel = "Today",
                tomorrowLabel = "Tomorrow",
                nowMillis = now,
                locale = locale,
                timeZone = utc
            )
        )

        // Expanded trigger time includes date for cross-day, clock-only for same-day
        assertEquals(
            "Sat, Dec 26, 11:30 PM",
            ContestTimeUtils.formatReminderTriggerTime(reminderPrevDay, contestAfterMidnight, false, locale, utc)
        )
        assertEquals(
            "Sat, Dec 26, 23:30",
            ContestTimeUtils.formatReminderTriggerTime(reminderPrevDay, contestAfterMidnight, true, locale, utc)
        )
        assertEquals(
            "7:00 AM",
            ContestTimeUtils.formatReminderTriggerTime(reminderFuture, contestFuture, false, locale, utc)
        )
        assertEquals(
            "07:00",
            ContestTimeUtils.formatReminderTriggerTime(reminderFuture, contestFuture, true, locale, utc)
        )
    }

    @Test
    fun testTwelveAndTwentyFourHourFormattingConsistency() {
        val ist = java.util.TimeZone.getTimeZone("Asia/Kolkata")
        val locale = java.util.Locale.US
        // 2026-12-23T17:22:00Z == Dec 23, 22:52 / 10:52 PM IST
        val instant = ContestTimeUtils.startTimeMillis("2026-12-23T17:22:00Z")!!
        val endInstant = instant + 2 * 3_600_000L // Dec 24, 00:52 / 12:52 AM IST

        // App updates "Last checked" style
        assertEquals("Dec 23, 10:52 PM", ContestTimeUtils.formatShortDateClock(instant, false, locale, ist))
        assertEquals("Dec 23, 22:52", ContestTimeUtils.formatShortDateClock(instant, true, locale, ist))

        // Clock time
        assertEquals("10:52 PM", ContestTimeUtils.formatClockTime(instant, false, locale, ist))
        assertEquals("22:52", ContestTimeUtils.formatClockTime(instant, true, locale, ist))

        // Date + clock
        assertEquals("Wed, Dec 23, 10:52 PM", ContestTimeUtils.formatDateAndClock(instant, false, locale, ist))
        assertEquals("Wed, Dec 23, 22:52", ContestTimeUtils.formatDateAndClock(instant, true, locale, ist))

        // Range crossing midnight
        assertEquals("10:52 PM \u2013 12:52 AM", ContestTimeUtils.formatClockRange(instant, endInstant, false, locale, ist))
        assertEquals("22:52 \u2013 00:52", ContestTimeUtils.formatClockRange(instant, endInstant, true, locale, ist))

        // Card start meta
        assertEquals("Wed, 10:52 PM \u00B7 2h", ContestTimeUtils.formatCardStartMeta(instant, 7200L, false, locale, ist))
        assertEquals("Wed, 22:52 \u00B7 2h", ContestTimeUtils.formatCardStartMeta(instant, 7200L, true, locale, ist))
    }

    @Test
    fun testTimezoneChangesAndBoundariesPreserveInstant() {
        val locale = java.util.Locale.US
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val ist = java.util.TimeZone.getTimeZone("Asia/Kolkata")
        val nyc = java.util.TimeZone.getTimeZone("America/New_York")
        val tokyo = java.util.TimeZone.getTimeZone("Asia/Tokyo")

        // Single absolute instant crossing year boundary in Tokyo (UTC+9) & IST (UTC+5:30), still 2026 in UTC/NYC
        val instant = ContestTimeUtils.startTimeMillis("2026-12-31T20:00:00Z")!!
        assertEquals("20261231", ContestTimeUtils.formatDayKey(instant, utc))
        assertEquals("20261231", ContestTimeUtils.formatDayKey(instant, nyc))
        assertEquals("20270101", ContestTimeUtils.formatDayKey(instant, ist))
        assertEquals("20270101", ContestTimeUtils.formatDayKey(instant, tokyo))

        // Ensure formatter cache invalidates cleanly when querying different timezones for the same instant
        assertEquals("Dec 31, 20:00", ContestTimeUtils.formatShortDateClock(instant, true, locale, utc))
        assertEquals("Dec 31, 15:00", ContestTimeUtils.formatShortDateClock(instant, true, locale, nyc))
        assertEquals("Jan 1, 01:30", ContestTimeUtils.formatShortDateClock(instant, true, locale, ist))
        assertEquals("Jan 1, 05:00", ContestTimeUtils.formatShortDateClock(instant, true, locale, tokyo))

        // Month boundary (Jan 31 -> Feb 1)
        val janEnd = ContestTimeUtils.startTimeMillis("2026-01-31T23:30:00Z")!!
        val febStart = ContestTimeUtils.startTimeMillis("2026-02-01T01:30:00Z")!!
        assertEquals(
            "Sat, Jan 31 \u2013 Sun, Feb 1, 2026",
            ContestTimeUtils.formatContestDateRange(janEnd, febStart, locale, utc)
        )

        // Year boundary multi-day range includes year on both ends
        val dec31 = ContestTimeUtils.startTimeMillis("2026-12-31T22:00:00Z")!!
        val jan01 = ContestTimeUtils.startTimeMillis("2027-01-01T02:00:00Z")!!
        assertEquals(
            "Thu, Dec 31, 2026 \u2013 Fri, Jan 1, 2027",
            ContestTimeUtils.formatContestDateRange(dec31, jan01, locale, utc)
        )

        // Same-day range collapses to single date
        val sameDayStart = ContestTimeUtils.startTimeMillis("2026-12-20T14:30:00Z")!!
        val sameDayEnd = ContestTimeUtils.startTimeMillis("2026-12-20T16:30:00Z")!!
        assertEquals(
            "Sun, Dec 20, 2026",
            ContestTimeUtils.formatContestDateRange(sameDayStart, sameDayEnd, locale, utc)
        )
    }

    @Test
    fun testScheduleShowsNoContestsTodayNoticeOnlyWhenRelevant() {
        val localCal = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.DECEMBER, 23, 12, 0, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val now = localCal.timeInMillis
        val isoFmt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        val tomorrowContest = ContestModel(
            10L, "Round Tomorrow", 1,
            isoFmt.format(java.util.Date(now + 24 * 3_600_000L)), null, 7200L, "https://codeforces.com/10"
        )
        val eTomorrow = ScheduleAdapter.ScheduleEntry(
            tomorrowContest,
            ContestTimeUtils.formatScheduleDateKey(tomorrowContest.startMillis),
            true
        )

        // Continuous agenda with NO live/today contests but future contests -> Notice prepended
        val builtWithNotice = ScheduleAdapter.buildScheduleItems(
            entries = listOf(eTomorrow),
            collapsed = emptySet(),
            todayLabel = "Today",
            tomorrowLabel = "Tomorrow",
            nowMillis = now,
            todayEmptyLabel = "No contests today"
        )
        assertTrue(builtWithNotice.first() is ScheduleAdapter.ScheduleItem.Notice)
        assertEquals("No contests today", (builtWithNotice.first() as ScheduleAdapter.ScheduleItem.Notice).message)

        // Single-day filter yields empty (not inline notice), handled by date-specific empty state
        val todayKey = ContestTimeUtils.formatScheduleDateKey(now)
        val filteredToday = ScheduleAdapter.buildScheduleItems(
            entries = listOf(eTomorrow),
            collapsed = emptySet(),
            todayLabel = "Today",
            tomorrowLabel = "Tomorrow",
            selectedDateKey = todayKey,
            nowMillis = now
        )
        assertTrue(filteredToday.isEmpty())

        // With a contest today -> NO inline "No contests today" notice
        val todayContest = ContestModel(
            11L, "Round Today", 1,
            isoFmt.format(java.util.Date(now + 2 * 3_600_000L)), null, 7200L, "https://codeforces.com/11"
        )
        val eToday = ScheduleAdapter.ScheduleEntry(
            todayContest,
            ContestTimeUtils.formatScheduleDateKey(todayContest.startMillis),
            true
        )
        val builtWithToday = ScheduleAdapter.buildScheduleItems(
            entries = listOf(eToday, eTomorrow),
            collapsed = emptySet(),
            todayLabel = "Today",
            tomorrowLabel = "Tomorrow",
            nowMillis = now
        )
        assertTrue(builtWithToday.none { it is ScheduleAdapter.ScheduleItem.Notice })
    }

    @Test
    fun testScheduledAlarmSummarySingleSourceAndExclusions() {
        val now = ContestTimeUtils.startTimeMillis("2026-12-24T00:00:00Z")!!
        val contestSoonStart = now + 90 * 60_000L // +1h30m
        val contestLaterStart = now + 4 * 3_600_000L // +4h
        val expiredStart = now - 30 * 60_000L

        val snapshot = AlarmSnapshot(
            alarms = listOf(
                // Valid future contest: 60m (+30m), 15m (+75m), 5m (+85m), 0m (+90m) -> 4 future alerts
                PersistedContestAlarm(10L, "LeetCode Weekly", "LeetCode", "https://leetcode.com/10", contestSoonStart, listOf(60, 15, 5, 0)),
                // Valid later contest with 1 expired offset (300m ago) and 2 future (60m, 15m) -> 2 future alerts
                PersistedContestAlarm(20L, "CodeChef Starters", "CodeChef", "https://codechef.com/20", contestLaterStart, listOf(300, 60, 15)),
                // Confirmed failed contest -> excluded
                PersistedContestAlarm(30L, "Failed Round", "Codeforces", "https://codeforces.com/30", contestSoonStart, listOf(60, 15, 5, 0)),
                // Test alert (negative ID) -> excluded
                PersistedContestAlarm(NotificationScheduler.TEST_ALARM_CONTEST_ID, "Test Alarm", "Contestory", "", contestSoonStart, listOf(0)),
                // Expired contest -> excluded
                PersistedContestAlarm(40L, "Old Round", "AtCoder", "https://atcoder.jp/40", expiredStart, listOf(15, 5, 0))
            ),
            failedContestIds = setOf(30L)
        )

        val summary = ScheduledAlarmSummary.compute(
            snapshot = snapshot,
            nowMillis = now,
            masterNotificationsEnabled = true,
            notificationsPermissionGranted = true,
            exactAlarmsGranted = true
        )!!
        assertEquals(6, summary.scheduledAlertCount)
        assertNotNull(summary.earliestAlert)
        assertEquals(10L, summary.earliestAlert!!.contestId)
        assertEquals("LeetCode Weekly", summary.earliestAlert!!.title)
        assertEquals(60, summary.earliestAlert!!.offsetMinutes)
        assertEquals(contestSoonStart - 60 * 60_000L, summary.earliestAlert!!.triggerMillis)

        // Start-only alert (offset = 0) included cleanly
        val startOnlySnapshot = AlarmSnapshot(
            alarms = listOf(
                PersistedContestAlarm(50L, "Starting Soon", "Codeforces", "https://codeforces.com/50", now + 3 * 60_000L, listOf(60, 15, 5, 0))
            )
        )
        val startOnly = ScheduledAlarmSummary.compute(
            snapshot = startOnlySnapshot,
            nowMillis = now,
            masterNotificationsEnabled = true,
            notificationsPermissionGranted = true,
            exactAlarmsGranted = true
        )!!
        assertEquals(1, startOnly.scheduledAlertCount)
        assertEquals(0, startOnly.earliestAlert!!.offsetMinutes)

        // Master off -> 0 alerts, null earliest
        val masterOff = ScheduledAlarmSummary.compute(snapshot, now, false, true, true)!!
        assertEquals(0, masterOff.scheduledAlertCount)
        assertNull(masterOff.earliestAlert)

        // Missing permission -> 0 alerts, null earliest
        val noPerm = ScheduledAlarmSummary.compute(snapshot, now, true, false, true)!!
        assertEquals(0, noPerm.scheduledAlertCount)
        assertNull(noPerm.earliestAlert)

        // Unknown / unreadable snapshot -> null (distinct from 0)
        assertNull(ScheduledAlarmSummary.compute(null, now, true, true, true))
    }

    @Test
    fun testHomeEmptyKindScopeResolution() {
        assertEquals(
            HomeEmptyKind.NO_PLATFORMS_SELECTED,
            HomeEmptyKind.resolve(hasSelectedPlatforms = false, hasSinglePlatformFilter = false, hasEndedEligibleToday = false)
        )
        assertEquals(
            HomeEmptyKind.ALL_SELECTED_NONE_TODAY,
            HomeEmptyKind.resolve(hasSelectedPlatforms = true, hasSinglePlatformFilter = false, hasEndedEligibleToday = false)
        )
        assertEquals(
            HomeEmptyKind.ALL_SELECTED_ENDED_TODAY,
            HomeEmptyKind.resolve(hasSelectedPlatforms = true, hasSinglePlatformFilter = false, hasEndedEligibleToday = true)
        )
        assertEquals(
            HomeEmptyKind.SINGLE_PLATFORM_NONE_TODAY,
            HomeEmptyKind.resolve(hasSelectedPlatforms = true, hasSinglePlatformFilter = true, hasEndedEligibleToday = false)
        )
        assertEquals(
            HomeEmptyKind.SINGLE_PLATFORM_ENDED_TODAY,
            HomeEmptyKind.resolve(hasSelectedPlatforms = true, hasSinglePlatformFilter = true, hasEndedEligibleToday = true)
        )
    }

    @Test
    fun testDstTransitionAndMidnightRolloverFormatting() {
        val nyc = java.util.TimeZone.getTimeZone("America/New_York")
        val locale = java.util.Locale.US

        // US Spring Forward: 2026-03-08 07:00 UTC == 02:00 EST jumps to 03:00 EDT
        val springStart = ContestTimeUtils.startTimeMillis("2026-03-08T07:30:00Z")!! // 3:30 AM EDT
        val springReminder1h = springStart - 60 * 60_000L // 06:30 UTC == 1:30 AM EST
        assertEquals(3_600_000L, springStart - springReminder1h)
        assertEquals("3:30 AM", ContestTimeUtils.formatClockTime(springStart, false, locale, nyc))
        assertEquals("1:30 AM", ContestTimeUtils.formatClockTime(springReminder1h, false, locale, nyc))
        assertEquals("03:30", ContestTimeUtils.formatClockTime(springStart, true, locale, nyc))
        assertEquals("01:30", ContestTimeUtils.formatClockTime(springReminder1h, true, locale, nyc))

        // US Fall Back: 2026-11-01 05:30 UTC == 1:30 AM EDT; +60m is 06:30 UTC == 1:30 AM EST
        val fallStart = ContestTimeUtils.startTimeMillis("2026-11-01T06:30:00Z")!!
        val fallReminder1h = fallStart - 60 * 60_000L
        assertEquals(3_600_000L, fallStart - fallReminder1h)
        assertEquals("1:30 AM", ContestTimeUtils.formatClockTime(fallStart, false, locale, nyc))
        assertEquals("1:30 AM", ContestTimeUtils.formatClockTime(fallReminder1h, false, locale, nyc))

        // Midnight rollover flips relative day label dynamically without changing instant
        val beforeMidnight = ContestTimeUtils.startTimeMillis("2026-12-24T23:59:59Z")!!
        val afterMidnight = ContestTimeUtils.startTimeMillis("2026-12-25T00:00:01Z")!!
        val target = ContestTimeUtils.startTimeMillis("2026-12-25T10:00:00Z")!!
        val utc = java.util.TimeZone.getTimeZone("UTC")
        assertEquals("Tomorrow", ContestTimeUtils.formatRelativeDayLabel(target, "Today", "Tomorrow", beforeMidnight, utc, locale))
        assertEquals("Today", ContestTimeUtils.formatRelativeDayLabel(target, "Today", "Tomorrow", afterMidnight, utc, locale))
    }

    @Test
    fun testEffectiveReminderStatePermissionDistinction() {
        val now = 1_700_000_000_000L
        val start = now + 2 * 3_600_000L
        val offsets = listOf(60, 15, 5, 0)

        val onlyNotifMissing = EffectiveReminderState.resolve(
            contestStartMillis = start,
            nowMillis = now,
            masterNotificationsEnabled = true,
            platformEnabled = true,
            userReminderEnabled = true,
            notificationsPermissionGranted = false,
            exactAlarmsGranted = true,
            persistedOffsetsMinutes = offsets
        )
        assertEquals(
            EffectiveReminderState.PermissionRequired(missingNotifications = true, missingExactAlarms = false),
            onlyNotifMissing
        )

        val onlyExactMissing = EffectiveReminderState.resolve(
            contestStartMillis = start,
            nowMillis = now,
            masterNotificationsEnabled = true,
            platformEnabled = true,
            userReminderEnabled = true,
            notificationsPermissionGranted = true,
            exactAlarmsGranted = false,
            persistedOffsetsMinutes = offsets
        )
        assertEquals(
            EffectiveReminderState.PermissionRequired(missingNotifications = false, missingExactAlarms = true),
            onlyExactMissing
        )
    }

    @Test
    fun testWeekMonthYearHeadingAcrossBoundaries() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val locale = java.util.Locale.US

        // Same month & year
        val dec24 = ContestTimeUtils.startTimeMillis("2026-12-24T00:00:00Z")!!
        val dec30 = ContestTimeUtils.startTimeMillis("2026-12-30T00:00:00Z")!!
        assertEquals("December 2026", ContestTimeUtils.formatWeekMonthYear(dec24, dec30, locale, utc))

        // Cross-month within same year
        val nov28 = ContestTimeUtils.startTimeMillis("2026-11-28T00:00:00Z")!!
        val dec04 = ContestTimeUtils.startTimeMillis("2026-12-04T00:00:00Z")!!
        assertEquals("Nov \u2013 Dec 2026", ContestTimeUtils.formatWeekMonthYear(nov28, dec04, locale, utc))

        // Cross-year span
        val dec28 = ContestTimeUtils.startTimeMillis("2026-12-28T00:00:00Z")!!
        val jan03 = ContestTimeUtils.startTimeMillis("2027-01-03T00:00:00Z")!!
        assertEquals("Dec 2026 \u2013 Jan 2027", ContestTimeUtils.formatWeekMonthYear(dec28, jan03, locale, utc))
    }

    private class FakeSharedPreferences : SharedPreferences {
        val map = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(key: String?, defValue: String?): String? = map[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (map[key] as? Set<*>)?.filterIsInstance<String>()?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = map[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = map[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = map[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun edit(): SharedPreferences.Editor = Editor(this)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        class Editor(private val prefs: FakeSharedPreferences) : SharedPreferences.Editor {
            private val temp = mutableMapOf<String, Any?>()
            private val removed = mutableSetOf<String>()
            private var clear = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor { if (key != null) temp[key] = value; return this }
            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor { if (key != null) temp[key] = values; return this }
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor { if (key != null) temp[key] = value; return this }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor { if (key != null) temp[key] = value; return this }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor { if (key != null) temp[key] = value; return this }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor { if (key != null) temp[key] = value; return this }
            override fun remove(key: String?): SharedPreferences.Editor { if (key != null) removed.add(key); return this }
            override fun clear(): SharedPreferences.Editor { clear = true; return this }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clear) prefs.map.clear()
                removed.forEach { prefs.map.remove(it) }
                prefs.map.putAll(temp)
            }
        }
    }
}
