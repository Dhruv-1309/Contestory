package com.example.contesttracker

import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.TimeUnit

class ContestAdapter(
    private val onOpenContest: (String) -> Unit,
    private val onReminderToggle: ((ContestModel, Boolean) -> Unit)? = null,
    private val compact: Boolean = false
) : ListAdapter<ContestModel, RecyclerView.ViewHolder>(ContestDiffCallback()) {

    private val countdownHandler = Handler(Looper.getMainLooper())
    private var isCountdownActive = false

    private val countdownRunnable = object : Runnable {
        override fun run() {
            if (isCountdownActive && currentList.isNotEmpty()) {
                notifyItemRangeChanged(0, currentList.size, COUNTDOWN_PAYLOAD)
                countdownHandler.postDelayed(this, 1_000L)
            } else {
                isCountdownActive = false
            }
        }
    }

    fun startCountdown() {
        if (compact) return
        if (!isCountdownActive && currentList.isNotEmpty()) {
            isCountdownActive = true
            countdownHandler.post(countdownRunnable)
        }
    }

    fun stopCountdown() {
        isCountdownActive = false
        countdownHandler.removeCallbacks(countdownRunnable)
    }

    override fun submitList(list: List<ContestModel>?) {
        super.submitList(list) {
            if (isCountdownActive && currentList.isEmpty()) {
                stopCountdown()
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (compact) {
            CompactViewHolder(inflater.inflate(R.layout.item_upcoming_compact, parent, false))
        } else {
            ContestViewHolder(inflater.inflate(R.layout.item_contest, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val contest = getItem(position)
        when (holder) {
            is ContestViewHolder -> holder.bind(contest)
            is CompactViewHolder -> holder.bind(contest)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (holder is ContestViewHolder && payloads.contains(COUNTDOWN_PAYLOAD)) {
            holder.updateCountdown(getItem(position))
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        stopCountdown()
        super.onDetachedFromRecyclerView(recyclerView)
    }

    private fun bindReminderBell(bellButton: ImageButton, contest: ContestModel) {
        val context = bellButton.context
        val isReminderEnabled = ReminderPreferences.isEnabled(context, contest.id)
        BellButtonUi.applyState(bellButton, isReminderEnabled)
        bellButton.setOnClickListener {
            val newEnabled = !ReminderPreferences.isEnabled(context, contest.id)
            ReminderPreferences.setEnabled(context, contest.id, newEnabled)
            BellButtonUi.applyState(bellButton, newEnabled, animateToggle = true)
            onReminderToggle?.invoke(contest, newEnabled)
            if (newEnabled) {
                NotificationReliabilityHelper.promptExactAlarmIfNeeded(context)
            }
        }
    }

    inner class ContestViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val platformBadgeText: TextView = itemView.findViewById(R.id.platformBadgeText)
        private val platformLogo: ImageView = itemView.findViewById(R.id.platformLogo)
        private val liveBadge: View = itemView.findViewById(R.id.liveBadge)
        private val contestBellButton: ImageButton = itemView.findViewById(R.id.contestBellButton)
        private val contestNameText: TextView = itemView.findViewById(R.id.contestNameText)
        private val durationText: TextView = itemView.findViewById(R.id.durationText)
        private val timerIcon: ImageView = itemView.findViewById(R.id.timerIcon)
        private val countdownText: TextView = itemView.findViewById(R.id.countdownText)
        private val timeRangeText: TextView = itemView.findViewById(R.id.timeRangeText)
        private val openButton: MaterialButton = itemView.findViewById(R.id.openContestButton)

        fun bind(contest: ContestModel) {
            val platform = contest.platform ?: return
            val context = itemView.context

            platformBadgeText.text = platform.displayName
            platformLogo.imageTintList = null
            platformLogo.setImageResource(platform.logoResId)

            val textColor = when (platform) {
                Platform.CODEFORCES -> R.color.platform_codeforces_text
                Platform.LEETCODE   -> R.color.platform_leetcode_text
                Platform.ATCODER    -> R.color.platform_atcoder_text
                Platform.CODECHEF   -> R.color.platform_codechef_text
            }
            platformBadgeText.setTextColor(ContextCompat.getColor(context, textColor))

            contestNameText.text = contest.name
            durationText.text = formatHeroDuration(contest.durationSeconds)

            val startMillis = contest.startMillis
            val endMillis = contest.endMillis
            val now = System.currentTimeMillis()

            val isLive = now in startMillis..endMillis
            liveBadge.isVisible = isLive

            if (now < startMillis) {
                contestBellButton.isVisible = true
                bindReminderBell(contestBellButton, contest)
            } else {
                contestBellButton.isVisible = false
                contestBellButton.setOnClickListener(null)
            }

            val targetTime = if (now < startMillis) startMillis else endMillis
            val formattedTime = ContestTimeUtils.formatClockTime(targetTime)
            val timeLabelRes = if (now < startMillis) R.string.starts_at else R.string.ends_at
            timeRangeText.text = context.getString(timeLabelRes, formattedTime)

            updateCountdown(contest)

            if (contest.url != null) {
                openButton.isVisible = true
                openButton.setOnClickListener { onOpenContest(contest.url) }
            } else {
                openButton.isVisible = false
                openButton.setOnClickListener(null)
            }
        }

        fun updateCountdown(contest: ContestModel) {
            val startMillis = contest.startMillis
            val endMillis = contest.endMillis
            val now = System.currentTimeMillis()

            // Live contests count down to contest end time; upcoming contests count down to start time!
            val diff = when {
                now < startMillis -> (startMillis - now).coerceAtLeast(0)
                now in startMillis..endMillis -> (endMillis - now).coerceAtLeast(0)
                else -> 0L
            }

            countdownText.text = formatHeroCountdown(diff)
            val s = TimeUnit.MILLISECONDS.toSeconds(diff) % 60
            timerIcon.rotation = s * 6f
        }
    }

    inner class CompactViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val logo: ImageView = itemView.findViewById(R.id.platformLogo)
        private val name: TextView = itemView.findViewById(R.id.contestName)
        private val platformMeta: TextView = itemView.findViewById(R.id.platformName)
        private val timeText: TextView = itemView.findViewById(R.id.contestTime)
        private val bellButton: ImageButton = itemView.findViewById(R.id.bellButton)

        fun bind(contest: ContestModel) {
            val platform = contest.platform ?: return

            logo.imageTintList = null
            logo.setImageResource(platform.logoResId)
            name.text = contest.name
            platformMeta.text = "${platform.displayName}, ${ContestTimeUtils.formatDuration(contest.durationSeconds)}"
            timeText.text = formatCompactStartTime(contest.startMillis)

            if (System.currentTimeMillis() < contest.startMillis) {
                bellButton.isVisible = true
                bindReminderBell(bellButton, contest)
            } else {
                bellButton.isVisible = false
                bellButton.setOnClickListener(null)
            }

            if (contest.url != null) {
                itemView.setOnClickListener { onOpenContest(contest.url) }
            } else {
                itemView.setOnClickListener(null)
            }
        }
    }

    companion object {
        private const val COUNTDOWN_PAYLOAD = "countdown"
        private val COMPACT_DAY_KEY_FMT = SimpleDateFormat("yyyyMMdd", Locale.US)
        private val COMPACT_DATE_FMT = SimpleDateFormat("MMM d", Locale.getDefault())

        fun formatHeroCountdown(diffMillis: Long): String {
            val clamped = diffMillis.coerceAtLeast(0L)
            val days = TimeUnit.MILLISECONDS.toDays(clamped)
            val hours = TimeUnit.MILLISECONDS.toHours(clamped) % 24
            val minutes = TimeUnit.MILLISECONDS.toMinutes(clamped) % 60
            val seconds = TimeUnit.MILLISECONDS.toSeconds(clamped) % 60
            return if (days > 0) {
                "${days}d %02dh %02dm left".format(hours, minutes)
            } else {
                "%02dh %02dm %02ds left".format(hours, minutes, seconds)
            }
        }

        fun formatHeroDuration(durationSeconds: Long): String {
            val totalSeconds = durationSeconds.coerceAtLeast(0L)
            val days = TimeUnit.SECONDS.toDays(totalSeconds)
            val hours = TimeUnit.SECONDS.toHours(totalSeconds) % 24
            val minutes = TimeUnit.SECONDS.toMinutes(totalSeconds) % 60
            val parts = buildList {
                if (days > 0) add("${days}d")
                if (hours > 0) add("${hours}h")
                if (minutes > 0 || (days == 0L && hours == 0L)) add("${minutes}m")
            }
            return "${parts.joinToString(" ")} duration"
        }

        private fun formatCompactStartTime(startMillis: Long): String {
            val startDate = Date(startMillis)
            val startKey = COMPACT_DAY_KEY_FMT.format(startDate)
            val todayKey = COMPACT_DAY_KEY_FMT.format(Date())
            val tomorrowCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
            val tomorrowKey = COMPACT_DAY_KEY_FMT.format(tomorrowCal.time)
            val timeStr = ContestTimeUtils.formatClockTime(startMillis)
            return when (startKey) {
                todayKey -> "Today, $timeStr"
                tomorrowKey -> "Tomorrow, $timeStr"
                else -> "${COMPACT_DATE_FMT.format(startDate)}, $timeStr"
            }
        }
    }
}

class ContestDiffCallback : DiffUtil.ItemCallback<ContestModel>() {
    override fun areItemsTheSame(oldItem: ContestModel, newItem: ContestModel): Boolean {
        return oldItem.id == newItem.id
    }

    override fun areContentsTheSame(oldItem: ContestModel, newItem: ContestModel): Boolean {
        return oldItem == newItem
    }
}
