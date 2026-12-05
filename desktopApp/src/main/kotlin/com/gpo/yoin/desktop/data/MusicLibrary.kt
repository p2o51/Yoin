package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.data.model.Lyrics

/**
 * One signed-in account's library, as the desktop pages read it. Every call may throw
 * ([LibraryException] for "sign in again" / "not reachable"); pages show the failure in place.
 */
interface MusicLibrary {
    val source: DesktopSource

    /** Shown in the avatar tooltip and Settings ("Navidrome · demo@host"). */
    val label: String

    suspend fun recentlyAdded(count: Int): List<LibraryItem>

    /** Albums (and on Apple Music playlists) played lately, newest first. */
    suspend fun recentlyPlayed(count: Int): List<LibraryItem>

    /** Most-played albums. */
    suspend fun frequent(count: Int): List<LibraryItem>

    suspend fun albums(offset: Int, count: Int): List<LibraryItem>

    /** The most [albums] gives in one page here (Subsonic's `getAlbumList2` takes 500). */
    val albumPageSize: Int get() = 500

    /**
     * Every album in the library, page after page until the service runs out (no cap); [onPage] gets the albums so
     * far after each page, so Library can show them as they come.
     */
    suspend fun allAlbums(onPage: (List<LibraryItem>) -> Unit = {}): List<LibraryItem> {
        val out = ArrayList<LibraryItem>()
        val size = albumPageSize
        var offset = 0
        while (true) {
            val page = albums(offset, size)
            out += page
            if (page.isNotEmpty()) onPage(out.toList())
            if (page.size < size) return out
            offset += page.size
        }
    }

    /** Every artist in the library. */
    suspend fun artists(): List<LibraryItem>

    /** Every playlist in the library. */
    suspend fun playlists(): List<LibraryItem>

    /** A sample of songs (dev hooks; the Songs view reads [songPager]). */
    suspend fun songs(count: Int): List<TrackItem>

    /**
     * Library's Songs view, page by page in the service's own order (Android's Songs filter): Subsonic the newest
     * albums' songs ([NewestAlbumSongsPager]), Apple Music the library's songs, Spotify Liked Songs.
     */
    fun songPager(): SongPager = SongPager.once { songs(Int.MAX_VALUE) }

    /** A playable song again from what the library cache kept (Subsonic: its stream URL with this account's auth). */
    fun restoreTrack(track: com.gpo.yoin.desktop.player.DesktopTrack): com.gpo.yoin.desktop.player.DesktopTrack = track

    suspend fun favorites(): SearchHits

    suspend fun album(id: String): TrackCollection
    suspend fun playlist(id: String): TrackCollection
    suspend fun artist(id: String): ArtistPage
    suspend fun search(query: String): SearchHits

    /** The service's own lyrics for [track]; null when it has none (the app then asks :shared's providers). */
    suspend fun lyrics(track: TrackItem): Lyrics?

    // ---- scores and hearts (Android `MusicWriteActions`; a service without one throws UnsupportedOperationException)

    /** What the heart writes here ([HeartKind]). */
    val heart: HeartKind get() = HeartKind.NONE

    /** Sends a score as the service's 0–5 stars (0 clears) for [songId] ([androidSongId]). */
    suspend fun setRating(songId: String, stars: Int): Unit = throw UnsupportedOperationException("No ratings on $source")

    /** Stars or unstars a song (Subsonic `star` / `unstar`). */
    suspend fun setStarred(track: TrackItem, starred: Boolean): Unit = throw UnsupportedOperationException("No favorites on $source")

    /** The service's own heart for a song now; null when it can't tell. */
    suspend fun isStarred(track: TrackItem): Boolean? = null

    /** Whether the song is in the user's library (Apple Music). */
    suspend fun libraryMembership(track: TrackItem): LibraryMembership = throw UnsupportedOperationException("No library on $source")

    /** Adds the song to the user's library (Apple Music), confirmed or still pending. */
    suspend fun addToLibrary(track: TrackItem): LibraryMembership = throw UnsupportedOperationException("No library on $source")

    // ---- playlists (Android `MusicWriteActions.addTracksToPlaylist` / `createPlaylist`; the heart's long press)

    /** Whether songs can be added to playlists here (the heart's long press opens the picker only then). */
    val playlistWrites: Boolean get() = false

    /** The playlists the signed-in user may add to (Android: `canWrite`), for the picker. */
    suspend fun writablePlaylists(): List<LibraryItem> = throw UnsupportedOperationException("No playlist writes on $source")

    /** Appends [songIds] to the playlist [playlistId]. */
    suspend fun addToPlaylist(playlistId: String, songIds: List<String>): Unit = throw UnsupportedOperationException("No playlist writes on $source")

    /**
     * Creates a playlist named [name] holding [songIds] and returns its id. Throws [PlaylistCreatedButNotFilled] when
     * the playlist was made but the songs couldn't be added (Android's "Created X but couldn't add tracks").
     */
    suspend fun createPlaylist(name: String, songIds: List<String>): String = throw UnsupportedOperationException("No playlist writes on $source")

    /**
     * Takes [songIds] out of the playlist [playlistId] (Android `removeTracksFromPlaylist`): every copy, or with
     * [lastCopyOnly] only the last one (an Undo of an add that went to the end).
     */
    suspend fun removeFromPlaylist(playlistId: String, songIds: List<String>, lastCopyOnly: Boolean = false): Unit =
        throw UnsupportedOperationException("No playlist writes on $source")

    /** Deletes (Spotify: unfollows) a playlist the user made: the Undo of a playlist just created. */
    suspend fun deletePlaylist(playlistId: String): Unit = throw UnsupportedOperationException("No playlist writes on $source")

    /** Whether [songId] is in the playlist [playlistId] now (the playlist popover's checks). */
    suspend fun playlistContains(playlistId: String, songId: String): Boolean = playlist(playlistId).tracks.any { it.track.id == songId }

    /** A cover URL for a persisted [LibraryItem.coverRef] / [TrackSnapshot.coverRef]. */
    fun coverUrl(coverRef: String?, sizePx: Int = 600): String?

    fun close() {}
}

/** Pages of songs for Library's Songs view; [next] gives the next page, empty only at the end. One call at a time. */
interface SongPager {
    val reachedEnd: Boolean

    suspend fun next(): List<TrackItem>

    companion object {
        /** A pager whose one page is the whole list. */
        fun once(read: suspend () -> List<TrackItem>): SongPager = object : SongPager {
            override var reachedEnd = false
                private set

            override suspend fun next(): List<TrackItem> {
                if (reachedEnd) return emptyList()
                return read().also { reachedEnd = true }
            }
        }
    }
}

/** The playlist was created, the songs didn't go in. */
class PlaylistCreatedButNotFilled(cause: Throwable) : Exception(cause.message, cause)

class LibraryException(val reason: Reason, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Reason { SIGN_IN_AGAIN, UNREACHABLE, NOT_FOUND, NOT_AVAILABLE, OTHER }
}
