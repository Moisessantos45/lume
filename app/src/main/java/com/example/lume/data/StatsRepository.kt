package com.example.lume.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Calendar

object StatsRepository {
    private const val PREFS_NAME = "lume_stats_prefs"
    private const val KEY_MIGRATED_V6 = "migrated_to_room_v6"
    private const val DAY_MS = 24L * 60L * 60L * 1000L

    private val migrationMutex = Mutex()
    @Volatile
    private var migrationChecked = false

    fun last7DaysStartMs(nowMs: Long = System.currentTimeMillis()): Long = nowMs - 7L * DAY_MS

    fun last30DaysStartMs(nowMs: Long = System.currentTimeMillis()): Long = nowMs - 30L * DAY_MS

    suspend fun ensureLegacyStatsMigrated(context: Context) {
        if (migrationChecked) return
        migrationMutex.withLock {
            if (migrationChecked) return
            withContext(Dispatchers.IO) {
                val appCtx = context.applicationContext
                val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                if (prefs.getBoolean(KEY_MIGRATED_V6, false)) {
                    migrationChecked = true
                    return@withContext
                }
                val dao = AppDatabase.get(appCtx).playHistoryDao()
                if (dao.countEvents() == 0) {
                    val legacyEvents = buildLegacyEvents(prefs)
                    if (legacyEvents.isNotEmpty()) {
                        dao.insertAll(legacyEvents)
                    }
                }
                prefs.edit().putBoolean(KEY_MIGRATED_V6, true).apply()
                migrationChecked = true
            }
        }
    }

