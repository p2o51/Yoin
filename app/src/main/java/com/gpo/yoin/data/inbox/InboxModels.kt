package com.gpo.yoin.data.inbox

import com.gpo.yoin.data.local.InboxEntryRow
import com.gpo.yoin.data.local.InboxImageRow
import com.gpo.yoin.data.local.InboxMatchRow
import java.text.Normalizer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.util.Locale

/*
 * The Inbox (收件箱, docs/design.md › Inbox): a short to-listen list living as the first chip of Library. Local to
 * this device only. What is kept here is provider-neutral; where each entry is in each of the listener's accounts
 * is [InboxMatch], one per account.
 */

enum class InboxKind(val token: String) {
    Song("song"),
    Album("album"),

    /**
     * A playlist shared in (YOI-46). It lives on its service alone, so it isn't looked for in each account and
     * has no 加入资料库: the row opens it in Yoin (on its service's account, else a search for it).
     */
    Playlist("playlist"),

    /** An artist shared in, kept like a [Playlist]: opened from the row, not matched per account. */
    Artist("artist"),

    /**
     * A screenshot or photo (YOI-97, the Inbox as a junk drawer): kept as a picture, its text read on the device and
     * the songs it names found in the listener's accounts ([com.gpo.yoin.data.local.InboxImageRow]). Not matched
     * itself, and not added to a library: the songs found in it are. A build before it reads the token as [Song].
     */
    Image("image"),
    ;

    /** Looked for in each account and added to a library from the row (songs and albums). */
    val matchable: Boolean get() = this == Song || this == Album

    companion object {
        fun of(token: String): InboxKind = entries.firstOrNull { it.token == token } ?: Song
    }
}

/** How an entry came in: its small mark and word on the row ("听歌识曲 · 12 分钟前"). */
enum class InboxOrigin(val token: String) {
    /** Typed into the "+" sheet's search. */
    Searched("searched"),

    /** An album's barcode, scanned from the "+" sheet. */
    Scanned("scanned"),

    /** Shared into Yoin from another app's share sheet. */
    Shared("shared"),

    /** A music link Yoin noticed on the clipboard. */
    Link("link"),

    /** Heard around the listener (song recognition, [InboxFeatures.RECOGNITION_COMPILED]). */
    Recognized("recognized"),

    /**
     * Put in from one of Yoin's own menus (a song's, an album's or an artist's 加入收件箱, YOI-63): "Added in Yoin".
     * A build before it reads the token as [Searched].
     */
    Added("added"),

    /**
     * An audio file shared in from another app (WeChat, Files; Inbox phase 2): copied into the app's Inbox folder
     * and playable at once, its title and artist from the file's tags (else its name). A build before it reads the
     * token as [Searched].
     */
    File("file"),

    /**
     * A song list pasted or shared in as plain text and split into songs on the phone (#yoin:#120, Inbox phase 1):
     * kept as a playlist entry with its songs, matched like a shared NetEase / QQ Music playlist. A build before it
     * reads the token as [Searched].
     */
    Text("text"),

    /** Picked from the device's photos in the Inbox itself (YOI-97). A build before it reads the token as [Searched]. */
    Picked("picked"),

    /** Pasted from the clipboard in the Inbox itself (an image copied, YOI-97). */
    Pasted("pasted"),

    /**
     * A photo taken with the "+" sheet's 拍照 (YOI-146): kept as a picture unless a code in it (an album barcode)
     * named what it is. A build before it reads the token as [Searched].
     */
    Camera("camera"),

    /**
     * Typed into the "+" sheet's field (YOI-146): words that were no link and no song list, a song picked out of them
     * (Gemini Nano, else the AI service in Settings, else the rules). A build before it reads the token as [Searched].
     */
    Typed("typed"),
    ;

    companion object {
        fun of(token: String): InboxOrigin = entries.firstOrNull { it.token == token } ?: Searched
    }
}

/**
 * How much the Inbox holds. The free Inbox is a rolling queue of [FREE_LIMIT]: adding past it quietly lets the
 * oldest go, never blocking the add. [weightOf] is what one entry counts for (owner 2026-12-04: an album counts
 * as one, like a song) — the one place to change that.
 */
object InboxCapacity {
    const val FREE_LIMIT: Int = 10

    fun weightOf(kind: InboxKind): Int = when (kind) {
        InboxKind.Song -> 1
        InboxKind.Album -> 1
        InboxKind.Playlist -> 1
        InboxKind.Artist -> 1
        // A screenshot is one thing in the drawer, like a song.
        InboxKind.Image -> 1
    }

    /** The cap in force, or null for none. */
    fun limit(entitlement: InboxEntitlement): Int? = if (entitlement.isUnlimited()) null else FREE_LIMIT
}

/**
 * Whether the listener has the unlimited Inbox. A stub until billing is wired (the capacity page's
 * 解锁无限收件箱 only says so for now): [Free] everywhere.
 */
fun interface InboxEntitlement {
    fun isUnlimited(): Boolean

    /** [isUnlimited] as it changes (the debug switch); a fixed answer by default. */
    fun unlimitedChanges(): Flow<Boolean> = flowOf(isUnlimited())

    companion object {
        val Free: InboxEntitlement = InboxEntitlement { false }
    }
}

