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

    /**
     * The service can look its library's songs up by name ([songSearch]). Where it can't, the Songs view's filter reads
     * the rest of [songPager].
     */
    val findsSongs: Boolean get() = false

    /** The library's songs [query] names, as the service finds them; only where [findsSongs]. */
    fun songSearch(query: String): SongPager = throw UnsupportedOperationException("No song search on $source")

    /** A playable song again from what the library cache kept (Subsonic: its stream URL with this account's auth). */
    fun restoreTrack(track: com.gpo.yoin.desktop.player.DesktopTrack): com.gpo.yoin.desktop.player.DesktopTrack = track

    /** How many songs [songDetails] is asked about at a time. */
    val songDetailsAtOnce: Int get() = 3

    /**
     * What the service knows of the songs [ids] (as [com.gpo.yoin.desktop.player.DesktopTrack.id] has them), for a queue
     * made from less: null for a song it doesn't have, none for one that couldn't be asked about now. Never throws.
     */
    suspend fun songDetails(ids: List<String>): Map<String, TrackItem?> = emptyMap()

    suspend fun favorites(): SearchHits

    /**
     * Home's Made For You: the playlists the service makes for this listener (Apple Music's personal mixes). None where
     * the service offers none to apps like Yoin: Spotify's are only reachable through its phone app (Android's App
     * Remote), and its Web API answers 404 for them since 2024-11-27; Subsonic servers make none.
     */
    suspend fun madeForYou(): List<LibraryItem> = emptyList()

    suspend fun album(id: String): TrackCollection
    suspend fun playlist(id: String): TrackCollection
    suspend fun artist(id: String): ArtistPage
    suspend fun search(query: String): SearchHits

    /** Page [page] of [query]'s [kind] rows alone (0 = the ones [search] gave), where [SearchHits.more] says there are more. */
    suspend fun searchMore(query: String, kind: ItemKind, page: Int): SearchHits = SearchHits()

    /** The service's own lyrics for [track]; null when it has none (the app then asks :shared's providers). Throws when it can't be reached. */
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

    /**
     * Follow / favorite an artist or an album (Android `Capability.FAVORITES`: Subsonic `star` with `artistId` / `albumId`,
     * Spotify's Your Library `PUT` / `DELETE /v1/me/library?uris=`); Apple Music has none ([favoriteItems] false).
     */
    val favoriteItems: Boolean get() = false

    suspend fun setFavorite(kind: ItemKind, id: String, on: Boolean): Unit = throw UnsupportedOperationException("No favorites on $source")

    /** The service's state for an artist or album now; null when it can't tell (the item's own `starred` then). */
    suspend fun isFavorite(kind: ItemKind, id: String): Boolean? = null

    /** Whether the song is in the user's library (Apple Music). */
    suspend fun libraryMembership(track: TrackItem): LibraryMembership = throw UnsupportedOperationException("No library on $source")

    /** Adds the song to the user's library (Apple Music), confirmed or still pending. */
    suspend fun addToLibrary(track: TrackItem): LibraryMembership = throw UnsupportedOperationException("No library on $source")

    /**
     * Whole albums go into the library here, and the service only says later whether one did (Android
     * `ServiceFeatures.confirmsAlbumSaves`: Apple Music): asked with [albumInLibrary], put in with [saveAlbum], and
     * never taken out. Spotify's albums are [favoriteItems].
     */
    val confirmsAlbumSaves: Boolean get() = false

    /** What the library has of the album [id], asked of the service now. */
    suspend fun albumInLibrary(id: String): AlbumInLibrary = throw UnsupportedOperationException("No album library on $source")

    /**
     * Puts the whole album in. [LibraryMembership.ADDED]: the library has it, already or now; [LibraryMembership.PENDING]:
     * accepted, and the library couldn't be asked. Throws [LibraryAddUnconfirmedException] where the service said yes and
     * the album never came, another exception where it can't be added.
     */
    suspend fun saveAlbum(id: String): AlbumInLibrary = throw UnsupportedOperationException("No album library on $source")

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

    // ---- playlist editing (Mac 0.8 WP12; Android PlaylistDetailViewModel rename / delete / remove, `canWrite` playlists)

    /** Renames a playlist the user may edit ([LibraryItem.editable]); Subsonic `updatePlaylist` name, Spotify `PUT`. */
    suspend fun renamePlaylist(playlistId: String, name: String): Unit = throw UnsupportedOperationException("No playlist writes on $source")

    /**
     * Takes the song at row [index] of the playlist page out (the copy of [songId] nearest that row, as Android) and
     * returns the position it had in the playlist as the service keeps it, for [restorePlaylistRow] (-1: it was gone
     * already, nothing to undo).
     */
    suspend fun removePlaylistRow(playlistId: String, index: Int, songId: String): Int = throw UnsupportedOperationException("No playlist writes on $source")

    /** Puts [songId] back at [position] (what [removePlaylistRow] returned): the toast's Undo. */
    suspend fun restorePlaylistRow(playlistId: String, songId: String, position: Int): Unit = throw UnsupportedOperationException("No playlist writes on $source")

    // ---- links (Mac 0.8 WP12; Android MusicMetadata.webUrl / createShareLink)

    /** The service whose public page [id] has ([webUrl]): Spotify or Apple Music; null without one (Subsonic, library-only ids). */
    fun webService(kind: ItemKind, id: String): WebService? = null

    /** The public page of a song / album / artist / playlist on the service ([webService]); null without one. */
    suspend fun webUrl(kind: ItemKind, id: String): String? = null

    /** Whether a share link can be made on the server for it ([createShareLink]: Subsonic, not artists, not refused). */
    fun canShareLink(kind: ItemKind): Boolean = false

    /** A public link made on the server (Subsonic `createShare`, named [description]); throws when it refuses. */
    suspend fun createShareLink(kind: ItemKind, id: String, description: String?): String =
        throw UnsupportedOperationException("No share links on $source")

    /** Whether [songId] is in the playlist [playlistId] now (the playlist popover's checks). */
    suspend fun playlistContains(playlistId: String, songId: String): Boolean = playlist(playlistId).tracks.any { it.track.id == songId }

    /** A cover URL for a persisted [LibraryItem.coverRef] / [TrackSnapshot.coverRef]. */
    fun coverUrl(coverRef: String?, sizePx: Int = 600): String?

    fun close() {}
}

