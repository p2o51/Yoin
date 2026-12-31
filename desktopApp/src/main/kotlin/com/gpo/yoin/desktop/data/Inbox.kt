package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.inbox.InboxWords
import com.gpo.yoin.shared.inbox.image.ImageVerdict
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.search.SearchFragment
import java.text.Normalizer
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.Serializable

/*
 * The Inbox (收件箱, Mac 0.8 WP17 + Inbox phase 2; Android `data/inbox/`): a short to-listen list of songs, albums,
 * playlists and artists, the first chip of Library. Local to this computer, never synced (owner 2026-12-04: the Inbox
 * never syncs). The free Inbox holds ten and lets the oldest go when an eleventh comes in; an archived entry leaves it
 * (Undo for a few seconds) — or, on the unlimited Inbox ([InboxEntries.unlimited]), stays under Archived. Where an entry
 * is in each account is its match there.
 *
 * Ways in (Android `InboxOrigin`): a search on the account in use, a pasted music link (Spotify, Apple Music, …, read
 * without signing in), a Navidrome public share (its own audio plays at once), text split into a song list, an audio
 * file from this computer (plays at once), Yoin's own menus (Add to Inbox), and a picture (YOI-97: a screenshot or
 * photo picked, dropped or pasted; its songs stuck on it by hand, [InboxImageRecord]).
 */

/** Where an entry is in one account: [mediaId] (the app's id there) when found, null when searched and not found. */
@Serializable
data class InboxMatchRecord(
    val source: DesktopSource,
    val mediaId: String? = null,
    /** The album (a song) or the artist (an album) as found. */
    val detail: String? = null,
    val inLibrary: Boolean = false,
)

/**
 * A name read off a picture and what came of it (Android `ImageSong`): [state] an [ImageVerdict] code (found: a sticker
 * on the picture; review: to check; not_found: only the words read, [candidateTitle] / [candidateArtist]). A song is
 * the one in [accountId] ([source], [mediaId]); [coverRef] its cover there. [saved]: put in that library from the
 * picture; [dismissed]: torn off (✕); [fixed]: stuck on by hand (a search's 「就是这首」, or a song to check confirmed).
 * [lines]: the picture's lines it was read from.
 */
@Serializable
data class InboxImageSongRecord(
    val accountId: String = "",
    val source: DesktopSource = DesktopSource.SUBSONIC,
    val mediaId: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String? = null,
    val coverRef: String? = null,
    val durationSec: Int? = null,
    val saved: Boolean = false,
    val state: String = FOUND,
    val candidateTitle: String? = null,
    val candidateArtist: String? = null,
    val lines: List<Int> = emptyList(),
    val dismissed: Boolean = false,
    val fixed: Boolean = false,
) {
    /** One per song and account; a name not found by the words read. */
    val key: String get() = if (mediaId.isEmpty()) "read:${candidateTitle.orEmpty()}${candidateArtist?.let { "|$it" }.orEmpty()}" else "$accountId:$mediaId"

    val verdict: ImageVerdict get() = ImageVerdict.of(state) ?: ImageVerdict.Found

    /** On the picture as a sticker: found (or stuck on by hand), not torn off. */
    val stuck: Boolean get() = verdict == ImageVerdict.Found && mediaId.isNotEmpty() && !dismissed

    /** What to search for it again: the words read. */
    val query: String get() = listOfNotNull(candidateTitle ?: title, candidateArtist).joinToString(" ")

    companion object {
        val FOUND = ImageVerdict.Found.code
    }
}

/** The song a tide code in a picture names, as Apple Music's catalogue writes it. */
@Serializable
data class InboxCodeSong(val title: String, val artist: String? = null)

/**
 * A screenshot or photo kept in the Inbox (Android `InboxImageRow`, YOI-97): the copy in Yoin's own folder ([fileUrl], a
 * file: URL), its size, whether it looks like a screenshot, its content's hash (the same picture twice is one entry), the
 * words read off it on this computer ([textState], [lines]: on a Mac by Vision; elsewhere none) and the names in them
 * and what Yoin's search made of each ([songs]; [songsChecked] once looked up), with the songs stuck on by hand.
 */
