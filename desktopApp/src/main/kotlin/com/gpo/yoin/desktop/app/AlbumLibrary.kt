package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.album_remove_failed
import com.gpo.yoin.desktop.res.album_removed_from_library
import com.gpo.yoin.desktop.res.album_save_failed
import com.gpo.yoin.desktop.res.album_saved_to_library
import com.gpo.yoin.desktop.res.inbox_card_undo
import org.jetbrains.compose.resources.getString

/*
 * Save to library / Remove from library for an album (Android `DetailMenu` + `AlbumTrackFavoritesCoordinator
 * .toggleLibrarySaved`, `Capability.ALBUM_SAVE`): only Spotify saves whole albums (Your Library); Apple Music adds songs
 * one by one (the album rows' library key, as on Android) and can't take anything out of the library; Subsonic albums
 * have no such row on Android. The row waits for the album's saved state (`/v1/me/library/contains`) and is left out
 * until it is known, as Android's row grows in once the state lands.
 */

/** Whether [item] gets Save to library / Remove from library: a Spotify album, with the Spotify account in use. */
fun YoinApp.savesAlbum(item: LibraryItem): Boolean {
    val lib = library.value ?: return false
    return item.kind == ItemKind.ALBUM && item.source == DesktopSource.SPOTIFY_CONNECT && lib.source == item.source && lib.favoriteItems
}

/** The album's saved state as last known here; null until it has been asked ([refreshAlbumSaved]). */
fun YoinApp.albumSavedState(item: LibraryItem): Boolean? = if (savesAlbum(item)) albumSaved[item.key] else null

/** Asks the service whether [item] is saved (once per session unless [force]); the menus read [albumSavedState]. */
fun YoinApp.refreshAlbumSaved(item: LibraryItem, force: Boolean = false) {
    if (!savesAlbum(item)) return
    if (!force && item.key in albumSaved) return
    val lib = library.value ?: return
    launch {
        val saved = runCatching { lib.isFavorite(ItemKind.ALBUM, item.id) }.getOrNull() ?: return@launch
        if (library.value === lib) albumSaved[item.key] = saved
    }
}

/**
 * Saves [item] to the library or takes it out ([saved] false): at once on the page, put back with "Couldn't save to
 * library" / "Couldn't remove from library" when the service refuses (Android's messages); a toast with Undo when done.
 */
fun YoinApp.setAlbumSaved(item: LibraryItem, saved: Boolean, undoable: Boolean = true) {
    if (!savesAlbum(item)) return
    val lib = library.value ?: return
    val before = albumSaved[item.key]
    albumSaved[item.key] = saved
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
