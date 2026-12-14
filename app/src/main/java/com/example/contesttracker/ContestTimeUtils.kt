package com.example.contesttracker

import java.text.SimpleDateFormat
import java.text.ParsePosition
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

    private val threadLocalParsers = ThreadLocal.withInitial {
        utcPatterns.map { pattern ->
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

    fun formatLocalDateTime(value: String): String {
        val millis = startTimeMillis(value) ?: return value
        return SimpleDateFormat("EEE, dd MMM yyyy, HH:mm", Locale.getDefault())
            .format(Date(millis))
    }

    fun formatClockTime(millis: Long): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))

    fun formatDateAndClock(millis: Long): String =
        SimpleDateFormat("EEE, MMM d, HH:mm", Locale.getDefault()).format(Date(millis))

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

    fun formatCountdown(targetMillis: Long): String {
        val remaining = (targetMillis - System.currentTimeMillis()).coerceAtLeast(0L)
        val days = TimeUnit.MILLISECONDS.toDays(remaining)
        val hours = TimeUnit.MILLISECONDS.toHours(remaining) % 24
        val minutes = TimeUnit.MILLISECONDS.toMinutes(remaining) % 60
        val seconds = TimeUnit.MILLISECONDS.toSeconds(remaining) % 60
        return "%02dd %02dh %02dm %02ds".format(days, hours, minutes, seconds)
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