/** Ways in that depend on what the build holds. */
object InboxFeatures {
    /**
     * Song recognition (听歌识曲) is built in: Apple's ShazamKit AAR was in app/libs (app/build.gradle.kts). The
     * "+" sheet offers it only when this holds and a developer token is in hand
     * ([com.gpo.yoin.data.recognition.SongRecognition.isAvailable]); builds without the AAR never show it. No fake
     * recognizer ships: the debug-only `-PyoinFakeRecognizer=true` is the one way to see it without ShazamKit.
     */
    const val RECOGNITION_COMPILED: Boolean = com.gpo.yoin.data.recognition.shazam.ShazamKitRecognizers.COMPILED
}

/** Something about to be added. [known] is where it already is, when it came from one of the listener's accounts. */
data class InboxDraft(
    val kind: InboxKind,
    val title: String,
    val artist: String,
    val album: String? = null,
    val artworkUrl: String? = null,
    val coverKey: String? = null,
    val coverProfileId: String? = null,
    val isrc: String? = null,
    val upc: String? = null,
    val durationSec: Int? = null,
    val origin: InboxOrigin,
    val originService: String? = null,
    val originProvider: String? = null,
    val originId: String? = null,
    val known: InboxKnownMatch? = null,
    /** The music link it came from ([com.gpo.yoin.shared.openin.YoinMusicLink.canonicalUrl]), when shared in. */
    val linkUrl: String? = null,
)

/** The account the draft was found in and the match there (a search hit on the account in use). */
data class InboxKnownMatch(val profileId: String, val match: InboxMatch)

data class InboxEntry(
    val id: String,
    val kind: InboxKind,
    val title: String,
    val artist: String,
    val album: String?,
    val artworkUrl: String?,
    val coverKey: String?,
    val coverProfileId: String?,
    val isrc: String?,
    val upc: String?,
    val durationSec: Int?,
    val origin: InboxOrigin,
    val originService: String?,
    val originProvider: String?,
    val originId: String?,
    val addedAt: Long,
    val listedAt: Long,
    /** The music link it came from (a share), its canonical URL; null for one searched or scanned. */
    val linkUrl: String? = null,
    /** Its songs are kept beside it ([InboxPlaylist]). */
    val songsKept: Boolean = false,
) {
    /**
     * Kept from a shared link whose title isn't read yet (offline, a dead page): the row reads "Spotify link ·
     * Will match later" and is filled in, then matched, once the link is read ([ShareToInbox.enrichPending]).
     */
    val pending: Boolean get() = linkUrl != null && title.isBlank()

    /** Looked for in each account: a song or album whose title is known. */
    val matchable: Boolean get() = kind.matchable && !pending

    /**
     * A playlist whose songs Yoin keeps beside it ([InboxPlaylist]) and looks for in each account: a NetEase / QQ
     * Music playlist read from its link, or a list split from text ([InboxOrigin.Text]); a Spotify or Apple Music one
     * once its songs could be read ([InboxLinkPlaylists]).
     */
    val keepsSongs: Boolean
        get() = kind == InboxKind.Playlist && !pending &&
            (songsKept || origin == InboxOrigin.Text || InboxPlaylist.readsSongs(linkUrl) || fromNavidromeShare)

    /** A Spotify or Apple Music playlist kept as its link alone: its songs are still to be asked for. */
    val songsUnread: Boolean
        get() = kind == InboxKind.Playlist && !pending && !songsKept && InboxPlaylist.asksAccount(linkUrl)

    /** Kept from a Navidrome public share link (Inbox phase 2): it carries the share's own audio. */
    val fromNavidromeShare: Boolean
        get() = linkUrl != null && originService == NavidromeShares.SERVICE &&
            com.gpo.yoin.shared.openin.YoinNavidromeShareParser.parse(linkUrl) != null
}

/** Where an entry is in one account. */
data class InboxMatch(
    val provider: String,
    val state: State,
) {
    sealed interface State {
        /** [mediaId] raw in the provider's namespace; [detail] the album (a song) or artist (an album). */
        data class Found(
            val mediaId: String,
            val title: String,
            val detail: String?,
            val year: Int? = null,
            val trackCount: Int? = null,
            val inLibrary: Boolean = false,
        ) : State

        data object NotFound : State
    }
}

/** A listed entry with its matches by profile id. */
data class InboxItem(val entry: InboxEntry, val matches: Map<String, InboxMatch>)

/** What an add did: the entry's id, whether it is new, what it was before (a re-add) and what rolled off. */
data class InboxAddResult(
    val entryId: String,
    val created: Boolean,
    internal val previous: InboxEntryRow?,
    internal val evicted: List<InboxEntryRow>,
) {
    val evictedIds: List<String> get() = evicted.map { it.id }

    /** It was in the list already (not archived): the add only moved it to the top. */
    val wasListed: Boolean get() = previous?.state == InboxEntryRow.STATE_INBOX
}

