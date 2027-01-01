package com.gpo.yoin.data.notes

import com.gpo.yoin.data.local.MentionAlbumNoteRow
import com.gpo.yoin.data.local.MentionSongNoteRow
import com.gpo.yoin.data.local.MentionReviewRow
import com.gpo.yoin.data.local.NoteMentionDao
import com.gpo.yoin.data.memory.albumNoteEntryId
import com.gpo.yoin.data.memory.reviewEntryId
import com.gpo.yoin.data.memory.songNoteEntryId
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.memory.MemoryCopies
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.memory.MemoryLedgerKind
import com.gpo.yoin.shared.notes.MentionAccountRef
import com.gpo.yoin.shared.notes.MentionAccounts
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.MentionMatcher
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.shared.notes.NoteMention
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn

/*
 * Backlinks: for an album, track, or artist, every song note, album note, and album review that
 * mentions it, newest first: the same account's, and (YOI-100) another account's on this device whose
 * mention names this item on this account (a Spotify / Apple Music catalogue id, or an `acc` naming this
 * account, see [countsAcrossAccounts]). Mentions on the target's own provider match by id
 * (and by name on Spotify / Apple Music when ids differ); cross-provider mentions match by name
 * via [MentionMatcher]. Track mentions count toward their album, while writings directly on the
 * target page itself are excluded.
 */

/** What a 被提及 section is for. */
sealed interface BacklinkTarget {
    val id: MediaId

    /** [tracks]: the album's tracks, so a mention of one of them counts toward the album. */
    data class Album(
        override val id: MediaId,
        val title: String,
        val artist: String?,
        val tracks: List<BacklinkTrack> = emptyList(),
    ) : BacklinkTarget

    data class Track(
        override val id: MediaId,
        val title: String,
        val artist: String?,
        val album: String? = null,
    ) : BacklinkTarget

    data class Artist(override val id: MediaId, val name: String) : BacklinkTarget
}

data class BacklinkTrack(val id: MediaId, val title: String, val artist: String?)

/** Where a backlink was written. Tapping it opens that item's scrapbook. */
sealed interface BacklinkSource {
    /** The source's cover as Yoin's plays stored it (a CoverRef storage key); null when no play did. */
    val coverKey: String?

    /**
     * The account it was written in when that isn't the target's (YOI-100): its cover is that account's and
     * opening it switches there first. Null: the account in use.
     */
    val profileId: String?

    /** [albumId]: the album the track belongs to, when Yoin knows it (a play or a track→album link). */
    data class SongNote(
        val noteId: String,
        val trackId: MediaId,
        val trackTitle: String,
        val trackArtist: String,
        val positionMs: Long?,
        val albumId: MediaId?,
        override val coverKey: String? = null,
        override val profileId: String? = null,
    ) : BacklinkSource

    data class AlbumNote(
        val noteId: String,
        val albumId: MediaId,
        val albumName: String,
        val albumArtist: String,
        override val coverKey: String? = null,
        override val profileId: String? = null,
    ) : BacklinkSource

    /** [albumName] / [albumArtist]: as Yoin's plays or album notes know them; null when neither does. */
    data class Review(
        val albumId: MediaId,
        val albumName: String?,
        val albumArtist: String?,
        override val coverKey: String? = null,
        override val profileId: String? = null,
    ) : BacklinkSource
}

/**
 * One writing as the backlink query reads it. [editedAt]: when a note's words were last changed ([at] is when it
 * was written).
 */
data class BacklinkWriting(val source: BacklinkSource, val text: String, val at: Long, val editedAt: Long? = null)

/**
 * One 被提及 clipping: the writing, a one-line [snippet] (plain words, " · " between lines) and when it was
 * written. [mentions]: the mentions in it that point at the target (what the clipping marks).
 */
data class NoteBacklink(
    val source: BacklinkSource,
    val text: String,
    val snippet: String,
    val at: Long,
    val mentions: List<NoteMention>,
    /** Where the matching mentions' names sit in [snippet] (what the clipping marks). */
    val marks: List<IntRange> = emptyList(),
)

