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