/** A picture to keep: the [hash] of its bytes, and its row in the entry it goes into. */
class InboxNewPicture(val hash: String, val row: (entryId: String) -> InboxImageRow)

/**
 * What keeping pictures did ([InboxRepository.keepImages]): the add, and the [pictures] as the entry has them now, by the
 * hash of their bytes. One that was there already is as it was: its copy and what was read off it.
 */
data class InboxImageKept(val result: InboxAddResult, val pictures: Map<String, InboxImageRow>)

/** What went into an entry that was there ([InboxRepository.addImages]): its [pictures] by hash; [fresh]: new to it. */
data class InboxImagesAdded(val pictures: Map<String, InboxImageRow>, val fresh: Set<String>)

/**
 * What keeping a shared link did ([InboxRepository.keepLink]): the entry (new and not read yet, or the one the
 * link already was), whether it was in the list already, and what the add pushed off the end.
 */
data class InboxLinkKept(
    val entry: InboxEntry,
    val created: Boolean,
    val wasListed: Boolean,
    internal val evicted: List<InboxEntryRow>,
    /** The entry the link already was, as it stood before; null for a new one. */
    internal val previous: InboxEntryRow? = null,
) {
    /** The keep as an add, for its Undo ([InboxRepository.undo]). */
    internal val undo: InboxAddResult get() = InboxAddResult(entry.id, created, previous, evicted)
}

/**
 * What filling a kept link in did ([InboxRepository.fillLink], [InboxRepository.relinkLink]): the entry it is now
 * ([entryId], another one when [merged]) and whether that one was already in the list. [joined]: when merged, what
 * that did to the other entry, for the Undo of the keep.
 */
data class InboxLinkFilled(
    val entryId: String,
    val merged: Boolean,
    val alreadyListed: Boolean,
    internal val joined: InboxAddResult? = null,
)

/** What an archive did, for its Undo: the row as it was, and whether it is kept (the unlimited Inbox) or gone. */
data class InboxArchiveResult(
    val entryId: String,
    val kept: Boolean,
    internal val previous: InboxEntryRow,
)

/** What a delete took, for its Undo: the row as it was. */
data class InboxDeleteResult(
    val entryId: String,
    internal val previous: InboxEntryRow,
)

/** The same thing added twice is one entry: kind, title and artist folded (case, width, accents, spaces). */
object InboxDedupe {
    fun key(kind: InboxKind, title: String, artist: String): String =
        "${kind.token}|${fold(title)}|${fold(artist)}"

    /** Whether [query]'s words all appear in [fields] (folded the same way): the archive's search. */
    fun matches(query: String, vararg fields: String?): Boolean {
        val words = fold(query).split(' ').filter(String::isNotEmpty)
        if (words.isEmpty()) return false
        val haystack = fields.filterNotNull().joinToString(" ") { fold(it) }
        return words.all { it in haystack }
    }

    private fun fold(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKD)
        .replace(COMBINING_MARKS, "")
        .lowercase(Locale.ROOT)
        .replace(WHITESPACE, " ")
        .trim()

    private val COMBINING_MARKS = Regex("\\p{Mn}+")
    private val WHITESPACE = Regex("\\s+")
}

internal fun InboxEntryRow.toEntry(songsKept: Boolean = false): InboxEntry = InboxEntry(
    id = id,
    kind = InboxKind.of(kind),
    title = title,
    artist = artist,
    album = album,
    artworkUrl = artworkUrl,
    coverKey = coverKey,
    coverProfileId = coverProfileId,
    isrc = isrc,
    upc = upc,
    durationSec = durationSec,
    origin = InboxOrigin.of(origin),
    originService = originService,
    originProvider = originProvider,
    originId = originId,
    addedAt = addedAt,
    listedAt = listedAt,
    linkUrl = linkUrl,
    songsKept = songsKept,
)

internal fun InboxMatchRow.toMatch(): InboxMatch = InboxMatch(
    provider = provider,
    state = if (state == InboxMatchRow.STATE_FOUND && mediaId != null) {
        InboxMatch.State.Found(
            mediaId = mediaId,
            title = title.orEmpty(),
            detail = detail,
            year = year,
            trackCount = trackCount,
            inLibrary = inLibrary,
        )
    } else {
        InboxMatch.State.NotFound
    },
)

internal fun InboxMatch.toRow(entryId: String, profileId: String, now: Long): InboxMatchRow = when (val s = state) {
    is InboxMatch.State.Found -> InboxMatchRow(
        entryId = entryId,
        profileId = profileId,
        provider = provider,
        state = InboxMatchRow.STATE_FOUND,
        mediaId = s.mediaId,
        title = s.title,
        detail = s.detail,
        year = s.year,
        trackCount = s.trackCount,
        inLibrary = s.inLibrary,
        checkedAt = now,
    )
    InboxMatch.State.NotFound -> InboxMatchRow(
        entryId = entryId,
        profileId = profileId,
        provider = provider,
        state = InboxMatchRow.STATE_NOT_FOUND,
        mediaId = null,
        title = null,
        detail = null,
        year = null,
        trackCount = null,
        inLibrary = false,
        checkedAt = now,
    )
}
