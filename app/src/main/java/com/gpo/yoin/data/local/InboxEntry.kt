package com.gpo.yoin.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.gpo.yoin.shared.inbox.InboxWords
import kotlinx.coroutines.flow.Flow

/**
 * One thing kept in the Inbox (收件箱, docs/design.md › Inbox): a song or an album the listener wants to hear
 * later, from whichever service or link it came from. Local to this device only (owner 2026-12-04: the Inbox
 * never syncs); nothing in cloud sync or backup export reads this table.
 *
 * A row outlives its time in the list: [state] says whether it is still listed ([STATE_INBOX]), went to a
 * library ([STATE_LIBRARY]), rolled off the bottom of a full Inbox ([STATE_EVICTED]), was archived on the
 * unlimited Inbox ([STATE_ARCHIVED]: kept, shown under 已归档 and found by search) or archived on the free one
 * ([STATE_DISCARDED]: gone for good from the listener's view, kept only as a date for 回响). One deleted by hand
 * ([STATE_DELETED]) is a row only until its Undo is over. [addedAt] (when it was
 * first found) stays put, so 回响 / Echoes can say "N years ago today · you found"; [listedAt] is its place in the
 * list, newest first, and moves to now when the same thing is added again.
 */
@Entity(
    tableName = "inbox_entries",
    indices = [
        Index(value = ["dedupeKey"], name = "index_inbox_entries_dedupeKey", unique = true),
        Index(value = ["state", "listedAt"], name = "index_inbox_entries_state_listedAt"),
    ],
)
data class InboxEntryRow(
    /** A random UUID. */
    @PrimaryKey val id: String,
    /** [com.gpo.yoin.data.inbox.InboxKind.token]: "song", "album", "playlist" or "artist". */
    val kind: String,
    val title: String,
    val artist: String,
    /** The album a song is on; null for an album. */
    val album: String?,
    /** A public cover URL (a link's artwork, Spotify / Apple Music covers); never one carrying credentials. */
    val artworkUrl: String?,
    /** [com.gpo.yoin.data.model.CoverRef.toStorageKey] in [coverProfileId]'s service (a Subsonic cover id). */
    val coverKey: String?,
    val coverProfileId: String?,
    val isrc: String?,
    /** An album's EAN / UPC (a scanned barcode). */
    val upc: String?,
    val durationSec: Int?,
    /** [com.gpo.yoin.data.inbox.InboxOrigin.token]: how it came in. */
    val origin: String,
    /** The service a shared or copied link came from, as named on the row ("Spotify", "QQ 音乐"). */
    val originService: String?,
    /** The provider [originId] belongs to, when it came from one of the listener's accounts. */
    val originProvider: String?,
    /** Raw id in [originProvider]'s namespace. */
    val originId: String?,
    /** Kind, title and artist folded ([com.gpo.yoin.data.inbox.InboxDedupe]): the same thing added twice is one row. */
    val dedupeKey: String,
    val state: String,
    val addedAt: Long,
    val listedAt: Long,
    val updatedAt: Long,
    /**
     * The music link a shared entry came from, as its canonical URL (`YoinMusicLink.canonicalUrl`): what the
     * same link shared again is found by, and what a link not read yet is read from later. Null otherwise.
     */
    val linkUrl: String? = null,
) {
    companion object {
        const val STATE_INBOX = "inbox"
        const val STATE_LIBRARY = "library"
        const val STATE_EVICTED = "evicted"
        const val STATE_ARCHIVED = "archived"
        const val STATE_DISCARDED = "discarded"
        const val STATE_DELETED = "deleted"
    }
}

/**
 * Where an entry is found in one of the listener's accounts: its own id there, the title and the line that
 * told it apart, and whether that library already has it. [state] is [STATE_FOUND] or [STATE_NOT_FOUND]; an
 * account with no row yet hasn't been searched.
 */
