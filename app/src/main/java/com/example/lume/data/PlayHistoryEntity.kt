package com.example.lume.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "play_history",
    indices = [
        Index(value = ["playedAtMs"]),
        Index(value = ["trackUri"]),
        Index(value = ["songId"]),
        Index(value = ["hourOfDay"])
    ]
)
data class PlayHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackUri: String,
    val songId: String = "",
    val playedAtMs: Long,
    val hourOfDay: Int,
    val listenedMs: Long,
    val playCount: Int = 1
)
