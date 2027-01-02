package com.gpo.yoin.desktop.spotify

import com.gpo.yoin.desktop.data.ArtistPage
import com.gpo.yoin.desktop.data.HeartKind
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryException
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.MusicLibrary
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.data.TrackCollection
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.detailsOfEach
import com.gpo.yoin.desktop.data.webPath
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.data.model.Lyrics
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A Spotify account's library (Android `SpotifyLibraryFacade` + the source's single-flight caches): saved albums,
 * playlists, followed artists (plus the artists of saved albums and songs), Liked Songs, album / playlist / artist
 * pages and search, all over the Web API. The lists are read once and kept for the session (Android keeps them in
 * memory too and mirrors them in Room; the Mac doesn't persist them); [reload] drops them.
 *
 * The heart is Liked Songs (`PUT` / `DELETE /v1/me/library`), shown at once and kept over the cached list until a
 * fresh read has it (Android's `SavedTrackDelta`). Scores stay local: Spotify has no rating API.
 */
class SpotifyLibrary(
    val api: SpotifyApi,
    override val label: String,
) : MusicLibrary {
    override val source = DesktopSource.SPOTIFY_CONNECT

    private val savedTracks = Cached { api.savedTracks() }
    private val savedAlbums = Cached { api.savedAlbums() }
    private val playlists = Cached { api.playlists() }
    private val followed = Cached { api.followedArtists() }
    private val recent = Cached { runCatching { api.recentlyPlayed() }.getOrDefault(emptyList()) }

    /** Track id → saved, written this session and not yet seen in a fresh list (Android `SavedTrackDelta`). */
    private val savedDelta = ConcurrentHashMap<String, Boolean>()

    /** Playlist id → for each visible row, its raw offset in the playlist (local files and episodes skipped). */
    private val playlistOffsets = ConcurrentHashMap<String, List<Int>>()

    /** Playlist id → its snapshot id when its page was read (Android passes the page's snapshot with a removal). */
    private val playlistSnapshots = ConcurrentHashMap<String, String>()

    /** The raw offset of visible row [index] of [playlistId], if the page was read (for a position start). */
    fun playlistOffset(playlistId: String, index: Int): Int? = playlistOffsets[playlistId]?.getOrNull(index)

    fun reload() {
        listOf(savedTracks, savedAlbums, playlists, followed, recent).forEach { it.clear() }
        playlistOffsets.clear()
    }

    private suspend fun savedIds(): Set<String> = guard {
        val listed = savedTracks.get().mapNotNullTo(HashSet()) { it.track?.id }
        savedDelta.forEach { (id, saved) -> if (saved) listed += id else listed -= id }
        listed
    }

    /** What's known without a read: the cached list (if any) with this session's writes. */
    private fun knownSavedIds(): Set<String> {
        val listed = savedTracks.peek()?.mapNotNullTo(HashSet()) { it.track?.id } ?: HashSet()
        savedDelta.forEach { (id, saved) -> if (saved) listed += id else listed -= id }
        return listed
    }

    /**
     * Which of a page's songs are in Liked Songs (Android `favoriteStates`: `GET /v1/me/library/contains`, 40 a call):
     * the first [LIKED_CHECK_MAX] are asked, the rest use what's known; this session's writes win.
     */
    private suspend fun likedAmong(tracks: List<SpotifyTrack>): Set<String> {
        val known = knownSavedIds().toHashSet()
        val ids = tracks.mapNotNull { it.id }.distinct().take(LIKED_CHECK_MAX)
        val answers = try {
            api.libraryContains(ids.map { "spotify:track:$it" })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return known
        }
        ids.zip(answers).forEach { (id, saved) -> if (savedDelta[id] == null) { if (saved) known += id else known -= id } }
        return known
    }

    override suspend fun songDetails(ids: List<String>): Map<String, TrackItem?> = detailsOfEach(ids) { uri ->
        guard { api.track(uri.substringAfterLast(':')) }.let { SpotifyMapper.track(it, saved = knownSavedIds()) }
    }

    override suspend fun recentlyAdded(count: Int) = guard {
        savedAlbums.get().sortedByDescending { it.addedAt.orEmpty() }.mapNotNull { s -> SpotifyMapper.savedAlbum(s) }.take(count)
    }

    /** Albums of the songs played lately (Android `getRecentlyPlayedAlbums`; needs `user-read-recently-played`). */
    override suspend fun recentlyPlayed(count: Int) = guard {
        recent.get().mapNotNull { h -> h.track?.album?.let { a -> SpotifyMapper.album(a)?.copy(playedAt = h.playedAt) } }.distinctBy { it.id }.take(count)
    }

    /** Spotify keeps no play counts: the saved albums you've had longest. */
    override suspend fun frequent(count: Int) = guard {
        savedAlbums.get().sortedBy { it.addedAt.orEmpty() }.mapNotNull { s -> SpotifyMapper.savedAlbum(s) }.take(count)
    }

    override suspend fun albums(offset: Int, count: Int) = guard {
        savedAlbums.get().mapNotNull { s -> SpotifyMapper.savedAlbum(s) }.drop(offset).take(count)
    }

    /** Followed artists, then the artists of saved albums and Liked Songs (Android `libraryArtists`). */
    override suspend fun artists() = guard {
        val out = LinkedHashMap<String, LibraryItem>()
        followed.get().forEach { out[it.id] = SpotifyMapper.artist(it) }
        savedAlbums.get().forEach { s ->
            val a = s.album ?: return@forEach
            val cover = SpotifyMapper.image(a.images)
            a.artists.filter { it.id.isNotEmpty() }.forEach { ar ->
                out.getOrPut(ar.id) { LibraryItem(ar.id, com.gpo.yoin.desktop.data.ItemKind.ARTIST, source, ar.name, coverUrl = cover, coverRef = cover) }
            }
        }
        out.values.toList()
    }

    override suspend fun playlists() = guard {
        val myId = myIdOrNull()
        playlists.get().sortedBy { it.name.lowercase() }.map { p -> SpotifyMapper.playlist(p).copy(editable = myId != null && p.owner?.id == myId) }
    }

    /** The signed-in user's id; null when it can't be read (then nothing is editable). */
    private suspend fun myIdOrNull(): String? = try {
        me.get().id
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** Library › Songs on Spotify: Liked Songs, newest first. */
    override suspend fun songs(count: Int) = guard {
        val saved = savedIds()
        savedTracks.get().filter { it.track?.id in saved }.mapNotNull { s -> s.track?.let { SpotifyMapper.track(it, saved = saved, addedAt = s.addedAt) } }.take(count)
    }

    override suspend fun favorites() = guard {
        val saved = savedIds()
        SearchHits(
            songs = savedTracks.get().filter { it.track?.id in saved }.mapNotNull { s -> s.track?.let { SpotifyMapper.track(it, saved = saved, addedAt = s.addedAt) } },
            albums = savedAlbums.get().mapNotNull { s -> SpotifyMapper.savedAlbum(s) },
            artists = followed.get().map { SpotifyMapper.artist(it) },
        )
    }

    override suspend fun album(id: String): TrackCollection = guard {
        val a = api.album(id)
        val tracks = api.albumTracks(id, a.tracks)
        val known = likedAmong(tracks)
        val simple = a.simple()
        TrackCollection(
            // An album is explicit as soon as one of its songs is (Android: Spotify albums carry no flag of their own).
            head = SpotifyMapper.album(simple)!!.copy(songCount = a.totalTracks ?: tracks.size, explicit = tracks.any { it.explicit == true }),
            tracks = tracks.mapNotNull { SpotifyMapper.track(it, album = simple, saved = known) },
            releaseDate = a.releaseDate,
            genre = a.genres.firstOrNull(),
            labels = listOfNotNull(a.label),
        )
    }

    override suspend fun playlist(id: String): TrackCollection = guard {
        val p = api.playlist(id)
        // Development Mode answers 403 for the songs of a playlist the user neither owns nor collaborates on
        // (Android: the page opens with its songs unavailable).
        val items = try {
            api.playlistItems(id, p.entries?.takeIf { it.items.isNotEmpty() })
        } catch (e: SpotifyApiException) {
            if (e.status != 403) throw e
            emptyList()
        }
        val known = likedAmong(items.mapNotNull { it.playable })
        val rows = items.withIndex().mapNotNull { (offset, it) -> it.playable?.let { t -> SpotifyMapper.track(t, saved = known, addedAt = it.addedAt) }?.let { offset to it } }
        playlistOffsets[id] = rows.map { it.first }
        p.snapshotId?.let { playlistSnapshots[id] = it }
        val myId = myIdOrNull()
        TrackCollection(
            head = SpotifyMapper.playlist(p).copy(songCount = rows.size, editable = myId != null && p.owner?.id == myId),
            tracks = rows.map { it.second },
        )
    }

    override suspend fun artist(id: String): ArtistPage = guard {
        coroutineScope {
            val albums = async { api.artistAlbums(id) }
            val a = api.artist(id)
            val list = albums.await().distinctBy { it.id }.mapNotNull { SpotifyMapper.album(it) }
                .sortedWith(compareByDescending<LibraryItem> { it.year ?: Int.MIN_VALUE }.thenBy { it.title.lowercase() })
            ArtistPage(SpotifyMapper.artist(a, list.firstOrNull()?.coverUrl), list)
        }
    }

    override suspend fun search(query: String): SearchHits = guard { searchHits(api.search(query)) }

    override suspend fun searchMore(query: String, kind: ItemKind, page: Int): SearchHits = guard {
        val type = when (kind) {
            ItemKind.SONG -> "track"
            ItemKind.ALBUM -> "album"
            ItemKind.ARTIST -> "artist"
            ItemKind.PLAYLIST -> "playlist"
        }
        searchHits(api.search(query, limit = SEARCH_PAGE, types = type, offset = page * SEARCH_PAGE))
    }

    private fun searchHits(r: SpotifySearch): SearchHits {
        val known = knownSavedIds()
        return SearchHits(
            songs = r.tracks?.items.orEmpty().mapNotNull { SpotifyMapper.track(it, saved = known) },
            albums = r.albums?.items.orEmpty().mapNotNull { SpotifyMapper.album(it) },
            artists = r.artists?.items.orEmpty().map { SpotifyMapper.artist(it) },
            playlists = r.playlists?.items.orEmpty().filterNotNull().map(SpotifyMapper::playlist),
            more = buildSet {
                if (r.tracks?.next != null) add(ItemKind.SONG)
                if (r.albums?.next != null) add(ItemKind.ALBUM)
                if (r.artists?.next != null) add(ItemKind.ARTIST)
                if (r.playlists?.next != null) add(ItemKind.PLAYLIST)
            },
        )
    }

    /** Spotify gives no lyrics through the Web API; :shared's providers are asked (as on Android). */
    override suspend fun lyrics(track: TrackItem): Lyrics? = null

    override fun coverUrl(coverRef: String?, sizePx: Int): String? = coverRef

    // ---- the heart: Liked Songs

    override val heart = HeartKind.FAVORITE

    private val writes = Mutex()

    override suspend fun setStarred(track: TrackItem, starred: Boolean) = guard {
        val uri = track.track.spotifyUri() ?: throw UnsupportedOperationException("Not a Spotify track")
        writes.withLock {
            api.setSaved(uri, starred)
            savedDelta[SpotifyMapper.rawId(uri)] = starred
        }
    }

    // Artists and albums in Your Library (Android `setArtistFollowed` / `saveAlbum`: `PUT` / `DELETE /v1/me/library`).
    override val favoriteItems: Boolean get() = true

    override suspend fun setFavorite(kind: com.gpo.yoin.desktop.data.ItemKind, id: String, on: Boolean) = guard {
        writes.withLock { api.setSaved("spotify:${kind.name.lowercase().replace("song", "track")}:$id", on) }
    }

    override suspend fun isFavorite(kind: com.gpo.yoin.desktop.data.ItemKind, id: String): Boolean? = guard {
        api.libraryContains(listOf("spotify:${kind.name.lowercase().replace("song", "track")}:$id")).firstOrNull()
    }

    override suspend fun isStarred(track: TrackItem): Boolean? = guard {
        val uri = track.track.spotifyUri() ?: return@guard null
        val answer = api.libraryContains(listOf(uri)).firstOrNull() ?: return@guard null
        // A fresh answer replaces what this session wrote.
        savedDelta.remove(SpotifyMapper.rawId(uri))
        answer
    }

    // ---- playlists (Android `SpotifyWriteFacade`): only the user's own are writable (`owner.id == me`)

    private val me = Cached { api.me() }

    override val playlistWrites: Boolean get() = true

    override suspend fun writablePlaylists() = guard {
        val myId = me.get().id
        playlists.get().filter { it.owner?.id == myId }.sortedBy { it.name.lowercase() }.map { SpotifyMapper.playlist(it).copy(editable = true) }
    }

    /** `PUT /v1/playlists/{id}` (Android `renamePlaylist`). */
    override suspend fun renamePlaylist(playlistId: String, name: String) = guard {
        api.renamePlaylist(playlistId, name)
        playlists.clear()
    }

    /**
     * Row [index] → its raw offset in the playlist (local files and episodes count there; Android
     * `playlistTrackOffsetsById`), removed by position with the page's snapshot id: only that copy goes.
     */
    override suspend fun removePlaylistRow(playlistId: String, index: Int, songId: String): Int = guard {
        val position = playlistOffset(playlistId, index) ?: index
        val uri = if (songId.startsWith("spotify:")) songId else "spotify:track:$songId"
        api.removeAt(playlistId, uri, position, playlistSnapshots[playlistId])
        playlistOffsets.remove(playlistId)
        playlistSnapshots.remove(playlistId)
        playlists.clear()
        position
    }

    override suspend fun restorePlaylistRow(playlistId: String, songId: String, position: Int) = guard {
        api.insertAt(playlistId, if (songId.startsWith("spotify:")) songId else "spotify:track:$songId", position)
        playlistOffsets.remove(playlistId)
        playlistSnapshots.remove(playlistId)
        playlists.clear()
    }

    // ---- links (Android `SpotifyMusicSource.webUrl`: open.spotify.com/<kind>/<id> for any non-blank Spotify id)

    override fun webService(kind: com.gpo.yoin.desktop.data.ItemKind, id: String) =
        com.gpo.yoin.desktop.data.WebService.SPOTIFY.takeIf { SpotifyMapper.rawId(id).isNotBlank() }

    override suspend fun webUrl(kind: com.gpo.yoin.desktop.data.ItemKind, id: String): String? =
        webService(kind, id)?.let { "https://open.spotify.com/${kind.webPath()}/${SpotifyMapper.rawId(id)}" }

    override suspend fun addToPlaylist(playlistId: String, songIds: List<String>) = guard {
        if (songIds.isEmpty()) return@guard
        api.addToPlaylist(playlistId, songIds.map { if (it.startsWith("spotify:")) it else "spotify:track:$it" })
        playlistOffsets.remove(playlistId)
        playlists.clear()
    }

    override suspend fun createPlaylist(name: String, songIds: List<String>): String = guard {
        val created = api.createPlaylist(name)
        playlists.clear()
        try {
            addToPlaylist(created.id, songIds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw com.gpo.yoin.desktop.data.PlaylistCreatedButNotFilled(e)
        }
        created.id
    }

    /** `DELETE /v1/playlists/{id}/items` by URI (Android `removeTracksFromPlaylist`): Spotify takes out every copy. */
    override suspend fun removeFromPlaylist(playlistId: String, songIds: List<String>, lastCopyOnly: Boolean) = guard {
        if (songIds.isEmpty()) return@guard
        api.removeFromPlaylist(playlistId, songIds.map { if (it.startsWith("spotify:")) it else "spotify:track:$it" })
        playlistOffsets.remove(playlistId)
        playlists.clear()
    }

    /** Unfollows the playlist (Android `unfollowPlaylist`: `DELETE /v1/me/library?uris=spotify:playlist:…`). */
    override suspend fun deletePlaylist(playlistId: String) = guard {
        api.setSaved("spotify:playlist:$playlistId", false)
        playlists.clear()
    }

    /** Spotify has no five-star rating (Android `setRating` → unsupported): scores stay in Yoin. */
    override suspend fun setRating(songId: String, stars: Int) = throw UnsupportedOperationException("Spotify has no 5-star rating")

    /** Web API failures as the pages' [LibraryException]s. */
    private suspend fun <T> guard(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: LibraryException) {
        throw e
    } catch (e: UnsupportedOperationException) {
        throw e
    } catch (e: SpotifyApiException) {
        val reason = when (e.status) {
            401 -> LibraryException.Reason.SIGN_IN_AGAIN
            403 -> if (e.isPremiumRequired) LibraryException.Reason.NOT_AVAILABLE else LibraryException.Reason.SIGN_IN_AGAIN
            404 -> LibraryException.Reason.NOT_FOUND
            else -> LibraryException.Reason.OTHER
        }
        throw LibraryException(reason, e.message.orEmpty(), e, status = e.status, endpoint = e.endpoint)
    } catch (e: SpotifyAuthException) {
        throw LibraryException(
            if (e.code in 400..499) LibraryException.Reason.SIGN_IN_AGAIN else LibraryException.Reason.UNREACHABLE, e.message.orEmpty(), e,
            status = e.code.takeIf { it > 0 }, endpoint = "POST /api/token",
        )
    } catch (e: SpotifyUnreachableException) {
        throw LibraryException(LibraryException.Reason.UNREACHABLE, "Spotify unreachable", e)
    } catch (e: SpotifyRateLimitException) {
        throw LibraryException(LibraryException.Reason.OTHER, "Spotify is busy", e, status = 429, endpoint = e.endpoint)
    }

    private companion object {
        const val LIKED_CHECK_MAX = 120

        /** Spotify's most results a type in one search (Development Mode, 2026). */
        const val SEARCH_PAGE = 10
    }

    /** One read shared by everyone asking at once, kept until [clear] (a failure isn't kept). */
    private class Cached<T>(private val load: suspend () -> T) {
        private val mutex = Mutex()

        @Volatile
        private var value: T? = null

        fun peek(): T? = value

        fun clear() {
            value = null
        }

        suspend fun get(): T = value ?: mutex.withLock { value ?: load().also { value = it } }
    }
}
