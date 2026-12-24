package com.gpo.yoin.data.repository

import com.gpo.yoin.data.local.LibraryAlbumDateDao
import com.gpo.yoin.data.local.TrackAlbumLink
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.SearchResultType
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.model.YoinDevice
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.SongLinks
import com.gpo.yoin.data.source.WebLinkKind
import com.gpo.yoin.data.source.spotify.SpotifyDevice
import com.gpo.yoin.data.source.spotify.SpotifyLibrarySyncCoordinator
import com.gpo.yoin.data.source.spotify.SpotifyMusicSource
import com.gpo.yoin.util.runSuspendCatching
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Owns provider library reads, Spotify synced-mirror read dispatch, track-to-album linking,
 * share/web/song link resolution, and Spotify Connect device listing/transfer.
 */
internal class LibraryCatalogRepository(
    private val activeSource: StateFlow<MusicSource?>,
    private val activeProfileId: StateFlow<String?>,
    private val database: YoinDatabase,
    private val spotifyLibrarySyncCoordinator: SpotifyLibrarySyncCoordinator? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Albums whose tracks were linked in this process so repeat reads upsert once. */
    private val linkedAlbums: MutableSet<String> = ConcurrentHashMap.newKeySet()

    val spotifyLibrarySynced: Flow<Long> =
        (spotifyLibrarySyncCoordinator?.syncedRevisions ?: MutableStateFlow<Map<String, Long>>(emptyMap()))
            .let { revisions ->
                combine(activeProfileId, revisions) { profileId, synced -> synced[profileId] ?: 0L }
            }
            .distinctUntilChanged()

    suspend fun getAlbumList(type: String, size: Int = 20, offset: Int = 0): List<Album> {
        if (isSpotifyActive()) {
            val source = requireSpotifySource()
            val profileId = spotifyProfileId(source)
            ensureSpotifyLibraryFresh(source).getOrThrow()
            val albums = spotifyCoordinator().readAlbums(profileId)
            val sorted = when (type) {
                "alphabeticalByName" -> albums.sortedBy { it.name.lowercase() }
                "newest", "recent" -> albums.sortedByDescending { it.addedAt.orEmpty() }
                "random" -> albums.shuffled()
                else -> albums
            }
            return sorted.drop(offset.coerceAtLeast(0)).take(size.coerceAtLeast(0))
        }
        return requireSource().library().getAlbumList(type, size, offset)
    }

    suspend fun getTrack(id: MediaId): Track? = activeSource.value?.library()?.getTrack(id)

    suspend fun linkAlbumTracks(album: Album) {
        val profileId = activeProfileId.value ?: return
        if (album.tracks.isEmpty() || !linkedAlbums.add("$profileId|${album.id}")) return
        val now = clock()
        val rows = album.tracks.map { track ->
            TrackAlbumLink(
                profileId = profileId,
                provider = track.id.provider,
                trackId = track.id.rawId,
                albumId = album.id.rawId,
                source = TrackAlbumLink.SOURCE_DETAIL,
                updatedAt = now,
            )
        }
        runSuspendCatching { database.trackAlbumLinkDao().upsertAll(rows) }
    }

    suspend fun getArtists(): List<ArtistIndex> {
        if (isSpotifyActive()) {
            val source = requireSpotifySource()
            ensureSpotifyLibraryFresh(source).getOrThrow()
            return readSpotifyFollowedArtists(spotifyProfileId(source))
        }
        return requireSource().library().getArtists()
    }

    suspend fun readCachedFollowedArtists(): List<ArtistIndex>? =
        if (isSpotifyActive()) readSpotifyFollowedArtists(spotifyProfileId(requireSpotifySource())) else null

    suspend fun search(query: String): SearchResults = requireSource().library().search(query)

    suspend fun searchMore(query: String, type: SearchResultType, offset: Int): SearchResults =
        requireSource().library().searchMore(query, type, offset)

    suspend fun searchCurrentLibrary(query: String): SearchResults =
        requireSource().library().searchLibrary(query)

    suspend fun getLibrarySongs(size: Int = 100, offset: Int = 0): List<Track> {
        if (isSpotifyActive()) {
            val source = requireSpotifySource()
            ensureSpotifyLibraryFresh(source).getOrThrow()
            return readSpotifyLikedSongs(spotifyProfileId(source), size, offset)
        }
        return requireSource().library().getLibrarySongs(size, offset)
    }

    suspend fun readCachedLikedSongs(size: Int = 100, offset: Int = 0): List<Track>? =
        if (isSpotifyActive()) readSpotifyLikedSongs(spotifyProfileId(requireSpotifySource()), size, offset) else null

    suspend fun getStarred(): Starred {
        if (isSpotifyActive()) {
            val source = requireSpotifySource()
            ensureSpotifyLibraryFresh(source).getOrThrow()
            return spotifyCoordinator().readStarred(spotifyProfileId(source))
        }
        return requireSource().library().getStarred()
    }

    suspend fun getRandomSongs(size: Int = 20): List<Track> {
        if (isSpotifyActive()) {
            val source = requireSpotifySource()
            ensureSpotifyLibraryFresh(source).getOrThrow()
            return spotifyCoordinator().readTracks(spotifyProfileId(source)).shuffled().take(size.coerceAtLeast(0))
        }
        return requireSource().library().getRandomSongs(size)
    }

    suspend fun getRecentlyPlayedAlbums(size: Int): List<Album> =
        requireSource().library().getRecentlyPlayedAlbums(size)

    suspend fun getPlaylists(): List<Playlist> {
        if (isSpotifyActive()) {
            val source = requireSpotifySource()
            ensureSpotifyLibraryFresh(source).getOrThrow()
            return spotifyCoordinator().readPlaylists(spotifyProfileId(source))
        }
        return requireSource().library().getPlaylists()
    }

    /**
     * Whether the active account's library lists the album, artist or playlist [id], asking no service: a server's
     * music all is; Spotify's is its synced mirror; Apple Music's has ids of its own, and an album also in the
     * catalog is listed under its catalog id, as the daily read of the library kept it ([LibraryAlbumDateDao]).
     * Any other catalog id, or another service's, isn't listed.
     */
    suspend fun isInLibrary(kind: WebLinkKind, id: MediaId): Boolean {
        if (id.provider != activeSource.value?.id) return false
        return when (id.provider) {
            MediaId.PROVIDER_SPOTIFY ->
                activeProfileId.value?.let { spotifyLibrarySyncCoordinator?.holds(it, kind, id.rawId) } == true
            MediaId.PROVIDER_APPLE_MUSIC -> id.rawId.startsWith("library:") ||
                kind == WebLinkKind.Album &&
                activeProfileId.value?.let { database.libraryAlbumDateDao().holds(it, id.provider, id.rawId) } == true
            else -> true
        }
    }

    suspend fun refreshSpotifyLibrary(force: Boolean = false): Result<Unit> {
        if (!isSpotifyActive()) return Result.success(Unit)
        val source = requireSpotifySource()
        return spotifyCoordinator().refreshLibrary(spotifyProfileId(source), source, force)
    }

    suspend fun hasSpotifyCachedData(): Boolean =
        isSpotifyActive() && activeProfileId.value?.let { spotifyCoordinator().hasAnyCachedData(it) } == true

    suspend fun getSpotifyLocalSearchSnapshot(): SpotifyLibrarySyncCoordinator.SpotifyLocalSearchSnapshot? =
        if (isSpotifyActive()) activeProfileId.value?.let { spotifyCoordinator().readLocalSearchSnapshot(it) } else null

    /** [profileId]'s synced Spotify library as last kept on this device, in use or not; null when never synced. */
    suspend fun getSpotifyLocalSearchSnapshot(profileId: String): SpotifyLibrarySyncCoordinator.SpotifyLocalSearchSnapshot? =
        spotifyLibrarySyncCoordinator?.readLocalSearchSnapshot(profileId)

    suspend fun isSpotifyLibraryCacheFresh(): Boolean =
        isSpotifyActive() && activeProfileId.value?.let { spotifyCoordinator().isCacheFresh(it) } == true

    suspend fun markSpotifyLibraryStaleIfNeeded() {
        val coordinator = spotifyLibrarySyncCoordinator ?: return
        val source = activeSource.value as? SpotifyMusicSource ?: return
        coordinator.markStale(spotifyProfileId(source))
    }

    suspend fun webUrl(kind: WebLinkKind, id: MediaId): String? =
        runSuspendCatching { requireSource().metadata().webUrl(kind, id) }.getOrNull()

    suspend fun createShareLink(kind: WebLinkKind, id: MediaId, description: String?): Result<String?> =
        runSuspendCatching { requireSource().metadata().createShareLink(kind, id, description) }

    suspend fun songLinks(track: Track): SongLinks {
        val own = SongLinks(track.albumId, track.artistId)
        if (own.albumId != null && own.artistId != null) return own
        val asked = runSuspendCatching {
            val source = requireSource()
            if (source.id != track.id.provider) null else source.metadata().songLinks(track.id)
        }.getOrNull()
        return SongLinks(own.albumId ?: asked?.albumId, own.artistId ?: asked?.artistId)
    }

    suspend fun listSpotifyDevices(): List<YoinDevice.SpotifyConnect> {
        val source = activeSource.value as? SpotifyMusicSource ?: return emptyList()
        val listed = source.listDevices()
        val playing = runSuspendCatching { source.playbackDevice() }.getOrNull()
            ?.takeIf { device -> listed.none { it.sameDevice(device) } }
        return (listed + listOfNotNull(playing?.copy(isActive = true)))
            .map { device ->
                val id = device.id
                YoinDevice.SpotifyConnect(
                    id = id ?: YoinDevice.SpotifyConnect.noIdKey(device.name),
                    name = device.name,
                    isActive = device.isActive,
                    spotifyType = device.type,
                    statusText = if (device.isPrivateSession) "Private session" else null,
                    spotifyOnly = id == null || device.isRestricted,
                )
            }
            .sortedByDescending(YoinDevice.SpotifyConnect::isActive)
    }

    suspend fun transferSpotifyPlayback(deviceId: String, play: Boolean = true) {
        (activeSource.value as? SpotifyMusicSource)?.transferPlayback(deviceId = deviceId, play = play)
    }

    fun requireSource(): MusicSource = activeSource.value
        ?: throw SubsonicException(code = -1, message = "No profile configured. Open Settings to add one.")

    private fun spotifyCoordinator(): SpotifyLibrarySyncCoordinator =
        spotifyLibrarySyncCoordinator ?: error("Spotify library sync is not configured")

    private fun isSpotifyActive(): Boolean =
        activeSource.value?.id == MediaId.PROVIDER_SPOTIFY && spotifyLibrarySyncCoordinator != null

    private fun requireSpotifySource(): SpotifyMusicSource =
        requireSource() as? SpotifyMusicSource ?: error("Active source is not Spotify")

    private fun spotifyProfileId(source: SpotifyMusicSource): String =
        source.profileId
            ?: activeProfileId.value
            ?: throw SubsonicException(code = -1, message = "No active profile")

    private suspend fun ensureSpotifyLibraryFresh(source: SpotifyMusicSource, force: Boolean = false): Result<Unit> =
        spotifyCoordinator().refreshLibrary(spotifyProfileId(source), source, force)

    private suspend fun readSpotifyFollowedArtists(profileId: String): List<ArtistIndex> =
        spotifyCoordinator().readArtists(profileId)
            .filter { it.isStarred && it.name.isNotBlank() }
            .sortedBy { it.name.lowercase() }
            .groupBy { it.name.firstOrNull()?.uppercaseChar()?.takeIf(Char::isLetter)?.toString() ?: "#" }
            .toSortedMap()
            .map { (name, grouped) -> ArtistIndex(name = name, artists = grouped) }

    private suspend fun readSpotifyLikedSongs(profileId: String, size: Int, offset: Int): List<Track> =
        spotifyCoordinator().readTracks(profileId).drop(offset.coerceAtLeast(0)).take(size.coerceAtLeast(0))

    private fun SpotifyDevice.sameDevice(other: SpotifyDevice): Boolean =
        if (id != null && other.id != null) {
            id == other.id
        } else {
            name.trim().equals(other.name.trim(), ignoreCase = true)
        }
}
