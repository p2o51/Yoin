package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.InboxAudio
import com.gpo.yoin.desktop.data.InboxAudioFiles
import com.gpo.yoin.desktop.data.InboxEntries
import com.gpo.yoin.desktop.data.InboxEntryRecord
import com.gpo.yoin.desktop.data.InboxImageFiles
import com.gpo.yoin.desktop.data.InboxImageRecord
import com.gpo.yoin.desktop.data.InboxImageSongRecord
import com.gpo.yoin.desktop.data.InboxLinkReader
import com.gpo.yoin.desktop.data.InboxMatchRecord
import com.gpo.yoin.desktop.data.InboxPaste
import com.gpo.yoin.desktop.data.InboxPasted
import com.gpo.yoin.desktop.data.InboxShareRead
import com.gpo.yoin.desktop.data.InboxShares
import com.gpo.yoin.desktop.data.InboxTextLists
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.LibraryMembership
import com.gpo.yoin.desktop.data.MusicLibrary
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.filled
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.inbox_add_failed
import com.gpo.yoin.desktop.res.inbox_added_to_library
import com.gpo.yoin.desktop.res.inbox_added_toast
import com.gpo.yoin.desktop.res.inbox_already
import com.gpo.yoin.desktop.res.inbox_archive_note
import com.gpo.yoin.desktop.res.inbox_archive_note_ok
import com.gpo.yoin.desktop.res.inbox_archived
import com.gpo.yoin.desktop.res.inbox_card_undo
import com.gpo.yoin.desktop.res.inbox_file_failed
import com.gpo.yoin.desktop.res.inbox_file_missing
import com.gpo.yoin.desktop.res.inbox_file_not_audio
import com.gpo.yoin.desktop.res.inbox_file_too_large
import com.gpo.yoin.desktop.res.inbox_drop_kept_failed
import com.gpo.yoin.desktop.res.inbox_drop_not_kept
import com.gpo.yoin.desktop.res.inbox_image_not_image
import com.gpo.yoin.desktop.res.inbox_image_unsupported
import com.gpo.yoin.desktop.res.inbox_image_save_failed
import com.gpo.yoin.desktop.res.inbox_image_saved
import com.gpo.yoin.desktop.res.inbox_image_too_large
import com.gpo.yoin.desktop.res.inbox_image_torn
import com.gpo.yoin.desktop.res.inbox_needs_public_share
import com.gpo.yoin.desktop.res.inbox_own_server
import com.gpo.yoin.desktop.res.inbox_paste_clipboard_empty
import com.gpo.yoin.desktop.res.inbox_paste_no_link
import com.gpo.yoin.desktop.res.inbox_playlist_none_found
import com.gpo.yoin.desktop.res.inbox_share_expired
import com.gpo.yoin.desktop.res.inbox_share_failed
import com.gpo.yoin.desktop.res.inbox_text_list_artists_more
import com.gpo.yoin.desktop.res.inbox_text_list_artists_two
import com.gpo.yoin.desktop.res.inbox_unarchived
import com.gpo.yoin.shared.openin.YoinTextSong
import com.gpo.yoin.shared.openin.YoinTextSongList
import java.nio.file.Path
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.getString

/*
 * The Inbox's actions (Mac 0.8 WP17 + Inbox phase 2; Android `InboxCoordinator`, `OpenInInbox`): add from a search, from
 * Yoin's own menus, from a pasted music link or Navidrome share, from text split into a song list, or from an audio file;
 * Undo; archive (the free Inbox lets it go; the unlimited one keeps it under Archived); find an entry in every account
 * (Android's "In your accounts"); open or play its match, or its own audio; and put it in an account's library by
 * Android's route (`inboxLibraryRoute`): a song → Subsonic / Spotify favorite, Apple Music library; an album → Spotify /
 * Subsonic favorite (save), Apple Music every song.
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
    return when (album.kind) {
        ItemKind.ALBUM -> InboxEntryRecord(
            kind = InboxEntries.KIND_ALBUM, title = album.title, artist = album.subtitle.orEmpty(), album = album.title,
            coverRef = album.coverRef, coverAccountId = account, addedAt = clock(),
            matches = mapOf(account to InboxMatchRecord(album.source, album.id, album.subtitle, inLibrary = album.starred)),
        )
        ItemKind.ARTIST -> InboxEntryRecord(
            kind = InboxEntries.KIND_ARTIST, title = album.title, artist = "", coverRef = album.coverRef, coverAccountId = account,
            addedAt = clock(), matches = mapOf(account to InboxMatchRecord(album.source, album.id)),
        )
        else -> null
    }
}

/** Whether an entry with this kind, title and artist is listed (the search's "In your Inbox"). */
fun YoinApp.inInbox(entry: InboxEntryRecord): Boolean = store.data.value.inbox.any { it.listed && it.dedupeKey == entry.dedupeKey }

