package com.gpo.yoin.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Read-only queries for the memory ledger (Home's Memories grid and the All Memories page): every
 * account's writings and scores at once. These are the only reads in the app that are NOT scoped by
 * profile, on purpose: every account's memories count as the same listener's (owner 2026-11-08, as in
 * #178). Nothing here writes; edits keep going through each table's own DAO.
 */
@Dao
interface MemoryLedgerDao {

    @Query("SELECT * FROM album_notes")
    suspend fun albumNotes(): List<AlbumNote>

    /** Song notes with the album their track belongs to: the track→album link, else a Yoin play of it. */
    @Query(
        "SELECT n.*, COALESCE(l.albumId, (" +
            "SELECT ph.albumId FROM play_history ph WHERE ph.profileId = n.profileId AND ph.provider = n.provider " +
            "AND ph.songId = n.trackId AND ph.albumId != '' LIMIT 1)) AS linkedAlbumId " +
            "FROM song_notes n LEFT JOIN track_album_links l " +
            "ON l.profileId = n.profileId AND l.provider = n.provider AND l.trackId = n.trackId",
    )
    suspend fun songNotes(): List<LedgerSongNoteRow>

    @Query("SELECT * FROM album_ratings")
    suspend fun albumRatings(): List<AlbumRating>

    /** Rated tracks (a cleared score keeps its row with a null rating: left out), with their album. */
    @Query(
        "SELECT r.profileId AS profileId, r.provider AS provider, r.songId AS songId, r.rating AS rating, " +
            "r.updatedAt AS updatedAt, COALESCE(l.albumId, (" +
            "SELECT ph.albumId FROM play_history ph WHERE ph.profileId = r.profileId AND ph.provider = r.provider " +
            "AND ph.songId = r.songId AND ph.albumId != '' LIMIT 1)) AS linkedAlbumId, " +
            // The song's name: from a Yoin play of it, else from a note on it.
            "COALESCE((SELECT ph.title FROM play_history ph WHERE ph.profileId = r.profileId " +
            "AND ph.provider = r.provider AND ph.songId = r.songId AND ph.title != '' LIMIT 1), " +
            "(SELECT n.title FROM song_notes n WHERE n.profileId = r.profileId AND n.provider = r.provider " +
            "AND n.trackId = r.songId AND n.title != '' LIMIT 1)) AS title " +
            "FROM local_ratings r LEFT JOIN track_album_links l " +
            "ON l.profileId = r.profileId AND l.provider = r.provider AND l.trackId = r.songId " +
            "WHERE r.rating IS NOT NULL",
    )
    suspend fun trackRatings(): List<LedgerTrackRatingRow>

    @Query("SELECT * FROM album_memory_titles")
    suspend fun titles(): List<AlbumMemoryTitle>

    /** Every account's live album links: a linked release counts as one album ([com.gpo.yoin.data.memory.memoryLedgerStats]). */
    @Query("SELECT * FROM album_links WHERE state = 'linked'")
    suspend fun albumLinks(): List<AlbumLink>

    /** The AI's titles for album memories, every account's: what search matches when the listener gave none. */
    @Query(
        "SELECT profileId, provider, entityId AS albumId, title FROM memory_copy_cache " +
            "WHERE entityType = '" + MemoryCopyCache.ENTITY_ALBUM + "' AND title IS NOT NULL AND title != ''",
    )
    suspend fun aiTitles(): List<LedgerAiTitleRow>

    /** What Yoin's own plays know about each album: its name, artist and cover, from the latest play. */
    @Query(
        "SELECT profileId, provider, albumId, album AS albumName, artist, coverArtId, MAX(playedAt) AS playedAt " +
            "FROM play_history WHERE albumId != '' GROUP BY profileId, provider, albumId",
    )
    suspend fun albumFacts(): List<LedgerAlbumFactRow>

    /**
     * Changes whenever any table the ledger reads does (Room re-runs it on each write to them), so the
     * ledger can reload: the memories themselves, and what names their albums (a track's album link, a
     * play). The value itself means nothing.
     */
    @Query(
        "SELECT (SELECT COUNT(*) + IFNULL(MAX(updatedAt), 0) FROM album_notes) + " +
            "(SELECT COUNT(*) + IFNULL(MAX(updatedAt), 0) FROM song_notes) + " +
            "(SELECT COUNT(*) + IFNULL(MAX(updatedAt), 0) FROM album_ratings) + " +
            "(SELECT COUNT(*) + IFNULL(MAX(updatedAt), 0) FROM local_ratings) + " +
            "(SELECT COUNT(*) + IFNULL(MAX(updatedAt), 0) FROM album_memory_titles) + " +
            "(SELECT COUNT(*) + IFNULL(MAX(updatedAt), 0) FROM track_album_links) + " +
            "(SELECT COUNT(*) + IFNULL(MAX(updatedAt), 0) FROM album_links) + " +
            "(SELECT COUNT(*) + IFNULL(MAX(playedAt), 0) FROM play_history)",
    )
    fun changes(): Flow<Long>
}

data class LedgerSongNoteRow(
    @Embedded val note: SongNote,
    val linkedAlbumId: String?,
)

data class LedgerTrackRatingRow(
    val profileId: String,
    val provider: String,
    val songId: String,
    val rating: Float?,
    val updatedAt: Long,
    val linkedAlbumId: String?,
    /** The song's name, when Yoin played it or a note names it. */
    val title: String? = null,
)

data class LedgerAiTitleRow(
    val profileId: String,
    val provider: String,
    /** As stored: [com.gpo.yoin.data.model.MediaId.storedRawId] turns it into the raw id. */
    val albumId: String,
    val title: String,
)

data class LedgerAlbumFactRow(
    val profileId: String,
    val provider: String,
    val albumId: String,
    val albumName: String,
    val artist: String,
    val coverArtId: String?,
    val playedAt: Long,
)