    private fun parseLongMap(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val json = JSONObject(raw)
            val map = HashMap<String, Long>(json.length())
            json.keys().forEach { k -> map[k] = json.optLong(k, 0L) }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun parseIntMap(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val json = JSONObject(raw)
            val map = HashMap<String, Int>(json.length())
            json.keys().forEach { k -> map[k] = json.optInt(k, 0) }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun buildLegacyEvents(prefs: android.content.SharedPreferences): List<PlayHistoryEntity> {
        val allTimes = parseLongMap(prefs.getString("song_listening_times", null))
        val playCounts = parseIntMap(prefs.getString("song_play_counts", null))
        val hourTimes = parseLongMap(prefs.getString("hour_listening_times", null))

        if (allTimes.isEmpty() && playCounts.isEmpty() && hourTimes.isEmpty()) {
            return emptyList()
        }

        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance()
        val weekKey = "${cal.get(Calendar.YEAR)}-W${cal.get(Calendar.WEEK_OF_YEAR).toString().padStart(2, '0')}"
        val monthKey = "${cal.get(Calendar.YEAR)}-${(cal.get(Calendar.MONTH) + 1).toString().padStart(2, '0')}"

        val weeklyTimes = if (prefs.getString("current_week_key", null) == weekKey) {
            parseLongMap(prefs.getString("song_listening_times_weekly", null))
        } else {
            emptyMap()
        }
        val monthlyTimes = if (prefs.getString("current_month_key", null) == monthKey) {
            parseLongMap(prefs.getString("song_listening_times_monthly", null))
        } else {
            emptyMap()
        }

        val events = mutableListOf<PlayHistoryEntity>()
        val allUris = HashSet<String>(allTimes.size + playCounts.size).apply {
            addAll(allTimes.keys)
            addAll(playCounts.keys)
            addAll(weeklyTimes.keys)
            addAll(monthlyTimes.keys)
        }

        for (uri in allUris) {
            val totalMs = (allTimes[uri] ?: 0L).coerceAtLeast(0L)
            val plays = (playCounts[uri] ?: 0).coerceAtLeast(0)
            val weekMs = (weeklyTimes[uri] ?: 0L).coerceIn(0L, totalMs)
            val monthOnlyMs = ((monthlyTimes[uri] ?: 0L) - weekMs).coerceIn(0L, (totalMs - weekMs).coerceAtLeast(0L))
            val olderMs = (totalMs - weekMs - monthOnlyMs).coerceAtLeast(0L)

            if (weekMs > 0L) {
                events.add(
                    PlayHistoryEntity(
                        trackUri = uri,
                        playedAtMs = now - DAY_MS,
                        hourOfDay = -1,
                        listenedMs = weekMs,
                        playCount = if (olderMs == 0L && monthOnlyMs == 0L) plays else 0
                    )
                )
            }
            if (monthOnlyMs > 0L) {
                events.add(
                    PlayHistoryEntity(
                        trackUri = uri,
                        playedAtMs = now - 10L * DAY_MS,
                        hourOfDay = -1,
                        listenedMs = monthOnlyMs,
                        playCount = if (olderMs == 0L) plays else 0
                    )
                )
            }
            if (olderMs > 0L || (weekMs == 0L && monthOnlyMs == 0L && plays > 0)) {
                events.add(
                    PlayHistoryEntity(
                        trackUri = uri,
                        playedAtMs = 1L,
                        hourOfDay = -1,
                        listenedMs = olderMs,
                        playCount = plays
                    )
                )
            }
        }

        // Preservar distribución horaria histórica sin duplicar tiempo por canción
        for (h in 0..23) {
            val hMs = hourTimes[h.toString()] ?: 0L
            if (hMs > 0L) {
                events.add(
                    PlayHistoryEntity(
                        trackUri = "",
                        playedAtMs = 1L,
                        hourOfDay = h,
                        listenedMs = hMs,
                        playCount = 0
                    )
                )
            }
        }
        return events
    }

    suspend fun recordPlayStart(
        context: Context,
        trackUri: String,
        songId: String
    ): Long = withContext(Dispatchers.IO) {
        ensureLegacyStatsMigrated(context)
        val now = System.currentTimeMillis()
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        AppDatabase.get(context).playHistoryDao().insert(
            PlayHistoryEntity(
                trackUri = trackUri,
                songId = songId,
                playedAtMs = now,
                hourOfDay = hour,
                listenedMs = 0L,
                playCount = 1
            )
        )
    }

    suspend fun addListeningTime(
        context: Context,
        rowId: Long,
        trackUri: String,
        songId: String,
        deltaMs: Long
    ): Long = withContext(Dispatchers.IO) {
        if (deltaMs <= 0L) return@withContext rowId
        ensureLegacyStatsMigrated(context)
        val dao = AppDatabase.get(context).playHistoryDao()
        if (rowId > 0L) {
            dao.addListenedMs(rowId, deltaMs)
            rowId
        } else {
            val now = System.currentTimeMillis()
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            dao.insert(
                PlayHistoryEntity(
                    trackUri = trackUri,
                    songId = songId,
                    playedAtMs = now,
                    hourOfDay = hour,
                    listenedMs = deltaMs,
                    playCount = 0
                )
            )
        }
    }

    suspend fun getAllTrackSummaries(context: Context): List<TrackListeningSummary> =
        withContext(Dispatchers.IO) {
            ensureLegacyStatsMigrated(context)
            AppDatabase.get(context).playHistoryDao().getAllTrackSummaries()
        }

    suspend fun getTrackSummariesSince(context: Context, sinceMs: Long): List<TrackListeningSummary> =
        withContext(Dispatchers.IO) {
            ensureLegacyStatsMigrated(context)
            AppDatabase.get(context).playHistoryDao().getTrackSummariesSince(sinceMs)
        }

    suspend fun getTotalListeningTimeMs(context: Context): Long =
        withContext(Dispatchers.IO) {
            ensureLegacyStatsMigrated(context)
            // Sumamos solo filas con trackUri != '' para no duplicar las filas de distribución horaria legacy
            val summaries = AppDatabase.get(context).playHistoryDao().getAllTrackSummaries()
            summaries.sumOf { it.totalListenedMs }
        }

    suspend fun getHourlyListening(context: Context): LongArray =
        withContext(Dispatchers.IO) {
            ensureLegacyStatsMigrated(context)
            val rows = AppDatabase.get(context).playHistoryDao().getHourlyListening()
            val result = LongArray(24) { 0L }
            for (row in rows) {
                if (row.hourOfDay in 0..23) {
                    result[row.hourOfDay] = row.totalListenedMs
                }
            }
            result
        }

    suspend fun getPlayCountForTrack(context: Context, trackUri: String): Int =
        withContext(Dispatchers.IO) {
            ensureLegacyStatsMigrated(context)
            AppDatabase.get(context).playHistoryDao().getPlayCountForTrack(trackUri)
        }

    suspend fun resetAllStats(context: Context) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        AppDatabase.get(appCtx).playHistoryDao().clearAll()
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .putBoolean(KEY_MIGRATED_V6, true)
            .apply()
        migrationChecked = true
    }
}