/** Yoin's own menus offer Add to Inbox (a song's, an album's, an artist's; Android YOI-63) while an account is in use. */
fun YoinApp.canAddToInbox(): Boolean = store.data.value.activeAccount != null

/** A song's menu: Add to Inbox ("Added in Yoin"). */
fun YoinApp.inboxAddSong(item: TrackItem) {
    inboxEntryOf(item)?.let { inboxAdd(it.copy(origin = InboxEntries.ORIGIN_ADDED)) }
}

/** An album's or an artist's menu: Add to Inbox ("Added in Yoin"). */
fun YoinApp.inboxAddItem(item: LibraryItem) {
    inboxEntryOf(item)?.let { inboxAdd(it.copy(origin = InboxEntries.ORIGIN_ADDED)) }
}

/**
 * Adds [entry] (the same thing again comes back to the top; past ten the oldest leaves), with Undo; one already listed only
 * moves up and says so. Returns the entry's id.
 */
fun YoinApp.inboxAdd(entry: InboxEntryRecord): String? {
    var result: com.gpo.yoin.desktop.data.InboxAdd? = null
    store.update { d ->
        val (list, add) = InboxEntries.add(d.inbox, entry, clock())
        result = add
        d.copy(inbox = list)
    }
    val done = result ?: return null
    // What rolled off the free Inbox leaves its copies (an audio file's, a picture's) once the Undo has had its time.
    if (done.evicted.isNotEmpty()) sweepInboxAudioLater()
    launch {
        if (done.wasListed) {
            showSnack(getString(Res.string.inbox_already))
        } else {
            showSnack(getString(Res.string.inbox_added_toast), getString(Res.string.inbox_card_undo), coverUrl = entry.artworkUrl) {
                store.update { d -> d.copy(inbox = InboxEntries.undo(d.inbox, done)) }
            }
        }
    }
    return done.entryId
}

/**
 * Archives an entry: the free Inbox lets it go (Undo brings it back; the first time, Android's note says so); the unlimited
 * Inbox keeps it under Archived.
 */
fun YoinApp.inboxArchive(id: String) {
    var before: InboxEntryRecord? = null
    store.update { d ->
        val (list, was) = InboxEntries.archive(d.inbox, id, clock())
        before = was
        d.copy(inbox = list)
    }
    val was = before ?: return
    val note = !InboxEntries.unlimited && !store.data.value.settings.inboxArchiveNoteSeen
    if (note) store.settings { it.copy(inboxArchiveNoteSeen = true) }
    launch {
        showSnack(getString(Res.string.inbox_archived), getString(Res.string.inbox_card_undo)) {
            store.update { d ->
                if (d.inbox.any { it.id == id }) d.copy(inbox = d.inbox.map { if (it.id == id) was else it }) else d.copy(inbox = d.inbox + was)
            }
        }
        if (note) showSnack(getString(Res.string.inbox_archive_note), getString(Res.string.inbox_archive_note_ok), holdMs = 9_000) {}
        sweepInboxAudioLater()
    }
}

/** The unlimited Inbox's Archived: an entry back on top of the list. */
fun YoinApp.inboxUnarchive(id: String) {
    store.update { d -> d.copy(inbox = InboxEntries.unarchive(d.inbox, id, clock())) }
    launch { showSnack(getString(Res.string.inbox_unarchived)) }
}

/** Entries being looked for in the account in use (their rows show Searching…). */
val YoinApp.inboxSearching: MutableSet<String> get() = inboxSearchingIds

/**
 * Finds [entry] in the account in use (Android `InboxMatcher`: the service's search by title and artist, the kind and the
 * folded title matching); keeps the match, found or not.
 */
suspend fun YoinApp.inboxFind(entry: InboxEntryRecord) {
    val (account, _) = activeLibrary() ?: return
    inboxFindIn(entry, account)
}

/**
 * Finds [entry] in [accountId] (the account in use's library, or another's opened for the search and closed after; Android
 * `InboxMatcher` over every account). Only a song or album with a title is looked for.
 */
