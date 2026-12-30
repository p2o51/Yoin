package com.gpo.yoin.ui.library

import com.gpo.yoin.data.library.LibraryLists
import com.gpo.yoin.data.library.LibrarySnapshotStore
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.Playlist
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * What the account's library held last time, standing in for each list until this time's read of it is whole, and the
 * keeping of what is read now for next time ([LibrarySnapshotStore]). Main thread only.
 */
internal class LibraryKeptLists(
    private val scope: CoroutineScope,
    private val store: LibrarySnapshotStore?,
    private val account: () -> Account?,
) {
    data class Account(val profileId: String, val provider: String)

    /** Whose lists the loader holds; null between accounts, when nothing is to be kept. */
    var owner: Account? = null
        private set

    /** What was kept when the account was opened, whatever of it has been read again since. */
    var opened: LibraryLists? = null
        private set
    private var kept: LibraryLists? = null
    private var saved: LibraryLists? = null
    private var readJob: Job? = null

    /**
     * The loader starts on the account in use from nothing: its kept lists are read, then [onKept]. At once where this
     * process has had the account in use before.
     */
    fun open(onKept: () -> Unit) {
        val current = account() ?: return
        if (owner == current) return
        owner = current
        val store = store ?: return
        kept = store.held(current.profileId, current.provider)
        opened = kept
        if (kept != null) onKept()
        if (kept?.isComplete == true) return
        readJob = scope.launch {
            val lists = store.read(current.profileId, current.provider) ?: return@launch
            if (owner != current || account() != current) return@launch
            kept = lists
            opened = lists
            onKept()
        }
    }

    fun close() {
        readJob?.cancel()
        owner = null
        opened = null
        kept = null
        saved = null
    }

    /** The account in use, when its lists are known without looking: it was in use before, and nothing changed whose it is. */
    fun knownAccount(): Account? = account()?.takeIf { store?.held(it.profileId, it.provider) != null }

    fun artists(read: List<Artist>?): List<Artist>? = read ?: kept?.artists

    /** Albums come in pages: what was kept stays until the last of them ([whole]), or the list would shrink and grow. */
    fun albums(read: List<Album>?, whole: Boolean): List<Album>? = if (whole) read ?: kept?.albums else kept?.albums ?: read

    fun playlists(read: List<Playlist>?): List<Playlist>? = read ?: kept?.playlists

    fun forgetPlaylists(gone: (Playlist) -> Boolean) {
        kept = kept?.run { copy(playlists = playlists?.filterNot(gone)) }
    }

    /** Whether [view] has rows from last time to show while, or although, it can't be read. */
    fun fill(view: LibraryTab): Boolean {
        val lists = kept ?: return false
        return when (view) {
            LibraryTab.All -> listOf(lists.artists, lists.albums, lists.playlists).any { !it.isNullOrEmpty() }
            LibraryTab.Artists -> !lists.artists.isNullOrEmpty()
            LibraryTab.Albums -> !lists.albums.isNullOrEmpty()
            LibraryTab.Playlists -> !lists.playlists.isNullOrEmpty()
            LibraryTab.Songs, LibraryTab.Favorites, LibraryTab.Blends -> false
        }
    }

    /** What the loader has read, each list only when whole: it replaces what was kept, here and for next time. */
    fun onRead(read: LibraryLists) {
        val before = saved
        if (read.artists === before?.artists && read.albums === before?.albums && read.playlists === before?.playlists) return
        saved = read
        kept = kept?.run {
            LibraryLists(
                artists = artists.takeIf { read.artists == null },
                albums = albums.takeIf { read.albums == null },
                playlists = playlists.takeIf { read.playlists == null },
            )
        }
        val owner = owner?.takeIf { it == account() } ?: return
        if (read != LibraryLists()) store?.save(owner.profileId, owner.provider, read)
    }
}
