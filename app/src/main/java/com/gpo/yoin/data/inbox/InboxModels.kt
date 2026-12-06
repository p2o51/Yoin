package com.gpo.yoin.data.inbox

import com.gpo.yoin.data.local.InboxEntryRow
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
    ;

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
)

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
}

/** What an archive did, for its Undo: the row as it was, and whether it is kept (the unlimited Inbox) or gone. */
data class InboxArchiveResult(
    val entryId: String,
    val kept: Boolean,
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

internal fun InboxEntryRow.toEntry(): InboxEntry = InboxEntry(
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