suspend fun YoinApp.inboxFindIn(entry: InboxEntryRecord, accountId: String) {
    if (!entry.matchable) return
    val searching = "${entry.id}@$accountId"
    inboxSearchingIds += searching
    if (accountId == store.data.value.activeAccount?.id) inboxSearchingIds += entry.id
    try {
        val match = withAccountLibrary(accountId) { lib -> findIn(lib, entry) } ?: return // no answer: no verdict
        store.update { d -> d.copy(inbox = d.inbox.map { if (it.id == entry.id) it.copy(matches = it.matches + (accountId to match)) else it }) }
    } finally {
        inboxSearchingIds -= searching
        inboxSearchingIds -= entry.id
    }
}

/** [entry] looked for in every account it hasn't been yet ([force]: again in all of them). */
suspend fun YoinApp.inboxFindAll(entry: InboxEntryRecord, force: Boolean = false) {
    store.data.value.accounts.filter { force || entry.matches[it.id] == null }.forEach { inboxFindIn(entry, it.id) }
}

/** Whether [entry] is being looked for in [accountId]. */
fun YoinApp.inboxSearchingIn(entry: InboxEntryRecord, accountId: String): Boolean = "${entry.id}@$accountId" in inboxSearchingIds

private suspend fun findIn(lib: MusicLibrary, entry: InboxEntryRecord): InboxMatchRecord? = findRow(lib, entry)?.first

/** [findIn], with the song's own row as the service gave it. */
private suspend fun findRow(lib: MusicLibrary, entry: InboxEntryRecord): Pair<InboxMatchRecord, TrackItem?>? {
    val hits = runCatching { lib.search("${entry.title} ${entry.artist}".trim()) }.getOrNull() ?: return null
    val key = InboxEntries.dedupeKey(entry.kind, entry.title, "")
    return if (entry.isAlbum) {
        hits.albums.firstOrNull { InboxEntries.dedupeKey(entry.kind, it.title, "") == key }
            ?.let {
                // A service that has albums in a library is asked for this one (Android `InboxMatcher.albumInLibrary`).
                val there = lib.confirmsAlbumSaves &&
                    runCatching { lib.albumInLibrary(it.id) }.getOrNull()?.membership == LibraryMembership.ADDED
                InboxMatchRecord(it.source, it.id, it.subtitle, inLibrary = it.starred || there) to null
            }
    } else {
        hits.songs.firstOrNull { InboxEntries.dedupeKey(entry.kind, it.track.title, "") == key }
            ?.let { InboxMatchRecord(it.track.source, it.track.id, it.track.album, inLibrary = it.starred) to it }
    } ?: (InboxMatchRecord(lib.source, null) to null)
}

/**
 * [block] on [accountId]'s library: the account in use's as it is, another's opened for the moment and closed after (its
 * sign-in as kept here; Apple Music only on a Mac). Null when there is none.
 */
internal suspend fun <T> YoinApp.withAccountLibrary(accountId: String, block: suspend (MusicLibrary) -> T?): T? {
    if (accountId == store.data.value.activeAccount?.id) return library.value?.let { block(it) }
    val account: Account = store.data.value.accounts.firstOrNull { it.id == accountId } ?: return null
    if (account.kind == AccountKind.APPLE_MUSIC && !com.gpo.yoin.desktop.DesktopOs.isMac) return null
    val lib = openLibrary(account) ?: return null
    return try {
        block(lib)
    } finally {
        runCatching { lib.close() }
    }
}

/** The account in use's match, or null when the entry hasn't been looked for there. */
fun YoinApp.inboxMatch(entry: InboxEntryRecord): InboxMatchRecord? = store.data.value.activeAccount?.id?.let { entry.matches[it] }

/** Whether [accountId] can put this kind in its library (Android `inboxLibraryRoute` ≠ Unsupported). */
fun YoinApp.inboxCanAddToLibrary(entry: InboxEntryRecord, accountId: String? = store.data.value.activeAccount?.id): Boolean {
    if (!entry.matchable) return false
    val account = store.data.value.accounts.firstOrNull { it.id == accountId } ?: return false
    return when (account.kind) {
        AccountKind.APPLE_MUSIC -> com.gpo.yoin.desktop.DesktopOs.isMac
        else -> true
    }
}

/**
 * Opens the entry: its own audio plays (a share's, a file's); a match in the account in use opens (an album's or artist's
 * page) or plays (a song); else a link it came from opens on its service.
 */
