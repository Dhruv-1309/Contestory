package com.example.contesttracker

import android.content.Context
import android.provider.Settings
import android.view.animation.PathInterpolator

/**
 * Shared motion tokens for Contestory's crisp, flat Material 3 UI.
 *
 * Centralizes easing curves, durations, and reduced-motion detection so
 * transitions feel cohesive across screens, accordions, and overlays.
 */
object ContestoryMotion {
    /** Strong ease-out curve for UI entrances, expansions, and exits. */
    val EASE_OUT = PathInterpolator(0.23f, 1f, 0.32f, 1f)

    const val TAB_ENTER_DURATION_MS = 160L
    const val TAB_EXIT_DURATION_MS = 110L
    const val SUBSCREEN_ENTER_DURATION_MS = 220L
    const val SUBSCREEN_EXIT_DURATION_MS = 150L
    const val ACCORDION_DURATION_MS = 180L
    const val NAV_PILL_DURATION_MS = 160L
    const val SKELETON_FADE_DURATION_MS = 200L

    fun isReducedMotionEnabled(context: Context): Boolean = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) == 0f
    }.getOrDefault(false)
}
