package com.example.contesttracker

import android.util.TypedValue
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import java.util.concurrent.TimeUnit

/**
 * Shared binder for the flat contest card (`res/layout/item_contest.xml`).
 *
 * Hierarchy:
 * - Row 1: Platform logo + name | independent 48×48dp bell (upcoming only)
 * - Row 2: Contest title (16sp medium, max 2 lines)
 * - Row 3: Prominent local start time (20–22sp semibold tnum) + countdown
 *          (Live variant: green dot + `Live now` + end time / remaining)
 * - Row 4: Non-repeating metadata (`Today · 2h`) or `Open contest` for live
 */
object ContestCardBinder {

    private const val STATE_NONE = -1
    private const val STATE_LIVE = 0
    private const val STATE_UPCOMING = 1
    private const val STATE_ENDED = 2

    class Holder(val root: View) {
        val platformLogo: ImageView = root.findViewById(R.id.platformLogo)
        val platformBadgeText: TextView = root.findViewById(R.id.platformBadgeText)
        val contestBellButton: ImageButton = root.findViewById(R.id.contestBellButton)
        val contestNameText: TextView = root.findViewById(R.id.contestNameText)
        val liveDot: View = root.findViewById(R.id.liveDot)
        val primaryTimeText: TextView = root.findViewById(R.id.primaryTimeText)
        val countdownText: TextView = root.findViewById(R.id.countdownText)
        val metaText: TextView = root.findViewById(R.id.metaText)
        val openLiveContestButton: MaterialButton = root.findViewById(R.id.openLiveContestButton)
        var lastState: Int = STATE_NONE
        var lastLogoResId: Int = 0
        var lastIsNext: Boolean = false
    }

    fun bind(
        holder: Holder,
        contest: ContestModel,
        showReminderToggle: Boolean,
        effectiveState: EffectiveReminderState = EffectiveReminderState.StatusUnavailable(),
        isNextContest: Boolean = false,
        onCardClick: ((ContestModel) -> Unit)?,
        onOpenExternal: ((String) -> Unit)?,
        onReminderClick: ((ContestModel, EffectiveReminderState) -> Unit)?
    ) {
        val platform = contest.platform ?: return
        val context = holder.root.context
        val now = System.currentTimeMillis()
        val isLive = now in contest.startMillis..contest.endMillis
        val isUpcoming = now < contest.startMillis

        // Row 1: Platform icon + muted label
        if (holder.lastLogoResId != platform.logoResId) {
            holder.lastLogoResId = platform.logoResId
            holder.platformLogo.imageTintList = null
            holder.platformLogo.setImageResource(platform.logoResId)
        }
        holder.platformBadgeText.text = platform.displayName

        // Row 1 (right): Independent 48×48dp bell showing true effective reminder state (upcoming only)
        if (showReminderToggle && isUpcoming) {
            holder.contestBellButton.isVisible = true
            BellButtonUi.applyEffectiveButtonState(
                button = holder.contestBellButton,
                state = effectiveState,
                contestTitle = contest.name,
                platformName = platform.displayName
            )
            holder.contestBellButton.setOnClickListener {
                onReminderClick?.invoke(contest, effectiveState)
            }
        } else {
            holder.contestBellButton.isVisible = false
            holder.contestBellButton.setOnClickListener(null)
        }

        // Row 2: Contest title (max 2 lines)
        holder.contestNameText.text = contest.name

        // Row 3: Prominent local time + countdown OR Live status + remaining/end
        updateTimingRow(holder, contest, isNextContest, now)

        // Row 4: Non-repeating day + duration metadata; Live gets Open contest button
        val dayLabel = ContestTimeUtils.formatRelativeDayLabel(
            targetMillis = contest.startMillis,
            todayLabel = context.getString(R.string.section_today),
            tomorrowLabel = context.getString(R.string.section_tomorrow),
            nowMillis = now
        )
        val durationLabel = ContestTimeUtils.formatCompactDuration(contest.durationSeconds)
        holder.metaText.text = if (isLive) {
            durationLabel
        } else {
            "$dayLabel \u00B7 $durationLabel"
        }

        val validatedUrl = ContestTimeUtils.validateContestUrl(contest.url)
        if (isLive && validatedUrl != null && onOpenExternal != null) {
            holder.openLiveContestButton.isVisible = true
            holder.openLiveContestButton.text = context.getString(R.string.open_contest)
            holder.openLiveContestButton.setOnClickListener { onOpenExternal(validatedUrl) }
        } else {
            holder.openLiveContestButton.isVisible = false
            holder.openLiveContestButton.setOnClickListener(null)
        }

        // Whole card opens Contest Details sheet (external link routed inside details for upcoming)
        if (onCardClick != null) {
            holder.root.setOnClickListener { onCardClick(contest) }
        } else if (validatedUrl != null && onOpenExternal != null) {
            holder.root.setOnClickListener { onOpenExternal(validatedUrl) }
        } else {
            holder.root.setOnClickListener(null)
        }
    }

