package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import java.text.Normalizer
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.Serializable

/*
 * The Inbox (收件箱, Mac 0.8 WP17; Android `data/inbox/`): a short to-listen list of songs and albums, the first chip of
 * Library. Local to this Mac, never synced (owner 2026-12-04: the Inbox never syncs). The free Inbox holds ten and lets
 * the oldest go when an eleventh comes in; an archived entry leaves it (Undo for a few seconds). Where an entry is in each
 * account is its match there.
 */

/** Where an entry is in one account: [mediaId] (the Mac's id there) when found, null when searched and not found. */
@Serializable
data class InboxMatchRecord(
    val source: DesktopSource,
    val mediaId: String? = null,
    /** The album (a song) or the artist (an album) as found. */
    val detail: String? = null,
    val inLibrary: Boolean = false,
)

@Serializable
data class InboxEntryRecord(
    val id: String = UUID.randomUUID().toString(),
    /** Android `InboxKind` tokens: "song" / "album". */
    val kind: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    /** The cover's reference in the account it was found in ([coverAccountId]); never a URL with a token. */
    val coverRef: String? = null,
    val coverAccountId: String? = null,
    /** Android `InboxOrigin` token: "searched" (the only way in on the Mac). */
    val origin: String = InboxEntries.ORIGIN_SEARCHED,
    val addedAt: Long,
    /** When it came (back) to the top of the list. */
    val listedAt: Long = addedAt,
    /** Android's states that stay listed: "inbox", "library" (added to an account's library). */
    val state: String = InboxEntries.STATE_INBOX,
    /** Account id → where the entry is there. */
    val matches: Map<String, InboxMatchRecord> = emptyMap(),
) {
    val isAlbum: Boolean get() = kind == InboxEntries.KIND_ALBUM
    val dedupeKey: String get() = InboxEntries.dedupeKey(kind, title, artist)
}

/** What an add did (Android `InboxAddResult`): the entry, whether it is new, what it was before, what rolled off. */
data class InboxAdd(val entryId: String, val created: Boolean, val previous: InboxEntryRecord?, val evicted: List<InboxEntryRecord>)

object InboxEntries {
    const val KIND_SONG = "song"
    const val KIND_ALBUM = "album"
    const val ORIGIN_SEARCHED = "searched"
    const val STATE_INBOX = "inbox"
    const val STATE_LIBRARY = "library"

    /** Android `InboxCapacity.FREE_LIMIT`: an album counts as one, like a song. */
    const val FREE_LIMIT = 10

    /** Android `InboxDedupe.key`: kind, title and artist folded (case, width, accents, spaces). */
    fun dedupeKey(kind: String, title: String, artist: String): String = "$kind|${fold(title)}|${fold(artist)}"

    private fun fold(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKD)
        .replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()

    /** The listed entries, newest first. */
    fun listed(all: List<InboxEntryRecord>): List<InboxEntryRecord> = all.sortedByDescending { it.listedAt }

    /**
     * [entry] added (Android `InboxRepository.add`): the same thing again comes back to the top (its matches merged, its state
     * back to inbox); past [limit] the oldest listed ones quietly leave.
     */
    fun add(all: List<InboxEntryRecord>, entry: InboxEntryRecord, now: Long, limit: Int = FREE_LIMIT): Pair<List<InboxEntryRecord>, InboxAdd> {
        val previous = all.firstOrNull { it.dedupeKey == entry.dedupeKey }
        val kept = if (previous == null) entry.copy(addedAt = now, listedAt = now)
        else previous.copy(listedAt = now, state = STATE_INBOX, matches = previous.matches + entry.matches, coverRef = previous.coverRef ?: entry.coverRef, coverAccountId = previous.coverAccountId ?: entry.coverAccountId)
        val rest = all.filterNot { it.id == kept.id }
        val ordered = listOf(kept) + listed(rest)
        val evicted = ordered.drop(limit)
        return ordered.take(limit) to InboxAdd(kept.id, previous == null, previous, evicted)
    }

    /** Undo of [add]: the entry as it was (or gone when it was new), and what rolled off back. */
    fun undo(all: List<InboxEntryRecord>, add: InboxAdd): List<InboxEntryRecord> {
        val rest = all.filterNot { it.id == add.entryId }
        return rest + listOfNotNull(add.previous) + add.evicted
    }
}
