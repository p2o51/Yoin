package com.gpo.yoin.data.source.spotify

import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.source.spotify.SpotifyHttpTransport.Companion.JSON
import com.gpo.yoin.data.source.spotify.SpotifyHttpTransport.Lane
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * Spotify Web API endpoint facade used by [SpotifyMusicSource].
 *
 * Delegates authenticated HTTP, token refresh, concurrency lanes, and rate-limit backoff to
 * [SpotifyHttpTransport], pagination to `SpotifyPagination.kt`, and model mapping to `SpotifyMappers.kt`.
 */
class SpotifyApiClient(
    httpClient: OkHttpClient,
    authService: SpotifyAuthService,
    initialCredentials: ProfileCredentials.Spotify,
    clientIdProvider: () -> String,
    onCredentialsRefreshed: suspend (ProfileCredentials.Spotify) -> Unit,
    /** Invoked when token refresh fails with `invalid_grant` so the profile can be flagged for reconnect. */
    onCredentialsRevoked: suspend () -> Unit = {},
    now: () -> Long = System::currentTimeMillis,
    private val apiBaseUrl: HttpUrl = "https://${SpotifyAuthConfig.API_HOST}/".toHttpUrl(),
    rateLimitGate: SpotifyRateLimitGate? = null,
    rateLimitProfileId: String? = null,
    /** Process-shared read concurrency cap; playback and library writes bypass it via [Lane.Control]. */
    readPermits: Semaphore = SpotifyHttpTransport.SHARED_READ_PERMITS,
    /** Built-in Client ID used to classify which app issued the active tokens in diagnostics. */
    builtInClientId: String = SpotifyAuthConfig.FALLBACK_CLIENT_ID,
) {
    private val transport = SpotifyHttpTransport(
        httpClient = httpClient,
        authService = authService,
        initialCredentials = initialCredentials,
        clientIdProvider = clientIdProvider,
        onCredentialsRefreshed = onCredentialsRefreshed,
        onCredentialsRevoked = onCredentialsRevoked,
        now = now,
        rateLimitGate = rateLimitGate,
        rateLimitProfileId = rateLimitProfileId,
        readPermits = readPermits,
        builtInClientId = builtInClientId,
    )

    @Volatile
    private var cachedUserId: String? = null

    fun currentCredentials(): ProfileCredentials.Spotify = transport.currentCredentials()

    suspend fun getMe(): SpotifyMe = withContext(Dispatchers.IO) {
        transport.getDecoded(
            url = apiUrl("v1", "me"),
            deserializer = SpotifyMe.serializer(),
        ).also { cachedUserId = it.id }
    }

    /** Cached current-user id with the same lifetime as this client instance. */
    suspend fun getCurrentUserId(): String = cachedUserId ?: getMe().id

    suspend fun getSavedTracks(limit: Int = SAVED_TRACKS_LIMIT): List<SpotifySavedTrackObject> =
        fetchOffsetPages(SpotifySavedTrackObject.serializer(), maxItems = limit) { offset ->
            apiUrl("v1", "me", "tracks").newBuilder()
                .addQueryParameter("limit", PAGE_LIMIT.toString())
                .addOffset(offset)
                .build()
        }

    suspend fun getSavedAlbums(limit: Int = DEFAULT_COLLECTION_LIMIT): List<SpotifySavedAlbumObject> =
        fetchOffsetPages(SpotifySavedAlbumObject.serializer(), maxItems = limit) { offset ->
            apiUrl("v1", "me", "albums").newBuilder()
                .addQueryParameter("limit", PAGE_LIMIT.toString())
                .addOffset(offset)
                .build()
        }

    suspend fun getCurrentUserPlaylists(limit: Int = DEFAULT_COLLECTION_LIMIT): List<SpotifyPlaylistObject> =
        fetchOffsetPages(SpotifyPlaylistObject.serializer(), maxItems = limit) { offset ->
            apiUrl("v1", "me", "playlists").newBuilder()
                .addQueryParameter("limit", PAGE_LIMIT.toString())
                .addOffset(offset)
                .build()
        }

    suspend fun getFollowedArtists(limit: Int = DEFAULT_COLLECTION_LIMIT): List<SpotifyArtistObject> {
        val serializer = SpotifyFollowedArtistsResponse.serializer()
        return collectCursorPages(
            initialUrl = apiUrl("v1", "me", "following")
                .newBuilder()
                .addQueryParameter("type", "artist")
                .addQueryParameter("limit", PAGE_LIMIT.toString())
                .build(),
            maxItems = limit,
            fetchPage = { url -> transport.getDecoded(url, serializer) },
            items = { response -> response.artists.items },
            next = { response -> response.artists.next },
        )
    }

    /** Single-track lookup with optional `Accept-Language` for localized track/artist names. */
    suspend fun getTrack(id: String, acceptLanguage: String? = null): SpotifyTrackObject = withContext(Dispatchers.IO) {
        transport.getDecoded(
            url = apiUrl("v1", "tracks", id),
            deserializer = SpotifyTrackObject.serializer(),
            acceptLanguage = acceptLanguage,
        )
    }

    suspend fun getAlbum(id: String): SpotifyAlbumObject = withContext(Dispatchers.IO) {
        transport.getDecoded(
            url = apiUrl("v1", "albums", id),
            deserializer = SpotifyAlbumObject.serializer(),
        )
    }

    /** Reuses an album object's embedded [firstPage] when available and fetches remaining pages concurrently. */
    suspend fun getAlbumTracks(
        id: String,
        firstPage: SpotifyPagingObject<SpotifyTrackObject>? = null,
        limit: Int = DEFAULT_TRACKS_LIMIT,
    ): List<SpotifyTrackObject> =
        fetchOffsetPages(SpotifyTrackObject.serializer(), firstPage = firstPage, maxItems = limit) { offset ->
            apiUrl("v1", "albums", id, "tracks").newBuilder()
                .addQueryParameter("limit", PAGE_LIMIT.toString())
                .addOffset(offset)
                .build()
        }

    suspend fun getArtist(id: String): SpotifyArtistObject = withContext(Dispatchers.IO) {
        transport.getDecoded(
            url = apiUrl("v1", "artists", id),
            deserializer = SpotifyArtistObject.serializer(),
        )
    }

    /**
     * Fetches the artist's own discography (`album,single,compilation`, omitting `appears_on`).
     * Spotify caps page size at 10 in Development Mode; [limit] bounds total pages fetched.
     */
    suspend fun getArtistAlbums(
        id: String,
        limit: Int = ARTIST_ALBUMS_LIMIT,
    ): List<SpotifySimplifiedAlbumObject> = fetchOffsetPages(
        SpotifySimplifiedAlbumObject.serializer(),
        pageSize = ARTIST_ALBUMS_PAGE_LIMIT,
        maxItems = limit,
    ) { offset ->
        apiUrl("v1", "artists", id, "albums").newBuilder()
            .addQueryParameter("limit", ARTIST_ALBUMS_PAGE_LIMIT.toString())
            .addQueryParameter("include_groups", "album,single,compilation")
            .addOffset(offset)
            .build()
    }

    suspend fun getPlaylist(id: String): SpotifyPlaylistObject = withContext(Dispatchers.IO) {
        transport.getDecoded(
            url = apiUrl("v1", "playlists", id)
                .newBuilder()
                .addQueryParameter("additional_types", "track")
                .addQueryParameter("fields", PLAYLIST_FIELDS)
                .build(),
            deserializer = SpotifyPlaylistObject.serializer(),
        )
    }

    /** Fetches playlist entries in playlist order, reusing an embedded [firstPage] when provided. */
    suspend fun getPlaylistItems(
        id: String,
        firstPage: SpotifyPagingObject<SpotifyPlaylistItemObject>? = null,
        limit: Int = DEFAULT_TRACKS_LIMIT,
    ): List<SpotifyPlaylistItemObject> =
        fetchOffsetPages(SpotifyPlaylistItemObject.serializer(), firstPage = firstPage, maxItems = limit) { offset ->
            apiUrl("v1", "playlists", id, "items").newBuilder()
                .addQueryParameter("limit", PAGE_LIMIT.toString())
                .addQueryParameter("additional_types", "track")
                .addQueryParameter("fields", PLAYLIST_ITEMS_FIELDS)
                .addOffset(offset)
                .build()
        }

    /**
     * A playlist's entries as Add to playlist's Saved in scan needs them: each entry's uri and
     * `added_at`, nothing else (`fields` keeps a 50-entry page to a few kilobytes), up to [limit].
     */
    suspend fun getPlaylistIndex(id: String, limit: Int): List<SpotifyPlaylistIndexItem> =
        fetchOffsetPages(SpotifyPlaylistIndexItem.serializer(), maxItems = limit) { offset ->
            apiUrl("v1", "playlists", id, "items").newBuilder()
                .addQueryParameter("limit", PAGE_LIMIT.toString())
                .addQueryParameter("additional_types", "track")
                .addQueryParameter("fields", PLAYLIST_INDEX_FIELDS)
                .addOffset(offset)
                .build()
        }

    suspend fun search(
        query: String,
        limitPerType: Int = DEFAULT_SEARCH_LIMIT,
        types: String = "track,album,artist,playlist",
        offset: Int = 0,
    ): SpotifySearchResponse = withContext(Dispatchers.IO) {
        transport.getDecoded(
            url = apiUrl("v1", "search")
                .newBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("type", types)
                .addQueryParameter("limit", limitPerType.coerceIn(0, MAX_SEARCH_LIMIT).toString())
                .addOffset(offset)
                .build(),
            deserializer = SpotifySearchResponse.serializer(),
        )
    }

    suspend fun listDevices(): List<SpotifyDevice> = withContext(Dispatchers.IO) {
        transport.getDecoded(
            url = apiUrl("v1", "me", "player", "devices"),
            deserializer = SpotifyDevicesResponse.serializer(),
            lane = Lane.Control,
        ).devices
    }

    /** Active playback state (`GET /me/player`), or null when Spotify returns 204 (no active device). */
    suspend fun getPlaybackState(): SpotifyPlaybackStateResponse? = withContext(Dispatchers.IO) {
        transport.getDecoded(
            url = apiUrl("v1", "me", "player"),
            deserializer = SpotifyPlaybackStateResponse.serializer().nullable,
            lane = Lane.Control,
            blankBody = "null",
        )
    }

    suspend fun getQueue(): SpotifyQueueResponse = withContext(Dispatchers.IO) {
        transport.getDecoded(
            url = apiUrl("v1", "me", "player", "queue"),
            deserializer = SpotifyQueueResponse.serializer(),
            lane = Lane.Control,
        )
    }

    /** Single cursor page of recently played tracks (requires `user-read-recently-played`). */
    suspend fun getRecentlyPlayed(
        limit: Int = RECENTLY_PLAYED_LIMIT,
    ): List<SpotifyPlayHistoryObject> = withContext(Dispatchers.IO) {
        transport.getDecoded(
            url = apiUrl("v1", "me", "player", "recently-played")
                .newBuilder()
                .addQueryParameter("limit", limit.coerceIn(1, RECENTLY_PLAYED_LIMIT).toString())
                .build(),
            deserializer = SpotifyCursorPagingObject.serializer(SpotifyPlayHistoryObject.serializer()),
        ).items
    }

    /** Executes one Spotify Connect command under `/v1/me/player/[path]` on [deviceId]. */
    suspend fun playerCommand(
        method: String,
        path: String,
        deviceId: String?,
        query: Map<String, String> = emptyMap(),
    ) = withContext(Dispatchers.IO) {
        val url = apiUrl("v1", "me", "player", path)
            .newBuilder()
            .apply {
                query.forEach { (name, value) -> addQueryParameter(name, value) }
                if (deviceId != null) addQueryParameter("device_id", deviceId)
            }
            .build()
        transport.executeWithJsonBodyIgnoringResponse(method = method, url = url, jsonBody = null)
    }

    suspend fun transferPlayback(deviceId: String, play: Boolean = true) = withContext(Dispatchers.IO) {
        val body = JSON.encodeToString(
            SpotifyTransferPlaybackRequest.serializer(),
            SpotifyTransferPlaybackRequest(deviceIds = listOf(deviceId), play = play),
        )
        transport.executeWithJsonBodyIgnoringResponse(
            method = "PUT",
            url = apiUrl("v1", "me", "player"),
            jsonBody = body,
        )
    }

    /**
     * Checks library membership for [uris] sequentially in batches of [LIBRARY_CONTAINS_BATCH].
     * [onBatch] receives each batch's answers as they arrive so partial results survive mid-loop failures.
     */
    suspend fun libraryContains(
        uris: List<String>,
        onBatch: (from: Int, saved: List<Boolean>) -> Unit = { _, _ -> },
    ): List<Boolean> = withContext(Dispatchers.IO) {
        val saved = ArrayList<Boolean>(uris.size)
        for (batch in uris.chunked(LIBRARY_CONTAINS_BATCH)) {
            val encoded = batch.joinToString(",") { uri -> URLEncoder.encode(uri, Charsets.UTF_8.name()) }
            val url = apiUrl("v1", "me", "library", "contains")
                .newBuilder()
                .addEncodedQueryParameter("uris", encoded)
                .build()
            val answer = transport.getDecoded(url, LIBRARY_CONTAINS_SERIALIZER)
            check(answer.size == batch.size) {
                "Spotify answered ${answer.size} library states for ${batch.size} URIs"
            }
            onBatch(saved.size, answer)
            saved += answer
        }
        saved
    }

    suspend fun saveToLibrary(uri: String) {
        mutateLibrary(method = "PUT", uri = uri)
    }

    suspend fun removeFromLibrary(uri: String) {
        mutateLibrary(method = "DELETE", uri = uri)
    }

    /** Follows (PUT) or unfollows (DELETE) an artist via `/v1/me/library`. */
    suspend fun setArtistFollowed(artistId: String, followed: Boolean) {
        mutateLibrary(method = if (followed) "PUT" else "DELETE", uri = "spotify:artist:$artistId")
    }

    suspend fun createPlaylist(
        name: String,
        description: String? = null,
        public: Boolean = false,
    ): SpotifyPlaylistObject = withContext(Dispatchers.IO) {
        val body = JSON.encodeToString(
            SpotifyCreatePlaylistRequest.serializer(),
            SpotifyCreatePlaylistRequest(name = name, public = public, description = description),
        )
        transport.executeWithJsonBody(
            method = "POST",
            url = apiUrl("v1", "me", "playlists"),
            jsonBody = body,
            deserializer = SpotifyPlaylistObject.serializer(),
        )
    }

    suspend fun renamePlaylist(
        id: String,
        name: String,
        description: String? = null,
    ) = withContext(Dispatchers.IO) {
        val body = JSON.encodeToString(
            SpotifyRenamePlaylistRequest.serializer(),
            SpotifyRenamePlaylistRequest(name = name, description = description),
        )
        transport.executeWithJsonBodyIgnoringResponse(
            method = "PUT",
            url = apiUrl("v1", "playlists", id),
            jsonBody = body,
        )
    }

    suspend fun addTracksToPlaylist(id: String, uris: List<String>): String = withContext(Dispatchers.IO) {
        val body = JSON.encodeToString(
            SpotifyAddTracksRequest.serializer(),
            SpotifyAddTracksRequest(uris = uris),
        )
        transport.executeWithJsonBody(
            method = "POST",
            url = apiUrl("v1", "playlists", id, "items"),
            jsonBody = body,
            deserializer = SpotifySnapshotResponse.serializer(),
        ).snapshotId
    }

    suspend fun removeTracksFromPlaylist(
        id: String,
        items: List<SpotifyRemoveTrackItem>,
        snapshotId: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val body = JSON.encodeToString(
            SpotifyRemoveTracksRequest.serializer(),
            SpotifyRemoveTracksRequest(items = items, snapshotId = snapshotId),
        )
        transport.executeWithJsonBody(
            method = "DELETE",
            url = apiUrl("v1", "playlists", id, "items"),
            jsonBody = body,
            deserializer = SpotifySnapshotResponse.serializer(),
        ).snapshotId
    }

    /** Removes a playlist from `/me/playlists` by deleting its URI from `/v1/me/library`. */
    suspend fun unfollowPlaylist(id: String) {
        removeFromLibrary("spotify:playlist:$id")
    }

    /**
     * Starts context-aware or track-list playback via `PUT /v1/me/player/play`.
     * Throws [SpotifyAuthException] on 4xx/5xx (e.g. 404 when no active device is available).
     */
    suspend fun startPlayback(
        contextUri: String? = null,
        uris: List<String>? = null,
        offsetPosition: Int? = null,
        offsetUri: String? = null,
        deviceId: String? = null,
        positionMs: Long = 0L,
    ) = withContext(Dispatchers.IO) {
        val url = apiUrl("v1", "me", "player", "play")
            .newBuilder()
            .apply { if (deviceId != null) addQueryParameter("device_id", deviceId) }
            .build()
        transport.executeWithJsonBodyIgnoringResponse(
            method = "PUT",
            url = url,
            jsonBody = startPlaybackBody(contextUri, uris, offsetPosition, offsetUri, positionMs),
        )
    }

    private suspend fun <T> fetchOffsetPages(
        itemSerializer: KSerializer<T>,
        firstPage: SpotifyPagingObject<T>? = null,
        pageSize: Int = PAGE_LIMIT,
        maxItems: Int,
        pageUrl: (offset: Int) -> HttpUrl,
    ): List<T> {
        val pageSerializer = SpotifyPagingObject.serializer(itemSerializer)
        return collectOffsetPagesConcurrently(
            firstPage = firstPage,
            pageUrl = pageUrl,
            pageSize = pageSize,
            maxItems = maxItems,
            fetchPage = { url -> transport.getDecoded(url, pageSerializer) },
        )
    }

    private suspend fun mutateLibrary(method: String, uri: String) = withContext(Dispatchers.IO) {
        val url = apiUrl("v1", "me", "library")
            .newBuilder()
            .addQueryParameter("uris", uri)
            .build()
        transport.executeEmptyBody(method = method, url = url, lane = Lane.Control)
    }

    private fun HttpUrl.Builder.addOffset(offset: Int): HttpUrl.Builder =
        if (offset > 0) addQueryParameter("offset", offset.toString()) else this

    private fun apiUrl(vararg pathSegments: String): HttpUrl {
        val builder = apiBaseUrl.newBuilder()
        pathSegments.forEach(builder::addPathSegment)
        return builder.build()
    }

    companion object {
        private const val PAGE_LIMIT = 50
        private const val ARTIST_ALBUMS_PAGE_LIMIT = 10
        private const val ARTIST_ALBUMS_LIMIT = 100
        private const val RECENTLY_PLAYED_LIMIT = 50
        private const val SAVED_TRACKS_LIMIT = 2_000
        private const val DEFAULT_COLLECTION_LIMIT = 1_000
        private const val DEFAULT_TRACKS_LIMIT = 1_000
        private const val MAX_SEARCH_LIMIT = 10
        private const val DEFAULT_SEARCH_LIMIT = MAX_SEARCH_LIMIT

        /**
         * `fields` filter covering every decoded field of [SpotifyPlaylistObject],
         * [SpotifyPlaylistItemObject], [SpotifyTrackObject], and [SpotifySimplifiedAlbumObject]
         * across both `items`/`item` and legacy `tracks`/`track` keys.
         */
        internal const val PLAYLIST_TRACK_FIELDS =
            "id,name,uri,duration_ms,track_number,type,is_local,explicit,external_ids(isrc)," +
                "artists(id,name,uri,external_urls)," +
                "album(id,name,uri,artists(id,name,uri,external_urls),images,total_tracks,release_date," +
                "release_date_precision,album_type)"
        internal const val PLAYLIST_ITEMS_FIELDS =
            "total,limit,offset,next,items(item($PLAYLIST_TRACK_FIELDS),track($PLAYLIST_TRACK_FIELDS))"
        internal const val PLAYLIST_INDEX_FIELDS =
            "total,limit,offset,next,items(added_at,item(uri),track(uri))"
        internal const val PLAYLIST_FIELDS =
            "id,name,uri,description,images,owner(id,display_name),public,collaborative,snapshot_id," +
                "items($PLAYLIST_ITEMS_FIELDS),tracks($PLAYLIST_ITEMS_FIELDS)"

        /** Maximum URIs accepted by a single `GET /v1/me/library/contains` request. */
        const val LIBRARY_CONTAINS_BATCH = 40
        private val LIBRARY_CONTAINS_SERIALIZER = ListSerializer(Boolean.serializer())
    }
}

/** Builds the JSON body for `PUT /v1/me/player/play`; prefers [offsetUri] over [offsetPosition]. [positionMs]: into its song. */
internal fun startPlaybackBody(
    contextUri: String?,
    uris: List<String>?,
    offsetPosition: Int?,
    offsetUri: String?,
    positionMs: Long = 0L,
): String {
    require((contextUri == null) != (uris == null)) { "Pass exactly one of contextUri / uris" }
    return buildString {
        append('{')
        if (contextUri != null) {
            append("\"context_uri\":\"").append(contextUri).append('"')
        } else {
            append("\"uris\":[")
            uris.orEmpty().forEachIndexed { i, uri ->
                if (i > 0) append(',')
                append('"').append(uri).append('"')
            }
            append(']')
        }
        when {
            offsetUri != null -> append(",\"offset\":{\"uri\":\"").append(offsetUri).append("\"}")
            offsetPosition != null -> append(",\"offset\":{\"position\":").append(offsetPosition).append('}')
        }
        if (positionMs > 0L) append(",\"position_ms\":").append(positionMs)
        append('}')
    }
}
