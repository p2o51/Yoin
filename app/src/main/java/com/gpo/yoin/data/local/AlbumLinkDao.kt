package com.gpo.yoin.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Album links ([AlbumLink]) and what the link hint and the 链接到… picker read to find the listener's albums with
 * records: plays, album notes, album scores and reviews, and the songs noted or scored (with the album their track
 * belongs to, as [MemoryLedgerDao] finds it). Every read is one account's (profile + provider).
 */
@Dao
interface AlbumLinkDao {

    @Query("SELECT * FROM album_links WHERE profileId = :profileId AND provider = :provider")
    fun observe(profileId: String, provider: String): Flow<List<AlbumLink>>

    @Query("SELECT * FROM album_links WHERE profileId = :profileId AND provider = :provider")
    suspend fun forAccount(profileId: String, provider: String): List<AlbumLink>

    /** Every account's live links (the ledger counts a linked album once). */
    @Query("SELECT * FROM album_links WHERE state = 'linked'")
    suspend fun allLinked(): List<AlbumLink>

    @Upsert
    suspend fun upsert(rows: List<AlbumLink>)

    // ---- the listener's albums with records (one account)

    @Query(
        "SELECT albumId, album AS albumName, artist, coverArtId, COUNT(*) AS plays FROM play_history " +
            "WHERE profileId = :profileId AND provider = :provider AND albumId != '' GROUP BY albumId",
    )
    suspend fun playedAlbums(profileId: String, provider: String): List<AlbumLinkPlayedRow>

    @Query(
        "SELECT albumId, MAX(albumName) AS albumName, MAX(artist) AS artist, COUNT(*) AS notes FROM album_notes " +
            "WHERE profileId = :profileId AND provider = :provider AND TRIM(content) != '' GROUP BY albumId",
    )
    suspend fun notedAlbums(profileId: String, provider: String): List<AlbumLinkNotedRow>

    @Query(
        "SELECT albumId, rating, review FROM album_ratings WHERE profileId = :profileId AND provider = :provider " +
            "AND (rating > 0 OR (review IS NOT NULL AND TRIM(review) != ''))",
    )
    suspend fun ratedAlbums(profileId: String, provider: String): List<AlbumLinkRatedRow>

    /** Non-blank song notes, each with its song's name and album (the track→album link, else a Yoin play). */
    @Query(
        "SELECT COALESCE(l.albumId, (SELECT ph.albumId FROM play_history ph WHERE ph.profileId = n.profileId " +
            "AND ph.provider = n.provider AND ph.songId = n.trackId AND ph.albumId != '' LIMIT 1)) AS albumId, " +
            "n.title AS title FROM song_notes n LEFT JOIN track_album_links l " +
            "ON l.profileId = n.profileId AND l.provider = n.provider AND l.trackId = n.trackId " +
            "WHERE n.profileId = :profileId AND n.provider = :provider AND TRIM(n.content) != ''",
    )
    suspend fun notedSongs(profileId: String, provider: String): List<AlbumLinkSongRow>

    /** Scored songs (a cleared score keeps a null row: left out), each with its name and album. */
    @Query(
        "SELECT COALESCE(l.albumId, (SELECT ph.albumId FROM play_history ph WHERE ph.profileId = r.profileId " +
            "AND ph.provider = r.provider AND ph.songId = r.songId AND ph.albumId != '' LIMIT 1)) AS albumId, " +
            "COALESCE((SELECT ph.title FROM play_history ph WHERE ph.profileId = r.profileId " +
            "AND ph.provider = r.provider AND ph.songId = r.songId AND ph.title != '' LIMIT 1), " +
            "(SELECT n.title FROM song_notes n WHERE n.profileId = r.profileId AND n.provider = r.provider " +
            "AND n.trackId = r.songId AND n.title != '' LIMIT 1)) AS title " +
            "FROM local_ratings r LEFT JOIN track_album_links l " +
            "ON l.profileId = r.profileId AND l.provider = r.provider AND l.trackId = r.songId " +
            "WHERE r.profileId = :profileId AND r.provider = :provider AND r.rating IS NOT NULL",
    )
    suspend fun ratedSongs(profileId: String, provider: String): List<AlbumLinkSongRow>
}

data class AlbumLinkPlayedRow(
    val albumId: String,
    val albumName: String,
    val artist: String,
    val coverArtId: String?,
    val plays: Int,
)

data class AlbumLinkNotedRow(
    val albumId: String,
    val albumName: String?,
    val artist: String?,
    val notes: Int,
)

data class AlbumLinkRatedRow(
    val albumId: String,
    val rating: Float,
    val review: String?,
)

data class AlbumLinkSongRow(
    val albumId: String?,
    val title: String?,
)
