package com.example.lume.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

data class TrackListeningSummary(
    val trackUri: String,
    val totalListenedMs: Long,
    val totalPlays: Int
)

data class HourListeningSummary(
    val hourOfDay: Int,
    val totalListenedMs: Long
)

@Dao
interface PlayHistoryDao {
    @Insert
    suspend fun insert(event: PlayHistoryEntity): Long

    @Insert
    suspend fun insertAll(events: List<PlayHistoryEntity>)

    @Query("UPDATE play_history SET listenedMs = listenedMs + :deltaMs WHERE id = :id")
    suspend fun addListenedMs(id: Long, deltaMs: Long)

    @Query("SELECT COALESCE(SUM(listenedMs), 0) FROM play_history")
    suspend fun getTotalListeningTimeMs(): Long

    @Query("SELECT COALESCE(SUM(listenedMs), 0) FROM play_history WHERE playedAtMs >= :sinceMs")
    suspend fun getTotalListeningTimeSince(sinceMs: Long): Long

    @Query(
        """
        SELECT trackUri,
               COALESCE(SUM(listenedMs), 0) AS totalListenedMs,
               COALESCE(SUM(playCount), 0) AS totalPlays
        FROM play_history
        WHERE trackUri != ''
        GROUP BY trackUri
        """
    )
    suspend fun getAllTrackSummaries(): List<TrackListeningSummary>

    @Query(
        """
        SELECT trackUri,
               COALESCE(SUM(listenedMs), 0) AS totalListenedMs,
               COALESCE(SUM(playCount), 0) AS totalPlays
        FROM play_history
        WHERE trackUri != '' AND playedAtMs >= :sinceMs
        GROUP BY trackUri
        """
    )
    suspend fun getTrackSummariesSince(sinceMs: Long): List<TrackListeningSummary>

    @Query(
        """
        SELECT hourOfDay, COALESCE(SUM(listenedMs), 0) AS totalListenedMs
        FROM play_history
        WHERE hourOfDay BETWEEN 0 AND 23
        GROUP BY hourOfDay
        """
    )
    suspend fun getHourlyListening(): List<HourListeningSummary>

    @Query(
        """
        SELECT hourOfDay, COALESCE(SUM(listenedMs), 0) AS totalListenedMs
        FROM play_history
        WHERE hourOfDay BETWEEN 0 AND 23 AND playedAtMs >= :sinceMs
        GROUP BY hourOfDay
        """
    )
    suspend fun getHourlyListeningSince(sinceMs: Long): List<HourListeningSummary>

    @Query("SELECT COALESCE(SUM(playCount), 0) FROM play_history WHERE trackUri = :trackUri")
    suspend fun getPlayCountForTrack(trackUri: String): Int

    @Query("SELECT COUNT(*) FROM play_history")
    suspend fun countEvents(): Int

    @Query("DELETE FROM play_history")
    suspend fun clearAll()
}
