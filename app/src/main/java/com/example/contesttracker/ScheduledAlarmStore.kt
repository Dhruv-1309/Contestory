package com.example.contesttracker

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

private val Context.alarmDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "contest_alarm_store"
)

data class PersistedContestAlarm(
    val contestId: Long,
    val title: String,
    val platform: String,
    val contestUrl: String,
    val startTimeMillis: Long,
    val offsetMinutes: List<Int>
)

data class AlarmSnapshot(
    val alarms: List<PersistedContestAlarm> = emptyList(),
    val scheduledRequestCodes: Set<Int> = emptySet()
)

/**
 * Persists enabled contest alarm metadata and active PendingIntent requestCodes
 * in Jetpack DataStore so alarms survive reboots, app updates, and time changes.
 */
object ScheduledAlarmStore {

    private const val TAG = "ScheduledAlarmStore"
    private val KEY_SNAPSHOT = stringPreferencesKey("alarm_snapshot_json")
    private val gson = Gson()
    private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()

    @Volatile
    private var cachedSnapshot: AlarmSnapshot? = null

    fun readSnapshot(context: Context): AlarmSnapshot {
        cachedSnapshot?.let { return it }
        return runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(3_000L) {
                val prefs = context.applicationContext.alarmDataStore.data.first()
                deserializeSnapshot(prefs[KEY_SNAPSHOT])
            } ?: AlarmSnapshot()
        }.also { cachedSnapshot = it }
    }

    fun writeSnapshotAsync(context: Context, snapshot: AlarmSnapshot) {
        cachedSnapshot = snapshot
        val appContext = context.applicationContext
        val json = serializeSnapshot(snapshot)
        writeScope.launch {
            persistJson(appContext, json)
        }
    }

    fun writeSnapshotBlocking(context: Context, snapshot: AlarmSnapshot) {
        cachedSnapshot = snapshot
        val appContext = context.applicationContext
        val json = serializeSnapshot(snapshot)
        runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(3_000L) {
                persistJson(appContext, json)
            }
        }
    }

    fun clearBlocking(context: Context) {
        writeSnapshotBlocking(context, AlarmSnapshot())
    }

    internal fun serializeSnapshot(snapshot: AlarmSnapshot): String = gson.toJson(snapshot)

    internal fun deserializeSnapshot(json: String?): AlarmSnapshot {
        if (json.isNullOrBlank()) return AlarmSnapshot()
        return try {
            gson.fromJson(json, AlarmSnapshot::class.java) ?: AlarmSnapshot()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to deserialize alarm snapshot", e)
            AlarmSnapshot()
        }
    }

    private suspend fun persistJson(appContext: Context, json: String) {
        writeMutex.withLock {
            try {
                appContext.alarmDataStore.edit { prefs ->
                    prefs[KEY_SNAPSHOT] = json
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to persist alarm snapshot to DataStore", e)
            }
        }
    }
}