/**
 * The writings among [writings] that mention [target], newest first. Pure. [accountKey]: the key of the account
 * the target belongs to (YOI-94), so a mention of another server's song of the same id isn't one. A writing from
 * another account ([BacklinkSource.profileId] set, YOI-100) counts only for a mention that names this item on this
 * account ([countsAcrossAccounts]); one on the target's own page is left out only when it is this account's. A
 * writing and its copy in another account (a transfer) that both mention it are one: this account's side stays,
 * else the copy ([MemoryCopies.leftOut]).
 */
fun findBacklinks(writings: List<BacklinkWriting>, target: BacklinkTarget, accountKey: String? = null): List<NoteBacklink> {
    val links = mentioning(writings, target, accountKey)
    if (links.none { it.source.profileId != null }) return links
    val memories = writings.map(BacklinkWriting::toMemory)
    val leftOut = MemoryCopies.leftOut(
        shown = links.mapTo(HashSet()) { it.source.memoryId },
        pairs = MemoryCopies.pairs(memories),
        inUse = memories.filter { it.profileId == HERE }.mapTo(HashSet()) { it.id }::contains,
    )
    return links.filterNot { it.source.memoryId in leftOut }
}

/** Stands for the account in use, whose writings name none ([BacklinkSource.profileId]). */
private const val HERE = ""

private val BacklinkSource.memoryId: String
    get() = when (this) {
        is BacklinkSource.SongNote -> songNoteEntryId(noteId)
        is BacklinkSource.AlbumNote -> albumNoteEntryId(noteId)
        is BacklinkSource.Review -> reviewEntryId(profileId ?: HERE, albumId.provider, albumId.rawId)
    }

/** The writing as the ledger has it, for telling copies ([MemoryCopies]). */
private fun BacklinkWriting.toMemory(): MemoryLedgerEntry {
    val profileId = source.profileId ?: HERE
    fun album(id: MediaId, name: String?, artist: String?) =
        MemoryLedgerAlbum(profileId, id.provider, id.rawId, name.orEmpty(), artist.orEmpty(), coverKey = null)
    return when (val from = source) {
        // Its album doesn't matter here: the clipping shows either way.
        is BacklinkSource.SongNote ->
            MemoryLedgerEntry(from.memoryId, MemoryLedgerKind.SongNote, at, profileId, null, text = text, editedAt = editedAt)
        is BacklinkSource.AlbumNote -> MemoryLedgerEntry(
            from.memoryId,
            MemoryLedgerKind.AlbumNote,
            at,
            profileId,
            album(from.albumId, from.albumName, from.albumArtist),
            text = text,
            editedAt = editedAt,
        )
        is BacklinkSource.Review -> MemoryLedgerEntry(
            from.memoryId,
            MemoryLedgerKind.Review,
            at,
            profileId,
            album(from.albumId, from.albumName, from.albumArtist),
            text = text,
        )
    }
}

private fun mentioning(writings: List<BacklinkWriting>, target: BacklinkTarget, accountKey: String?): List<NoteBacklink> =
    writings.asSequence()
        .filterNot { it.source.profileId == null && target.owns(it.source) }
        .mapNotNull { writing ->
            val elsewhere = writing.source.profileId != null
            val points: (NoteMention) -> Boolean = { mention ->
                (!elsewhere || target.countsAcrossAccounts(mention, accountKey)) && target.isMentionedBy(mention, accountKey)
            }
            val hits = NoteMarkup.mentions(writing.text).filter(points)
            if (hits.isEmpty()) {
                null
            } else {
                val snippet = NoteMarkup.snippetWithMentions(writing.text)
                val marks = snippet.mentions.filter { points(it.mention) }.map { it.start until it.end }
                NoteBacklink(writing.source, writing.text, snippet.text, writing.at, hits, marks)
            }
        }
        .sortedWith(compareByDescending<NoteBacklink> { it.at }.thenBy { it.source.toString() })
        .toList()

