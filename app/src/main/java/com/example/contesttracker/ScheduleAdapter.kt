package com.example.contesttracker

import android.graphics.Canvas
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import java.util.Calendar

/**
 * Chronological agenda adapter for the **Schedule** screen.
 *
 * - Starts at Today with zero past dates or ended contests from earlier days.
 * - Keeps currently live contests (including multi-day challenges) under a compact
 *   `Live now` section above `Today` with no past start-date header.
 * - Supports optional single-day filtering from the forward-only week selector.
 * - Displays effective reminder state and an independent 48×48dp bell toggle for upcoming items.
 */
class ScheduleAdapter(
    private val showReminderToggle: Boolean = true,
    private val onContestClick: ((ContestModel) -> Unit)? = null,
    private val onOpenContest: ((String) -> Unit)? = null,
    private val onReminderClick: ((ContestModel, EffectiveReminderState) -> Unit)? = null
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val items = mutableListOf<ScheduleItem>()
    private val collapsedGroups = mutableSetOf<String>()
    private var allEntries = listOf<ScheduleEntry>()
    private var liveLabelCached: String = "Live now"
    private var todayLabelCached: String = "Today"
    private var tomorrowLabelCached: String = "Tomorrow"
    private var pastLabelCached: String = "Past contests"
    private var todayEmptyLabelCached: String = "No contests today"
    private var selectedDateKeyFilter: String? = null

    init {
        setHasStableIds(true)
    }

    data class ScheduleEntry(
        val contest: ContestModel,
        val dateKey: String,
        val reminderEnabled: Boolean,
        val effectiveState: EffectiveReminderState? = null
    )

    sealed class ScheduleItem {
        data class Header(
            val dateKey: String,
            val displayTitle: String,
            val count: Int,
            val isCollapsed: Boolean,
            val isLive: Boolean = false
        ) : ScheduleItem()

        data class Contest(
            val contest: ContestModel,
            val reminderEnabled: Boolean = true,
            val effectiveState: EffectiveReminderState? = null
        ) : ScheduleItem()

        data class Notice(
            val key: String,
            val message: String
        ) : ScheduleItem()
    }

    override fun getItemId(position: Int): Long = when (val item = items[position]) {
        is ScheduleItem.Header -> item.dateKey.hashCode().toLong() or HEADER_ID_BIT
        is ScheduleItem.Contest -> item.contest.id
        is ScheduleItem.Notice -> item.key.hashCode().toLong() or NOTICE_ID_BIT
    }

    fun getCurrentItems(): List<ScheduleItem> = items.toList()

    fun getCollapsedGroupsSnapshot(): Set<String> = collapsedGroups.toSet()

    fun setSectionLabels(
        today: String,
        tomorrow: String,
        live: String = "Live now",
        past: String = "Past contests",
        todayEmpty: String = "No contests today"
    ) {
        todayLabelCached = today
        tomorrowLabelCached = tomorrow
        liveLabelCached = live
        pastLabelCached = past
        todayEmptyLabelCached = todayEmpty
    }

    fun setSelectedDateKeyFilter(dateKey: String?) {
        selectedDateKeyFilter = dateKey
    }

    fun submitContests(contests: List<ContestModel>) {
        allEntries = contests.sortedBy { it.startMillis }.map {
            ScheduleEntry(
                contest = it,
                dateKey = ContestTimeUtils.formatScheduleDateKey(it.startMillis),
                reminderEnabled = true
            )
        }
        updateItems()
    }

    fun submitPrepared(
        entries: List<ScheduleEntry>,
        newItems: List<ScheduleItem>,
        precomputedDiff: DiffUtil.DiffResult
    ) {
        allEntries = entries
        items.clear()
        items.addAll(newItems)
        precomputedDiff.dispatchUpdatesTo(this)
    }

    private fun updateItems() {
        val newItems = buildScheduleItems(
            entries = allEntries,
            collapsed = collapsedGroups,
            todayLabel = todayLabelCached,
            tomorrowLabel = tomorrowLabelCached,
            liveLabel = liveLabelCached,
            pastLabel = pastLabelCached,
            selectedDateKey = selectedDateKeyFilter,
            todayEmptyLabel = todayEmptyLabelCached
        )
        val diffResult = calculateScheduleDiff(items, newItems)
        items.clear()
        items.addAll(newItems)
        diffResult.dispatchUpdatesTo(this)
    }

    fun isHeaderPosition(position: Int): Boolean =
        items.getOrNull(position) is ScheduleItem.Header

    fun headerAt(position: Int): ScheduleItem.Header? =
        items.getOrNull(position) as? ScheduleItem.Header

    override fun getItemViewType(position: Int): Int = when (items[position]) {
        is ScheduleItem.Header -> VIEW_TYPE_HEADER
        is ScheduleItem.Contest -> VIEW_TYPE_CONTEST
        is ScheduleItem.Notice -> VIEW_TYPE_NOTICE
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_HEADER -> HeaderViewHolder(inflater.inflate(R.layout.item_schedule_group, parent, false))
            VIEW_TYPE_NOTICE -> NoticeViewHolder(inflater.inflate(R.layout.item_schedule_notice, parent, false))
            else -> AgendaViewHolder(inflater.inflate(R.layout.item_schedule_agenda, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = items[position]) {
            is ScheduleItem.Header -> (holder as HeaderViewHolder).bind(item)
            is ScheduleItem.Contest -> (holder as AgendaViewHolder).bind(item)
            is ScheduleItem.Notice -> (holder as NoticeViewHolder).bind(item)
        }
    }

    override fun getItemCount(): Int = items.size

    inner class HeaderViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val liveDot: View = view.findViewById(R.id.groupLiveDot)
        private val title: TextView = view.findViewById(R.id.groupTitle)
        private val count: TextView = view.findViewById(R.id.groupCount)

        init {
            // Slightly tighter group separation on Schedule timeline without flattening hierarchy
            val topPad = view.resources.getDimensionPixelSize(R.dimen.token_space_16)
            val bottomPad = view.resources.getDimensionPixelSize(R.dimen.token_space_4)
            view.setPadding(view.paddingLeft, topPad, view.paddingRight, bottomPad)
        }

        fun bind(header: ScheduleItem.Header) {
            val context = itemView.context
            liveDot.isVisible = header.isLive
            title.text = header.displayTitle
            title.setTextColor(
                if (header.isLive) {
                    ContextCompat.getColor(context, R.color.live_green)
                } else {
                    MaterialColors.getColor(
                        title,
                        com.google.android.material.R.attr.colorOnSurface
                    )
                }
            )
            count.isVisible = header.count > 0
            count.text = if (header.isCollapsed) "${header.count} \u25B8" else header.count.toString()

            itemView.contentDescription = if (header.count > 0) {
                "${header.displayTitle}, ${context.resources.getQuantityString(R.plurals.contest_count_plural, header.count, header.count)}"
            } else {
                header.displayTitle
            }
            ViewCompat.setStateDescription(
                itemView,
                context.getString(
                    if (header.isCollapsed) R.string.state_collapsed else R.string.state_expanded
                )
            )

            itemView.setOnClickListener {
                if (collapsedGroups.contains(header.dateKey)) collapsedGroups.remove(header.dateKey)
                else collapsedGroups.add(header.dateKey)
                updateItems()
            }
        }
    }

    class NoticeViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val text: TextView = view.findViewById(R.id.scheduleNoticeText)

        fun bind(notice: ScheduleItem.Notice) {
            text.text = notice.message
        }
    }

    inner class AgendaViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val root: View = view.findViewById(R.id.agendaRowRoot)
        private val startTime: TextView = view.findViewById(R.id.agendaStartTime)
        private val duration: TextView = view.findViewById(R.id.agendaDuration)
        private val accentBar: View = view.findViewById(R.id.agendaAccentBar)
        private val title: TextView = view.findViewById(R.id.agendaTitle)
        private val platformLogo: ImageView = view.findViewById(R.id.agendaPlatformLogo)
        private val meta: TextView = view.findViewById(R.id.agendaMeta)
        private val reminderMeta: TextView = view.findViewById(R.id.agendaReminderMeta)
        private val bellButton: ImageButton = view.findViewById(R.id.agendaBellButton)
        private var lastLogoResId: Int = 0

        fun bind(item: ScheduleItem.Contest) {
            val contest = item.contest
            val context = itemView.context
            val platform = contest.platform ?: return
            val now = System.currentTimeMillis()
            val isLive = now in contest.startMillis..contest.endMillis
            val isUpcoming = now < contest.startMillis
            val isEnded = !isLive && !isUpcoming
            val isMultiDayLive = isLive && (contest.endMillis - contest.startMillis) > MULTI_DAY_MILLIS

            val onSurface = MaterialColors.getColor(
                title,
                com.google.android.material.R.attr.colorOnSurface
            )
            val muted = MaterialColors.getColor(
                meta,
                com.google.android.material.R.attr.colorOnSurfaceVariant
            )

            // Left time rail: prioritize end/remaining for live contests (never bare start time on multi-day)
            when {
                isMultiDayLive -> {
                    startTime.text = ContestTimeUtils.formatMonthDay(contest.endMillis)
                    startTime.setTextColor(onSurface)
                    duration.text = ContestTimeUtils.formatLocalClock(context, contest.endMillis)
                }
                isLive -> {
                    startTime.text = ContestCardBinder.formatRemaining(contest.endMillis - now)
                    startTime.setTextColor(ContextCompat.getColor(context, R.color.live_green))
                    duration.text = context.getString(
                        R.string.live_ends_at_format,
                        ContestTimeUtils.formatLocalClock(context, contest.endMillis)
                    )
                }
                else -> {
                    startTime.text = ContestTimeUtils.formatLocalClock(context, contest.startMillis)
                    startTime.setTextColor(if (isEnded) muted else onSurface)
                    duration.text = ContestTimeUtils.formatCompactDuration(contest.durationSeconds)
                }
            }
            title.text = contest.name
            title.setTextColor(if (isEnded) muted else onSurface)
            if (lastLogoResId != platform.logoResId) {
                lastLogoResId = platform.logoResId
                platformLogo.imageTintList = null
                platformLogo.setImageResource(platform.logoResId)
            }
            platformLogo.alpha = if (isEnded) 0.5f else 1f

            val statusLabel = when {
                isMultiDayLive -> {
                    val left = ContestCardBinder.formatRemaining(contest.endMillis - now)
                    "${context.getString(R.string.live_now_label)} \u00B7 $left"
                }
                isLive -> context.getString(R.string.live_now_label)
                isUpcoming -> ContestCardBinder.formatStartsIn(contest.startMillis - now)
                else -> context.getString(R.string.status_ended)
            }
            meta.text = "${platform.displayName} \u00B7 $statusLabel"
            meta.setTextColor(if (isLive) ContextCompat.getColor(context, R.color.live_green) else muted)

            // Dedicated non-truncating reminder state line (omit when Scheduled so icon is not duplicated)
            val effectiveState = item.effectiveState ?: EffectiveReminderState.StatusUnavailable()
            val reminderLabel = if (isUpcoming) {
                when (effectiveState) {
                    is EffectiveReminderState.Scheduled -> null
                    EffectiveReminderState.UserDisabled ->
                        context.getString(R.string.reminder_state_off)
                    is EffectiveReminderState.DisabledInSettings ->
                        when (effectiveState.reason) {
                            EffectiveReminderState.DisabledInSettings.SettingsReason.MASTER_OFF ->
                                context.getString(R.string.reminder_state_disabled_master)
                            EffectiveReminderState.DisabledInSettings.SettingsReason.PLATFORM_OFF ->
                                context.getString(R.string.reminder_state_disabled_platform)
                        }
                    is EffectiveReminderState.PermissionRequired ->
                        context.getString(R.string.reminder_state_permission_required)
                    EffectiveReminderState.NoUpcomingReminder ->
                        context.getString(R.string.reminder_state_no_upcoming)
                    is EffectiveReminderState.SchedulingFailed ->
                        context.getString(R.string.reminder_state_error)
                    is EffectiveReminderState.StatusUnavailable ->
                        context.getString(R.string.reminder_state_unavailable)
                }
            } else {
                null
            }
            if (reminderLabel != null) {
                reminderMeta.isVisible = true
                reminderMeta.text = reminderLabel
                reminderMeta.setTextColor(
                    when (effectiveState) {
                        is EffectiveReminderState.PermissionRequired ->
                            ContextCompat.getColor(context, R.color.banner_warning_text)
                        is EffectiveReminderState.SchedulingFailed ->
                            MaterialColors.getColor(reminderMeta, com.google.android.material.R.attr.colorError)
                        else -> muted
                    }
                )
            } else {
                reminderMeta.isVisible = false
            }

            val barColor = when {
                isLive -> ContextCompat.getColor(context, R.color.live_green)
                isUpcoming -> PlatformColors.textColor(context, platform)
                else -> MaterialColors.getColor(
                    accentBar,
                    com.google.android.material.R.attr.colorOutlineVariant
                )
            }
            accentBar.setBackgroundColor(barColor)

            if (showReminderToggle && isUpcoming) {
                bellButton.isVisible = true
                BellButtonUi.applyEffectiveButtonState(
                    button = bellButton,
                    state = effectiveState,
                    contestTitle = contest.name,
                    platformName = platform.displayName
                )
                bellButton.setOnClickListener {
                    onReminderClick?.invoke(contest, effectiveState)
                }
            } else {
                bellButton.isVisible = false
                bellButton.setOnClickListener(null)
            }

            root.setOnClickListener {
                if (onContestClick != null) {
                    onContestClick.invoke(contest)
                } else {
                    val validated = ContestTimeUtils.validateContestUrl(contest.url)
                    if (validated != null && onOpenContest != null) {
                        onOpenContest.invoke(validated)
                    }
                }
            }
        }
    }

    /** Lightweight sticky date header decoration respecting theme tokens & font scaling. */
    class StickyHeaderDecoration(
        private val adapter: ScheduleAdapter
    ) : RecyclerView.ItemDecoration() {
        private var headerView: View? = null
        private var lastBoundKey: String? = null
        private var lastBoundCount: Int = -1
        private var lastBoundCollapsed: Boolean = false
        private var lastBoundLive: Boolean = false

        override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
            val topChild = parent.getChildAt(0) ?: return
            val topPos = parent.getChildAdapterPosition(topChild)
            if (topPos == RecyclerView.NO_POSITION) return

            // Find the header that applies to the top visible item
            var headerPos = -1
            for (i in topPos downTo 0) {
                if (adapter.isHeaderPosition(i)) {
                    headerPos = i
                    break
                }
            }
            if (headerPos == -1) return
            val header = adapter.headerAt(headerPos) ?: return

            val view = ensureHeaderView(parent, header)
            val widthSpec = View.MeasureSpec.makeMeasureSpec(parent.width, View.MeasureSpec.EXACTLY)
            val heightSpec = View.MeasureSpec.makeMeasureSpec(parent.height, View.MeasureSpec.UNSPECIFIED)
            val childWidth = ViewGroup.getChildMeasureSpec(widthSpec, parent.paddingLeft + parent.paddingRight, view.layoutParams.width)
            val childHeight = ViewGroup.getChildMeasureSpec(heightSpec, 0, view.layoutParams.height)
            view.measure(childWidth, childHeight)
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)

            // Push up smoothly when the next header approaches
            val contactPoint = view.bottom
            var nextHeaderOffset = 0f
            for (i in 0 until parent.childCount) {
                val child = parent.getChildAt(i)
                val pos = parent.getChildAdapterPosition(child)
                if (pos > headerPos && adapter.isHeaderPosition(pos) && child.top in 0..contactPoint) {
                    nextHeaderOffset = (child.top - view.height).toFloat()
                    break
                }
            }

            canvas.save()
            canvas.translate(0f, nextHeaderOffset)
            view.draw(canvas)
            canvas.restore()
        }

        private fun ensureHeaderView(parent: RecyclerView, header: ScheduleItem.Header): View {
            val view = headerView ?: LayoutInflater.from(parent.context)
                .inflate(R.layout.item_schedule_group, parent, false)
                .also {
                    it.setBackgroundColor(
                        MaterialColors.getColor(it, com.google.android.material.R.attr.colorSurface)
                    )
                    headerView = it
                }
            // Refresh surface color on theme switches
            view.setBackgroundColor(
                MaterialColors.getColor(view, com.google.android.material.R.attr.colorSurface)
            )
            if (lastBoundKey != header.dateKey ||
                lastBoundCount != header.count ||
                lastBoundCollapsed != header.isCollapsed ||
                lastBoundLive != header.isLive
            ) {
                lastBoundKey = header.dateKey
                lastBoundCount = header.count
                lastBoundCollapsed = header.isCollapsed
                lastBoundLive = header.isLive

                val liveDot = view.findViewById<View>(R.id.groupLiveDot)
                val title = view.findViewById<TextView>(R.id.groupTitle)
                val count = view.findViewById<TextView>(R.id.groupCount)
                liveDot.isVisible = header.isLive
                title.text = header.displayTitle
                title.setTextColor(
                    if (header.isLive) {
                        ContextCompat.getColor(parent.context, R.color.live_green)
                    } else {
                        MaterialColors.getColor(title, com.google.android.material.R.attr.colorOnSurface)
                    }
                )
                count.isVisible = header.count > 0
                count.text = if (header.isCollapsed) "${header.count} \u25B8" else header.count.toString()
            }
            return view
        }
    }

    companion object {
        private const val VIEW_TYPE_HEADER = 0
        private const val VIEW_TYPE_CONTEST = 1
        private const val VIEW_TYPE_NOTICE = 2
        private const val HEADER_ID_BIT = 1L shl 62
        private const val NOTICE_ID_BIT = 1L shl 61
        private const val MULTI_DAY_MILLIS = 24 * 60 * 60_000L
        const val LIVE_GROUP_KEY = "__live__"
        const val PAST_GROUP_KEY = "__past__"
        const val EMPTY_TODAY_NOTICE_KEY = "__empty_today__"

        fun buildScheduleItems(
            entries: List<ScheduleEntry>,
            collapsed: Set<String>,
            todayLabel: String,
            tomorrowLabel: String,
            liveLabel: String = "Live now",
            pastLabel: String = "Past contests",
            selectedDateKey: String? = null,
            nowMillis: Long = System.currentTimeMillis(),
            todayEmptyLabel: String = "No contests today"
        ): List<ScheduleItem> {
            val todayKey = ContestTimeUtils.formatScheduleDateKey(nowMillis)
            val cal = Calendar.getInstance().apply {
                timeInMillis = nowMillis
                add(Calendar.DAY_OF_YEAR, 1)
            }
            val tomorrowKey = ContestTimeUtils.formatScheduleDateKey(cal.timeInMillis)

            // Never surface any past date (< today) or ended contest on Schedule
            if (selectedDateKey != null && selectedDateKey < todayKey) {
                return emptyList()
            }

            val liveEntries = mutableListOf<ScheduleEntry>()
            val upcomingEntries = mutableListOf<ScheduleEntry>()

            for (entry in entries) {
                val c = entry.contest
                val isLive = nowMillis in c.startMillis..c.endMillis
                val isUpcoming = c.startMillis > nowMillis
                when {
                    isLive -> {
                        // Multi-day live contests appear under Live now on the default view or Today,
                        // never under a past start-date header.
                        if (selectedDateKey == null || selectedDateKey == todayKey) {
                            liveEntries.add(entry)
                        }
                    }
                    isUpcoming && entry.dateKey >= todayKey -> {
                        if (selectedDateKey == null || entry.dateKey == selectedDateKey) {
                            upcomingEntries.add(entry)
                        }
                    }
                }
            }

            val newItems = ArrayList<ScheduleItem>(liveEntries.size + upcomingEntries.size + 8)

            // 1. Live contests in their own compact section above Today
            if (liveEntries.isNotEmpty()) {
                val isCollapsed = LIVE_GROUP_KEY in collapsed
                newItems.add(ScheduleItem.Header(LIVE_GROUP_KEY, liveLabel, liveEntries.size, isCollapsed, isLive = true))
                if (!isCollapsed) {
                    liveEntries.sortedBy { it.contest.endMillis }.forEach {
                        newItems.add(ScheduleItem.Contest(it.contest, it.reminderEnabled, it.effectiveState))
                    }
                }
            }

            // 2. Upcoming (today and future only) grouped by local date
            val groupedUpcoming = upcomingEntries.groupBy { it.dateKey }.toSortedMap()

            // When browsing the continuous agenda and Today has no live or upcoming entries
            // while later days DO exist, explicitly show a compact "No contests today" notice.
            if (selectedDateKey == null &&
                liveEntries.isEmpty() &&
                todayKey !in groupedUpcoming &&
                groupedUpcoming.isNotEmpty()
            ) {
                newItems.add(ScheduleItem.Notice(EMPTY_TODAY_NOTICE_KEY, todayEmptyLabel))
            }

            groupedUpcoming.forEach { (dateKey, groupEntries) ->
                val displayTitle = when (dateKey) {
                    todayKey -> todayLabel
                    tomorrowKey -> tomorrowLabel
                    else -> ContestTimeUtils.parseScheduleDateKey(dateKey)
                        ?.let { ContestTimeUtils.formatDisplayDate(it) }
                        ?: dateKey
                }
                val isCollapsed = dateKey in collapsed
                newItems.add(ScheduleItem.Header(dateKey, displayTitle, groupEntries.size, isCollapsed))
                if (!isCollapsed) {
                    groupEntries.sortedBy { it.contest.startMillis }.forEach {
                        newItems.add(ScheduleItem.Contest(it.contest, it.reminderEnabled, it.effectiveState))
                    }
                }
            }

            return newItems
        }

        fun calculateScheduleDiff(
            oldList: List<ScheduleItem>,
            newList: List<ScheduleItem>
        ): DiffUtil.DiffResult = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = oldList.size
            override fun getNewListSize() = newList.size
            override fun areItemsTheSame(oldPos: Int, newPos: Int): Boolean {
                val old = oldList[oldPos]
                val new = newList[newPos]
                return when {
                    old is ScheduleItem.Header && new is ScheduleItem.Header -> old.dateKey == new.dateKey
                    old is ScheduleItem.Contest && new is ScheduleItem.Contest -> old.contest.id == new.contest.id
                    old is ScheduleItem.Notice && new is ScheduleItem.Notice -> old.key == new.key
                    else -> false
                }
            }
            override fun areContentsTheSame(oldPos: Int, newPos: Int) =
                oldList[oldPos] == newList[newPos]
        })
    }
}
