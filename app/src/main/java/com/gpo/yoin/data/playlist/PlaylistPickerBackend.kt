package com.gpo.yoin.data.playlist

import com.gpo.yoin.data.model.CoverSizes
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.PlaylistContents
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** What the Add to playlist sheet reads and writes; [RepositoryPlaylistPickerBackend] in the app, a fake in tests. */
interface PlaylistPickerBackend : PlaylistEditGateway {
    /** The account the sheet works in (its cache key), or null with no account. */
    fun account(): String?

    fun providerId(): String?

    fun capabilities(): Set<Capability>

    val membership: PlaylistMembershipIndex

    suspend fun addablePlaylists(): List<Playlist>

    suspend fun playlistContents(playlist: Playlist): PlaylistContents?

    fun coverUrl(playlist: Playlist): String?

    suspend fun track(id: MediaId): Track?

    /** The song's heart as Yoin knows it now, updating as answers come in. */
    fun favorite(track: Track): Flow<Boolean>

    /** Asks the service about the heart where Yoin's knowledge may be stale (Spotify `contains`). */
    suspend fun refreshFavorite(track: Track)
}

class RepositoryPlaylistPickerBackend(private val repository: YoinRepository) : PlaylistPickerBackend {
    override fun account(): String? = repository.currentProfileId()

    override fun providerId(): String? = repository.currentProviderId()

    override fun capabilities(): Set<Capability> = repository.currentCapabilities()

    override val membership: PlaylistMembershipIndex get() = repository.playlistMembership

    override suspend fun addablePlaylists(): List<Playlist> = repository.addablePlaylists()

    override suspend fun playlistContents(playlist: Playlist): PlaylistContents? = repository.playlistContents(playlist)

    override fun coverUrl(playlist: Playlist): String? = repository.resolveCoverUrl(playlist.coverArt, CoverSizes.rowPx)

    override suspend fun track(id: MediaId): Track? = repository.getTrack(id)

    override fun favorite(track: Track): Flow<Boolean> =
        repository.observeFavoriteState(track).map { it.isStarred }.distinctUntilChanged()

    override suspend fun refreshFavorite(track: Track) = repository.refreshFavoriteStates(listOf(track))

    override suspend fun addTracks(playlistId: MediaId, tracks: List<MediaId>): Result<Unit> =
        repository.addTracksToPlaylist(playlistId, tracks).map { }

    override suspend fun removeTracks(playlistId: MediaId, tracks: List<MediaId>): Result<Unit> =
        repository.removeTracksEverywhere(playlistId, tracks)

    override suspend fun createPlaylist(name: String): Result<Playlist> = repository.createPlaylist(name)

    override suspend fun deletePlaylist(id: MediaId): Result<Unit> = repository.deletePlaylist(id)

    override suspend fun setFavorite(track: Track, favorite: Boolean): Result<Unit> = repository.setFavorite(track, favorite)
}