@Entity(
    tableName = "inbox_matches",
    primaryKeys = ["entryId", "profileId"],
)
data class InboxMatchRow(
    val entryId: String,
    val profileId: String,
    val provider: String,
    val state: String,
    /** Raw id in [provider]'s namespace; null when not found. */
    val mediaId: String?,
    val title: String?,
    /** A song's album as that account has it; an album's artist. */
    val detail: String?,
    val year: Int?,
    val trackCount: Int?,
    val inLibrary: Boolean,
    val checkedAt: Long,
) {
    companion object {
        const val STATE_FOUND = "found"
        const val STATE_NOT_FOUND = "not_found"
    }
}

/** An entry the Inbox's search found by the words in its pictures, and those words. */
data class InboxImageText(val entryId: String, val text: String?)

@Dao
interface InboxDao {

    /** The list, newest first. */
    @Query("SELECT * FROM inbox_entries WHERE state = 'inbox' ORDER BY listedAt DESC, addedAt DESC")
    fun observeListed(): Flow<List<InboxEntryRow>>

    @Query(
        "SELECT m.* FROM inbox_matches m JOIN inbox_entries e ON e.id = m.entryId WHERE e.state = 'inbox'",
    )
    fun observeListedMatches(): Flow<List<InboxMatchRow>>

    @Query("SELECT * FROM inbox_entries WHERE state = 'inbox' ORDER BY listedAt ASC, addedAt ASC")
    suspend fun listedOldestFirst(): List<InboxEntryRow>

    @Query("SELECT * FROM inbox_entries WHERE state = 'inbox' ORDER BY listedAt DESC, addedAt DESC")
    suspend fun listed(): List<InboxEntryRow>

    /** The unlimited Inbox's archive, the most recently archived first. */
    @Query("SELECT * FROM inbox_entries WHERE state = 'archived' ORDER BY updatedAt DESC")
    fun observeArchived(): Flow<List<InboxEntryRow>>

    @Query("SELECT * FROM inbox_entries WHERE state = 'archived'")
    suspend fun archived(): List<InboxEntryRow>

    @Query("SELECT * FROM inbox_entries WHERE id = :id")
    suspend fun byId(id: String): InboxEntryRow?

    @Query("SELECT * FROM inbox_entries WHERE dedupeKey = :key")
    suspend fun byDedupeKey(key: String): InboxEntryRow?

    /** The entry a link was kept as: the listed one first, else the one touched last. */
    @Query(
        "SELECT * FROM inbox_entries WHERE linkUrl = :url ORDER BY (state = 'inbox') DESC, updatedAt DESC LIMIT 1",
    )
    suspend fun byLinkUrl(url: String): InboxEntryRow?

    /** Listed entries kept from a link whose title isn't read yet, oldest first. */
    @Query("SELECT * FROM inbox_entries WHERE state = 'inbox' AND linkUrl IS NOT NULL AND title = '' ORDER BY listedAt ASC")
    suspend fun listedPendingLinks(): List<InboxEntryRow>