fun YoinApp.inboxOpen(entry: InboxEntryRecord) {
    if (entry.playsOwnAudio) {
        inboxPlayOwn(entry)
        return
    }
    val match = inboxMatch(entry)?.takeIf { it.mediaId != null }
    val lib = library.value?.takeIf { match != null && it.source == match.source }
    if (match != null && lib != null) {
        when {
            entry.isAlbum -> nav.go(Route.Album(match.mediaId!!, match.source))
            entry.isArtist -> nav.go(Route.Artist(match.mediaId!!, match.source))
            else -> {
                // What the entry and its match know, at once; what neither does is looked up once it plays ([SongDetails]).
                val coverRef = entry.coverRef.takeIf { entry.coverAccountId == store.data.value.activeAccount?.id }
                val track = DesktopTrack(
                    match.mediaId!!, match.source, entry.title, entry.artist, entry.album ?: match.detail,
                    lib.coverUrl(coverRef) ?: entry.artworkUrl, entry.durationSec?.times(1000L),
                )
                play(listOf(TrackItem(lib.restoreTrack(track), coverRef = coverRef)))
            }
        }
        return
    }
    if (entry.isPlaylist && entry.songs.isNotEmpty()) {
        launch { inboxPlaySongs(entry) }
        return
    }
    entry.linkUrl?.let { openWebPage(it) }
}

/** The tracks an entry's own audio plays as (never a service's: [InboxAudio] ids, not scrobbled). */
fun inboxOwnTracks(entry: InboxEntryRecord): List<DesktopTrack> {
    val songs = if (entry.audioUrl != null) {
        listOf(DesktopTrack(InboxAudio.ID_PREFIX + entry.id, DesktopSource.SUBSONIC, entry.title, entry.artist, entry.album, entry.artworkUrl, entry.durationSec?.times(1000L), streamUrl = entry.audioUrl))
    } else {
        entry.songs.mapIndexedNotNull { i, s ->
            s.audioUrl?.let { url ->
                DesktopTrack("${InboxAudio.ID_PREFIX}${entry.id}:$i", DesktopSource.SUBSONIC, s.title, s.artist, s.album ?: entry.title.takeIf { entry.isAlbum }, entry.artworkUrl, s.durationSec?.times(1000L), streamUrl = url)
            }
        }
    }
    return songs
}

private fun YoinApp.inboxPlayOwn(entry: InboxEntryRecord) {
    val url = entry.audioUrl
    if (url != null && url.startsWith("file:") && !inboxAudio.exists(url)) {
        launch { showSnack(getString(Res.string.inbox_file_missing)) }
        return
    }
    val tracks = inboxOwnTracks(entry).takeIf { it.isNotEmpty() } ?: return
    play(tracks.map { TrackItem(it) })
}

/**
 * A playlist entry's songs (a text list) played in the account in use: each song not looked for there yet is looked for
 * (the folded title matching), the found ones play in order.
 */
suspend fun YoinApp.inboxPlaySongs(entry: InboxEntryRecord) {
    val (account, lib) = activeLibrary() ?: return
    inboxSearchingIds += entry.id
    try {
        val rows = HashMap<Int, TrackItem>()
        val matched = entry.songs.mapIndexed { i, s ->
            s.matches[account] ?: run {
                val probe = InboxEntryRecord(kind = InboxEntries.KIND_SONG, title = s.title, artist = s.artist, addedAt = 0)
                findRow(lib, probe)?.let { (match, row) ->
                    row?.let { rows[i] = it }
                    match
                }
            }
        }
        store.update { d ->
            d.copy(inbox = d.inbox.map { e ->
                if (e.id != entry.id) e else e.copy(songs = e.songs.mapIndexed { i, s -> matched.getOrNull(i)?.let { s.copy(matches = s.matches + (account to it)) } ?: s })
            })
        }
        val tracks = entry.songs.mapIndexedNotNull { i, s ->
            val match = matched.getOrNull(i) ?: return@mapIndexedNotNull null
            val id = match.mediaId ?: return@mapIndexedNotNull null
            // A song just found comes with all the search gave; what one found before lacks is looked up once it plays ([SongDetails]).
            val song = TrackItem(DesktopTrack(id, lib.source, s.title, s.artist, s.album ?: match.detail, durationMs = s.durationSec?.times(1000L)))
            val row = rows[i]?.let(song::filled) ?: song
            row.copy(track = lib.restoreTrack(row.track))
        }
        if (tracks.isEmpty()) showSnack(getString(Res.string.inbox_playlist_none_found)) else play(tracks)
    } finally {
        inboxSearchingIds -= entry.id
    }
}

