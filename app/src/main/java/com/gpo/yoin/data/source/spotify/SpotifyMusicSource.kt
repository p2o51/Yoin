package com.gpo.yoin.data.source.spotify

import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaybackHandle
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.MusicLibrary
import com.gpo.yoin.data.source.MusicMetadata
import com.gpo.yoin.data.source.MusicPlayback
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.MusicWriteActions
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.data.source.SongLinks
import com.gpo.yoin.data.source.TrackNames
import com.gpo.yoin.data.source.WebLinkKind
import com.gpo.yoin.util.runSuspendCatching
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * Start timestamps of the requests backing each cached library list on the source's clock
 * ([SpotifyMusicSource.warmLibraryCaches]).
 */
data class SpotifyLibraryReadTimes(
    val savedTracksMs: Long,
    val savedAlbumsMs: Long,
    val playlistsMs: Long,
    val followedArtistsMs: Long,
)

class SpotifyMusicSource(
    initialCredentials: ProfileCredentials.Spotify,
    clientIdProvider: () -> String,
    onCredentialsPersisted: suspend (ProfileCredentials.Spotify) -> Unit,
    /** Invoked when token refresh fails with `invalid_grant` so the profile can be flagged for reconnect. */
    onCredentialsRevoked: suspend () -> Unit = {},
    httpClient: OkHttpClient = defaultHttpClient(),
    authService: SpotifyAuthService = SpotifyAuthService(httpClient),
    override val profileId: String? = null,
    rateLimitGate: SpotifyRateLimitGate? = null,
    apiBaseUrl: HttpUrl = "https://${SpotifyAuthConfig.API_HOST}/".toHttpUrl(),
    private val clock: () -> Long = System::currentTimeMillis,
    /** Preferred `Accept-Language` for [MusicMetadata.nativeNames]; see [SpotifyNameLanguages]. */
    private val deviceLanguage: () -> String = { SpotifyNameLanguages.deviceLanguage() },
) : MusicSource {

    private val apiClient = SpotifyApiClient(
        httpClient = httpClient,
        authService = authService,
        initialCredentials = initialCredentials,
        clientIdProvider = clientIdProvider,
        onCredentialsRefreshed = onCredentialsPersisted,
        onCredentialsRevoked = onCredentialsRevoked,
        apiBaseUrl = apiBaseUrl,
        rateLimitGate = rateLimitGate,
        rateLimitProfileId = profileId,
    )

    override val id: String = MediaId.PROVIDER_SPOTIFY

    override val capabilities: Set<Capability> = ServiceFeatureCatalog.spotify.capabilities

    // Single-flight library caches retained until invalidateLibraryCaches or a mutating write.
    private val savedTracksCache = SingleFlightValue<List<SpotifySavedTrackObject>>(clock = clock)
    private val savedAlbumsCache = SingleFlightValue<List<SpotifySavedAlbumObject>>(clock = clock)
    private val playlistsCache = SingleFlightValue<List<SpotifyPlaylistObject>>(clock = clock)
    private val followedArtistsCache = SingleFlightValue<List<SpotifyArtistObject>>(clock = clock)
    private val savedTrackDelta = SavedTrackDelta(clock)
    private val savedAlbumDelta = SavedTrackDelta(clock)
    private val recentlyPlayedCache =
        SingleFlightValue<List<SpotifyPlayHistoryObject>>(RECENTLY_PLAYED_MAX_AGE_MS, clock)

    // Visible playlist row -> (raw Spotify offset, track id) for safe offset resolution.
    private val playlistTrackOffsetsById = ConcurrentHashMap<String, List<ListedPlaylistEntry>>()

    /** Track id -> native names across candidate languages ([MusicMetadata.nativeNames]); misses kept too. */
    private val nativeNamesById = object : LinkedHashMap<String, List<TrackNames>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<TrackNames>>?): Boolean =
            size > NATIVE_NAMES_KEPT
    }

    /** Track id -> cached ISRC (empty string marks a confirmed miss). */
    private val isrcById = ConcurrentHashMap<String, String>()

    /** The signed-in account's Spotify profile picture, if it has one. */
    suspend fun profilePictureUrl(): String? = apiClient.getMe().avatarUrl

    private val library: MusicLibrary = SpotifyLibraryFacade(
        apiClient = apiClient,
        playlistTrackOffsetsById = playlistTrackOffsetsById,
        savedTracks = ::savedTracks,
        savedAlbums = ::savedAlbums,
        currentUserPlaylists = ::currentUserPlaylists,
        recentUserPlaylists = ::recentUserPlaylists,
        followedArtists = ::followedArtists,
        recentlyPlayed = ::recentlyPlayed,
        savedTrackIds = ::savedTrackIds,
        savedAlbumIds = ::savedAlbumIds,
        followedArtistIds = ::followedArtistIds,
        knownSavedTrackIds = ::knownSavedTrackIds,
        knownSavedAlbumIds = ::knownSavedAlbumIds,
        knownFollowedArtistIds = ::knownFollowedArtistIds,
    )

    private val metadata = object : MusicMetadata {
        override suspend fun getLyrics(trackId: MediaId): Lyrics? = null

        /**
         * Reads track names across the device language, ISRC country language (first), and English
         * fallback when the ISRC country has no dedicated mapping; caches results per track id.
         */
        override suspend fun nativeNames(trackId: MediaId): List<TrackNames> {
            if (trackId.provider != MediaId.PROVIDER_SPOTIFY) return emptyList()
            val rawId = trackId.rawId.takeIf { SPOTIFY_TRACK_ID.matches(it) } ?: return emptyList()
            synchronized(nativeNamesById) { nativeNamesById[rawId]?.let { return it } }
            val device = deviceLanguage()
            val inDeviceLanguage = orNullIfNotFound { apiClient.getTrack(rawId, acceptLanguage = device) }
            inDeviceLanguage?.let { isrcById[rawId] = it.externalIds?.isrc?.trim()?.uppercase().orEmpty() }
            val isrcLanguage = SpotifyNameLanguages.isrcLanguage(inDeviceLanguage?.externalIds?.isrc)
                ?.takeUnless { SpotifyNameLanguages.sameLanguage(it, device) }
            val inIsrcLanguage = isrcLanguage?.let { language ->
                orNullIfNotFound { apiClient.getTrack(rawId, acceptLanguage = language) }
            }
            val inEnglish = inDeviceLanguage
                ?.takeIf { SpotifyNameLanguages.isrcLanguage(it.externalIds?.isrc) == null }
                ?.takeUnless { SpotifyNameLanguages.sameLanguage(device, ENGLISH) }
                ?.let { orNullIfNotFound { apiClient.getTrack(rawId, acceptLanguage = ENGLISH) } }
            val names = listOfNotNull(
                inIsrcLanguage?.lyricNames(),
                inDeviceLanguage?.lyricNames(),
                inEnglish?.lyricNames(),
            ).distinct()
            synchronized(nativeNamesById) { nativeNamesById[rawId] = names }
            return names
        }

        override suspend fun isrc(trackId: MediaId): String? {
            if (trackId.provider != MediaId.PROVIDER_SPOTIFY) return null
            val rawId = trackId.rawId.takeIf { SPOTIFY_TRACK_ID.matches(it) } ?: return null
            isrcById[rawId]?.let { return it.ifEmpty { null } }
            val track = orNullIfNotFound { apiClient.getTrack(rawId) } ?: return null
            val isrc = track.externalIds?.isrc?.trim()?.uppercase().orEmpty()
            isrcById[rawId] = isrc
            return isrc.ifEmpty { null }
        }

        override suspend fun songLinks(trackId: MediaId): SongLinks? =
            library.getTrack(trackId)?.let { SongLinks(albumId = it.albumId, artistId = it.artistId) }

        override suspend fun webUrl(kind: WebLinkKind, id: MediaId): String? =
            id.takeIf { it.provider == MediaId.PROVIDER_SPOTIFY && it.rawId.isNotBlank() }
                ?.let { "https://open.spotify.com/${kind.path}/${it.rawId}" }
    }

    private val writeActions: MusicWriteActions = SpotifyWriteFacade(
        apiClient = apiClient,
        savedTrackDelta = savedTrackDelta,
        savedAlbumDelta = savedAlbumDelta,
        followedArtistsCache = followedArtistsCache,
        playlistsCache = playlistsCache,
        playlistTrackOffsetsById = playlistTrackOffsetsById,
    )

    private val playback = object : MusicPlayback {
        override suspend fun handleFor(track: Track): PlaybackHandle = PlaybackHandle.ExternalController(
            type = PlaybackHandle.ControllerType.SPOTIFY_APP_REMOTE,
            payload = "spotify:track:${track.id.rawId}",
        )
    }

    override fun library(): MusicLibrary = library
    override fun metadata(): MusicMetadata = metadata
    override fun writeActions(): MusicWriteActions = writeActions
    override fun playback(): MusicPlayback = playback

    /** Pre-warms saved albums, followed artists, and saved tracks concurrently; individual failures are isolated. */
    override suspend fun prime() {
        coroutineScope {
            launch { runSuspendCatching { savedAlbumsRead() } }
            launch { runSuspendCatching { followedArtistsRead() } }
            launch { runSuspendCatching { savedTracksRead() } }
        }
    }

    /** Starts context-aware or URI-list playback via Web API `PUT /me/player/play`. */
    suspend fun startPlayback(
        contextUri: String? = null,
        uris: List<String>? = null,
        offsetPosition: Int? = null,
        offsetUri: String? = null,
        deviceId: String? = null,
        positionMs: Long = 0L,
    ) {
        apiClient.startPlayback(
            contextUri = contextUri,
            uris = uris,
            offsetPosition = offsetPosition,
            offsetUri = offsetUri,
            deviceId = deviceId,
            positionMs = positionMs,
        )
    }

    /** Resolves this device's Spotify Connect id from [localNames] so playback targets this device. */
    suspend fun localDeviceId(localNames: List<String>): String? =
        pickLocalSpotifyDevice(apiClient.listDevices(), localNames)?.id

    /** Returns the currently playing song and upcoming songs from `GET /me/player/queue` (excluding episodes/local). */
    suspend fun playerQueue(): SpotifyPlayerQueue {
        val response = apiClient.getQueue()
        val saved = knownSavedTrackIds()
        fun SpotifyTrackObject.song(): Track? =
            if (isLocal || type == "episode") {
                null
            } else {
                try {
                    toTrack(savedTrackIds = saved)
                } catch (_: Exception) {
                    null
                }
            }
        return SpotifyPlayerQueue(
            playing = response.currentlyPlaying?.song(),
            next = response.queue.mapNotNull { it.song() },
        )
    }

    /** Raw index of [trackUri] within an album or playlist [contextUri] for App Remote `skipToIndex`. */
    suspend fun contextIndexOf(contextUri: String, trackUri: String): Int? {
        val parts = contextUri.split(':')
        if (parts.size != 3 || parts[0] != "spotify") return null
        val index = when (parts[1]) {
            "album" -> apiClient.getAlbumTracks(parts[2]).indexOfFirst { it.uri == trackUri }
            "playlist" -> if (isSpotifyMadePlaylist(parts[2])) {
                playlistTrackOffsetsById[parts[2]]
                    ?.firstOrNull { "spotify:track:${it.trackRawId}" == trackUri }
                    ?.offset ?: -1
            } else {
                apiClient.getPlaylistItems(parts[2]).indexOfFirst { it.playable?.uri == trackUri }
            }
            else -> return null
        }
        return index.takeIf { it >= 0 }
    }

    suspend fun listDevices(): List<SpotifyDevice> = apiClient.listDevices()

    /** Active Spotify Connect device from `GET /me/player`, or null when none is active. */
    suspend fun playbackDevice(): SpotifyDevice? = apiClient.getPlaybackState()?.device

    /** Active playback snapshot from `GET /me/player` with [SpotifyConnectState.isThisDevice] matched via [localNames]. */
    suspend fun connectState(localNames: List<String>): SpotifyConnectState? =
        connectState(apiClient.getPlaybackState(), localNames, knownSavedTrackIds())

    /** Dispatches a Spotify Connect playback command on [deviceId] (or the active device when null). */
    suspend fun connectCommand(command: SpotifyConnectCommand, deviceId: String?) {
        when (command) {
            SpotifyConnectCommand.Pause -> apiClient.playerCommand("PUT", "pause", deviceId)
            SpotifyConnectCommand.Resume -> apiClient.playerCommand("PUT", "play", deviceId)
            SpotifyConnectCommand.Next -> apiClient.playerCommand("POST", "next", deviceId)
            SpotifyConnectCommand.Previous -> apiClient.playerCommand("POST", "previous", deviceId)
            is SpotifyConnectCommand.Seek ->
                apiClient.playerCommand("PUT", "seek", deviceId, mapOf("position_ms" to command.positionMs.toString()))
            is SpotifyConnectCommand.Shuffle ->
                apiClient.playerCommand("PUT", "shuffle", deviceId, mapOf("state" to command.on.toString()))
            is SpotifyConnectCommand.Repeat ->
                apiClient.playerCommand("PUT", "repeat", deviceId, mapOf("state" to command.state))
        }
    }

    suspend fun transferPlayback(deviceId: String, play: Boolean = true) {
        apiClient.transferPlayback(deviceId = deviceId, play = play)
    }

    /** Recently played tracks (newest first), sharing a short-lived single-flight cache with Home. */
    suspend fun getRecentlyPlayed(limit: Int): List<SpotifyPlayHistoryObject> =
        recentlyPlayed().take(limit.coerceAtLeast(0))

    /** Fetches an artist portrait for Home Activities; returns empty portrait on 404, throws on other errors. */
    suspend fun getArtistPortrait(artistId: String): SpotifyArtistPortrait {
        val artist = orNullIfNotFound { apiClient.getArtist(artistId) }
            ?: return SpotifyArtistPortrait(name = null, url = null)
        return SpotifyArtistPortrait(name = artist.name, url = artist.bestImageUrl())
    }

    /**
     * Translates a visible playlist row index back to Spotify's raw playlist offset, returning null
     * when no mapping is cached or the cached track id no longer matches [trackId].
     */
    fun resolvePlaylistContextOffset(
        playlistId: MediaId,
        visibleStartIndex: Int,
        trackId: MediaId,
    ): Int? {
        val rawId = requireSpotify(playlistId).rawId
        val listed = playlistTrackOffsetsById[rawId]?.getOrNull(visibleStartIndex) ?: return null
        return listed.offset.takeIf { trackId.provider == MediaId.PROVIDER_SPOTIFY && listed.trackRawId == trackId.rawId }
    }

    override fun resolveCoverUrl(ref: CoverRef, size: Int?): String? = when (ref) {
        is CoverRef.Url -> ref.url
        is CoverRef.SourceRelative -> null
    }

    private suspend fun savedTracks(): List<SpotifySavedTrackObject> = savedTracksRead().value

    private suspend fun savedTracksRead(): ReadValue<List<SpotifySavedTrackObject>> = savedTracksCache.read {
        val readCheckpoint = savedTrackDelta.checkpoint()
        apiClient.getSavedTracks().also { saved ->
            savedTrackDelta.reconcile(saved.mapNotNullTo(HashSet()) { it.track?.id }, readCheckpoint)
        }
    }

    private suspend fun savedAlbums(): List<SpotifySavedAlbumObject> = savedAlbumsRead().value

    private suspend fun savedAlbumsRead(): ReadValue<List<SpotifySavedAlbumObject>> = savedAlbumsCache.read {
        val readCheckpoint = savedAlbumDelta.checkpoint()
        apiClient.getSavedAlbums().also { saved ->
            savedAlbumDelta.reconcile(saved.mapNotNullTo(HashSet()) { it.album?.id }, readCheckpoint)
        }
    }

    private suspend fun currentUserPlaylists(): List<SpotifyPlaylistObject> = currentUserPlaylistsRead().value

    private suspend fun currentUserPlaylistsRead(): ReadValue<List<SpotifyPlaylistObject>> =
        playlistsCache.read { apiClient.getCurrentUserPlaylists() }

    /**
     * `/me/playlists` as read within [ADDABLE_PLAYLISTS_MAX_AGE_MS]: Add to playlist trusts its
     * cached Saved in answers only while a playlist's snapshot id is unchanged, so the ids must be
     * current (a playlist edited in Spotify since shows a new one). Older reads are dropped and read
     * again; the library cache shares the fresh list.
     */
    private suspend fun recentUserPlaylists(): List<SpotifyPlaylistObject> {
        val read = currentUserPlaylistsRead()
        if (clock() - read.readStartedAtMs <= ADDABLE_PLAYLISTS_MAX_AGE_MS) return read.value
        playlistsCache.invalidate(keepLoadStartedWithinMs = ADDABLE_PLAYLISTS_MAX_AGE_MS)
        return currentUserPlaylistsRead().value
    }

    private suspend fun followedArtists(): List<SpotifyArtistObject> = followedArtistsRead().value

    private suspend fun followedArtistsRead(): ReadValue<List<SpotifyArtistObject>> =
        followedArtistsCache.read { apiClient.getFollowedArtists() }

    private suspend fun recentlyPlayed(): List<SpotifyPlayHistoryObject> =
        recentlyPlayedCache.get { apiClient.getRecentlyPlayed(limit = RECENTLY_PLAYED_LIMIT) }

    /** Whether local track/album library writes are still awaiting reconciliation by a fresher list read. */
    fun hasUnsettledFavoriteWrites(): Boolean = savedTrackDelta.isUnsettled() || savedAlbumDelta.isUnsettled()

    /**
     * Drops in-memory library caches while keeping unsettled local deltas overlaid until reconciled.
     * When [keepRecentLoads] is true, in-flight loads started within [LIBRARY_LOAD_JOIN_WINDOW_MS] are joined.
     */
    fun invalidateLibraryCaches(keepRecentLoads: Boolean = false) {
        val keepLoadStartedWithinMs = LIBRARY_LOAD_JOIN_WINDOW_MS.takeIf { keepRecentLoads }
        savedTracksCache.invalidate(keepLoadStartedWithinMs)
        savedAlbumsCache.invalidate(keepLoadStartedWithinMs)
        playlistsCache.invalidate(keepLoadStartedWithinMs)
        followedArtistsCache.invalidate(keepLoadStartedWithinMs)
        playlistTrackOffsetsById.clear()
    }

    /** Populates all four independent library caches concurrently and returns each read's start time. */
    suspend fun warmLibraryCaches(): SpotifyLibraryReadTimes = coroutineScope {
        val tracks = async { savedTracksRead() }
        val albums = async { savedAlbumsRead() }
        val playlists = async { currentUserPlaylistsRead() }
        val artists = async { followedArtistsRead() }
        SpotifyLibraryReadTimes(
            savedTracksMs = tracks.await().readStartedAtMs,
            savedAlbumsMs = albums.await().readStartedAtMs,
            playlistsMs = playlists.await().readStartedAtMs,
            followedArtistsMs = artists.await().readStartedAtMs,
        )
    }

    private suspend fun savedTrackIds(): Set<String> {
        val listed = savedTracks().mapNotNullTo(linkedSetOf()) { savedTrack -> savedTrack.track?.id }
        return savedTrackDelta.applyTo(listed)
    }

    private suspend fun savedAlbumIds(): Set<String> {
        val listed = savedAlbums().mapNotNullTo(linkedSetOf()) { savedAlbum -> savedAlbum.album?.id }
        return savedAlbumDelta.applyTo(listed)
    }

    private suspend fun followedArtistIds(): Set<String> =
        followedArtists().mapTo(linkedSetOf(), SpotifyArtistObject::id)

    private fun knownSavedTrackIds(): Set<String> = savedTrackDelta.applyTo(
        savedTracksCache.peek()?.mapNotNullTo(linkedSetOf()) { savedTrack -> savedTrack.track?.id }.orEmpty(),
    )

    private fun knownSavedAlbumIds(): Set<String> = savedAlbumDelta.applyTo(
        savedAlbumsCache.peek()?.mapNotNullTo(linkedSetOf()) { savedAlbum -> savedAlbum.album?.id }.orEmpty(),
    )

    private fun knownFollowedArtistIds(): Set<String> =
        followedArtistsCache.peek()?.mapTo(linkedSetOf(), SpotifyArtistObject::id).orEmpty()

    companion object {
        private const val ENGLISH = "en"
        private const val NATIVE_NAMES_KEPT = 256
        private val SPOTIFY_TRACK_ID = Regex("[0-9A-Za-z]{22}")

        private const val RECENTLY_PLAYED_LIMIT = 50
        private const val RECENTLY_PLAYED_MAX_AGE_MS = 30_000L
        private const val ADDABLE_PLAYLISTS_MAX_AGE_MS = 15_000L

        /** How recently a library list read must have started for a re-sync to join it. */
        const val LIBRARY_LOAD_JOIN_WINDOW_MS = 10_000L

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}

private const val HTTP_NOT_FOUND = 404

internal data class ListedPlaylistEntry(val offset: Int, val trackRawId: String)

internal fun requireSpotify(id: MediaId): MediaId {
    require(id.provider == MediaId.PROVIDER_SPOTIFY) {
        "SpotifyMusicSource received a non-Spotify MediaId: $id"
    }
    return id
}

internal suspend fun <T> withSpotifyId(id: MediaId, block: suspend (String) -> T): T =
    block(requireSpotify(id).rawId)

internal suspend fun <T> orNullIfNotFound(fetch: suspend () -> T): T? = try {
    fetch()
} catch (error: SpotifyAuthException) {
    if (error.code == HTTP_NOT_FOUND) null else throw error
}

private fun SpotifyTrackObject.lyricNames(): TrackNames? {
    val title = name.trim()
    val artist = artists.firstOrNull()?.name?.trim().orEmpty()
    return TrackNames(title, artist).takeIf { title.isNotEmpty() && artist.isNotEmpty() }
}
