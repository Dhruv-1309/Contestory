package com.example.contesttracker

import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import java.util.concurrent.TimeUnit

/**
 * Grouped feed adapter for the **Contests** screen.
 * Displays understated inline headers (`Live Now`, `Today`, `Tomorrow`, `Upcoming`),
 * shared 3-row contest cards (`res/layout/item_contest.xml`), and an optional
 * "View full schedule" footer link.
 */
class ContestAdapter(
    private val onOpenContest: (String) -> Unit,
    private val onContestClick: ((ContestModel) -> Unit)? = null,
    private val onReminderClick: ((ContestModel, EffectiveReminderState) -> Unit)? = null,
    private val onViewFullSchedule: (() -> Unit)? = null
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    sealed class FeedItem {
        data class Header(
            val key: String,
            val title: String,
            val isLive: Boolean = false,
            val count: Int = 0
        ) : FeedItem()

        data class Contest(
            val contest: ContestModel,
            val effectiveState: EffectiveReminderState = EffectiveReminderState.StatusUnavailable(),
            val isNextContest: Boolean = false
        ) : FeedItem()

        data object FooterLink : FeedItem()
    }

    private val items = mutableListOf<FeedItem>()
    private val lastRenderedPill = mutableMapOf<Long, String>()

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long = when (val item = items[position]) {
        is FeedItem.Header -> item.key.hashCode().toLong() or HEADER_ID_BIT
        is FeedItem.Contest -> item.contest.id
        is FeedItem.FooterLink -> FOOTER_ID
    }
    private val countdownHandler = Handler(Looper.getMainLooper())
    private var isCountdownActive = false

    private val countdownRunnable = object : Runnable {
        override fun run() {
            if (!isCountdownActive) return
            val now = System.currentTimeMillis()
            var needsFastTick = false

            items.forEachIndexed { index, item ->
                if (item is FeedItem.Contest) {
                    val contest = item.contest
                    val diffToStart = contest.startMillis - now
                    val isLive = now in contest.startMillis..contest.endMillis
                    if (!isLive && diffToStart in 0..FAST_TICK_WINDOW_MS) {
                        needsFastTick = true
                    }
                    val nextLabel = when {
                        isLive -> "LIVE:${(contest.endMillis - now) / 60_000L}"
                        now < contest.startMillis -> ContestCardBinder.formatStartsIn(diffToStart)
                        else -> "ENDED"
                    }
                    if (lastRenderedPill[contest.id] != nextLabel) {
                        lastRenderedPill[contest.id] = nextLabel
                        notifyItemChanged(index, COUNTDOWN_PAYLOAD)
                    }
                }
            }

            if (items.any { it is FeedItem.Contest }) {
                val delay = if (needsFastTick) FAST_INTERVAL_MS else SLOW_INTERVAL_MS
                countdownHandler.postDelayed(this, delay)
            } else {
                isCountdownActive = false
            }
        }
    }

    fun submitFeed(newItems: List<FeedItem>, precomputedDiff: DiffUtil.DiffResult? = null) {
        val diff = precomputedDiff ?: calculateFeedDiff(items, newItems)
        items.clear()
        items.addAll(newItems)
        // Prune removed contest IDs and seed labels so the next tick only updates changed cards
        val now = System.currentTimeMillis()
        val liveIds = HashSet<Long>(newItems.size)
        for (item in newItems) {
            if (item is FeedItem.Contest) {
                val c = item.contest
                liveIds.add(c.id)
                lastRenderedPill[c.id] = pillLabelFor(c, now)
            }
        }
        lastRenderedPill.keys.retainAll(liveIds)
        diff.dispatchUpdatesTo(this)

        if (isCountdownActive && liveIds.isEmpty()) {
            stopCountdown()
        }
    }

    fun getCurrentItems(): List<FeedItem> = items.toList()

    private fun pillLabelFor(contest: ContestModel, now: Long): String = when {
        now in contest.startMillis..contest.endMillis -> "LIVE:${(contest.endMillis - now) / 60_000L}"
        now < contest.startMillis -> ContestCardBinder.formatStartsIn(contest.startMillis - now)
        else -> "ENDED"
    }

    fun startCountdown() {
        if (!isCountdownActive && items.any { it is FeedItem.Contest }) {
            isCountdownActive = true
            countdownHandler.removeCallbacks(countdownRunnable)
            val now = System.currentTimeMillis()
            val needsFastTick = items.any {
                it is FeedItem.Contest && (it.contest.startMillis - now) in 0..FAST_TICK_WINDOW_MS
            }
            countdownHandler.postDelayed(
                countdownRunnable,
                if (needsFastTick) FAST_INTERVAL_MS else SLOW_INTERVAL_MS
            )
        }
    }

    fun stopCountdown() {
        isCountdownActive = false
        countdownHandler.removeCallbacks(countdownRunnable)
    }

    override fun getItemViewType(position: Int): Int = when (items[position]) {
        is FeedItem.Header -> VIEW_TYPE_HEADER
        is FeedItem.Contest -> VIEW_TYPE_CONTEST
        is FeedItem.FooterLink -> VIEW_TYPE_FOOTER
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_HEADER -> HeaderViewHolder(
                inflater.inflate(R.layout.item_schedule_group, parent, false)
            )
            VIEW_TYPE_FOOTER -> FooterViewHolder(
                inflater.inflate(R.layout.item_feed_footer_link, parent, false)
            )
            else -> ContestViewHolder(
                inflater.inflate(R.layout.item_contest, parent, false)
            )
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = items[position]) {
            is FeedItem.Header -> (holder as HeaderViewHolder).bind(item)
            is FeedItem.Contest -> (holder as ContestViewHolder).bind(item)
            is FeedItem.FooterLink -> (holder as FooterViewHolder).bind()
        }
    }

    override fun onBindViewHolder(
        holder: RecyclerView.ViewHolder,
        position: Int,
        payloads: MutableList<Any>
    ) {
        val item = items.getOrNull(position)
        if (holder is ContestViewHolder &&
            item is FeedItem.Contest &&
            payloads.contains(COUNTDOWN_PAYLOAD)
        ) {
            holder.updateCountdown(item.contest)
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    override fun getItemCount(): Int = items.size

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        stopCountdown()
        super.onDetachedFromRecyclerView(recyclerView)
    }

    inner class HeaderViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val liveDot: View = view.findViewById(R.id.groupLiveDot)
        private val title: TextView = view.findViewById(R.id.groupTitle)
        private val count: TextView = view.findViewById(R.id.groupCount)

        fun bind(header: FeedItem.Header) {
            liveDot.isVisible = header.isLive
            title.text = header.title
            count.isVisible = header.count > 0
            if (header.count > 0) {
                count.text = header.count.toString()
            }
            itemView.isClickable = false
            itemView.isFocusable = false
        }
    }

    inner class ContestViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val card = ContestCardBinder.Holder(view)

        fun bind(item: FeedItem.Contest) {
            ContestCardBinder.bind(
                holder = card,
                contest = item.contest,
                showReminderToggle = true,
                effectiveState = item.effectiveState,
                isNextContest = item.isNextContest,
                onCardClick = onContestClick,
                onOpenExternal = onOpenContest,
                onReminderClick = onReminderClick
            )
        }

        fun updateCountdown(contest: ContestModel) {
            ContestCardBinder.updateTimingRow(card, contest)
        }
    }

    inner class FooterViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val button: MaterialButton = view.findViewById(R.id.btnViewFullSchedule)

        fun bind() {
            button.setOnClickListener { onViewFullSchedule?.invoke() }
        }
    }

    companion object {
        private const val VIEW_TYPE_HEADER = 0
        private const val VIEW_TYPE_CONTEST = 1
        private const val VIEW_TYPE_FOOTER = 2
        private const val COUNTDOWN_PAYLOAD = "countdown"
        private const val HEADER_ID_BIT = 1L shl 62
        private const val FOOTER_ID = Long.MIN_VALUE + 1L
        private const val FAST_INTERVAL_MS = 1_000L
        private const val SLOW_INTERVAL_MS = 60_000L
        private const val FAST_TICK_WINDOW_MS = 60 * 60_000L // 1 hour

        fun calculateFeedDiff(
            oldList: List<FeedItem>,
            newList: List<FeedItem>
        ): DiffUtil.DiffResult = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = oldList.size
            override fun getNewListSize() = newList.size
            override fun areItemsTheSame(oldPos: Int, newPos: Int): Boolean {
                val old = oldList[oldPos]
                val new = newList[newPos]
                return when {
                    old is FeedItem.Header && new is FeedItem.Header -> old.key == new.key
                    old is FeedItem.Contest && new is FeedItem.Contest -> old.contest.id == new.contest.id
                    old is FeedItem.FooterLink && new is FeedItem.FooterLink -> true
                    else -> false
                }
            }
            override fun areContentsTheSame(oldPos: Int, newPos: Int): Boolean =
                oldList[oldPos] == newList[newPos]
        })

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
    }
}