/** How many of a playlist entry's songs were found in [accountId], of how many looked for (null when none looked for). */
fun inboxSongsFound(entry: InboxEntryRecord, accountId: String?): Pair<Int, Int>? {
    val looked = entry.songs.mapNotNull { s -> accountId?.let { s.matches[it] } }
    if (looked.isEmpty()) return null
    return looked.count { it.mediaId != null } to entry.songs.size
}

/** Puts the entry in the account in use's library by Android's route; the row then says In Library. */
fun YoinApp.inboxAddToLibrary(entry: InboxEntryRecord) {
    val account = store.data.value.activeAccount?.id ?: return
    inboxAddToLibraryIn(entry, account)
}

/** Puts the entry in [accountId]'s library (the account in use's, or another's opened for the moment). */
fun YoinApp.inboxAddToLibraryIn(entry: InboxEntryRecord, accountId: String) {
    val match = entry.matches[accountId]?.takeIf { it.mediaId != null } ?: return
    launch {
        val ok = withAccountLibrary(accountId) { lib ->
            runCatching {
                val id = match.mediaId!!
                when {
                    lib.source == DesktopSource.APPLE_MUSIC && entry.isAlbum ->
                        if (!addAlbumToLibrary(lib, accountId, LibraryItem(id, ItemKind.ALBUM, lib.source, entry.title, entry.artist)).await()) error("not added")
                    lib.source == DesktopSource.APPLE_MUSIC -> {
                        val t = TrackItem(DesktopTrack(id, lib.source, entry.title, entry.artist, entry.album))
                        if (lib.addToLibrary(t) == LibraryMembership.NOT_ADDED) error("not added")
                    }
                    entry.isAlbum -> lib.setFavorite(ItemKind.ALBUM, id, true)
                    else -> lib.setStarred(TrackItem(lib.restoreTrack(DesktopTrack(id, lib.source, entry.title, entry.artist, entry.album))), true)
                }
            }.isSuccess
        } == true
        if (ok) {
            store.update { d ->
                d.copy(inbox = d.inbox.map { e ->
                    if (e.id != entry.id) e else e.copy(state = InboxEntries.STATE_LIBRARY, matches = e.matches + (accountId to match.copy(inLibrary = true)))
                })
            }
        }
        showSnack(getString(if (ok) Res.string.inbox_added_to_library else Res.string.inbox_add_failed))
    }
}

// ------------------------------------------------------------------ pasted links, shares, text, files

/** What a paste did, for the field: a song list to confirm, else done (a toast said what happened). */
sealed interface InboxPasteResult {
    data class TextList(val list: YoinTextSongList) : InboxPasteResult
    data object Done : InboxPasteResult
}

/** The hosts of this computer's Subsonic servers: a share from one of them is in the library already. */
private fun YoinApp.ownHosts(): Set<String> = store.data.value.accounts.filter { it.kind == AccountKind.SUBSONIC }
    .mapNotNull { a -> a.serverUrl?.let { com.gpo.yoin.shared.openin.YoinNavidromeShareParser.hostOf(it) } }.toSet()

/** What [text] would be as a paste (the field offers the matching action). */
fun YoinApp.inboxClassify(text: String): InboxPasted = InboxPaste.classify(text, ownHosts())

/**
 * The clipboard pasted (the Paste key): files copied in Finder / Explorer (pictures and audio files kept), a picture copied
 * from an app (YOI-97), else its text (a link, a share, a song list).
 */
suspend fun YoinApp.inboxPasteClipboard(): InboxPasteResult {
    when (val thing = readClipboardThing()) {
        is ClipboardThing.Files -> {
            inboxAddFiles(thing.paths, InboxEntries.ORIGIN_PASTED)
            return InboxPasteResult.Done
        }
        is ClipboardThing.Picture -> {
            inboxAddImageBytes(thing.png, null, InboxEntries.ORIGIN_PASTED)
            return InboxPasteResult.Done
        }
        null -> Unit
    }
    val text = readClipboard()?.takeIf(String::isNotBlank)
    if (text == null) {
        showSnack(getString(Res.string.inbox_paste_clipboard_empty))
        return InboxPasteResult.Done
    }
    return inboxPaste(text)
}

