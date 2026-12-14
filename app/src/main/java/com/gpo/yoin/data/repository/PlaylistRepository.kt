package com.gpo.yoin.data.repository

import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.PlaylistItemRef
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Owns playlist write operations (create, rename, delete, track add/remove), local Home/Activities
 * cache synchronization on rename/delete, and the [playlistRenames] event stream.
 */
internal class PlaylistRepository(
    private val activeSource: StateFlow<MusicSource?>,
    private val activeProfileId: StateFlow<String?>,
    private val database: YoinDatabase,
    private val onMarkSpotifyLibraryStale: suspend () -> Unit,
    private val onInvalidatePlaylistDetail: suspend (MediaId) -> Unit,
) {
    private val _playlistRenames = MutableSharedFlow<YoinRepository.PlaylistRename>(extraBufferCapacity = 16)
    val playlistRenames: SharedFlow<YoinRepository.PlaylistRename> = _playlistRenames.asSharedFlow()

    suspend fun createPlaylist(name: String, description: String? = null): Result<Playlist> =
        requireSource().writeActions().createPlaylist(name = name, description = description)
            .onSuccess { onMarkSpotifyLibraryStale() }

    suspend fun renamePlaylist(
        id: MediaId,
        name: String,
        description: String? = null,
    ): Result<Unit> {
        val profileId = activeProfileId.value
        return requireSource().writeActions().renamePlaylist(id = id, name = name, description = description)
            .onSuccess {
                onMarkSpotifyLibraryStale()
                onInvalidatePlaylistDetail(id)
                renameStoredPlaylist(profileId, id, name)
                _playlistRenames.tryEmit(YoinRepository.PlaylistRename(profileId, id, name))
            }
    }

    suspend fun deletePlaylist(id: MediaId): Result<Unit> {
        val profileId = activeProfileId.value
        return deletePlaylistOn(profileId, requireSource(), id)
    }

    /**
     * Captures the active profile and source so a deferred delete fails if the user switches
     * accounts before execution rather than deleting on a different account.
     */
    fun playlistDeleterForCurrentAccount(): suspend (MediaId) -> Result<Unit> {
        val profileId = activeProfileId.value
        val source = activeSource.value
        return { id ->
            if (source == null || activeSource.value !== source) {
                Result.failure(IllegalStateException("Account changed"))
            } else {
                deletePlaylistOn(profileId, source, id)
            }
        }
    }

    suspend fun addTracksToPlaylist(
        playlistId: MediaId,
        tracks: List<MediaId>,
    ): Result<String?> =
        requireSource().writeActions().addTracksToPlaylist(playlistId = playlistId, tracks = tracks)
            .onSuccess {
                onMarkSpotifyLibraryStale()
                onInvalidatePlaylistDetail(playlistId)
            }

    suspend fun removeTracksFromPlaylist(
        playlistId: MediaId,
        items: List<PlaylistItemRef>,
        snapshotId: String? = null,
    ): Result<String?> =
        requireSource().writeActions().removeTracksFromPlaylist(
            playlistId = playlistId,
            items = items,
            snapshotId = snapshotId,
        ).onSuccess {
            onMarkSpotifyLibraryStale()
            onInvalidatePlaylistDetail(playlistId)
        }

    /**
     * Takes every copy of [tracks] out of [playlistId] in one request (Add to playlist's untick): the
     * playlist is read fresh for where they are, and the positions go with its snapshot id, so a
     * playlist edited elsewhere in between is still edited right (Spotify) or re-checked (Subsonic).
     */
    suspend fun removeTracksEverywhere(playlistId: MediaId, tracks: List<MediaId>): Result<Unit> {
        val source = requireSource()
        val playlist = runSuspendCatching { source.library().getPlaylist(playlistId) }
            .getOrElse { return Result.failure(it) }
            ?: return Result.failure(NoSuchElementException("Playlist $playlistId is gone"))
        val wanted = tracks.toSet()
        val refs = playlist.tracks.mapIndexedNotNull { index, track ->
            PlaylistItemRef(track.id, index).takeIf { track.id in wanted }
        }
        if (refs.isEmpty()) return Result.success(Unit)
        return removeTracksFromPlaylist(playlistId, refs, playlist.snapshotId).map { }
    }

    private suspend fun deletePlaylistOn(profileId: String?, source: MusicSource, id: MediaId): Result<Unit> =
        source.writeActions().deletePlaylist(id)
            .onSuccess {
                onMarkSpotifyLibraryStale()
                onInvalidatePlaylistDetail(id)
                forgetStoredPlaylist(profileId, id)
            }

    private suspend fun renameStoredPlaylist(profileId: String?, id: MediaId, name: String) {
        if (profileId.isNullOrBlank()) return
        runSuspendCatching {
            database.activityEventDao().renamePlaylist(
                profileId = profileId,
                provider = id.provider,
                entityIds = listOf(id.rawId, id.toString()),
                title = name,
            )
            database.homeGridPoolDao().renamePlaylist(profileId, id.provider, id.rawId, name)
        }
    }

    private suspend fun forgetStoredPlaylist(profileId: String?, id: MediaId) {
        if (profileId.isNullOrBlank()) return
        runSuspendCatching {
            database.activityEventDao().deletePlaylist(
                profileId = profileId,
                provider = id.provider,
                entityIds = listOf(id.rawId, id.toString()),
            )
            database.homeGridPoolDao().deletePlaylist(profileId, id.provider, id.rawId)
        }
    }

    private fun requireSource(): MusicSource = activeSource.value
        ?: throw SubsonicException(
            code = -1,
            message = "No profile configured. Open Settings to add one.",
        )
}