    /** Every entry ever kept, listed or not: 回响's "you found" days. */
    @Query("SELECT * FROM inbox_entries")
    suspend fun all(): List<InboxEntryRow>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: InboxEntryRow)

    @Upsert
    suspend fun upsert(row: InboxEntryRow)

    @Query("UPDATE inbox_entries SET state = :state, updatedAt = :now WHERE id = :id")
    suspend fun setState(id: String, state: String, now: Long)

    @Query("SELECT id FROM inbox_entries WHERE state = 'deleted'")
    suspend fun deletedIds(): List<String>

    @Query("DELETE FROM inbox_entries WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM inbox_matches WHERE entryId = :entryId")
    suspend fun matches(entryId: String): List<InboxMatchRow>

    @Upsert
    suspend fun upsertMatch(row: InboxMatchRow)

    @Query("DELETE FROM inbox_matches WHERE entryId = :entryId")
    suspend fun deleteMatches(entryId: String)

    @Query("DELETE FROM inbox_matches WHERE profileId = :profileId")
    suspend fun deleteMatchesOfProfile(profileId: String)

    @Query("DELETE FROM inbox_matches WHERE profileId NOT IN (:profileIds)")
    suspend fun deleteMatchesOfOtherProfiles(profileIds: List<String>)

    @Query("SELECT EXISTS(SELECT 1 FROM inbox_playlists WHERE entryId = :entryId)")
    suspend fun hasPlaylist(entryId: String): Boolean

    @Query("SELECT * FROM inbox_playlists WHERE entryId = :entryId")
    suspend fun playlist(entryId: String): InboxPlaylistRow?

    @Query("SELECT * FROM inbox_playlists WHERE entryId = :entryId")
    fun observePlaylist(entryId: String): Flow<InboxPlaylistRow?>

    /** Which of the listed entries have songs kept (a playlist read whole, a list split from text). */
    @Query(
        "SELECT p.entryId FROM inbox_playlists p JOIN inbox_entries e ON e.id = p.entryId WHERE e.state = 'inbox'",
    )
    fun observeListedPlaylistIds(): Flow<List<String>>

    @Upsert
    suspend fun upsertPlaylist(row: InboxPlaylistRow)

    @Query("DELETE FROM inbox_playlists WHERE entryId = :entryId")
    suspend fun deletePlaylist(entryId: String)

    @Query(
        "SELECT pm.* FROM inbox_playlist_matches pm JOIN inbox_entries e ON e.id = pm.entryId WHERE e.state = 'inbox'",
    )
    fun observeListedPlaylistMatches(): Flow<List<InboxPlaylistMatchRow>>

    @Query("SELECT * FROM inbox_playlist_matches WHERE entryId = :entryId")
    fun observePlaylistMatches(entryId: String): Flow<List<InboxPlaylistMatchRow>>

    @Query("SELECT * FROM inbox_playlist_matches WHERE entryId = :entryId")
    suspend fun playlistMatches(entryId: String): List<InboxPlaylistMatchRow>

    @Query("SELECT * FROM inbox_playlist_matches WHERE entryId = :entryId AND profileId = :profileId")
    suspend fun playlistMatch(entryId: String, profileId: String): InboxPlaylistMatchRow?

    @Upsert
    suspend fun upsertPlaylistMatch(row: InboxPlaylistMatchRow)

    @Query("DELETE FROM inbox_playlist_matches WHERE entryId = :entryId")
    suspend fun deletePlaylistMatches(entryId: String)

    @Query("DELETE FROM inbox_playlist_matches WHERE profileId = :profileId")
    suspend fun deletePlaylistMatchesOfProfile(profileId: String)

    @Query("DELETE FROM inbox_playlist_matches WHERE profileId NOT IN (:profileIds)")
    suspend fun deletePlaylistMatchesOfOtherProfiles(profileIds: List<String>)

    // ── The audio an entry carries itself (Inbox phase 2) ─────────────────────────────────────────────

    @Query("SELECT * FROM inbox_originals WHERE entryId = :entryId")
    suspend fun original(entryId: String): InboxOriginalRow?

    @Query("SELECT * FROM inbox_originals WHERE entryId = :entryId")
    fun observeOriginal(entryId: String): Flow<InboxOriginalRow?>

    /** The originals of the listed entries. */
    @Query(
        "SELECT o.* FROM inbox_originals o JOIN inbox_entries e ON e.id = o.entryId WHERE e.state = 'inbox'",
    )
    fun observeListedOriginals(): Flow<List<InboxOriginalRow>>

    @Query("SELECT * FROM inbox_originals")
    suspend fun originals(): List<InboxOriginalRow>

    @Upsert
    suspend fun upsertOriginal(row: InboxOriginalRow)

    @Query("DELETE FROM inbox_originals WHERE entryId = :entryId")
    suspend fun deleteOriginal(entryId: String)

    @Query("UPDATE inbox_originals SET expiredAt = :at WHERE entryId = :entryId")
    suspend fun setOriginalExpired(entryId: String, at: Long?)

    // ── Screenshots and photos kept in the Inbox (YOI-97): an entry's pictures, one or several (YOI-226) ──

    /** The picture [id]. */
    @Query("SELECT * FROM inbox_images WHERE id = :id")
    suspend fun image(id: String): InboxImageRow?

    /** Every picture of [entryId] in its order, the ones just taken out too ([InboxImageRow.takenOutAt]). */
    @Query("SELECT * FROM inbox_images WHERE entryId = :entryId ORDER BY position ASC, id ASC")
    suspend fun imagesOf(entryId: String): List<InboxImageRow>

    @Query("SELECT * FROM inbox_images WHERE entryId = :entryId ORDER BY position ASC, id ASC")
    fun observeImagesOf(entryId: String): Flow<List<InboxImageRow>>

    /** The images of the listed entries. */
    @Query(
        "SELECT i.* FROM inbox_images i JOIN inbox_entries e ON e.id = i.entryId WHERE e.state = 'inbox' " +
            "ORDER BY i.entryId ASC, i.position ASC, i.id ASC",
    )
    fun observeListedImages(): Flow<List<InboxImageRow>>

    /** The images of the archived entries. */
    @Query(
        "SELECT i.* FROM inbox_images i JOIN inbox_entries e ON e.id = i.entryId WHERE e.state = 'archived' " +
            "ORDER BY i.entryId ASC, i.position ASC, i.id ASC",
    )
    fun observeArchivedImages(): Flow<List<InboxImageRow>>

    @Query("SELECT * FROM inbox_images")
    suspend fun images(): List<InboxImageRow>

    /**
     * Pictures of listed entries whose text isn't read yet, or whose names haven't been looked for yet: the oldest
     * entry's first, in their order.
     */
    @Query(
        "SELECT i.* FROM inbox_images i JOIN inbox_entries e ON e.id = i.entryId WHERE e.state = 'inbox' AND i.takenOutAt IS NULL " +
            "AND (i.textState = 'pending' OR (i.textState = 'read' AND i.songsState = 'pending')) ORDER BY e.listedAt ASC, i.position ASC",
    )
    suspend fun listedImagesToWork(): List<InboxImageRow>

    @Query("UPDATE inbox_images SET textState = 'pending' WHERE textState = 'failed' OR textState = 'waiting'")
    suspend fun retryFailedImages()

    @Query("UPDATE inbox_images SET textState = 'pending' WHERE textState = 'waiting'")
    suspend fun retryWaitingImages()

    /** An entry's pictures read again if their last read failed or waited for the recognizers; how many were. */
    @Query("UPDATE inbox_images SET textState = 'pending' WHERE entryId = :entryId AND (textState = 'failed' OR textState = 'waiting')")
    suspend fun retryImages(entryId: String): Int

    /** The look-ups no account answered, tried again (with the names already picked out). */
    @Query("UPDATE inbox_images SET songsState = 'pending' WHERE songsState = 'unreached'")
    suspend fun retryUnreachedImages(): Int

    @Query("UPDATE inbox_images SET songsState = 'pending' WHERE entryId = :entryId AND songsState = 'unreached'")
    suspend fun retryUnreachedImages(entryId: String): Int

    /** The names of an entry's pictures looked for again (what was found and done by hand stays until the new answer). */
    @Query("UPDATE inbox_images SET songsState = 'pending' WHERE entryId = :entryId AND textState = 'read'")
    suspend fun lookAgainImages(entryId: String): Int

    /** The pictures with the bytes [hash], wherever they are kept. */
    @Query("SELECT * FROM inbox_images WHERE contentHash = :hash AND takenOutAt IS NULL")
    suspend fun imagesByHash(hash: String): List<InboxImageRow>

    @Upsert
    suspend fun upsertImageRow(row: InboxImageRow)

    /** A picture's row, its entry's words in the search's index ([InboxImageWordsRow]) kept in step. */
    @Transaction
    suspend fun upsertImage(row: InboxImageRow) {
        upsertImageRow(row)
        indexImageWords(row.entryId)
    }

    @Query("DELETE FROM inbox_images WHERE id = :id")
    suspend fun deleteImageRow(id: String)

    @Transaction
    suspend fun deleteImage(id: String) {
        val entryId = image(id)?.entryId ?: return
        deleteImageRow(id)
        indexImageWords(entryId)
        if (imagesOf(entryId).isEmpty()) deleteCopiedOf(entryId)
    }

    @Query("DELETE FROM inbox_images WHERE entryId = :entryId")
    suspend fun deleteImageRowsOf(entryId: String)

    @Transaction
    suspend fun deleteImagesOf(entryId: String) {
        deleteImageRowsOf(entryId)
        deleteImageWords(entryId)
        deleteCopiedOf(entryId)
    }

    // ── What was copied in another app and brought back to the pictures (YOI-226) ───────────────────────

    @Query("SELECT * FROM inbox_copied WHERE entryId = :entryId ORDER BY at ASC, position ASC, id ASC")
    fun observeCopied(entryId: String): Flow<List<InboxCopiedRow>>

    @Query("SELECT * FROM inbox_copied WHERE entryId = :entryId ORDER BY at ASC, position ASC, id ASC")
    suspend fun copiedOf(entryId: String): List<InboxCopiedRow>

    @Query("SELECT * FROM inbox_copied WHERE id = :id")
    suspend fun copied(id: String): InboxCopiedRow?

    /** Every entry something of this [kind] was brought back to. */
    @Query("SELECT DISTINCT entryId FROM inbox_copied WHERE kind = :kind")
    suspend fun entriesWithCopied(kind: String): List<String>

    @Upsert
    suspend fun upsertCopied(rows: List<InboxCopiedRow>)

    @Query("UPDATE inbox_copied SET contentJson = :contentJson WHERE id = :id")
    suspend fun setCopiedContent(id: String, contentJson: String)

    @Query("DELETE FROM inbox_copied WHERE id IN (:ids)")
    suspend fun deleteCopied(ids: List<String>)

    @Query("DELETE FROM inbox_copied WHERE entryId = :entryId")
    suspend fun deleteCopiedOf(entryId: String)

    @Query("UPDATE inbox_images SET takenOutAt = :at WHERE id = :id")
    suspend fun setImageTakenOutRow(id: String, at: Long?)

    /** The picture [id] taken out of its entry ([at]), or put back (null). */
    @Transaction
    suspend fun setImageTakenOut(id: String, at: Long?) {
        val entryId = image(id)?.entryId ?: return
        setImageTakenOutRow(id, at)
        indexImageWords(entryId)
    }

    @Query(
        "UPDATE inbox_images SET textState = :state, text = :text, linesJson = :linesJson, readAt = :at, " +
            "songsState = 'pending', songsJson = :songsJson, checkedAt = NULL, namesBy = NULL, namesJson = NULL WHERE id = :id",
    )
    suspend fun setImageTextRow(id: String, state: String, text: String?, linesJson: String?, at: Long, songsJson: String?)

    /** [songsJson]: the songs that outlive a new reading (the listener's own). */
    @Transaction
    suspend fun setImageText(id: String, state: String, text: String?, linesJson: String?, at: Long, songsJson: String? = null) {
        val entryId = image(id)?.entryId ?: return
        setImageTextRow(id, state, text, linesJson, at, songsJson)
        indexImageWords(entryId)
    }

    @Query("UPDATE inbox_images SET songsState = :state, songsJson = :songsJson, checkedAt = :at WHERE id = :id")
    suspend fun setImageSongs(id: String, state: String, songsJson: String?, at: Long)

    /** The songs alone: whether the names still have to be looked for doesn't change. */
    @Query("UPDATE inbox_images SET songsJson = :songsJson WHERE id = :id")
    suspend fun setImageSongsOnly(id: String, songsJson: String?)

    @Query("UPDATE inbox_images SET namesBy = :namesBy, namesJson = :namesJson WHERE id = :id")
    suspend fun setImageNames(id: String, namesBy: String?, namesJson: String?)

    /** 清除识别结果: back to not read, so it is read again (or left, if the listener only wanted it gone). */
    @Query(
        "UPDATE inbox_images SET textState = :state, text = NULL, linesJson = NULL, readAt = NULL, " +
            "songsState = 'pending', songsJson = :songsJson, checkedAt = NULL, namesBy = NULL, namesJson = NULL WHERE id = :id",
    )
    suspend fun clearImageReadingRow(id: String, state: String, songsJson: String?)

    /** [songsJson]: the songs that stay (the listener's own). */
    @Transaction
    suspend fun clearImageReading(id: String, state: String, songsJson: String? = null) {
        val entryId = image(id)?.entryId ?: return
        clearImageReadingRow(id, state, songsJson)
        indexImageWords(entryId)
    }

    // ── The words in the pictures, as the Inbox's search finds them (YOI-97) ─────────────────────────────

    @Insert
    suspend fun insertImageWords(row: InboxImageWordsRow)

    @Query("DELETE FROM inbox_image_words WHERE entryId = :entryId")
    suspend fun deleteImageWords(entryId: String)

    /** [entryId]'s words in the index: the ones read off its pictures now, or none. */
    suspend fun indexImageWords(entryId: String) {
        deleteImageWords(entryId)
        val words = InboxWords.document(imageText(entryId))
        if (words.isNotEmpty()) insertImageWords(InboxImageWordsRow(entryId, words))
    }

    @Query(
        "SELECT entryId, text FROM inbox_images WHERE text IS NOT NULL AND text != '' AND takenOutAt IS NULL " +
            "ORDER BY entryId ASC, position ASC, id ASC",
    )
    suspend fun imageTexts(): List<InboxImageText>

    @Query(
        "SELECT text FROM inbox_images WHERE entryId = :entryId AND text IS NOT NULL AND text != '' AND takenOutAt IS NULL " +
            "ORDER BY position ASC, id ASC",
    )
    suspend fun imageTextsOf(entryId: String): List<String>

    /** What was read off [entryId]'s pictures, one after the other; null when nothing was. */
    suspend fun imageText(entryId: String): String? = imageTextsOf(entryId).takeIf { it.isNotEmpty() }?.joinToString("\n")

    @Query("SELECT entryId, words FROM inbox_image_words")
    suspend fun imageWords(): List<InboxImageWordsRow>

    /**
     * Works out again the words an older Yoin put in the index another way than [InboxWords.document] does now (its
     * fold didn't pair simplified and traditional Chinese). The ones that are as they should be aren't written.
     */
    @Transaction
    suspend fun refreshImageWords() {
        val stored = imageWords().associate { it.entryId to it.words }
        imageTexts().groupBy({ it.entryId }, { it.text }).forEach { (entryId, texts) ->
            if (stored[entryId].orEmpty() != InboxWords.document(texts.joinToString("\n"))) indexImageWords(entryId)
        }
    }

    @Query("SELECT entryId FROM inbox_image_words WHERE inbox_image_words MATCH :match")
    suspend fun entriesWithImageWords(match: String): List<String>

    /**
     * The entries whose pictures' words hold [match] (`InboxWords.ftsMatch`), with what was read off them; listed and
     * archived ones (the search narrows the archive too).
     */
    @Transaction
    suspend fun searchImageWords(match: String): List<InboxImageText> =
        entriesWithImageWords(match).map { InboxImageText(it, imageText(it)) }

    /** Changes whenever any entry does (Room re-runs it on each write). */
    @Query("SELECT COUNT(*) + IFNULL(MAX(updatedAt), 0) FROM inbox_entries")
    fun changes(): Flow<Long>
}