/**
 * [text] pasted (Android `OpenInInbox`): a music link is read and kept; a Navidrome public share is read and kept with its
 * own audio; a song list comes back to confirm; anything else, or a link Yoin won't keep, says why.
 */
suspend fun YoinApp.inboxPaste(text: String): InboxPasteResult {
    when (val pasted = inboxClassify(text)) {
        is InboxPasted.Link -> {
            inboxPasting = true
            try {
                inboxAdd(InboxLinkReader(inboxHttp).read(pasted.link, clock()))
            } finally {
                inboxPasting = false
            }
        }
        is InboxPasted.Share -> {
            inboxPasting = true
            val read = try {
                InboxShares.read(inboxHttp, pasted.link, clock(), artistLine())
            } finally {
                inboxPasting = false
            }
            when (read) {
                is InboxShareRead.Kept -> inboxAdd(read.entry)
                InboxShareRead.Expired -> showSnack(getString(Res.string.inbox_share_expired))
                InboxShareRead.Failed -> showSnack(getString(Res.string.inbox_share_failed))
            }
        }
        is InboxPasted.TextList -> return InboxPasteResult.TextList(pasted.list)
        InboxPasted.OwnServer -> showSnack(getString(Res.string.inbox_own_server))
        InboxPasted.NeedsPublicShare -> showSnack(getString(Res.string.inbox_needs_public_share))
        InboxPasted.NoLink -> showSnack(getString(Res.string.inbox_paste_no_link))
    }
    return InboxPasteResult.Done
}

/** "A and B" / "A, B and others" in the app's language. */
private suspend fun artistLine(): (List<String>) -> String {
    val two = getString(Res.string.inbox_text_list_artists_two)
    val more = getString(Res.string.inbox_text_list_artists_more)
    return { artists ->
        InboxTextLists.artistLine(artists, { a, b -> two.replace("%1\$s", a).replace("%2\$s", b) }, { a, b -> more.replace("%1\$s", a).replace("%2\$s", b) })
    }
}

/** The confirmed song list kept as a playlist entry ("From text"). */
suspend fun YoinApp.inboxKeepTextList(name: String, songs: List<YoinTextSong>): String? {
    if (songs.isEmpty() || name.isBlank()) return null
    return inboxAdd(InboxTextLists.entryOf(name, songs, clock(), artistLine()))
}

/** An audio file from this computer kept in the Inbox (copied into Yoin's folder; plays at once). */
suspend fun YoinApp.inboxAddFile(path: Path) {
    when (val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { inboxAudio.import(path, clock()) }) {
        is InboxAudioFiles.Imported.Kept -> inboxAdd(r.entry)
        InboxAudioFiles.Imported.NotAudio -> showSnack(getString(Res.string.inbox_file_not_audio))
        InboxAudioFiles.Imported.TooLarge -> showSnack(getString(Res.string.inbox_file_too_large))
        InboxAudioFiles.Imported.Failed -> showSnack(getString(Res.string.inbox_file_failed))
    }
}

/**
 * Copies of files and pictures whose entries left the list go once the Undo has had its time (Android
 * `InboxAudioFiles.watch`, `InboxImages.sweep`).
 */
private fun YoinApp.sweepInboxAudioLater() {
    launch {
        delay(InboxAudioFiles.GRACE_MS + 1_000L)
        val referenced = store.data.value.inbox.flatMap { listOfNotNull(it.audioUrl, it.artworkUrl, it.image?.fileUrl) }.toSet()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            inboxAudio.sweep(referenced, clock())
            inboxImages.sweep(referenced, clock())
        }
    }
}

// ------------------------------------------------------------------ pictures (YOI-97)

/**
 * Files picked, dropped or pasted: pictures kept as pictures, audio files as songs (ten at most at once, as the phone's
 * share); anything else says it wasn't kept.
 */
suspend fun YoinApp.inboxAddFiles(paths: List<Path>, origin: String = InboxEntries.ORIGIN_PICKED) {
    var refused = paths.size > InboxImageFiles.MAX_AT_ONCE
    paths.take(InboxImageFiles.MAX_AT_ONCE).forEach { path ->
        val name = path.fileName?.toString().orEmpty()
        when {
            InboxImageFiles.isImageName(name) -> inboxAddImage(path, origin, alone = paths.size == 1)
            InboxAudioFiles.formatOf(name) != null -> inboxAddFile(path)
            else -> refused = true
        }
    }
    if (refused) showSnack(getString(Res.string.inbox_drop_not_kept))
}

