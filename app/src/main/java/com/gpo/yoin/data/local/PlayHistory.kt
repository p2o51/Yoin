package com.gpo.yoin.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

import com.gpo.yoin.data.model.MediaId

@Entity(
    tableName = "play_history",
    indices = [
        Index(
            value = ["profileId", "provider", "playedAt"],
            name = "index_play_history_profileId_provider_playedAt",
        ),
        // One song's and one album's plays. playedAt last keeps them in play order, so a read that takes one row of
        // several (LIMIT 1, a grouped name or cover) takes the same one as over the index above.
        Index(
            value = ["profileId", "provider", "songId", "playedAt"],
            name = "index_play_history_profileId_provider_songId_playedAt",
        ),
        Index(
            value = ["profileId", "provider", "albumId", "playedAt"],
            name = "index_play_history_profileId_provider_albumId_playedAt",
        ),
        // Every account's plays in a span of time (Echoes).
        Index(
            value = ["playedAt"],
            name = "index_play_history_playedAt",
        ),
    ],
)
data class PlayHistory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val songId: String,
    @ColumnInfo(defaultValue = "")
    val profileId: String = "",
    @ColumnInfo(defaultValue = MediaId.PROVIDER_SUBSONIC)
    val provider: String = MediaId.PROVIDER_SUBSONIC,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String,
    val coverArtId: String?,
    val playedAt: Long = System.currentTimeMillis(),
    val durationMs: Long,
    val completedPercent: Float,
)
