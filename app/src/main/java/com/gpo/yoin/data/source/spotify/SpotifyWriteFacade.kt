package com.gpo.yoin.data.source.spotify

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.PlaylistItemRef
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.FavoriteStatesIncompleteException
import com.gpo.yoin.data.source.MusicWriteActions
import com.gpo.yoin.util.runSuspendCatching
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException

/**
 * [MusicWriteActions] implementation for [SpotifyMusicSource], updating local cache deltas
 * and invalidating affected single-flight caches after Web API mutations succeed.
 */
internal class SpotifyWriteFacade(
    private val apiClient: SpotifyApiClient,
    private val savedTrackDelta: SavedTrackDelta,
    private val savedAlbumDelta: SavedTrackDelta,
    private val followedArtistsCache: SingleFlightValue<List<SpotifyArtistObject>>,
    private val playlistsCache: SingleFlightValue<List<SpotifyPlaylistObject>>,
    private val playlistTrackOffsetsById: ConcurrentHashMap<String, List<ListedPlaylistEntry>>,
) : MusicWriteActions {

    /**
     * Checks saved state in batches of 40 URIs (albums first so page headers resolve first).
     * Partial batch results are preserved inside [FavoriteStatesIncompleteException] if a later batch fails.
     */
    override suspend fun favoriteStates(tracks: List<Track>, albums: List<MediaId>): Result<Map<MediaId, Boolean>> {
        val askedAlbums = albums.mapNotNull { id -> spotifyAlbumUriOrNull(id)?.let { uri -> id to uri } }
        val askedTracks = tracks
            .mapNotNull { track -> spotifyTrackUriOrNull(track)?.let { uri -> track.id to uri } }
        val asked = (askedAlbums + askedTracks).distinctBy { (id, _) -> id }
        if (asked.isEmpty()) return Result.success(emptyMap())
        val answered = LinkedHashMap<MediaId, Boolean>()
        return try {
            apiClient.libraryContains(asked.map { (_, uri) -> uri }) { from, saved ->
                saved.forEachIndexed { offset, isSaved -> answered[asked[from + offset].first] = isSaved }
            }
            Result.success(answered.toMap())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Result.failure(
                if (answered.isEmpty()) error else FavoriteStatesIncompleteException(answered.toMap(), error),
            )
        }
    }

    override suspend fun setFavorite(id: MediaId, favorite: Boolean): Result<Unit> = runSuspendCatching {
        val rawId = requireSpotify(id).rawId
        val uri = "spotify:track:$rawId"
        if (favorite) {
            apiClient.saveToLibrary(uri)
        } else {
            apiClient.removeFromLibrary(uri)
        }
        savedTrackDelta.record(rawId, favorite)
    }

    override suspend fun saveAlbum(album: Album): Result<LibraryMembership> = runSuspendCatching {
        val rawId = requireSpotify(album.id).rawId
        apiClient.saveToLibrary("spotify:album:$rawId")
        savedAlbumDelta.record(rawId, true)
        LibraryMembership.Added
    }

    override suspend fun removeAlbum(album: Album): Result<Unit> = runSuspendCatching {
        val rawId = requireSpotify(album.id).rawId
        apiClient.removeFromLibrary("spotify:album:$rawId")
        savedAlbumDelta.record(rawId, false)
    }

    override suspend fun setArtistFollowed(id: MediaId, followed: Boolean): Result<Unit> = runSuspendCatching {
        val rawId = requireSpotify(id).rawId
        apiClient.setArtistFollowed(rawId, followed)
        followedArtistsCache.invalidate()
    }

    override suspend fun setRating(trackId: MediaId, rating: Int): Result<Unit> =
        Result.failure(UnsupportedOperationException("Spotify has no 5-star rating"))

    /** Spotify's library is a set: one already in it, or the listener's own, stays as it is. */
    override suspend fun savePlaylist(id: MediaId): Result<LibraryMembership> = runSuspendCatching {
        apiClient.saveToLibrary("spotify:playlist:${requireSpotify(id).rawId}")
        playlistsCache.invalidate()
        LibraryMembership.Added
    }

    override suspend fun createPlaylist(
        name: String,
        description: String?,
    ): Result<Playlist> = runSuspendCatching {
        val created = apiClient.createPlaylist(name = name, description = description)
        playlistsCache.invalidate()
        created.toPlaylist(canWrite = true, ownedByMe = true)
    }

    override suspend fun renamePlaylist(
        id: MediaId,
        name: String,
        description: String?,
    ): Result<Unit> = runSuspendCatching {
        val rawId = requireSpotify(id).rawId
        apiClient.renamePlaylist(id = rawId, name = name, description = description)
        playlistsCache.invalidate()
    }

    override suspend fun deletePlaylist(id: MediaId): Result<Unit> = runSuspendCatching {
        val rawId = requireSpotify(id).rawId
        apiClient.unfollowPlaylist(rawId)
        playlistTrackOffsetsById.remove(rawId)
        playlistsCache.invalidate()
    }

    override suspend fun addTracksToPlaylist(
        playlistId: MediaId,
        tracks: List<MediaId>,
    ): Result<String?> = runSuspendCatching {
        if (tracks.isEmpty()) return@runSuspendCatching null
        val rawId = requireSpotify(playlistId).rawId
        val uris = tracks.map { "spotify:track:${requireSpotify(it).rawId}" }
        val snapshot = apiClient.addTracksToPlaylist(id = rawId, uris = uris)
        playlistTrackOffsetsById.remove(rawId)
        playlistsCache.invalidate()
        snapshot
    }

    override suspend fun removeTracksFromPlaylist(
        playlistId: MediaId,
        items: List<PlaylistItemRef>,
        snapshotId: String?,
    ): Result<String?> = runSuspendCatching {
        if (items.isEmpty()) return@runSuspendCatching snapshotId
        val rawId = requireSpotify(playlistId).rawId
        // Map visible track indices back to raw Spotify playlist offsets (which include local files/episodes).
        val offsets = playlistTrackOffsetsById[rawId]
        val grouped = items
            .groupBy { item -> "spotify:track:${requireSpotify(item.trackId).rawId}" }
            .map { (uri, refs) ->
                SpotifyRemoveTrackItem(
                    uri = uri,
                    positions = refs.map { offsets?.getOrNull(it.position)?.offset ?: it.position }.sorted(),
                )
            }
        val newSnapshot = apiClient.removeTracksFromPlaylist(
            id = rawId,
            items = grouped,
            snapshotId = snapshotId,
        )
        playlistTrackOffsetsById.remove(rawId)
        playlistsCache.invalidate()
        newSnapshot
    }
}
