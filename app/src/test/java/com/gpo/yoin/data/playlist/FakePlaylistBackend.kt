package com.gpo.yoin.data.playlist

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.PlaylistContents
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * An in-memory service for Add to playlist: playlists with their songs, every write recorded as a
 * call, and the failures a test asks for.
 */
class FakePlaylistBackend(
    private val provider: String = MediaId.PROVIDER_SUBSONIC,
    private val capabilities: Set<Capability> = setOf(Capability.PLAYLISTS_WRITE, Capability.FAVORITES),
    override val membership: PlaylistMembershipIndex = PlaylistMembershipIndex(),
) : PlaylistPickerBackend {
    data class Call(val kind: String, val target: String, val tracks: List<String> = emptyList())

    /** The playlists, in the service's own order. */
    val playlists = mutableListOf<Playlist>()

    /** Playlist id → raw song ids, in order. */
    val songs = mutableMapOf<MediaId, MutableList<String>>()

    /** Playlist id → newest entry time (ISO), as Spotify's items say. */
    val addedAt = mutableMapOf<MediaId, String>()

    val calls = mutableListOf<Call>()
    val contentReads = mutableListOf<MediaId>()
    var readDelayMs = 0L
    val failAdd = mutableSetOf<MediaId>()
    val failRemove = mutableSetOf<MediaId>()
    val failCreate = mutableSetOf<String>()
    val liked = MutableStateFlow(false)
    var account: String? = "profile-1"
    var tracks = mutableMapOf<MediaId, Track>()
    private var created = 0

    fun playlist(
        id: String,
        name: String,
        songs: List<String> = emptyList(),
        snapshot: String? = null,
        updatedAt: String? = null,
        collaborative: Boolean = false,
    ): Playlist {
        val mediaId = MediaId(provider, id)
        val p = Playlist(
            id = mediaId,
            name = name,
            owner = "me",
            coverArt = null,
            songCount = songs.size,
            durationSec = null,
            canWrite = !collaborative,
            snapshotId = snapshot,
            updatedAt = updatedAt,
            collaborative = collaborative,
        )
        playlists += p
        this.songs[mediaId] = songs.toMutableList()
        return p
    }

    override fun account(): String? = account

    override fun providerId(): String = provider

    override fun capabilities(): Set<Capability> = capabilities

    override suspend fun addablePlaylists(): List<Playlist> = playlists.toList()

    override suspend fun playlistContents(playlist: Playlist): PlaylistContents? {
        contentReads += playlist.id
        if (readDelayMs > 0) delay(readDelayMs)
        val held = songs[playlist.id] ?: return null
        return PlaylistContents(held.toSet(), latestAddedAt = addedAt[playlist.id], complete = true)
    }

    override fun coverUrl(playlist: Playlist): String? = null

    override suspend fun track(id: MediaId): Track? = tracks[id]

    override fun favorite(track: Track): Flow<Boolean> = liked

    override suspend fun refreshFavorite(track: Track) = Unit

    override suspend fun addTracks(playlistId: MediaId, tracks: List<MediaId>): Result<Unit> {
        calls += Call("add", playlistId.rawId, tracks.map { it.rawId })
        if (playlistId in failAdd) return Result.failure(IllegalStateException("add refused"))
        songs.getOrPut(playlistId) { mutableListOf() } += tracks.map { it.rawId }
        return Result.success(Unit)
    }

    override suspend fun removeTracks(playlistId: MediaId, tracks: List<MediaId>): Result<Unit> {
        calls += Call("remove", playlistId.rawId, tracks.map { it.rawId })
        if (playlistId in failRemove) return Result.failure(IllegalStateException("remove refused"))
        val ids = tracks.map { it.rawId }.toSet()
        songs[playlistId]?.removeAll { it in ids }
        return Result.success(Unit)
    }

    override suspend fun createPlaylist(name: String): Result<Playlist> {
        calls += Call("create", name)
        if (name in failCreate) return Result.failure(IllegalStateException("create refused"))
        val id = MediaId(provider, "new-${++created}")
        songs[id] = mutableListOf()
        return Result.success(Playlist(id, name, "me", null, 0, null, canWrite = true))
    }

    override suspend fun deletePlaylist(id: MediaId): Result<Unit> {
        calls += Call("delete", id.rawId)
        songs.remove(id)
        return Result.success(Unit)
    }

    override suspend fun setFavorite(track: Track, favorite: Boolean): Result<Unit> {
        calls += Call(if (favorite) "like" else "unlike", track.id.rawId)
        liked.value = favorite
        return Result.success(Unit)
    }
}