@Serializable
data class InboxImageRecord(
    val fileUrl: String,
    val width: Int,
    val height: Int,
    val contentHash: String,
    val screenshot: Boolean = false,
    val songs: List<InboxImageSongRecord> = emptyList(),
    /** Android `InboxImageRow.textState`: null never read (pending), read, none (no words), failed, cleared. */
    val textState: String? = null,
    val lines: List<OcrLine> = emptyList(),
    val songsChecked: Boolean = false,
    /** Whether the picture was looked through for a tide code (YOI-246), and the song it names: that one, not the words, is then looked up. */
    val codeChecked: Boolean = false,
    val codeSong: InboxCodeSong? = null,
) {
    /** The words read, one line each. */
    val text: String get() = lines.joinToString("\n") { it.text }

    /** The songs on the picture (found or stuck on by hand). */
    val stuck: List<InboxImageSongRecord> get() = songs.filter { it.stuck }

    companion object {
        const val TEXT_READ = "read"
        const val TEXT_NONE = "none"
        const val TEXT_FAILED = "failed"
        const val TEXT_CLEARED = "cleared"
    }

    /** Height over width, kept within what a scrapbook piece shows (a long screenshot shows its top; Android `InboxImageUi`). */
    val aspect: Float get() = if (width <= 0 || height <= 0) 1f else (height.toFloat() / width).coerceIn(0.6f, 1.35f)
}

/**
 * One song of a playlist entry (a list split from text, a Navidrome share of several songs; Android `InboxPlaylistTrack`):
 * [audioUrl] is the share's own stream when it came with one; [matches] where it is in each account.
 */
@Serializable
data class InboxSongRecord(
    val title: String,
    val artist: String = "",
    val album: String? = null,
    val durationSec: Int? = null,
    val audioUrl: String? = null,
    val matches: Map<String, InboxMatchRecord> = emptyMap(),
)

@Serializable
data class InboxEntryRecord(
    val id: String = UUID.randomUUID().toString(),
    /** Android `InboxKind` tokens: "song" / "album" / "playlist" / "artist". */
    val kind: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    /** The cover's reference in the account it was found in ([coverAccountId]); never a URL with a token. */
    val coverRef: String? = null,
    val coverAccountId: String? = null,
    /** Android `InboxOrigin` token: "searched", "link", "shared", "text", "file", "added". */
    val origin: String = InboxEntries.ORIGIN_SEARCHED,
    val addedAt: Long,
    /** When it came (back) to the top of the list. */
    val listedAt: Long = addedAt,
    /** Android's states: "inbox", "library" (added to an account's library), "archived" (the unlimited Inbox's archive). */
    val state: String = InboxEntries.STATE_INBOX,
    /** Account id → where the entry is there. */
    val matches: Map<String, InboxMatchRecord> = emptyMap(),
    /** The music link or share page it came from (canonical); null for one searched, typed or picked. */
    val linkUrl: String? = null,
    /** Where it came from, as the row says it ("Spotify", "Navidrome", a file's app); a product name, never translated. */
    val originService: String? = null,
    /** A public cover (a link's page, a share's image); used when there is no [coverRef]. */
    val artworkUrl: String? = null,
    val durationSec: Int? = null,
    /** A song's own audio: a Navidrome share's stream, or the copy of a file from this computer (a file: URL). */
    val audioUrl: String? = null,
    /** A playlist entry's songs (a list split from text, a share of several songs). */
    val songs: List<InboxSongRecord> = emptyList(),
    /** When it was archived (the unlimited Inbox); null while listed. */
    val archivedAt: Long? = null,
    /** A picture's copy and the songs stuck on it ([KIND_IMAGE][InboxEntries.KIND_IMAGE]). */
    val image: InboxImageRecord? = null,
) {
    val isAlbum: Boolean get() = kind == InboxEntries.KIND_ALBUM
    val isSong: Boolean get() = kind == InboxEntries.KIND_SONG
    val isPlaylist: Boolean get() = kind == InboxEntries.KIND_PLAYLIST
    val isArtist: Boolean get() = kind == InboxEntries.KIND_ARTIST
    val isImage: Boolean get() = kind == InboxEntries.KIND_IMAGE && image != null

    /** Looked for in each account and added to a library from the row: a song or album whose title is known. */
    val matchable: Boolean get() = (isSong || isAlbum) && title.isNotBlank()

    /** It plays by itself (a share's or a file's audio), whatever account is in use. */
    val playsOwnAudio: Boolean get() = audioUrl != null || songs.any { it.audioUrl != null }

    val listed: Boolean get() = state != InboxEntries.STATE_ARCHIVED

    /** One entry per thing: a link not read yet by its URL, a song list by itself, else kind, title and artist folded. */
    val dedupeKey: String
        get() = when {
            image != null -> "image|${image.contentHash}"
            title.isBlank() && linkUrl != null -> "link|$linkUrl"
            origin == InboxEntries.ORIGIN_TEXT || origin == InboxEntries.ORIGIN_FILE -> "$origin|$id"
            else -> InboxEntries.dedupeKey(kind, title, artist)
        }
}

