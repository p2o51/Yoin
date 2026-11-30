package com.gpo.yoin.data.local

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 回响 / Echoes' reads of Yoin's own play history, every account's (like the memory ledger: every account's
 * listening is the same listener's): what was played on this month-day in a past year, one row per album.
 */
@Dao
interface EchoesDao {

    /** The first play Yoin logged (epoch ms); null with none. */
    @Query("SELECT MIN(playedAt) FROM play_history")
    suspend fun firstPlayAt(): Long?

    /** Each album's plays in [from, to) (epoch ms), with its name, artist and cover from the latest one. */
    @Query(
        "SELECT profileId, provider, albumId, album AS albumName, artist, coverArtId, COUNT(*) AS plays, " +
            "MAX(playedAt) AS lastAt FROM play_history " +
            "WHERE playedAt >= :from AND playedAt < :to AND albumId != '' GROUP BY profileId, provider, albumId",
    )
    suspend fun albumPlays(from: Long, to: Long): List<EchoPlayRow>

    /** Changes with every play logged (Room re-runs it on each write to play_history). */
    @Query("SELECT COUNT(*) + IFNULL(MAX(playedAt), 0) FROM play_history")
    fun playChanges(): Flow<Long>
}

data class EchoPlayRow(
    val profileId: String,
    val provider: String,
    /** As stored: [com.gpo.yoin.data.model.MediaId.storedRawId] turns it into the raw id. */
    val albumId: String,
    val albumName: String,
    val artist: String,
    val coverArtId: String?,
    val plays: Int,
    val lastAt: Long,
)
