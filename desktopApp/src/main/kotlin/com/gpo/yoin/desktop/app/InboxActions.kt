package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.InboxEntries
import com.gpo.yoin.desktop.data.InboxEntryRecord
import com.gpo.yoin.desktop.data.InboxMatchRecord
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.LibraryMembership
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.inbox_add_failed
import com.gpo.yoin.desktop.res.inbox_added_to_library
import com.gpo.yoin.desktop.res.inbox_added_toast
import com.gpo.yoin.desktop.res.inbox_archive_note
import com.gpo.yoin.desktop.res.inbox_archive_note_ok
import com.gpo.yoin.desktop.res.inbox_archived
import com.gpo.yoin.desktop.res.inbox_card_undo
import org.jetbrains.compose.resources.getString

/*
 * The Inbox's actions (Mac 0.8 WP17; Android `InboxCoordinator`): add from a search (the account in use's match kept),
 * Undo, archive (the free Inbox lets it go; Undo for a few seconds; a one-time note), find an entry again in the account in
 * use, open or play its match, and put it in that account's library by Android's route (`inboxLibraryRoute`): a song →
 * Subsonic / Spotify favorite, Apple Music library; an album → Spotify / Subsonic favorite (save), Apple Music every song.
 */

/** The account in use's id and library, when both are there. */
private fun YoinApp.activeLibrary() = store.data.value.activeAccount?.id?.let { id -> library.value?.let { id to it } }

/** A search hit as an Inbox entry, found in the account in use. */
fun YoinApp.inboxEntryOf(song: TrackItem): InboxEntryRecord? {
    val account = store.data.value.activeAccount?.id ?: return null
    return InboxEntryRecord(
        kind = InboxEntries.KIND_SONG, title = song.track.title, artist = song.track.artist, album = song.track.album,
        coverRef = song.coverRef, coverAccountId = account, addedAt = clock(),
        matches = mapOf(account to InboxMatchRecord(song.track.source, song.track.id, song.track.album, inLibrary = song.starred)),
    )
}

fun YoinApp.inboxEntryOf(album: LibraryItem): InboxEntryRecord? {
    val account = store.data.value.activeAccount?.id ?: return null
    return InboxEntryRecord(
        kind = InboxEntries.KIND_ALBUM, title = album.title, artist = album.subtitle.orEmpty(), album = album.title,
        coverRef = album.coverRef, coverAccountId = account, addedAt = clock(),
        matches = mapOf(account to InboxMatchRecord(album.source, album.id, album.subtitle, inLibrary = album.starred)),
    )
}

/** Whether an entry with this kind, title and artist is listed (the search's "In your Inbox"). */
fun YoinApp.inInbox(entry: InboxEntryRecord): Boolean = store.data.value.inbox.any { it.dedupeKey == entry.dedupeKey }

/** Adds [entry] (the same thing again comes back to the top; past ten the oldest leaves), with Undo. */
fun YoinApp.inboxAdd(entry: InboxEntryRecord) {
    var result: com.gpo.yoin.desktop.data.InboxAdd? = null
    store.update { d ->
        val (list, add) = InboxEntries.add(d.inbox, entry, clock())
        result = add
        d.copy(inbox = list)
    }
    val done = result ?: return
    launch {
        showSnack(getString(Res.string.inbox_added_toast), getString(Res.string.inbox_card_undo)) {
            store.update { d -> d.copy(inbox = InboxEntries.undo(d.inbox, done)) }
        }
    }
}

/** Archives an entry: the free Inbox lets it go (Undo brings it back); the first time, Android's note says so. */
fun YoinApp.inboxArchive(id: String) {
    val before = store.data.value.inbox.firstOrNull { it.id == id } ?: return
    store.update { d -> d.copy(inbox = d.inbox.filterNot { it.id == id }) }
    val note = !store.data.value.settings.inboxArchiveNoteSeen
    if (note) store.settings { it.copy(inboxArchiveNoteSeen = true) }
    launch {
        showSnack(getString(Res.string.inbox_archived), getString(Res.string.inbox_card_undo)) {
            store.update { d -> if (d.inbox.any { it.id == id }) d else d.copy(inbox = d.inbox + before) }
        }
        if (note) showSnack(getString(Res.string.inbox_archive_note), getString(Res.string.inbox_archive_note_ok), holdMs = 9_000) {}
    }
}

/** Entries being looked for in the account in use (their rows show Searching…). */
val YoinApp.inboxSearching: MutableSet<String> get() = inboxSearchingIds