/**
 * A picture file from this computer kept in the Inbox (copied into Yoin's folder); [alone], one with a tide code is the
 * code's song or album instead ([codeEntry]). Returns the entry's id.
 */
suspend fun YoinApp.inboxAddImage(path: Path, origin: String = InboxEntries.ORIGIN_PICKED, alone: Boolean = true): String? =
    keepImage(alone) { inboxImages.import(path, origin, clock()) }

/** A picture's bytes (pasted, or dropped from an app) kept in the Inbox, or its tide code's song or album. Returns the entry's id. */
suspend fun YoinApp.inboxAddImageBytes(bytes: ByteArray, name: String?, origin: String): String? =
    keepImage(alone = true) { inboxImages.importBytes(bytes, name, origin, clock()) }

private suspend fun YoinApp.keepImage(alone: Boolean, read: () -> InboxImageFiles.Imported): String? {
    when (val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { read() }) {
        is InboxImageFiles.Imported.Kept -> {
            val image = r.entry.image!!
            val coded = if (alone) codeEntry(image) else null
            if (coded == null) return inboxAdd(r.entry).also { inboxReadPictures() }
            // Nothing refers to the picture's copy: the code's page is what was put in.
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { inboxImages.delete(image.fileUrl) }
            return inboxAdd(coded)
        }
        InboxImageFiles.Imported.NotImage -> showSnack(getString(Res.string.inbox_image_not_image))
        InboxImageFiles.Imported.Unsupported -> showSnack(getString(Res.string.inbox_image_unsupported))
        InboxImageFiles.Imported.TooLarge -> showSnack(getString(Res.string.inbox_image_too_large))
        InboxImageFiles.Imported.Failed -> showSnack(getString(Res.string.inbox_drop_kept_failed))
    }
    return null
}

/**
 * The song or album the tide code in [image] names (YOI-246), as if its Apple Music link had been pasted. Null without a
 * code, for one no store has, or offline: the picture is then kept as a picture.
 */
private suspend fun YoinApp.codeEntry(image: InboxImageRecord): InboxEntryRecord? {
    val code = tideCodeIn(image) ?: return null
    inboxPasting = true
    return try {
        tideCodePages?.find(code)?.let { InboxLinkReader(inboxHttp).read(it.link, clock()) }
    } catch (_: java.io.IOException) {
        null
    } finally {
        inboxPasting = false
    }
}

/**
 * Something dropped on the Inbox (YOI-97: the drop area's 「什么都可以丢进来」): files (pictures and audio files), a picture
 * from an app, else its text as a paste (a link dragged from the browser, a song list).
 */
suspend fun YoinApp.inboxDrop(t: java.awt.datatransfer.Transferable): InboxPasteResult {
    when (val thing = transferThingOf(t)) {
        is ClipboardThing.Files -> inboxAddFiles(thing.paths, InboxEntries.ORIGIN_PICKED)
        is ClipboardThing.Picture -> inboxAddImageBytes(thing.png, null, InboxEntries.ORIGIN_PICKED)
        null -> transferTextOf(t)?.takeIf(String::isNotBlank)?.let { return inboxPaste(it) }
    }
    return InboxPasteResult.Done
}

/** A picture's song search: the account in use's songs for [query] (null when there is no account). Throws when it failed. */
suspend fun YoinApp.inboxImageSearch(query: String): List<TrackItem>? =
    library.value?.search(query.trim())?.songs?.take(IMAGE_SEARCH_SHOWN)

private const val IMAGE_SEARCH_SHOWN = 6

/** [song], a hit of the account in use, stuck on the picture [entryId] (Android's 「就是这首」); once per song. */
fun YoinApp.inboxImageStick(entryId: String, song: TrackItem) {
    val account = store.data.value.activeAccount?.id ?: return
    val stuck = InboxImageSongRecord(
        accountId = account, source = song.track.source, mediaId = song.track.id, title = song.track.title,
        artist = song.track.artist, album = song.track.album, coverRef = song.coverRef,
        durationSec = song.track.durationMs?.div(1000)?.toInt(), saved = song.starred, fixed = true,
    )
    updateImage(entryId) { songs -> songs.filterNot { it.key == stuck.key } + stuck }
}

/**
 * A song taken off the picture (Android's ✕ 「不是这首」), with Undo: kept as torn off, so looking the names up again
 * doesn't stick it back on.
 */
