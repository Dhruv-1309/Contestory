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
    val scheduledRequestCodes: Set<Int> = emptySet(),
    val failedContestIds: Set<Long>? = emptySet()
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

    fun readSnapshot(context: Context): AlarmSnapshot =
        readSnapshotResult(context).getOrElse { AlarmSnapshot() }

    /**
     * Reads the persisted alarm snapshot while surfacing read/timeout/parse failures
     * so callers can distinguish an unverified store from an empty schedule.
     */
    fun readSnapshotResult(context: Context): Result<AlarmSnapshot> {
        cachedSnapshot?.let { return Result.success(it) }
        var readError: Throwable? = null
        val loaded = runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(3_000L) {
                runCatching {
                    val prefs = context.applicationContext.alarmDataStore.data.first()
                    deserializeSnapshotOrThrow(prefs[KEY_SNAPSHOT])
                }.onFailure { e ->
                    Log.w(TAG, "Failed to read alarm snapshot from DataStore", e)
                    readError = e
                }.getOrNull()
            }
        }
        if (loaded != null) {
            cachedSnapshot = loaded
            return Result.success(loaded)
        }
        return Result.failure(readError ?: IllegalStateException("Alarm store read timed out"))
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
            deserializeSnapshotOrThrow(json)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to deserialize alarm snapshot", e)
            AlarmSnapshot()
        }
    }

    private fun deserializeSnapshotOrThrow(json: String?): AlarmSnapshot {
        if (json.isNullOrBlank()) return AlarmSnapshot()
        val parsed = gson.fromJson(json, AlarmSnapshot::class.java)
            ?: throw IllegalStateException("Alarm snapshot JSON parsed to null")
        return if (parsed.failedContestIds == null) {
            parsed.copy(failedContestIds = emptySet())
        } else {
            parsed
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
