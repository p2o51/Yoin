package com.gpo.yoin.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.gpo.yoin.data.model.MediaId
import kotlinx.coroutines.flow.Flow

/**
 * The release date of every album in an account's library, at the precision the service gives (回响 / Echoes,
 * docs/design.md): what lets Home's 回响 find today's anniversaries with one indexed read, no
 * network. Filled in the background ([com.gpo.yoin.data.echoes.LibraryAlbumDateBackfill]) and by Spotify's
 * library sync, which reads the dates anyway. Only rows with a [day] take part in an anniversary.
 */
@Entity(
    tableName = "library_album_dates",
    primaryKeys = ["profileId", "provider", "albumId"],
    indices = [Index(value = ["month", "day"], name = "index_library_album_dates_month_day")],
)
data class LibraryAlbumDate(
    val profileId: String,
    @ColumnInfo(defaultValue = MediaId.PROVIDER_SUBSONIC)
    val provider: String,
    /** Raw id in [provider]'s namespace (what opens the album). */
    val albumId: String,
    val name: String,
    val artist: String,
    /** [com.gpo.yoin.data.model.CoverRef.toStorageKey]; null when the service gives none. */
    val coverKey: String?,
    val year: Int,
    val month: Int?,
    val day: Int?,
    /** When the row was last written from the service's list (epoch ms). */
    val updatedAt: Long,
)

@Dao
interface LibraryAlbumDateDao {

    /** Day-precise rows in [month] on any of [days] (one month-day, or Feb 28 and 29 on a common year's Feb 28). */
    @Query("SELECT * FROM library_album_dates WHERE month = :month AND day IN (:days)")
    suspend fun onMonthDays(month: Int, days: List<Int>): List<LibraryAlbumDate>

    /** Every day-precise row: the empty day's look ahead to the next anniversary. */
    @Query("SELECT * FROM library_album_dates WHERE day IS NOT NULL")
    suspend fun dayPrecise(): List<LibraryAlbumDate>

    @Query("SELECT COUNT(*) FROM library_album_dates WHERE profileId = :profileId AND provider = :provider")
    suspend fun count(profileId: String, provider: String): Int

    /** Whether [profileId]'s library listed [albumId] when it was last read. */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM library_album_dates " +
            "WHERE profileId = :profileId AND provider = :provider AND albumId = :albumId)",
    )
    suspend fun holds(profileId: String, provider: String, albumId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rows: List<LibraryAlbumDate>)

    @Query("DELETE FROM library_album_dates WHERE profileId = :profileId AND provider = :provider AND updatedAt < :before")
    suspend fun deleteOlder(profileId: String, provider: String, before: Long)

    @Query("DELETE FROM library_album_dates WHERE profileId NOT IN (:profileIds)")
    suspend fun deleteOtherProfiles(profileIds: List<String>)

    /**
     * One account's whole library as just read: [rows] written at [now], and every row of the account the read
     * didn't list (an album since removed from the library) dropped.
     */
    @Transaction
    suspend fun replaceLibrary(profileId: String, provider: String, rows: List<LibraryAlbumDate>, now: Long) {
        rows.chunked(UPSERT_CHUNK).forEach { upsert(it) }
        deleteOlder(profileId, provider, now)
    }

    /** Changes whenever any row does (Room re-runs it on each write): what refreshes 回响. */
    @Query("SELECT COUNT(*) + IFNULL(MAX(updatedAt), 0) FROM library_album_dates")
    fun changes(): Flow<Long>

    private companion object {
        const val UPSERT_CHUNK = 500
    }
}