/** What an add did (Android `InboxAddResult`): the entry, whether it is new, what it was before, what rolled off. */
data class InboxAdd(val entryId: String, val created: Boolean, val previous: InboxEntryRecord?, val evicted: List<InboxEntryRecord>) {
    /** It was in the list already (not archived): the add only moved it to the top. */
    val wasListed: Boolean get() = previous?.listed == true
}

object InboxEntries {
    const val KIND_SONG = "song"
    const val KIND_ALBUM = "album"
    const val KIND_PLAYLIST = "playlist"
    const val KIND_ARTIST = "artist"

    /** A screenshot or photo (Android `InboxKind.Image`): one thing in the drawer, like a song. */
    const val KIND_IMAGE = "image"
    const val ORIGIN_SEARCHED = "searched"
    const val ORIGIN_LINK = "link"
    const val ORIGIN_SHARED = "shared"
    const val ORIGIN_TEXT = "text"
    const val ORIGIN_FILE = "file"
    const val ORIGIN_ADDED = "added"

    /** A picture picked or dropped in from this computer (Android `InboxOrigin.Picked`). */
    const val ORIGIN_PICKED = "picked"

    /** A picture pasted from the clipboard (Android `InboxOrigin.Pasted`). */
    const val ORIGIN_PASTED = "pasted"
    const val STATE_INBOX = "inbox"
    const val STATE_LIBRARY = "library"
    const val STATE_ARCHIVED = "archived"

    /** Android `InboxCapacity.FREE_LIMIT`: an album counts as one, like a song. */
    const val FREE_LIMIT = 10

    /**
     * Android `InboxRelease.MODE` (Cap10 while there is no purchase): the free rolling Inbox of [FREE_LIMIT], archived
     * entries not kept. The unlimited Inbox (no cap, an Archived section) is what a debug build of the phone switches to;
     * here `yoin.dev.inboxUnlimited=1` does ([com.gpo.yoin.desktop.app.DevHooks]).
     */
    @Volatile
    var unlimited: Boolean = false

    /** The cap in force, or null for none. */
    fun limit(): Int? = if (unlimited) null else FREE_LIMIT

    /** Android `InboxDedupe.key`: kind, title and artist folded (case, width, accents, spaces). */
    fun dedupeKey(kind: String, title: String, artist: String): String = "$kind|${fold(title)}|${fold(artist)}"

    fun fold(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKD)
        .replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()

    /** Android `InboxDedupe.matches`: whether every word of [query] is in [fields] (folded the same way), the archive's search. */
    fun matches(query: String, vararg fields: String?): Boolean {
        val words = fold(query).split(' ').filter(String::isNotEmpty)
        if (words.isEmpty()) return false
        val haystack = fields.filterNotNull().joinToString(" ") { fold(it) }
        return words.all { it in haystack }
    }

    /** The listed entries, newest first (archived ones aren't listed). */
    fun listed(all: List<InboxEntryRecord>): List<InboxEntryRecord> = all.filter { it.listed }.sortedByDescending { it.listedAt }

    /** The archive (the unlimited Inbox), newest archived first. */
    fun archived(all: List<InboxEntryRecord>): List<InboxEntryRecord> =
        all.filter { !it.listed }.sortedByDescending { it.archivedAt ?: it.listedAt }

