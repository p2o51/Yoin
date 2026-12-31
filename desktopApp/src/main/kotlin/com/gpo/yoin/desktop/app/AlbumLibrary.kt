package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.DetailCache
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryAddUnconfirmedException
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.LibraryMembership
import com.gpo.yoin.desktop.data.MusicLibrary
import com.gpo.yoin.desktop.data.TrackCollection
import com.gpo.yoin.desktop.data.trackKeyOf
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.album_remove_failed
import com.gpo.yoin.desktop.res.album_removed_from_library
import com.gpo.yoin.desktop.res.album_save_failed
import com.gpo.yoin.desktop.res.album_saved_to_library
import com.gpo.yoin.desktop.res.inbox_card_undo
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import org.jetbrains.compose.resources.getString

/*
 * An album's library row (Android `DetailMenu` + `AlbumTrackFavoritesCoordinator.toggleLibrarySaved`): Spotify saves an
 * album and takes it out again (Your Library), at once on the page. Apple Music only takes one in, whole, and says later
 * whether it did (Android `ConfirmedAlbumSaves`, YOI-237): the row says "Saving to library…" until the library has all of
 * it, then only that it is there; the way out is Apple Music's own app. Subsonic albums have no such row on Android. The
 * row is left out until the state is known.
 */

/** What an album's library row says, and does when chosen (Android `AlbumLibraryRow`). */
enum class AlbumLibraryRow {
    /** Not in the library, or not all of it. */
    SAVE,

    /** On its way in; the row only says so. */
    SAVING,

    /** In the library of a service that takes albums out again. */
    REMOVE,

    /** In the library of one that doesn't (Apple Music); the row only says so. */
    IN_LIBRARY,
}

/** The adds under way and the newest question about each album, by account: a switch in the middle leaves both right. */
internal class AlbumAdds {
    val running = androidx.compose.runtime.mutableStateMapOf<String, Deferred<Boolean>>()
    val asked = HashMap<String, Asked>()

    class Asked(val atMs: Long)
}

private fun addKey(accountId: String, item: LibraryItem) = "$accountId/${item.key}"

/** Whether [item] has a library row: an album of the account in use, on Spotify or Apple Music. */
fun YoinApp.savesAlbum(item: LibraryItem): Boolean {
    val lib = library.value ?: return false
    if (item.kind != ItemKind.ALBUM || lib.source != item.source) return false
    return lib.confirmsAlbumSaves || item.source == DesktopSource.SPOTIFY_CONNECT && lib.favoriteItems
}

/** [item]'s library row as last known here; null leaves it out (no such row, or not known yet: [refreshAlbumSaved]). */
fun YoinApp.albumLibraryRow(item: LibraryItem): AlbumLibraryRow? {
    if (!savesAlbum(item)) return null
    val accountId = store.data.value.activeAccount?.id ?: return null
    if (addKey(accountId, item) in albumAdds.running) return AlbumLibraryRow.SAVING
    return when (albumSaved[item.key]) {
        LibraryMembership.ADDED -> if (library.value?.confirmsAlbumSaves == true) AlbumLibraryRow.IN_LIBRARY else AlbumLibraryRow.REMOVE
        LibraryMembership.PENDING -> AlbumLibraryRow.SAVING
        LibraryMembership.NOT_ADDED -> AlbumLibraryRow.SAVE
        LibraryMembership.UNKNOWN, null -> null
    }
}

/**
 * Asks the service what its library has of [item]; the menus read [albumLibraryRow]. Spotify's answer is kept for the
 * session; Apple Music is asked each time, as the album may have been added or removed in its own app a moment ago.
 */
fun YoinApp.refreshAlbumSaved(item: LibraryItem) {
    if (!savesAlbum(item)) return
    val lib = library.value ?: return
    if (lib.confirmsAlbumSaves) return askAlbumInLibrary(lib, item, sinceLastMs = SAME_OPENING_MS)
    if (item.key in albumSaved) return
    launch {
        val saved = runCatching { lib.isFavorite(ItemKind.ALBUM, item.id) }.getOrNull() ?: return@launch
        // Not over what a tap has changed since another question was answered.
        if (library.value === lib && item.key !in albumSaved) albumSaved[item.key] = if (saved) LibraryMembership.ADDED else LibraryMembership.NOT_ADDED
    }
}

/** Opening a page, its menu and coming to the front may each ask at once; coming back from another app takes longer. */
private const val SAME_OPENING_MS = 1_000L

private fun YoinApp.askAlbumInLibrary(lib: MusicLibrary, item: LibraryItem, sinceLastMs: Long) {
    val accountId = store.data.value.activeAccount?.id ?: return
    val key = addKey(accountId, item)
    val now = clock()
    val ask = AlbumAdds.Asked(now)
    synchronized(albumAdds) {
        if (key in albumAdds.running) return
        if (albumAdds.asked[key]?.let { now - it.atMs < sinceLastMs } == true) return
        albumAdds.asked[key] = ask
    }
    launch {
        val songsBefore = marks.hearts.value
        // A failed question leaves what was known.
        val answer = runCatching { lib.albumInLibrary(item.id) }.getOrNull() ?: return@launch
        val albumChanged = synchronized(albumAdds) {
            // Asked again since, or before an add: the newer one knows better. Another account's answer is not this one's.
            if (albumAdds.asked[key] !== ask || key in albumAdds.running || library.value !== lib) return@launch
            val before = albumSaved.put(item.key, answer.membership)
            before != null && before != answer.membership
        }
        val songsChanged = marks.learnLibrary(songKeys(item, answer.songs), pageTracks(item).mapTo(HashSet()) { it.key }, songsBefore)
        if (albumChanged || songsChanged) albumLibraryChanged(accountId, item)
    }
}