/** [MusicLibrary.songDetails] a song at a time ([read]): it ends at the first failure the next one would meet too. */
internal suspend fun detailsOfEach(ids: List<String>, read: suspend (String) -> TrackItem?): Map<String, TrackItem?> {
    val out = LinkedHashMap<String, TrackItem?>()
    for (id in ids) {
        out[id] = try {
            read(id)
        } catch (e: LibraryException) {
            val status = e.status ?: 0
            val thisOne = e.reason == LibraryException.Reason.NOT_FOUND ||
                e.reason == LibraryException.Reason.OTHER && status != 429 && status < 500
            if (thisOne) null else return out
        }
    }
    return out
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

/** A search's songs, [pageSize] at a time by offset ([load]); a song comes once. */
class SongSearchPager(
    private val pageSize: Int = 200,
    private val load: suspend (offset: Int, count: Int) -> List<TrackItem>,
) : SongPager {
    private var offset = 0
    private val seen = HashSet<String>()

    override var reachedEnd = false
        private set

    override suspend fun next(): List<TrackItem> {
        if (reachedEnd) return emptyList()
        val page = load(offset, pageSize)
        offset += page.size
        val fresh = page.filter { seen.add(it.key) }
        // A short page is the last one; a full one with nothing new is from a server that ignores the offset.
        reachedEnd = page.size < pageSize || fresh.isEmpty()
        return fresh
    }
}

/** Where Open in … goes (Android `openInLabel`: open.spotify.com / music.apple.com links). */
enum class WebService { SPOTIFY, APPLE_MUSIC }

/** Android `WebLinkKind.path` for the services' URLs. */
fun ItemKind.webPath(): String = when (this) {
    ItemKind.ALBUM -> "album"
    ItemKind.ARTIST -> "artist"
    ItemKind.PLAYLIST -> "playlist"
    ItemKind.SONG -> "track"
}

/**
 * The index in [ids] of the copy of [songId] nearest [index] (Android `playlistIndexNearest`: the page's row and the
 * playlist as the server holds it now may differ); -1 when it isn't there.
 */
fun nearestIndexOf(ids: List<String>, songId: String, index: Int): Int {
    if (ids.getOrNull(index) == songId) return index
    return ids.indices.filter { ids[it] == songId }.minByOrNull { kotlin.math.abs(it - index) } ?: -1
}

/** The playlist was created, the songs didn't go in. */
class PlaylistCreatedButNotFilled(cause: Throwable) : Exception(cause.message, cause)

/**
 * A service read or write that failed, as the pages show it ([reason]); [status] and [endpoint] (a path template such as
 * `GET /me/albums`, never a URL with its query or a token) say which call failed, for the log ([describe]).
 */
class LibraryException(
    val reason: Reason,
    message: String,
    cause: Throwable? = null,
    val status: Int? = null,
    val endpoint: String? = null,
) : Exception(message, cause) {
    enum class Reason { SIGN_IN_AGAIN, UNREACHABLE, NOT_FOUND, NOT_AVAILABLE, OTHER }

    companion object {
        /**
         * One log line for a failed read (YOI-95: "library read failed: LibraryException" said nothing): the exception's
         * kind, the reason, the HTTP status and the endpoint when the service said them, and the message (the log
         * redacts credentials; Spotify's messages carry only the status, the path template and Spotify's reason).
         */
        fun describe(e: Throwable): String {
            val le = generateSequence(e) { it.cause }.filterIsInstance<LibraryException>().firstOrNull()
            return buildString {
                append(e::class.java.simpleName)
                if (le != null) {
                    append(" reason=").append(le.reason)
                    le.status?.let { append(" status=").append(it) }
                    le.endpoint?.let { append(" endpoint=").append(it) }
                }
                (le?.cause ?: e).message?.takeIf(String::isNotBlank)?.let { append(" — ").append(it.take(240)) }
            }
        }
    }
}