/**
 * Finds [entry] in the account in use (Android `InboxMatcher`: the service's search by title and artist, the kind and the
 * folded title matching); keeps the match, found or not.
 */
suspend fun YoinApp.inboxFind(entry: InboxEntryRecord) {
    val (account, lib) = activeLibrary() ?: return
    inboxSearchingIds += entry.id
    try {
        val hits = runCatching { lib.search("${entry.title} ${entry.artist}".trim()) }.getOrNull()
        val key = InboxEntries.dedupeKey(entry.kind, entry.title, "")
        val match = if (entry.isAlbum) {
            hits?.albums?.firstOrNull { InboxEntries.dedupeKey(entry.kind, it.title, "") == key }
                ?.let { InboxMatchRecord(it.source, it.id, it.subtitle, inLibrary = it.starred) }
        } else {
            hits?.songs?.firstOrNull { InboxEntries.dedupeKey(entry.kind, it.track.title, "") == key }
                ?.let { InboxMatchRecord(it.track.source, it.track.id, it.track.album, inLibrary = it.starred) }
        } ?: InboxMatchRecord(lib.source, null)
        if (hits == null) return // the service didn't answer: no verdict
        store.update { d -> d.copy(inbox = d.inbox.map { if (it.id == entry.id) it.copy(matches = it.matches + (account to match)) else it }) }
    } finally {
        inboxSearchingIds -= entry.id
    }
}

/** The account in use's match, or null when the entry hasn't been looked for there. */
fun YoinApp.inboxMatch(entry: InboxEntryRecord): InboxMatchRecord? = store.data.value.activeAccount?.id?.let { entry.matches[it] }

/** Whether the account in use can put this kind in its library (Android `inboxLibraryRoute` ≠ Unsupported). */
fun YoinApp.inboxCanAddToLibrary(entry: InboxEntryRecord): Boolean {
    val lib = library.value ?: return false
    return when (lib.source) {
        DesktopSource.APPLE_MUSIC -> true
        else -> lib.favoriteItems
    }
}

/** Opens the match: an album's page, a song plays. */
fun YoinApp.inboxOpen(entry: InboxEntryRecord) {
    val match = inboxMatch(entry)?.takeIf { it.mediaId != null } ?: return
    val lib = library.value?.takeIf { it.source == match.source } ?: return
    if (entry.isAlbum) {
        nav.go(Route.Album(match.mediaId!!, match.source))
    } else {
        val cover = if (entry.coverAccountId == store.data.value.activeAccount?.id) lib.coverUrl(entry.coverRef) else null
        val track = lib.restoreTrack(DesktopTrack(match.mediaId!!, match.source, entry.title, entry.artist, entry.album, cover))
        play(listOf(TrackItem(track, coverRef = entry.coverRef.takeIf { cover != null })))
    }
}

/** Puts the entry in the account in use's library by Android's route; the row then says In Library. */
fun YoinApp.inboxAddToLibrary(entry: InboxEntryRecord) {
    val (account, lib) = activeLibrary() ?: return
    val match = entry.matches[account]?.takeIf { it.mediaId != null } ?: return
    launch {
        val ok = runCatching {
            val id = match.mediaId!!
            when {
                lib.source == DesktopSource.APPLE_MUSIC && entry.isAlbum ->
                    lib.album(id).tracks.forEach { t -> if (lib.addToLibrary(t) == LibraryMembership.NOT_ADDED) error("not added") }
                lib.source == DesktopSource.APPLE_MUSIC -> {
                    val t = TrackItem(DesktopTrack(id, lib.source, entry.title, entry.artist, entry.album))
                    if (lib.addToLibrary(t) == LibraryMembership.NOT_ADDED) error("not added")
                }
                entry.isAlbum -> lib.setFavorite(ItemKind.ALBUM, id, true)
                else -> lib.setStarred(TrackItem(lib.restoreTrack(DesktopTrack(id, lib.source, entry.title, entry.artist, entry.album))), true)
            }
        }.isSuccess
        if (ok) {
            store.update { d ->
                d.copy(inbox = d.inbox.map { e ->
                    if (e.id != entry.id) e else e.copy(state = InboxEntries.STATE_LIBRARY, matches = e.matches + (account to match.copy(inLibrary = true)))
                })
            }
        }
        showSnack(getString(if (ok) Res.string.inbox_added_to_library else Res.string.inbox_add_failed))
    }
}
