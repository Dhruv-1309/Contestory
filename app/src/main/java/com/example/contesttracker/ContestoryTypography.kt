package com.example.contesttracker

import android.widget.TextView

/**
 * Shared typography helpers for Contestory.
 *
 * Mirrors the Material 3 type scale defined in `res/values/tokens.xml`
 * and provides a reusable tabular-numeral (`tnum`) helper so live
 * countdowns, durations, and contest start times never jitter horizontally.
 */
object ContestoryTypography {
    const val TABULAR_NUMERALS_FEATURE = "tnum"

    fun applyTabularNumerals(vararg views: TextView) {
        views.forEach { it.fontFeatureSettings = TABULAR_NUMERALS_FEATURE }
    }
}