    /**
     * [entry] added (Android `InboxRepository.add`): the same thing again comes back to the top (its matches merged, its
     * state back to inbox, out of the archive); past [limit] the oldest listed ones quietly leave.
     */
    fun add(all: List<InboxEntryRecord>, entry: InboxEntryRecord, now: Long, limit: Int? = limit()): Pair<List<InboxEntryRecord>, InboxAdd> {
        val previous = all.firstOrNull { it.dedupeKey == entry.dedupeKey }
        val kept = if (previous == null) {
            entry.copy(addedAt = now, listedAt = now)
        } else {
            previous.copy(
                listedAt = now, state = STATE_INBOX, archivedAt = null, matches = previous.matches + entry.matches,
                coverRef = previous.coverRef ?: entry.coverRef, coverAccountId = previous.coverAccountId ?: entry.coverAccountId,
                artworkUrl = previous.artworkUrl ?: entry.artworkUrl, audioUrl = previous.audioUrl ?: entry.audioUrl,
                linkUrl = previous.linkUrl ?: entry.linkUrl, songs = previous.songs.ifEmpty { entry.songs },
                image = previous.image ?: entry.image,
            )
        }
        val rest = all.filterNot { it.id == kept.id }
        val ordered = listOf(kept) + listed(rest)
        val evicted = if (limit == null) emptyList() else ordered.drop(limit)
        val archive = rest.filterNot { it.listed }
        val list = (if (limit == null) ordered else ordered.take(limit)) + archive
        return list to InboxAdd(kept.id, previous == null, previous, evicted)
    }

    /** Undo of [add]: the entry as it was (or gone when it was new), and what rolled off back. */
    fun undo(all: List<InboxEntryRecord>, add: InboxAdd): List<InboxEntryRecord> {
        val rest = all.filterNot { it.id == add.entryId }
        return rest + listOfNotNull(add.previous) + add.evicted
    }

    /**
     * [id] archived (Android `InboxRepository.archive`): kept under Archived on the unlimited Inbox, gone on the free one.
     * The entry as it was comes back for the Undo.
     */
    fun archive(all: List<InboxEntryRecord>, id: String, now: Long, keep: Boolean = unlimited): Pair<List<InboxEntryRecord>, InboxEntryRecord?> {
        val before = all.firstOrNull { it.id == id } ?: return all to null
        val list = if (keep) all.map { if (it.id == id) it.copy(state = STATE_ARCHIVED, archivedAt = now) else it } else all.filterNot { it.id == id }
        return list to before
    }

    /** An archived entry back on top of the list (the unlimited Inbox's Archived). */
    fun unarchive(all: List<InboxEntryRecord>, id: String, now: Long): List<InboxEntryRecord> =
        all.map { if (it.id == id && !it.listed) it.copy(state = STATE_INBOX, archivedAt = null, listedAt = now) else it }

    /** Archived entries whose title, artist or album hold every word of [query] (the unlimited Inbox's search). */
    fun searchArchived(all: List<InboxEntryRecord>, query: String): List<InboxEntryRecord> =
        archived(all).filter { matches(query, it.title, it.artist, it.album) || holds(it, query) }

    /**
     * Listed entries that hold [query] (YOI-97, Android `inboxSearch`): by title, artist, album, where it came from, the
     * songs on a picture, or the words read in a picture ([InboxWords]: the same reading as Android's full-text index).
     */
    fun search(all: List<InboxEntryRecord>, query: String): List<InboxEntryRecord> =
        if (query.isBlank()) emptyList() else listed(all).filter { holds(it, query) }

    fun holds(e: InboxEntryRecord, query: String): Boolean {
        val image = e.image
        val stuck = image?.stuck.orEmpty().flatMap { listOf(it.title, it.artist) }
        return InboxWords.matchesAny(query, e.title, e.artist, e.album, e.originService, *stuck.toTypedArray()) ||
            InboxWords.matches(query, image?.text)
    }

    /** The line of a picture's words that holds [query], the words lit; null when only its name or songs hold it. */
    fun snippet(e: InboxEntryRecord, query: String): SearchFragment? {
        val text = e.image?.text?.takeIf { InboxWords.matches(query, it) } ?: return null
        return InboxWords.snippet(query, text)
    }
}