fun YoinApp.inboxImageTearOff(entryId: String, key: String) {
    val entry = store.data.value.inbox.firstOrNull { it.id == entryId } ?: return
    if (entry.image?.songs?.none { it.key == key } != false) return
    updateImage(entryId) { songs -> songs.map { if (it.key == key) it.copy(dismissed = true) else it } }
    launch {
        showSnack(getString(Res.string.inbox_image_torn), getString(Res.string.inbox_card_undo)) {
            updateImage(entryId) { songs -> songs.map { if (it.key == key) it.copy(dismissed = false) else it } }
        }
    }
}

/** A song stuck on a picture put in its account's library (Android's 「收进资料库」: Subsonic star, Spotify Liked Songs, Apple Music library). */
fun YoinApp.inboxImageSave(entryId: String, key: String) {
    val song = store.data.value.inbox.firstOrNull { it.id == entryId }?.image?.songs?.firstOrNull { it.key == key } ?: return
    launch {
        val ok = withAccountLibrary(song.accountId) { lib ->
            runCatching {
                val track = TrackItem(lib.restoreTrack(DesktopTrack(song.mediaId, lib.source, song.title, song.artist, song.album)))
                if (lib.source == DesktopSource.APPLE_MUSIC) {
                    if (lib.addToLibrary(track) == LibraryMembership.NOT_ADDED) error("not added")
                } else {
                    lib.setStarred(track, true)
                }
            }.isSuccess
        } == true
        if (ok) updateImage(entryId) { songs -> songs.map { if (it.key == key) it.copy(saved = true) else it } }
        showSnack(getString(if (ok) Res.string.inbox_image_saved else Res.string.inbox_image_save_failed))
    }
}

/** Whether a song stuck on a picture plays here: it was found in the account in use. */
fun YoinApp.inboxImageCanPlay(song: InboxImageSongRecord): Boolean =
    song.accountId == store.data.value.activeAccount?.id && library.value?.source == song.source

/** Plays a song stuck on a picture (the account in use's version). */
fun YoinApp.inboxImagePlay(song: InboxImageSongRecord) {
    val lib = library.value?.takeIf { inboxImageCanPlay(song) } ?: return
    val track = lib.restoreTrack(DesktopTrack(song.mediaId, song.source, song.title, song.artist, song.album, song.coverRef?.let { lib.coverUrl(it) }, song.durationSec?.times(1000L)))
    play(listOf(TrackItem(track, coverRef = song.coverRef)))
}

private fun YoinApp.updateImage(entryId: String, change: (List<InboxImageSongRecord>) -> List<InboxImageSongRecord>) {
    store.update { d ->
        d.copy(inbox = d.inbox.map { e -> if (e.id != entryId || e.image == null) e else e.copy(image = e.image.copy(songs = change(e.image.songs))) })
    }
}

/**
 * Yoin's one Search for what was typed or picked on a picture (YOI-97: the Inbox has no search of its own): the words in
 * the top row's field, the Search page searching them. False (and nothing happens) for blank words.
 */
fun YoinApp.searchFromInbox(words: String): Boolean {
    val q = words.trim().takeIf(String::isNotEmpty) ?: return false
    search(q)
    return true
}

/**
 * An Inbox entry Search found, shown where it is kept (YOI-97): the Library full screen on its Inbox, the entry opened
 * there (an archived one: the archive, gone to). The Inbox takes [YoinApp.inboxReveal] and clears it.
 */
fun YoinApp.revealInInbox(entryId: String) {
    inboxReveal = entryId
    showInbox()
}

/** A web search for what was typed on a picture (Android's 「Google 搜索」), in the browser. */
fun YoinApp.inboxWebSearch(query: String) {
    val q = query.trim().takeIf(String::isNotEmpty) ?: return
    openWebPage("https://www.google.com/search?q=" + java.net.URLEncoder.encode(q, Charsets.UTF_8))
}

/** Opens a picture's copy in the system's viewer (Preview on a Mac: its Live Text can copy the words in it). */
fun YoinApp.inboxOpenImageFile(entry: InboxEntryRecord) {
    val url = entry.image?.fileUrl ?: return
    if (!inboxImages.exists(url)) {
        launch { showSnack(getString(Res.string.inbox_file_missing)) }
        return
    }
    runCatching { java.awt.Desktop.getDesktop().open(java.io.File(java.net.URI(url))) }
}