private fun songKeys(item: LibraryItem, songs: Set<String>): Set<String> = songs.mapTo(HashSet()) { trackKeyOf(item.source, it) }

/** The album's songs, where its page has been read. */
private fun YoinApp.pageTracks(item: LibraryItem) = details.peek<TrackCollection>(DetailCache.Key(ItemKind.ALBUM, item.id))?.tracks.orEmpty()

/** Library reads its lists again, and Home; the page of a library album lists the songs it has now. */
private fun YoinApp.albumLibraryChanged(accountId: String, item: LibraryItem) {
    libraryFeed.changed(accountId)
    if (store.data.value.activeAccount?.id != accountId) return
    keptHome = null
    if (!item.id.all(Char::isDigit)) {
        details.expire(DetailCache.Key(ItemKind.ALBUM, item.id))
        detailRevision++
    }
}

/**
 * Puts the whole of [item] in [accountId]'s library through [lib], where that says only later whether it has it
 * ([MusicLibrary.confirmsAlbumSaves]). A second call while one is under way waits for that one. It outlives the page and
 * the account in use. False: refused, or accepted and never there.
 */
internal fun YoinApp.addAlbumToLibrary(lib: MusicLibrary, accountId: String, item: LibraryItem): Deferred<Boolean> {
    val key = addKey(accountId, item)
    val done = CompletableDeferred<Boolean>()
    synchronized(albumAdds) {
        albumAdds.running[key]?.let { return it }
        albumAdds.running[key] = done
        // A question still out was asked before the add.
        albumAdds.asked.remove(key)
    }
    fun inUse() = store.data.value.activeAccount?.id == accountId
    launch {
        // The menu closes with the click, and Apple Music takes seconds: the songs going in show it meanwhile.
        val goingIn = if (inUse()) marks.albumAddStarted(pageTracks(item)) else emptySet()
        var ok = false
        var unconfirmed = false
        try {
            val answer = lib.saveAlbum(item.id)
            ok = true
            if (inUse()) {
                albumSaved[item.key] = answer.membership
                marks.learnLibrary(songKeys(item, answer.songs), emptySet(), marks.hearts.value)
            }
            if (answer.membership == LibraryMembership.ADDED) albumLibraryChanged(accountId, item)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            unconfirmed = e is LibraryAddUnconfirmedException
            CrashLog.warn("library", "album add failed: ${com.gpo.yoin.desktop.data.LibraryException.describe(e)}")
        } finally {
            marks.albumAddEnded(goingIn)
            synchronized(albumAdds) { albumAdds.running.remove(key) }
            done.complete(ok)
        }
        // Some of its songs may have gone in.
        if (unconfirmed) library.value?.takeIf { inUse() && it.confirmsAlbumSaves }?.let { askAlbumInLibrary(it, item, sinceLastMs = 0L) }
    }
    return done
}

/**
 * Saves [item] to the library or takes it out ([saved] false): on Spotify at once on the page, put back with "Couldn't
 * save to library" / "Couldn't remove from library" when the service refuses (Android's messages); a toast with Undo when
 * done. On Apple Music only the first, and only once the library has it.
 */
fun YoinApp.setAlbumSaved(item: LibraryItem, saved: Boolean, undoable: Boolean = true) {
    if (!savesAlbum(item)) return
    val lib = library.value ?: return
    if (lib.confirmsAlbumSaves) {
        val accountId = store.data.value.activeAccount?.id ?: return
        if (!saved || albumLibraryRow(item) != AlbumLibraryRow.SAVE) return
        val add = addAlbumToLibrary(lib, accountId, item)
        launch {
            val ok = add.await()
            // Said of the account it was for, and not while the library can't be asked.
            if (store.data.value.activeAccount?.id != accountId || ok && albumSaved[item.key] != LibraryMembership.ADDED) return@launch
            showSnack(getString(if (ok) Res.string.album_saved_to_library else Res.string.album_save_failed), coverUrl = item.coverUrl)
        }
        return
    }
    val before = albumSaved[item.key]
    albumSaved[item.key] = if (saved) LibraryMembership.ADDED else LibraryMembership.NOT_ADDED
    launch {
        val ok = runCatching { lib.setFavorite(ItemKind.ALBUM, item.id, saved) }.isSuccess
        if (!ok) {
            if (before == null) albumSaved.remove(item.key) else albumSaved[item.key] = before
            showSnack(getString(if (saved) Res.string.album_save_failed else Res.string.album_remove_failed), coverUrl = item.coverUrl)
            return@launch
        }
        val text = getString(if (saved) Res.string.album_saved_to_library else Res.string.album_removed_from_library)
        if (undoable) {
            showSnack(text, getString(Res.string.inbox_card_undo), coverUrl = item.coverUrl) { setAlbumSaved(item, !saved, undoable = false) }
        } else {
            showSnack(text, coverUrl = item.coverUrl)
        }
    }
}
