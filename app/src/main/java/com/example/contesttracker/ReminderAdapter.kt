package com.example.contesttracker

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView

/**
 * Grouped, expandable reminder list adapter for the **Reminders** screen.
 *
 * - Groups upcoming reminders under `Today`, `Tomorrow`, and dated headers.
 * - Collapsed default: platform, title, start time, effective state, compact offsets.
 * - Expanded state: exact per-offset scheduled local times (strictly future only)
 *   plus contextual action link (`Fix permission` / `Open settings` / `Retry`) and details trigger.
 */
class ReminderAdapter(
    private val onContestClick: (ContestModel) -> Unit,
    private val onToggleReminder: (ContestModel, EffectiveReminderState) -> Unit,
    private val onActionClick: (ContestModel, EffectiveReminderState) -> Unit = { _, _ -> }
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    sealed class ListItem {
        data class Header(
            val dateKey: String,
            val title: String,
            val count: Int
        ) : ListItem()

        data class Entry(
            val contest: ContestModel,
            val startClock: String,
            val compactOffsetsLabel: String,
            val expandedScheduleLines: String,
            val userEnabled: Boolean,
            val effectiveState: EffectiveReminderState
        ) : ListItem()
    }

    private val items = mutableListOf<ListItem>()
    private val expandedIds = mutableSetOf<Long>()

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long = when (val item = items[position]) {
        is ListItem.Header -> item.dateKey.hashCode().toLong() or HEADER_ID_BIT
        is ListItem.Entry -> item.contest.id
    }

    fun getCurrentItems(): List<ListItem> = items.toList()

    fun submitPrepared(newItems: List<ListItem>, precomputedDiff: DiffUtil.DiffResult) {
        items.clear()
        items.addAll(newItems)
        val liveIds = newItems.mapNotNull { (it as? ListItem.Entry)?.contest?.id }.toSet()
        expandedIds.retainAll(liveIds)
        precomputedDiff.dispatchUpdatesTo(this)
    }

    override fun getItemViewType(position: Int): Int = when (items[position]) {
        is ListItem.Header -> VIEW_TYPE_HEADER
        is ListItem.Entry -> VIEW_TYPE_ENTRY
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == VIEW_TYPE_HEADER) {
            HeaderViewHolder(inflater.inflate(R.layout.item_schedule_group, parent, false))
        } else {
            ReminderViewHolder(inflater.inflate(R.layout.item_reminder, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = items[position]) {
            is ListItem.Header -> (holder as HeaderViewHolder).bind(item)
            is ListItem.Entry -> (holder as ReminderViewHolder).bind(item)
        }
    }

    override fun getItemCount(): Int = items.size

    inner class HeaderViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val liveDot: View = view.findViewById(R.id.groupLiveDot)
        private val title: TextView = view.findViewById(R.id.groupTitle)
        private val count: TextView = view.findViewById(R.id.groupCount)

        fun bind(header: ListItem.Header) {
            val context = itemView.context
            liveDot.isVisible = false
            title.text = header.title
            count.isVisible = header.count > 0
            val countLabel = context.resources.getQuantityString(
                R.plurals.contest_count_plural,
                header.count,
                header.count
            )
            count.text = countLabel
            itemView.contentDescription = if (header.count > 0) {
                "${header.title}, $countLabel"
            } else {
                header.title
            }
            itemView.isClickable = false
            itemView.isFocusable = false
        }
    }

    inner class ReminderViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val platformLogo: ImageView = view.findViewById(R.id.reminderPlatformLogo)
        private val platformName: TextView = view.findViewById(R.id.reminderPlatformName)
        private val startTime: TextView = view.findViewById(R.id.reminderStartTime)
        private val title: TextView = view.findViewById(R.id.reminderContestTitle)
        private val stateIcon: ImageView = view.findViewById(R.id.reminderStateIcon)
        private val stateLabel: TextView = view.findViewById(R.id.reminderLeadTimesText)
        private val chevron: ImageView = view.findViewById(R.id.reminderExpandChevron)
        private val toggleButton: ImageButton = view.findViewById(R.id.reminderToggleButton)
        private val expandedBody: View = view.findViewById(R.id.reminderExpandedBody)
        private val expandedTimes: TextView = view.findViewById(R.id.reminderExpandedTimes)
        private val actionLink: TextView = view.findViewById(R.id.reminderActionLink)
        private val detailsLink: TextView = view.findViewById(R.id.reminderDetailsLink)
        private var lastLogoResId: Int = 0

        fun bind(item: ListItem.Entry) {
            val context = itemView.context
            val contest = item.contest
            val platform = contest.platform ?: return

            if (lastLogoResId != platform.logoResId) {
                lastLogoResId = platform.logoResId
                platformLogo.imageTintList = null
                platformLogo.setImageResource(platform.logoResId)
            }
            platformName.text = platform.displayName
            startTime.text = "\u00B7 ${item.startClock}"
            title.text = contest.name

            // Right-hand bell reflects the true effective state (never shows blue when blocked/unverified)
            BellButtonUi.applyEffectiveButtonState(
                button = toggleButton,
                state = item.effectiveState,
                contestTitle = contest.name,
                platformName = platform.displayName
            )
            toggleButton.setOnClickListener {
                onToggleReminder(contest, item.effectiveState)
            }

            // Effective state copy + action link (hide duplicate bell icon; only show non-bell warning/error/info icons)
            BellButtonUi.bindEffectiveState(
                state = item.effectiveState,
                iconView = stateIcon,
                labelView = stateLabel,
                actionView = actionLink,
                platformName = platform.displayName,
                contestStartMillis = contest.startMillis,
                onAction = { onActionClick(contest, item.effectiveState) }
            )
            stateIcon.isVisible = when (item.effectiveState) {
                is EffectiveReminderState.PermissionRequired,
                is EffectiveReminderState.SchedulingFailed,
                is EffectiveReminderState.StatusUnavailable -> true
                else -> false
            }
            if (item.effectiveState is EffectiveReminderState.Scheduled && item.compactOffsetsLabel.isNotEmpty()) {
                stateLabel.text = item.compactOffsetsLabel
            }

            val isExpanded = contest.id in expandedIds
            expandedBody.animate().cancel()
            expandedBody.alpha = 1f
            expandedBody.isVisible = isExpanded
            chevron.animate().cancel()
            chevron.rotation = if (isExpanded) 180f else 0f
            ViewCompat.setStateDescription(
                itemView,
                context.getString(if (isExpanded) R.string.state_expanded else R.string.state_collapsed)
            )
            expandedTimes.isVisible = item.expandedScheduleLines.isNotEmpty()
            expandedTimes.text = item.expandedScheduleLines

            val toggleExpand: () -> Unit = {
                val nowExpanded = if (contest.id in expandedIds) {
                    expandedIds.remove(contest.id)
                    false
                } else {
                    expandedIds.add(contest.id)
                    true
                }
                val targetRotation = if (nowExpanded) 180f else 0f
                val reducedMotion = ContestoryMotion.isReducedMotionEnabled(context)
                chevron.animate().cancel()
                expandedBody.animate().cancel()
                if (reducedMotion) {
                    chevron.rotation = targetRotation
                    expandedBody.alpha = 1f
                    expandedBody.isVisible = nowExpanded
                } else {
                    chevron.animate()
                        .rotation(targetRotation)
                        .setDuration(ContestoryMotion.ACCORDION_DURATION_MS)
                        .setInterpolator(ContestoryMotion.EASE_OUT)
                        .start()
                    if (nowExpanded) {
                        expandedBody.alpha = 0f
                        expandedBody.isVisible = true
                        expandedBody.animate()
                            .alpha(1f)
                            .setDuration(ContestoryMotion.ACCORDION_DURATION_MS)
                            .setInterpolator(ContestoryMotion.EASE_OUT)
                            .start()
                    } else {
                        expandedBody.isVisible = false
                        expandedBody.alpha = 1f
                    }
                }
                ViewCompat.setStateDescription(
                    itemView,
                    context.getString(if (nowExpanded) R.string.state_expanded else R.string.state_collapsed)
                )
            }
            detailsLink.contentDescription = context.getString(R.string.reminder_action_details_for, contest.name)
            if (actionLink.isVisible) {
                actionLink.contentDescription = when (item.effectiveState) {
                    is EffectiveReminderState.DisabledInSettings ->
                        context.getString(R.string.reminder_action_open_settings_for, contest.name)
                    else -> context.getString(R.string.reminder_action_for_format, actionLink.text, contest.name)
                }
            }
            detailsLink.setOnClickListener { onContestClick(contest) }
            chevron.setOnClickListener { toggleExpand() }
            itemView.setOnClickListener { toggleExpand() }
        }
    }

    companion object {
        private const val VIEW_TYPE_HEADER = 0
        private const val VIEW_TYPE_ENTRY = 1
        private const val HEADER_ID_BIT = 1L shl 62

        val LEAD_TIMES = listOf(60 to "1 hour", 15 to "15 min", 5 to "5 min", 0 to "At start")

        fun calculateDiff(
            oldList: List<ListItem>,
            newList: List<ListItem>
        ): DiffUtil.DiffResult = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = oldList.size
            override fun getNewListSize() = newList.size
            override fun areItemsTheSame(oldPos: Int, newPos: Int): Boolean {
                val old = oldList[oldPos]
                val new = newList[newPos]
                return when {
                    old is ListItem.Header && new is ListItem.Header -> old.dateKey == new.dateKey
                    old is ListItem.Entry && new is ListItem.Entry -> old.contest.id == new.contest.id
                    else -> false
                }
            }
            override fun areContentsTheSame(oldPos: Int, newPos: Int) =
                oldList[oldPos] == newList[newPos]
        })
    }
}
