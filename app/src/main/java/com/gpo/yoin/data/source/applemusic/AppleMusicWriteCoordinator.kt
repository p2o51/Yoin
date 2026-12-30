package com.gpo.yoin.data.source.applemusic

import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiFailure
import com.gpo.yoin.data.remote.applemusic.AppleMusicTrackRef
import com.gpo.yoin.data.remote.applemusic.CATALOG_ALBUM_ID
import com.gpo.yoin.data.remote.applemusic.CATALOG_PLAYLIST_ID
import com.gpo.yoin.data.source.AlbumInLibrary
import com.gpo.yoin.data.source.AlbumNotSavableException
import com.gpo.yoin.data.source.LibraryAddUnconfirmedException
import com.gpo.yoin.data.source.PLAYLIST_ADD_BATCH
import com.gpo.yoin.data.source.PartialPlaylistImportException
import com.gpo.yoin.data.source.PlaylistNotSavableException
import com.gpo.yoin.util.runSuspendCatching
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject

/**
 * Coordinates Apple Music write actions: idempotent library song additions with confirmation
 * polling, whole albums and catalog playlists saved the same way, and batched library playlist creation/appends.
 */
internal class AppleMusicWriteCoordinator(
    private val providerId: String,
    private val api: AppleMusicApiClient,
    private val storefront: suspend () -> String,
    /** Whether the library's own list holds a catalog playlist: a second word on what the relationship says. */
    private val libraryLists: suspend (catalogId: String) -> Boolean,
    /** The catalog album as Apple describes it, its songs with it; null when the storefront doesn't have it. */
    private val catalogAlbum: suspend (catalogId: String) -> JsonObject?,
    /** The songs the library has of one of its own albums; none when that album is gone. */
    private val libraryAlbumSongs: suspend (libraryAlbumId: String) -> List<Track>,
) {
    private val libraryMutationMutex = Mutex()
    private val pendingLibraryAdds = ConcurrentHashMap.newKeySet<String>()

    /** One save of a playlist at a time; another playlist's doesn't wait for its confirmation. */
    private val playlistSaves = ConcurrentHashMap<String, Mutex>()

    /** Playlists Apple accepted and the library hadn't shown by the end of the wait. */
    private val unconfirmedPlaylists = ConcurrentHashMap.newKeySet<String>()

    private val albumSaves = ConcurrentHashMap<String, Mutex>()

    /** Albums Apple accepted and the library hadn't all of by the end of the wait. */
    private val unconfirmedAlbums = ConcurrentHashMap.newKeySet<String>()

    /** How many songs make a catalog album whole ([songsToHave]). */
    private val albumSizes = ConcurrentHashMap<String, Int>()

    suspend fun libraryMembership(trackId: MediaId): Result<LibraryMembership> = runSuspendCatching {
        require(trackId.provider == providerId)
        if (trackId.rawId.startsWith("library:")) {
            LibraryMembership.Added
        } else {
            membership(catalogSongId(trackId))
        }
    }

    suspend fun addToLibrary(trackId: MediaId): Result<LibraryMembership> = runSuspendCatching {
        require(trackId.provider == providerId)
        if (trackId.rawId.startsWith("library:")) {
            return@runSuspendCatching LibraryMembership.Added
        }
        val catalogId = catalogSongId(trackId)
        libraryMutationMutex.withLock {
            if (membership(catalogId) == LibraryMembership.Added) {
                return@withLock LibraryMembership.Added
            }
            // Rechecking an accepted addition must not send a second mutation.
            if (catalogId !in pendingLibraryAdds) {
                api.addSongToLibrary(catalogId)
                pendingLibraryAdds += catalogId
            }
            for (waitMs in CONFIRM_POLL_DELAYS_MS) {
                delay(waitMs)
                val confirmed = runSuspendCatching {
                    membership(catalogId) == LibraryMembership.Added
                }.getOrElse {
                    // Apple accepted the write; failed confirmation stays Pending rather than failing.
                    return@withLock LibraryMembership.Pending
                }
                if (confirmed) return@withLock LibraryMembership.Added
            }
            LibraryMembership.Pending
        }
    }

    /**
     * Saves the catalog playlist itself. Apple answers 202 for an id it can't add as well, and leaves it out: only
     * the library says whether it went in. One that hasn't shown after the wait is a failure; asked for again and still
     * not there, Apple can't save it ([PlaylistNotSavableException]), nor one its storefront doesn't have.
     */
    suspend fun savePlaylist(id: MediaId): Result<LibraryMembership> = runSuspendCatching {
        require(id.provider == providerId)
        val catalogId = id.rawId
        if (catalogId.startsWith("library:")) return@runSuspendCatching LibraryMembership.Added
        if (!catalogId.matches(CATALOG_PLAYLIST_ID)) throw PlaylistNotSavableException()
        playlistSaves.computeIfAbsent(catalogId) { Mutex() }.withLock {
            if (api.libraryPlaylistId(storefront(), catalogId) != null || libraryLists(catalogId)) {
                unconfirmedPlaylists -= catalogId
                return@withLock LibraryMembership.Added
            }
            if (unconfirmedPlaylists.remove(catalogId) || !api.hasCatalogPlaylist(storefront(), catalogId)) {
                throw PlaylistNotSavableException()
            }
            try {
                api.addPlaylistToLibrary(catalogId)
            } catch (error: AppleMusicApiException) {
                val refused = error.failure == AppleMusicApiFailure.Http(400) || error.failure == AppleMusicApiFailure.Http(404)
                throw if (refused) PlaylistNotSavableException(error) else error
            }
            confirmPlaylist(catalogId)
        }
    }

    private suspend fun confirmPlaylist(catalogId: String): LibraryMembership {
        val there = runSuspendCatching {
            for (waitMs in WHOLE_CONFIRM_DELAYS_MS) {
                delay(waitMs)
                if (api.libraryPlaylistId(storefront(), catalogId) != null) return@runSuspendCatching true
            }
            libraryLists(catalogId)
        }.getOrElse {
            // Apple accepted it, and can't be asked just now: no reason to call it lost.
            return LibraryMembership.Pending
        }
        if (there) return LibraryMembership.Added
        unconfirmedPlaylists += catalogId
        throw IOException("Apple Music accepted the playlist, but the library doesn't have it")
    }

    suspend fun albumInLibrary(id: MediaId): Result<AlbumInLibrary> = runSuspendCatching {
        require(id.provider == providerId)
        when {
            id.rawId.startsWith("library:") -> AlbumInLibrary(LibraryMembership.Added)
            !id.rawId.matches(CATALOG_ALBUM_ID) -> AlbumInLibrary(LibraryMembership.Unknown)
            else -> readAlbum(id.rawId)
        }
    }

    /**
     * Puts the whole album in with one request, one that is partly there too. As with [savePlaylist], Apple's 202 only
     * means accepted: the library says whether it went in, one that hasn't by the end of the wait is a failure, and
     * asked for again and still not there, Apple can't save it.
     */
    suspend fun saveAlbum(id: MediaId): Result<LibraryMembership> = runSuspendCatching {
        require(id.provider == providerId)
        val catalogId = id.rawId
        if (catalogId.startsWith("library:")) return@runSuspendCatching LibraryMembership.Added
        if (!catalogId.matches(CATALOG_ALBUM_ID)) throw AlbumNotSavableException()
        albumSaves.computeIfAbsent(catalogId) { Mutex() }.withLock {
            if (readAlbum(catalogId).membership == LibraryMembership.Added) return@withLock LibraryMembership.Added
            if (unconfirmedAlbums.remove(catalogId)) throw AlbumNotSavableException()
            // What the wait below measures by; and an album the storefront doesn't have isn't sent.
            songsToHave(catalogId)
            try {
                api.addAlbumToLibrary(catalogId)
            } catch (error: AppleMusicApiException) {
                val refused = error.failure == AppleMusicApiFailure.Http(400) || error.failure == AppleMusicApiFailure.Http(404)
                throw if (refused) AlbumNotSavableException(error) else error
            }
            confirmAlbum(catalogId)
        }
    }

    private suspend fun confirmAlbum(catalogId: String): LibraryMembership {
        var answered = false
        for (waitMs in WHOLE_CONFIRM_DELAYS_MS) {
            delay(waitMs)
            val now = runSuspendCatching { readAlbum(catalogId).membership }.getOrNull()
            if (now == LibraryMembership.Added) return LibraryMembership.Added
            answered = now != null
        }
        // Apple accepted it, and can't be asked just now: no reason to call it lost.
        if (!answered) return LibraryMembership.Pending
        unconfirmedAlbums += catalogId
        throw LibraryAddUnconfirmedException()
    }

    /**
     * What the library has of a catalog album now. Its library album is there from the first song on, and Apple doesn't
     * say whether it is whole, so its songs are counted against the catalog's.
     */
    private suspend fun readAlbum(catalogId: String): AlbumInLibrary {
        val copies = api.libraryAlbumIds(storefront(), catalogId)
        if (copies.isEmpty()) return AlbumInLibrary(LibraryMembership.NotAdded)
        val songs = copies.flatMap { libraryAlbumSongs(it) }.mapTo(LinkedHashSet(), Track::id)
        val whole = songs.isNotEmpty() && songs.size >= songsToHave(catalogId)
        if (whole) unconfirmedAlbums -= catalogId
        return AlbumInLibrary(if (whole) LibraryMembership.Added else LibraryMembership.NotAdded, songs)
    }

    /**
     * The songs of a catalog album that can be in a library: those Apple lists but doesn't offer yet are left out, or
     * an album with one of them could never be whole. Apple's own `trackCount` where the songs didn't all come along.
     */
    private suspend fun songsToHave(catalogId: String): Int {
        albumSizes[catalogId]?.let { return it }
        val album = catalogAlbum(catalogId) ?: throw AlbumNotSavableException()
        val listed = (album["relationships"] as? JsonObject)?.get("tracks") as? JsonObject
        val songs = listed?.takeIf { it.text("next") == null }?.resources().orEmpty().filter { it.text("type") == "songs" }
        if (songs.isEmpty() || songs.any { it["attributes"] !is JsonObject }) {
            val count = album.attributes().text("trackCount")?.toIntOrNull()
                ?: throw IOException("Apple Music returned no track count")
            return count.also { albumSizes[catalogId] = it }
        }
        val offered = songs.songTracks().distinctBy(Track::id).count { it.extras[Track.EXTRA_CATALOG_UNAVAILABLE] != "true" }
        // Songs still to come out change the count.
        if (offered == songs.size) albumSizes[catalogId] = offered
        return offered
    }

    suspend fun createPlaylist(name: String, description: String?): Result<Playlist> =
        createPlaylistWithTracks(name, description, emptyList())

    suspend fun addTracksToPlaylist(playlistId: MediaId, tracks: List<MediaId>): Result<String?> =
        runSuspendCatching {
            require(playlistId.provider == providerId && playlistId.rawId.startsWith("library:")) {
                "A library playlist is required"
            }
            for (batch in tracks.chunked(PLAYLIST_ADD_BATCH)) {
                api.addTracksToLibraryPlaylist(playlistId.rawId.removePrefix("library:"), batch.map(::trackRef))
            }
            null
        }

    /**
     * Sends the first [PLAYLIST_ADD_BATCH] tracks in the create call so small playlists avoid
     * Apple's eventual-consistency window on immediate appends; remaining batches append in order.
     */
    suspend fun createPlaylistWithTracks(
        name: String,
        description: String?,
        tracks: List<MediaId>,
    ): Result<Playlist> {
        val refs = try {
            tracks.map(::trackRef)
        } catch (error: IllegalArgumentException) {
            return Result.failure(error)
        }
        val first = refs.take(PLAYLIST_ADD_BATCH)
        val created = runSuspendCatching {
            AppleMusicCatalogMapper.playlist(api.createLibraryPlaylist(name, description, first))
        }.getOrElse { return Result.failure(it) }
        var added = first.size
        for (batch in refs.drop(PLAYLIST_ADD_BATCH).chunked(PLAYLIST_ADD_BATCH)) {
            runSuspendCatching {
                api.addTracksToLibraryPlaylist(created.id.rawId.removePrefix("library:"), batch)
            }.onFailure { return Result.failure(PartialPlaylistImportException(created, added, it)) }
            added += batch.size
        }
        return Result.success(created.copy(songCount = refs.size))
    }

    private suspend fun membership(catalogId: String): LibraryMembership {
        if (api.librarySongId(storefront(), catalogId) != null) {
            pendingLibraryAdds -= catalogId
            return LibraryMembership.Added
        }
        return if (catalogId in pendingLibraryAdds) LibraryMembership.Pending else LibraryMembership.NotAdded
    }

    private fun catalogSongId(trackId: MediaId): String {
        require(trackId.rawId.matches(CATALOG_SONG_ID)) { "A catalog song ID is required" }
        return trackId.rawId
    }

    private fun trackRef(track: MediaId): AppleMusicTrackRef {
        require(track.provider == providerId) { "An Apple Music song is required" }
        val raw = track.rawId
        return when {
            raw.matches(CATALOG_SONG_ID) -> AppleMusicTrackRef(raw, "songs")
            raw.startsWith("library:") -> AppleMusicTrackRef(raw.removePrefix("library:"), "library-songs")
            else -> throw IllegalArgumentException("An Apple Music song is required")
        }
    }

    companion object {
        private val CATALOG_SONG_ID = Regex("[0-9]+")
        private val CONFIRM_POLL_DELAYS_MS = listOf(0L, 500L, 1_000L, 2_000L, 4_000L)

        /** Longer than a song's: an unconfirmed song passes as pending, an unconfirmed playlist or album comes back. */
        private val WHOLE_CONFIRM_DELAYS_MS = listOf(0L, 1_000L, 2_000L, 4_000L, 8_000L, 15_000L)
    }
}