/**
 * Whether [mention], written in another account on this device, names an item of the target's account (YOI-100):
 * the target's service, and an id that means the same item on every account (Spotify, an Apple Music catalogue
 * id) or an `acc` naming this account ([accountKey]). A Subsonic id without `acc` meant the writer's own server
 * and stays there; another service's item is another account's thing, not matched by name across accounts.
 */
fun BacklinkTarget.countsAcrossAccounts(mention: NoteMention, accountKey: String?): Boolean {
    if (mention.provider != id.provider) return false
    if (MentionAccounts.idIsGlobal(mention.provider, mention.id)) return true
    return accountKey != null && mention.account == accountKey
}

/**
 * Whether [mention] points at this target: by id on the target's provider, by name on any other. On Spotify
 * and Apple Music a same-service mention whose id differs may still be this item (an Apple Music `library:`
 * id against a catalogue id, a deluxe or regional reissue), so names are compared there too; a Subsonic id
 * is the server's own and stays id-only. A mention that names another account ([NoteMention.account], YOI-94)
 * whose id means nothing here (another Subsonic server's) is matched by name, as another service's is; [accountKey]
 * is the target's account key. (Tapping a mention, MentionResolver, stays id-first.)
 */
fun BacklinkTarget.isMentionedBy(mention: NoteMention, accountKey: String? = null): Boolean {
    val sameProvider = mention.provider == id.provider
    val idFits = MentionAccounts.idFits(mention, MentionAccountRef("", id.provider, accountKey))
    val idMatches = idFits && when (this) {
        is BacklinkTarget.Album -> when (mention.kind) {
            MentionKind.Album -> mention.id == id.rawId
            MentionKind.Track -> tracks.any { it.id.provider == mention.provider && it.id.rawId == mention.id }
            MentionKind.Artist -> false
        }
        is BacklinkTarget.Track -> mention.kind == MentionKind.Track && mention.id == id.rawId
        is BacklinkTarget.Artist -> mention.kind == MentionKind.Artist && mention.id == id.rawId
    }
    if (idMatches) return true
    if (idFits && id.provider !in BacklinkNameMatchedServices) return false
    return when (this) {
        is BacklinkTarget.Album -> when (mention.kind) {
            MentionKind.Album -> MentionMatcher.namesMatchAlbum(mention, title, artist)
            MentionKind.Track -> MentionMatcher.trackMentionOnAlbum(mention, title, artist) ||
                tracks.any { MentionMatcher.namesMatchTrack(mention, it.title, it.artist ?: artist, title) }
            MentionKind.Artist -> false
        }
        is BacklinkTarget.Track -> MentionMatcher.namesMatchTrack(mention, title, artist, album)
        is BacklinkTarget.Artist -> MentionMatcher.namesMatchArtist(mention, name)
    }
}

/** Services whose same-service mentions with another id are also matched by name (catalogue vs library ids, reissues). */
internal val BacklinkNameMatchedServices: Set<String> = setOf(MediaId.PROVIDER_SPOTIFY, MediaId.PROVIDER_APPLE_MUSIC)

/** A writing that already sits on the target's own page. */
private fun BacklinkTarget.owns(source: BacklinkSource): Boolean = when (this) {
    is BacklinkTarget.Album -> when (source) {
        is BacklinkSource.AlbumNote -> source.albumId == id
        is BacklinkSource.Review -> source.albumId == id
        is BacklinkSource.SongNote -> source.albumId == id || tracks.any { it.id == source.trackId }
    }
    is BacklinkTarget.Track -> source is BacklinkSource.SongNote && source.trackId == id
    is BacklinkTarget.Artist -> false
}

