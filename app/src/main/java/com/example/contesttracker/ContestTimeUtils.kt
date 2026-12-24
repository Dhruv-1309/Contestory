package com.example.contesttracker

import android.content.Context
import android.text.format.DateFormat
import java.text.SimpleDateFormat
import java.text.ParsePosition
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

object ContestTimeUtils {
    private val utcPatterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss"
    )

    private val threadLocalParsers = object : ThreadLocal<List<SimpleDateFormat>>() {
        override fun initialValue(): List<SimpleDateFormat> = utcPatterns.map { pattern ->
            SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("UTC")
            }
        }
    }

    fun startTimeMillis(value: String): Long? {
        val parsers = threadLocalParsers.get() ?: return null
        for (parser in parsers) {
            val position = ParsePosition(0)
            val date = parser.parse(value, position)
            if (position.index == value.length && date != null) {
                return date.time
            }
        }
        return null
    }

    private data class FormatCacheKey(
        val pattern: String,
        val locale: Locale,
        val timeZoneId: String
    )

    private val threadLocalFormats = object : ThreadLocal<HashMap<FormatCacheKey, SimpleDateFormat>>() {
        override fun initialValue(): HashMap<FormatCacheKey, SimpleDateFormat> = HashMap()
    }

    private fun formatter(
        pattern: String,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): SimpleDateFormat {
        val key = FormatCacheKey(pattern, locale, timeZone.id)
        val cache = threadLocalFormats.get()!!
        val existing = cache[key]
        if (existing != null && existing.timeZone.id == timeZone.id) {
            return existing
        }
        return SimpleDateFormat(pattern, locale).apply {
            this.timeZone = timeZone
        }.also { cache[key] = it }
    }

    private fun is24Hour(context: Context): Boolean = DateFormat.is24HourFormat(context)

    fun clockPattern(is24Hour: Boolean): String = if (is24Hour) "HH:mm" else "h:mm a"

    fun formatLocalDateTime(
        value: String,
        is24Hour: Boolean = true,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val millis = startTimeMillis(value) ?: return value
        val pattern = if (is24Hour) "EEE, dd MMM yyyy, HH:mm" else "EEE, dd MMM yyyy, h:mm a"
        return formatter(pattern, locale, timeZone).format(Date(millis))
    }

    fun formatLocalDateTime(context: Context, value: String): String =
        formatLocalDateTime(value, is24Hour(context))

    fun formatClockTime(
        millis: Long,
        is24Hour: Boolean = true,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String = formatter(clockPattern(is24Hour), locale, timeZone).format(Date(millis))

    fun formatDateAndClock(
        millis: Long,
        is24Hour: Boolean = true,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val pattern = if (is24Hour) "EEE, MMM d, HH:mm" else "EEE, MMM d, h:mm a"
        return formatter(pattern, locale, timeZone).format(Date(millis))
    }

    fun formatDateAndClock(context: Context, millis: Long): String =
        formatDateAndClock(millis, is24Hour(context))

    fun formatDayKey(
        millis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String = formatter("yyyyMMdd", Locale.US, timeZone).format(Date(millis))

    fun formatScheduleDateKey(
        millis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String = formatter("yyyy-MM-dd", Locale.US, timeZone).format(Date(millis))

    fun parseScheduleDateKey(
        dateKey: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Date? = try {
        formatter("yyyy-MM-dd", Locale.US, timeZone).parse(dateKey)
    } catch (_: Exception) {
        null
    }

    fun formatDisplayDate(
        date: Date,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String = formatter("EEE, MMM d", locale, timeZone).format(date)

    fun formatDisplayDate(
        millis: Long,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String = formatDisplayDate(Date(millis), locale, timeZone)

    fun formatMonthDay(
        millis: Long,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String = formatter("MMM d", locale, timeZone).format(Date(millis))

    fun formatMonthYear(
        millis: Long,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String = formatter("MMMM yyyy", locale, timeZone).format(Date(millis))

    /**
     * Coherent week heading when a 7-day window spans months or years.
     * - Same month & year -> `"December 2026"`
     * - Different months, same year -> `"Nov – Dec 2026"`
     * - Different years -> `"Dec 2026 – Jan 2027"`
     */
    fun formatWeekMonthYear(
        startMillis: Long,
        endMillis: Long,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val startCal = Calendar.getInstance(timeZone, locale).apply { timeInMillis = startMillis }
        val endCal = Calendar.getInstance(timeZone, locale).apply { timeInMillis = endMillis }
        val startYear = startCal.get(Calendar.YEAR)
        val endYear = endCal.get(Calendar.YEAR)
        val startMonth = startCal.get(Calendar.MONTH)
        val endMonth = endCal.get(Calendar.MONTH)
        return when {
            startYear == endYear && startMonth == endMonth -> formatMonthYear(startMillis, locale, timeZone)
            startYear == endYear -> {
                val m1 = formatter("MMM", locale, timeZone).format(Date(startMillis))
                val m2 = formatter("MMM", locale, timeZone).format(Date(endMillis))
                "$m1 \u2013 $m2 $endYear"
            }
            else -> {
                val s = formatter("MMM yyyy", locale, timeZone).format(Date(startMillis))
                val e = formatter("MMM yyyy", locale, timeZone).format(Date(endMillis))
                "$s \u2013 $e"
            }
        }
    }

    fun formatWeekdayShort(
        millis: Long,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String = formatter("EEE", locale, timeZone).format(Date(millis))

    fun formatAlarmDateTime(
        millis: Long,
        is24Hour: Boolean = true,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val pattern = if (is24Hour) "EEE, MMM d, HH:mm:ss" else "EEE, MMM d, h:mm:ss a"
        return formatter(pattern, locale, timeZone).format(Date(millis))
    }

    fun formatAlarmDateTime(context: Context, millis: Long): String =
        formatAlarmDateTime(millis, is24Hour(context))

    fun formatShortDateClock(
        millis: Long,
        is24Hour: Boolean = true,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val pattern = if (is24Hour) "MMM d, HH:mm" else "MMM d, h:mm a"
        return formatter(pattern, locale, timeZone).format(Date(millis))
    }

    fun formatShortDateClock(context: Context, millis: Long): String =
        formatShortDateClock(millis, is24Hour(context))

    fun formatDuration(seconds: Long): String {
        val days = TimeUnit.SECONDS.toDays(seconds)
        val hours = TimeUnit.SECONDS.toHours(seconds) % 24
        val minutes = TimeUnit.SECONDS.toMinutes(seconds) % 60

        return buildString {
            if (days > 0) append("${days}d ")
            if (hours > 0 || days > 0) append("${hours}h ")
            append("${minutes}m")
        }
    }

    /**
     * Compact duration string for card metadata (e.g. `2h`, `1h 30m`, `3d`).
     */
    fun formatCompactDuration(seconds: Long): String {
        val safe = seconds.coerceAtLeast(0L)
        val days = TimeUnit.SECONDS.toDays(safe)
        val hours = TimeUnit.SECONDS.toHours(safe) % 24
        val minutes = TimeUnit.SECONDS.toMinutes(safe) % 60
        return buildList {
            if (days > 0) add("${days}d")
            if (hours > 0) add("${hours}h")
            if (minutes > 0 || (days == 0L && hours == 0L)) add("${minutes}m")
        }.joinToString(" ")
    }

    /**
     * Concise local start time and duration (e.g. `Sat, 8:00 PM · 2h` or `Sat, 20:00 · 2h`).
     */
    fun formatCardStartMeta(
        startMillis: Long,
        durationSeconds: Long,
        is24Hour: Boolean,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val startPattern = if (is24Hour) "EEE, HH:mm" else "EEE, h:mm a"
        val startStr = formatter(startPattern, locale, timeZone).format(Date(startMillis))
        val durationStr = formatCompactDuration(durationSeconds)
        return "$startStr \u00B7 $durationStr"
    }

    fun formatCardStartMeta(context: Context, startMillis: Long, durationSeconds: Long): String =
        formatCardStartMeta(startMillis, durationSeconds, is24Hour(context))

    fun formatLocalClock(context: Context, millis: Long): String =
        formatClockTime(millis, is24Hour(context))

    /** Formats a local start–end clock range (e.g. `8:00 PM – 10:00 PM`). */
    fun formatClockRange(
        startMillis: Long,
        endMillis: Long,
        is24Hour: Boolean,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val fmt = formatter(clockPattern(is24Hour), locale, timeZone)
        return "${fmt.format(Date(startMillis))} \u2013 ${fmt.format(Date(endMillis))}"
    }

    fun formatClockRange(context: Context, startMillis: Long, endMillis: Long): String =
        formatClockRange(startMillis, endMillis, is24Hour(context))

    /** Formats full local date (e.g. `Sun, Dec 20, 2026`). */
    fun formatFullLocalDate(
        millis: Long,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String = formatter("EEE, MMM d, yyyy", locale, timeZone).format(Date(millis))

    /**
     * Formats a contest date or multi-day date range using the device timezone.
     * Shows years on both ends when crossing a year boundary.
     */
    fun formatContestDateRange(
        startMillis: Long,
        endMillis: Long,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        if (formatDayKey(startMillis, timeZone) == formatDayKey(endMillis, timeZone)) {
            return formatFullLocalDate(startMillis, locale, timeZone)
        }
        val startCal = Calendar.getInstance(timeZone, locale).apply { timeInMillis = startMillis }
        val endCal = Calendar.getInstance(timeZone, locale).apply { timeInMillis = endMillis }
        return if (startCal.get(Calendar.YEAR) != endCal.get(Calendar.YEAR)) {
            "${formatFullLocalDate(startMillis, locale, timeZone)} \u2013 ${formatFullLocalDate(endMillis, locale, timeZone)}"
        } else {
            "${formatDisplayDate(startMillis, locale, timeZone)} \u2013 ${formatFullLocalDate(endMillis, locale, timeZone)}"
        }
    }

    /**
     * Formats the reminder summary date label without duplicating identical dates.
     * - Same local date as contest: returns `Today · Dec 23`, `Tomorrow · Dec 24`, or `Sun, Dec 27`.
     * - Cross-midnight / different local date from contest: labels both explicitly via
     *   `crossDayTemplate` (default `"Reminder: %1$s · Contest: %2$s"`).
     */
    fun formatReminderSummaryDate(
        reminderMillis: Long,
        contestStartMillis: Long,
        todayLabel: String,
        tomorrowLabel: String,
        nowMillis: Long = System.currentTimeMillis(),
        crossDayTemplate: String = "Reminder: %1\$s \u00B7 Contest: %2\$s",
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val reminderDayKey = formatDayKey(reminderMillis, timeZone)
        val contestDayKey = formatDayKey(contestStartMillis, timeZone)
        if (contestStartMillis > 0L && reminderDayKey != contestDayKey) {
            val reminderDate = formatDisplayDate(reminderMillis, locale, timeZone)
            val contestDate = formatDisplayDate(contestStartMillis, locale, timeZone)
            return String.format(locale, crossDayTemplate, reminderDate, contestDate)
        }
        val relLabel = formatRelativeDayLabel(reminderMillis, todayLabel, tomorrowLabel, nowMillis, timeZone, locale)
        return if (relLabel == todayLabel || relLabel == tomorrowLabel) {
            "$relLabel \u00B7 ${formatMonthDay(reminderMillis, locale, timeZone)}"
        } else {
            relLabel
        }
    }

    /**
     * Formats an individual reminder trigger time, adding its local date when it falls
     * on a different calendar date than the contest start (cross-midnight reminders).
     */
    fun formatReminderTriggerTime(
        triggerMillis: Long,
        contestStartMillis: Long?,
        is24Hour: Boolean,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val isCrossDay = contestStartMillis != null &&
            contestStartMillis > 0L &&
            formatDayKey(triggerMillis, timeZone) != formatDayKey(contestStartMillis, timeZone)
        return if (isCrossDay) {
            formatDateAndClock(triggerMillis, is24Hour, locale, timeZone)
        } else {
            formatClockTime(triggerMillis, is24Hour, locale, timeZone)
        }
    }

    fun formatReminderTriggerTime(
        context: Context,
        triggerMillis: Long,
        contestStartMillis: Long?
    ): String = formatReminderTriggerTime(triggerMillis, contestStartMillis, is24Hour(context))

    /**
     * Formats the active device timezone cleanly (e.g. `IST, UTC+5:30` when
     * the device timezone is Asia/Kolkata, or `PST, UTC-8`).
     */
    fun formatTimezoneLabel(millis: Long = System.currentTimeMillis(), tz: TimeZone = TimeZone.getDefault()): String {
        val shortName = tz.getDisplayName(tz.inDaylightTime(Date(millis)), TimeZone.SHORT, Locale.getDefault())
        val offsetMillis = tz.getOffset(millis)
        val sign = if (offsetMillis >= 0) "+" else "-"
        val absMinutes = kotlin.math.abs(offsetMillis) / 60_000
        val hours = absMinutes / 60
        val minutes = absMinutes % 60
        val utcOffset = if (minutes == 0) {
            "UTC$sign$hours"
        } else {
            String.format(Locale.US, "UTC%s%d:%02d", sign, hours, minutes)
        }
        return if (!shortName.isNullOrBlank() && !shortName.startsWith("GMT", ignoreCase = true) && !shortName.startsWith("UTC", ignoreCase = true)) {
            "$shortName, $utcOffset"
        } else {
            utcOffset
        }
    }

    /**
     * Validates an external contest URL, normalizing missing scheme only when
     * it looks like a real host, and rejecting blank or unsupported schemes.
     */
    fun validateContestUrl(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val candidate = when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("http://", ignoreCase = true) -> trimmed
            "://" in trimmed -> return null // reject javascript:, file:, etc.
            '.' in trimmed && !trimmed.contains(' ') -> "https://$trimmed"
            else -> return null
        }
        val withoutScheme = candidate.substringAfter("://")
        val host = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        return if (host.isNotBlank() && '.' in host) candidate else null
    }

    /** Returns a friendly relative day label (`Today`, `Tomorrow`, or `EEE, MMM d`). */
    fun formatRelativeDayLabel(
        targetMillis: Long,
        todayLabel: String,
        tomorrowLabel: String,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
        locale: Locale = Locale.getDefault()
    ): String {
        val todayKey = formatDayKey(nowMillis, timeZone)
        val cal = Calendar.getInstance(timeZone, locale).apply {
            timeInMillis = nowMillis
            add(Calendar.DAY_OF_YEAR, 1)
        }
        val tomorrowKey = formatDayKey(cal.timeInMillis, timeZone)
        return when (formatDayKey(targetMillis, timeZone)) {
            todayKey -> todayLabel
            tomorrowKey -> tomorrowLabel
            else -> formatDisplayDate(targetMillis, locale, timeZone)
        }
    }

    fun formatCountdown(targetMillis: Long): String {
        val remaining = (targetMillis - System.currentTimeMillis()).coerceAtLeast(0L)
        val days = TimeUnit.MILLISECONDS.toDays(remaining)
        val hours = TimeUnit.MILLISECONDS.toHours(remaining) % 24
        val minutes = TimeUnit.MILLISECONDS.toMinutes(remaining) % 60
        val seconds = TimeUnit.MILLISECONDS.toSeconds(remaining) % 60
        return buildString(16) {
            appendTwoDigits(days)
            append("d ")
            appendTwoDigits(hours)
            append("h ")
            appendTwoDigits(minutes)
            append("m ")
            appendTwoDigits(seconds)
            append('s')
        }
    }

    internal fun StringBuilder.appendTwoDigits(value: Long) {
        if (value < 10L) append('0')
        append(value)
    }

    /**
     * Removes duplicate contest entries by canonical contest URL (when present)
     * and by (platform, normalized title, startMillis) tuple.
     */
    fun deduplicateContests(contests: List<ContestModel>): List<ContestModel> {
        if (contests.size <= 1) return contests
        val seenUrls = HashSet<String>(contests.size)
        val seenMeta = HashSet<String>(contests.size)
        val result = ArrayList<ContestModel>(contests.size)
        for (contest in contests) {
            val canonicalUrl = contest.url
                ?.trim()
                ?.lowercase(Locale.US)
                ?.trimEnd('/')
                ?.takeIf { it.isNotEmpty() }
            val normalizedTitle = contest.name.trim().lowercase(Locale.US)
            val metaKey = "${contest.platform?.name ?: contest.resourceId}|$normalizedTitle|${contest.startMillis}"

            val duplicateUrl = canonicalUrl != null && !seenUrls.add(canonicalUrl)
            val duplicateMeta = !seenMeta.add(metaKey)
            if (duplicateUrl || duplicateMeta) continue

            result.add(contest)
        }
        return result
    }
}
