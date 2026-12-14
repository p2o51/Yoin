package com.gpo.yoin.data.playlist

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.source.PlaylistContents
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * What each of the user's playlists holds, for Add to playlist's Saved in group and its Recent sort
 * (YOI-49), kept for the app's life so the sheet opens with its checks.
 *
 * No service says which playlists hold a song, so the sheet reads the playlists
 * ([com.gpo.yoin.data.source.MusicLibrary.playlistContents]): lazily (only when the sheet opens),
 * bounded ([maxConcurrent] at a time, at most [maxPlaylists] per open, the source's own per-playlist
 * entry cap), and cached per account and playlist under the playlist's version — Spotify's
 * `snapshot_id`, which changes with every edit, or Subsonic's `changed` time with its song count.
 * An entry whose version still matches is trusted and not read again; one that doesn't is shown
 * while it is read again (it is usually right, and the sheet marks itself as still checking).
 * A playlist with no version (a service that keeps none) is read on every open.
 *
 * Writes made through the sheet are laid over the entry at once ([recordWrite]); the playlist's new
 * version is unknown until the next read, so the next open reads it again.
 */
class PlaylistMembershipIndex(
    private val maxConcurrent: Int = DEFAULT_MAX_CONCURRENT,
    private val maxPlaylists: Int = DEFAULT_MAX_PLAYLISTS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private data class Key(val account: String, val playlistId: MediaId)

    private data class Entry(val version: String?, val contents: PlaylistContents)

    /** A cached answer: [fresh] when it is for the playlist's current version. */
    data class Cached(val contents: PlaylistContents, val fresh: Boolean)

    private val entries = ConcurrentHashMap<Key, Entry>()

    fun peek(account: String, playlist: Playlist): Cached? {
        val entry = entries[Key(account, playlist.id)] ?: return null
        val version = versionOf(playlist)
        return Cached(entry.contents, fresh = version != null && entry.version == version)
    }

    /** The playlists among [playlists] whose answer has to be read again, in their order, at most [maxPlaylists]. */
    fun stale(account: String, playlists: List<Playlist>): List<Playlist> =
        playlists.filter { peek(account, it)?.fresh != true }.take(maxPlaylists)

    /**
     * Reads every stale playlist among [playlists] (in their order, so the rows on screen come
     * first), [maxConcurrent] at a time, and reports each answer through [onAnswer] as it lands
     * (null: unreadable). A failed read is reported as null and leaves the old entry in place.
     */
    suspend fun refresh(
        account: String,
        playlists: List<Playlist>,
        read: suspend (Playlist) -> PlaylistContents?,
        onAnswer: (Playlist, PlaylistContents?) -> Unit,
    ) {
        val due = stale(account, playlists)
        if (due.isEmpty()) return
        val gate = Semaphore(maxConcurrent)
        coroutineScope {
            due.forEach { playlist ->
                launch {
                    val answer = gate.withPermit {
                        try {
                            read(playlist)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }
                    if (answer != null) entries[Key(account, playlist.id)] = Entry(versionOf(playlist), answer)
                    onAnswer(playlist, answer)
                }
            }
        }
    }

    /**
     * Lays a write over the cached entry: [added] raw song ids went in (now — the playlist moves to
     * the top of Recent), [removed] came out. The entry loses its version, so the next open reads
     * the playlist again but shows this meanwhile.
     */
    fun recordWrite(account: String, playlistId: MediaId, added: Collection<String> = emptyList(), removed: Collection<String> = emptyList()) {
        val key = Key(account, playlistId)
        val old = entries[key]?.contents ?: PlaylistContents(emptySet(), latestAddedAt = null, complete = false)
        val ids = (old.trackIds - removed.toSet()) + added
        val latest = if (added.isNotEmpty()) java.time.Instant.ofEpochMilli(clock()).toString() else old.latestAddedAt
        entries[key] = Entry(version = null, contents = old.copy(trackIds = ids, latestAddedAt = latest))
    }

    /** Forgets [playlistId] (a playlist the sheet made, then undone). */
    fun forget(account: String, playlistId: MediaId) {
        entries.remove(Key(account, playlistId))
    }

    companion object {
        const val DEFAULT_MAX_CONCURRENT = 4
        const val DEFAULT_MAX_PLAYLISTS = 200

        /** The version a cached answer is kept under: Spotify `snapshot_id`, else `changed` + song count. */
        fun versionOf(playlist: Playlist): String? =
            playlist.snapshotId?.takeIf(String::isNotBlank)
                ?: playlist.updatedAt?.takeIf(String::isNotBlank)?.let { "$it#${playlist.songCount}" }
    }
}