/**
 * Backlinks for an item of the account in use, live: re-emits when a note, album note or review changes. Every
 * account's writings are read (YOI-100: the note that names a Spotify album may be written in the Navidrome
 * account); another account's count only where they name this account's item ([findBacklinks]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NoteBacklinkRepository(
    private val dao: NoteMentionDao,
    private val activeProfileId: Flow<String?>,
    // The account's key, what a mention's `acc` names (YOI-94); null when not known.
    private val accountKey: suspend (profileId: String) -> String? = { null },
) {
    fun observe(target: BacklinkTarget): Flow<List<NoteBacklink>> =
        activeProfileId
            .distinctUntilChanged()
            .flatMapLatest { profileId ->
                if (profileId.isNullOrBlank()) {
                    flowOf(emptyList())
                } else {
                    val key = accountKey(profileId)
                    combine(
                        dao.observeSongNotesWithMentions(),
                        dao.observeAlbumNotesWithMentions(),
                        dao.observeReviewsWithMentions(),
                    ) { songNotes, albumNotes, reviews ->
                        findBacklinks(backlinkWritings(songNotes, albumNotes, reviews, here = profileId), target, key)
                    }.flowOn(Dispatchers.Default)
                }
            }
            .distinctUntilChanged()
}

/**
 * The DAO's rows as writings (blank ones dropped). [here]: the account in use; a row of any other account is
 * marked with its own ([BacklinkSource.profileId]). Null: every row is taken as the account in use's.
 */
fun backlinkWritings(
    songNotes: List<MentionSongNoteRow>,
    albumNotes: List<MentionAlbumNoteRow>,
    reviews: List<MentionReviewRow>,
    here: String? = null,
): List<BacklinkWriting> = buildList {
    fun elsewhere(profileId: String): String? = profileId.takeIf { here != null && it != here }
    songNotes.forEach { row ->
        val note = row.note
        if (note.content.isBlank()) return@forEach
        val trackId = storedMediaId(note.provider, note.trackId) ?: return@forEach
        val albumId = storedMediaId(note.provider, row.linkedAlbumId)
        add(
            BacklinkWriting(
                source = BacklinkSource.SongNote(
                    noteId = note.id,
                    trackId = trackId,
                    trackTitle = note.title,
                    trackArtist = note.artist,
                    positionMs = note.positionMs,
                    albumId = albumId,
                    coverKey = row.coverKey,
                    profileId = elsewhere(note.profileId),
                ),
                text = note.content,
                at = note.createdAt,
                editedAt = note.updatedAt,
            ),
        )
    }
    albumNotes.forEach { row ->
        val note = row.note
        if (note.content.isBlank()) return@forEach
        val albumId = storedMediaId(note.provider, note.albumId) ?: return@forEach
        add(
            BacklinkWriting(
                source = BacklinkSource.AlbumNote(
                    noteId = note.id,
                    albumId = albumId,
                    albumName = note.albumName,
                    albumArtist = note.artist,
                    coverKey = row.coverKey,
                    profileId = elsewhere(note.profileId),
                ),
                text = note.content,
                at = note.createdAt,
                editedAt = note.updatedAt,
            ),
        )
    }
    reviews.forEach { row ->
        val review = row.rating.review?.takeIf(String::isNotBlank) ?: return@forEach
        val rating = row.rating
        val albumId = storedMediaId(rating.provider, rating.albumId) ?: return@forEach
        add(
            BacklinkWriting(
                source = BacklinkSource.Review(
                    albumId = albumId,
                    albumName = row.albumName?.takeIf(String::isNotBlank),
                    albumArtist = row.albumArtist?.takeIf(String::isNotBlank),
                    coverKey = row.coverKey,
                    profileId = elsewhere(rating.profileId),
                ),
                text = review,
                at = rating.reviewUpdatedAt ?: rating.updatedAt,
            ),
        )
    }
}

/** A stored id column (bare or legacy `provider:rawId`) as a MediaId; null when blank. */
private fun storedMediaId(provider: String, stored: String?): MediaId? {
    if (provider.isBlank() || ':' in provider || stored.isNullOrBlank()) return null
    return MediaId.storedRawId(provider, stored).takeIf(String::isNotEmpty)?.let { MediaId(provider, it) }
}
