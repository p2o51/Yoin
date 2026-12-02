package com.gpo.yoin.data.source.applemusic

import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.data.remote.applemusic.AppleMusicTrackRef
import com.gpo.yoin.data.source.PLAYLIST_ADD_BATCH
import com.gpo.yoin.data.source.PartialPlaylistImportException
import com.gpo.yoin.util.runSuspendCatching
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Coordinates Apple Music write actions: idempotent library song additions with confirmation
 * polling and batched library playlist creation/appends.
 */
internal class AppleMusicWriteCoordinator(
    private val providerId: String,
    private val api: AppleMusicApiClient,
    private val storefront: suspend () -> String,
) {
    private val libraryMutationMutex = Mutex()
    private val pendingLibraryAdds = ConcurrentHashMap.newKeySet<String>()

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
    }
}
