package com.example.contesttracker.update

import android.content.Context
import android.content.SharedPreferences
import com.example.contesttracker.ContestTimeUtils

/**
 * Thin wrapper around SharedPreferences storing OTA update metadata.
 */
class UpdatePreferences(context: Context) {

    companion object {
        private const val PREFS_NAME = "ota_update_prefs"
        const val KEY_LAST_CHECK_MS = "last_check_ms"
    }

    private val appContext: Context = context.applicationContext

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Epoch-ms timestamp of the last successful update check. 0 = never checked. */
    var lastCheckMs: Long
        get() = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
        set(value) { prefs.edit().putLong(KEY_LAST_CHECK_MS, value).apply() }

    /** Call immediately after a successful check. */
    fun markChecked() {
        lastCheckMs = System.currentTimeMillis()
    }

    /** Human-readable date/time string respecting system 12h/24h format, or "Never". */
    fun getFormattedLastCheckTime(): String {
        if (lastCheckMs == 0L) return "Never"
        return ContestTimeUtils.formatShortDateClock(appContext, lastCheckMs)
    }
}