    fun updateTimingRow(
        holder: Holder,
        contest: ContestModel,
        isNextContest: Boolean = holder.lastIsNext,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val context = holder.root.context
        val startMillis = contest.startMillis
        val endMillis = contest.endMillis

        val onSurface = MaterialColors.getColor(
            holder.primaryTimeText,
            com.google.android.material.R.attr.colorOnSurface
        )
        val onSurfaceVariant = MaterialColors.getColor(
            holder.countdownText,
            com.google.android.material.R.attr.colorOnSurfaceVariant
        )
        val primary = MaterialColors.getColor(
            holder.countdownText,
            com.google.android.material.R.attr.colorPrimary
        )

        when {
            nowMillis in startMillis..endMillis -> {
                val liveGreen = ContextCompat.getColor(context, R.color.live_green)
                if (holder.lastState != STATE_LIVE) {
                    holder.lastState = STATE_LIVE
                    holder.liveDot.isVisible = true
                    holder.primaryTimeText.setTextColor(liveGreen)
                    holder.primaryTimeText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    holder.countdownText.setTextColor(onSurfaceVariant)
                }
                val liveText = context.getString(R.string.live_now_label)
                if (holder.primaryTimeText.text != liveText) {
                    holder.primaryTimeText.text = liveText
                }
                val remainingMillis = endMillis - nowMillis
                val endClock = ContestTimeUtils.formatLocalClock(context, endMillis)
                val endText = if (remainingMillis > 24 * 60 * 60_000L) {
                    context.getString(R.string.live_ends_at_format, ContestTimeUtils.formatDateAndClock(context, endMillis))
                } else {
                    val left = formatRemaining(remainingMillis)
                    "${context.getString(R.string.live_ends_at_format, endClock)} \u00B7 $left"
                }
                if (holder.countdownText.text != endText) {
                    holder.countdownText.text = endText
                }
            }
            nowMillis < startMillis -> {
                if (holder.lastState != STATE_UPCOMING || holder.lastIsNext != isNextContest) {
                    holder.lastState = STATE_UPCOMING
                    holder.lastIsNext = isNextContest
                    holder.liveDot.isVisible = false
                    holder.primaryTimeText.setTextColor(onSurface)
                    holder.primaryTimeText.setTextSize(
                        TypedValue.COMPLEX_UNIT_SP,
                        if (isNextContest) 22f else 20f
                    )
                    holder.countdownText.setTextColor(if (isNextContest) primary else onSurfaceVariant)
                }
                val clockText = ContestTimeUtils.formatLocalClock(context, startMillis)
                if (holder.primaryTimeText.text != clockText) {
                    holder.primaryTimeText.text = clockText
                }
                val nextText = formatStartsIn(startMillis - nowMillis)
                if (holder.countdownText.text != nextText) {
                    holder.countdownText.text = nextText
                }
            }
            else -> {
                if (holder.lastState != STATE_ENDED) {
                    holder.lastState = STATE_ENDED
                    holder.liveDot.isVisible = false
                    holder.primaryTimeText.setTextColor(onSurfaceVariant)
                    holder.primaryTimeText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                    holder.countdownText.setTextColor(onSurfaceVariant)
                }
                val clockText = ContestTimeUtils.formatLocalClock(context, startMillis)
                if (holder.primaryTimeText.text != clockText) {
                    holder.primaryTimeText.text = clockText
                }
                val endedText = context.getString(R.string.status_ended)
                if (holder.countdownText.text != endedText) {
                    holder.countdownText.text = endedText
                }
            }
        }
    }

    fun formatStartsIn(diffMillis: Long): String {
        val clamped = diffMillis.coerceAtLeast(0L)
        val days = TimeUnit.MILLISECONDS.toDays(clamped)
        val hours = TimeUnit.MILLISECONDS.toHours(clamped) % 24
        val minutes = TimeUnit.MILLISECONDS.toMinutes(clamped) % 60
        val seconds = TimeUnit.MILLISECONDS.toSeconds(clamped) % 60

        return buildString(12) {
            append("in ")
            when {
                days > 0 && hours > 0 -> append(days).append("d ").append(hours).append('h')
                days > 0 -> append(days).append('d')
                hours > 0 && minutes > 0 -> {
                    append(hours).append("h ")
                    if (minutes < 10L) append('0')
                    append(minutes).append('m')
                }
                hours > 0 -> append(hours).append('h')
                minutes > 0 -> append(minutes).append('m')
                else -> append(seconds).append('s')
            }
        }
    }

    fun formatRemaining(diffMillis: Long): String {
        val clamped = diffMillis.coerceAtLeast(0L)
        val days = TimeUnit.MILLISECONDS.toDays(clamped)
        val hours = TimeUnit.MILLISECONDS.toHours(clamped) % 24
        val minutes = TimeUnit.MILLISECONDS.toMinutes(clamped) % 60
        return when {
            days > 0 && hours > 0 -> "${days}d ${hours}h left"
            days > 0 -> "${days}d left"
            hours > 0 && minutes > 0 -> "${hours}h ${minutes}m left"
            hours > 0 -> "${hours}h left"
            minutes > 0 -> "${minutes}m left"
            else -> "<1m left"
        }
    }
}
