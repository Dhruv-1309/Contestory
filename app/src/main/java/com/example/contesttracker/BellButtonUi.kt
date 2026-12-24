package com.example.contesttracker

import android.content.res.ColorStateList
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import com.google.android.material.color.MaterialColors

/**
 * Shared reminder button & effective-state presenter helper.
 *
 * Always pairs color with icon + accessible text so state is never
 * communicated by color alone.
 */
object BellButtonUi {

    fun applyState(button: ImageButton, enabled: Boolean, animateToggle: Boolean = false) {
        if (button.tag != enabled) {
            button.tag = enabled
            button.setImageResource(
                if (enabled) R.drawable.ic_bell_on else R.drawable.ic_bell_off
            )

            val tintAttr = if (enabled) {
                com.google.android.material.R.attr.colorPrimary
            } else {
                com.google.android.material.R.attr.colorOnSurfaceVariant
            }
            val tintColor = MaterialColors.getColor(button, tintAttr)
            ImageViewCompat.setImageTintList(button, ColorStateList.valueOf(tintColor))

            button.contentDescription = button.context.getString(
                if (enabled) R.string.desc_disable_reminder else R.string.desc_enable_reminder
            )
        }

        if (animateToggle) {
            button.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    /**
     * Applies the exact 8-state visual mapping to a reminder icon button so no
     * screen ever shows a blue ringing bell when delivery is blocked or unverified.
     */
    fun applyEffectiveButtonState(
        button: ImageButton,
        state: EffectiveReminderState,
        animateToggle: Boolean = false,
        contestTitle: String? = null,
        platformName: String? = null
    ) {
        val context = button.context
        val mutedColor = MaterialColors.getColor(
            button,
            com.google.android.material.R.attr.colorOnSurfaceVariant
        )
        val primaryColor = MaterialColors.getColor(
            button,
            com.google.android.material.R.attr.colorPrimary
        )
        val warningColor = ContextCompat.getColor(context, R.color.banner_warning_text)
        val errorColor = MaterialColors.getColor(
            button,
            com.google.android.material.R.attr.colorError
        )

        val iconRes: Int
        val tintColor: Int
        val baseDesc: String
        when (state) {
            is EffectiveReminderState.Scheduled -> {
                iconRes = R.drawable.ic_bell_on
                tintColor = primaryColor
                baseDesc = if (!contestTitle.isNullOrBlank()) {
                    "Turn off reminder for $contestTitle"
                } else {
                    context.getString(R.string.desc_disable_reminder)
                }
            }
            EffectiveReminderState.UserDisabled -> {
                iconRes = R.drawable.ic_bell_off
                tintColor = mutedColor
                baseDesc = if (!contestTitle.isNullOrBlank()) {
                    "Turn on reminder for $contestTitle"
                } else {
                    context.getString(R.string.desc_enable_reminder)
                }
            }
            is EffectiveReminderState.DisabledInSettings -> {
                iconRes = R.drawable.ic_bell_disabled
                tintColor = mutedColor
                baseDesc = when (state.reason) {
                    EffectiveReminderState.DisabledInSettings.SettingsReason.MASTER_OFF ->
                        "Notifications off; open settings"
                    EffectiveReminderState.DisabledInSettings.SettingsReason.PLATFORM_OFF ->
                        if (!platformName.isNullOrBlank()) {
                            "$platformName reminders off; open settings"
                        } else {
                            "${context.getString(R.string.reminder_state_disabled_platform)}; open settings"
                        }
                }
            }
            is EffectiveReminderState.PermissionRequired -> {
                iconRes = R.drawable.ic_warning_outline
                tintColor = warningColor
                val reasonText = when {
                    state.missingNotifications && state.missingExactAlarms ->
                        context.getString(R.string.reminder_state_permissions_required)
                    state.missingNotifications ->
                        context.getString(R.string.reminder_state_notif_permission_required)
                    state.missingExactAlarms ->
                        context.getString(R.string.reminder_state_exact_alarm_fallback)
                    else -> context.getString(R.string.reminder_state_permission_required)
                }
                baseDesc = if (!contestTitle.isNullOrBlank()) "$reasonText for $contestTitle" else reasonText
            }
            EffectiveReminderState.NoUpcomingReminder -> {
                iconRes = R.drawable.ic_bell_off
                tintColor = mutedColor
                baseDesc = context.getString(R.string.reminder_state_no_upcoming)
            }
            is EffectiveReminderState.SchedulingFailed -> {
                iconRes = R.drawable.ic_error_outline
                tintColor = errorColor
                val reasonText = context.getString(R.string.reminder_state_error)
                baseDesc = if (!contestTitle.isNullOrBlank()) "$reasonText for $contestTitle; retry" else reasonText
            }
            is EffectiveReminderState.StatusUnavailable -> {
                iconRes = R.drawable.ic_info_outline
                tintColor = mutedColor
                val reasonText = context.getString(R.string.reminder_state_unavailable)
                baseDesc = if (!contestTitle.isNullOrBlank()) "$reasonText for $contestTitle; refresh" else reasonText
            }
        }

        val stateKey = Triple(iconRes, tintColor, baseDesc)
        if (button.tag != stateKey) {
            button.tag = stateKey
            button.setImageResource(iconRes)
            ImageViewCompat.setImageTintList(button, ColorStateList.valueOf(tintColor))
            button.contentDescription = baseDesc
        }

        if (animateToggle) {
            button.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    /**
     * Binds an [EffectiveReminderState] to an icon + text + optional action control.
     * Color is always paired with a distinct icon and exact sentence-case copy.
     */
    fun bindEffectiveState(
        state: EffectiveReminderState,
        iconView: ImageView,
        labelView: TextView,
        actionView: TextView? = null,
        platformName: String? = null,
        contestStartMillis: Long? = null,
        onAction: (() -> Unit)? = null
    ) {
        val context = labelView.context
        val mutedColor = MaterialColors.getColor(
            labelView,
            com.google.android.material.R.attr.colorOnSurfaceVariant
        )
        val primaryColor = MaterialColors.getColor(
            labelView,
            com.google.android.material.R.attr.colorPrimary
        )
        val warningColor = ContextCompat.getColor(context, R.color.banner_warning_text)
        val errorColor = MaterialColors.getColor(
            labelView,
            com.google.android.material.R.attr.colorError
        )

        val iconRes: Int
        val tintColor: Int
        val text: String
        val textColor: Int
        val actionText: String?

        when (state) {
            is EffectiveReminderState.Scheduled -> {
                iconRes = R.drawable.ic_bell_on
                tintColor = primaryColor
                val formattedTime = ContestTimeUtils.formatReminderTriggerTime(
                    context = context,
                    triggerMillis = state.nextTriggerMillis,
                    contestStartMillis = contestStartMillis
                )
                text = context.getString(R.string.reminder_state_on_next, formattedTime)
                textColor = primaryColor
                actionText = null
            }
            EffectiveReminderState.UserDisabled -> {
                iconRes = R.drawable.ic_bell_off
                tintColor = mutedColor
                text = context.getString(R.string.reminder_state_off)
                textColor = mutedColor
                actionText = null
            }
            is EffectiveReminderState.DisabledInSettings -> {
                iconRes = R.drawable.ic_bell_disabled
                tintColor = mutedColor
                text = when (state.reason) {
                    EffectiveReminderState.DisabledInSettings.SettingsReason.MASTER_OFF ->
                        context.getString(R.string.reminder_state_disabled_master)
                    EffectiveReminderState.DisabledInSettings.SettingsReason.PLATFORM_OFF ->
                        context.getString(R.string.reminder_state_disabled_platform)
                }
                textColor = mutedColor
                actionText = context.getString(R.string.reminder_action_settings)
            }
            is EffectiveReminderState.PermissionRequired -> {
                iconRes = R.drawable.ic_warning_outline
                tintColor = warningColor
                text = when {
                    state.missingNotifications && state.missingExactAlarms ->
                        context.getString(R.string.reminder_state_permissions_required)
                    state.missingNotifications ->
                        context.getString(R.string.reminder_state_notif_permission_required)
                    state.missingExactAlarms ->
                        context.getString(R.string.reminder_state_exact_alarm_fallback)
                    else -> context.getString(R.string.reminder_state_permission_required)
                }
                textColor = warningColor
                actionText = context.getString(R.string.reminder_action_fix_permission)
            }
            EffectiveReminderState.NoUpcomingReminder -> {
                iconRes = R.drawable.ic_bell_off
                tintColor = mutedColor
                text = context.getString(R.string.reminder_state_no_upcoming)
                textColor = mutedColor
                actionText = null
            }
            is EffectiveReminderState.SchedulingFailed -> {
                iconRes = R.drawable.ic_error_outline
                tintColor = errorColor
                text = context.getString(R.string.reminder_state_error)
                textColor = errorColor
                actionText = context.getString(R.string.reminder_action_retry)
            }
            is EffectiveReminderState.StatusUnavailable -> {
                iconRes = R.drawable.ic_info_outline
                tintColor = mutedColor
                text = context.getString(R.string.reminder_state_unavailable)
                textColor = mutedColor
                actionText = context.getString(R.string.reminder_action_retry)
            }
        }

        iconView.setImageResource(iconRes)
        ImageViewCompat.setImageTintList(iconView, ColorStateList.valueOf(tintColor))
        labelView.text = text
        labelView.setTextColor(textColor)

        if (actionView != null) {
            if (actionText != null && onAction != null) {
                actionView.isVisible = true
                actionView.text = actionText
                actionView.setOnClickListener { onAction() }
            } else {
                actionView.isVisible = false
                actionView.setOnClickListener(null)
            }
        }
    }
}
