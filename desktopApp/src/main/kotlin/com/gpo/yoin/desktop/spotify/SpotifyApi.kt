package com.gpo.yoin.desktop.spotify

import java.net.URLEncoder
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The Web API endpoints the Mac uses, as Android's `SpotifyApiClient.kt` calls them (library reads, Liked
 * Songs writes through `/v1/me/library`, and the Connect player endpoints under `/v1/me/player`).
 */
class SpotifyApi(
    val transport: SpotifyTransport,
    private val apiBase: String = SpotifyAuthConfig.apiBase(),
) {
    private fun url(path: String, vararg query: Pair<String, Any?>): String {
        val q = query.filter { it.second != null }.joinToString("&") { (k, v) -> "$k=${enc(v.toString())}" }
        return "$apiBase/v1/$path" + if (q.isEmpty()) "" else "?$q"
    }

    private suspend fun <T> get(path: String, serializer: KSerializer<T>, vararg query: Pair<String, Any?>): T =
        JSON.decodeFromString(serializer, transport.call("GET", url(path, *query)).body)

    // ------------------------------------------------------------------------------- library reads

    suspend fun me(): SpotifyMe = get("me", SpotifyMe.serializer())

    suspend fun savedTracks(max: Int = 2_000) = pages(SpotifySavedTrack.serializer(), max) { o -> url("me/tracks", "limit" to PAGE, "offset" to o.nz()) }
    suspend fun savedAlbums(max: Int = 1_000) = pages(SpotifySavedAlbum.serializer(), max) { o -> url("me/albums", "limit" to PAGE, "offset" to o.nz()) }
    suspend fun playlists(max: Int = 1_000) = pages(SpotifyPlaylist.serializer(), max) { o -> url("me/playlists", "limit" to PAGE, "offset" to o.nz()) }

    suspend fun followedArtists(max: Int = 1_000): List<SpotifyArtist> {
        val out = ArrayList<SpotifyArtist>()
        var next: String? = url("me/following", "type" to "artist", "limit" to PAGE)
        while (next != null && out.size < max) {
            val page = JSON.decodeFromString(SpotifyFollowedArtists.serializer(), transport.call("GET", next).body).artists
            out += page.items
            next = page.next
        }
        return out.take(max)
    }

    suspend fun track(id: String): SpotifyTrack = get("tracks/$id", SpotifyTrack.serializer())

    suspend fun album(id: String): SpotifyAlbum = get("albums/$id", SpotifyAlbum.serializer())

    suspend fun albumTracks(id: String, first: SpotifyPage<SpotifyTrack>? = null) =
        pages(SpotifyTrack.serializer(), 1_000, first) { o -> url("albums/$id/tracks", "limit" to PAGE, "offset" to o.nz()) }

    suspend fun artist(id: String): SpotifyArtist = get("artists/$id", SpotifyArtist.serializer())

    /** The artist's own releases; Spotify caps this page at 10 in Development Mode (Android `getArtistAlbums`). */
    suspend fun artistAlbums(id: String, max: Int = 50) = pages(SpotifySimpleAlbum.serializer(), max, pageSize = 10) { o ->
        url("artists/$id/albums", "limit" to 10, "include_groups" to "album,single,compilation", "offset" to o.nz())
    }

    suspend fun playlist(id: String): SpotifyPlaylist = get("playlists/$id", SpotifyPlaylist.serializer(), "additional_types" to "track")

    suspend fun playlistItems(id: String, first: SpotifyPage<SpotifyPlaylistItem>? = null) =
        pages(SpotifyPlaylistItem.serializer(), 1_000, first) { o -> url("playlists/$id/items", "limit" to PAGE, "additional_types" to "track", "offset" to o.nz()) }

    /** Spotify caps this page at 10 of each type in Development Mode. */
    suspend fun search(query: String, limit: Int = 10, types: String = "track,album,artist,playlist", offset: Int? = null): SpotifySearch =
        get("search", SpotifySearch.serializer(), "q" to query, "type" to types, "limit" to limit, "offset" to offset)

    suspend fun recentlyPlayed(limit: Int = 50): List<SpotifyPlayHistory> =
        get("me/player/recently-played", SpotifyCursorPage.serializer(SpotifyPlayHistory.serializer()), "limit" to limit).items

    // ------------------------------------------------------------------------- Liked Songs (the heart)

    /** `GET /v1/me/library/contains?uris=` (Android `libraryContains`, 40 a call). */
    suspend fun libraryContains(uris: List<String>): List<Boolean> = uris.chunked(40).flatMap { batch ->
        val reply = transport.call("GET", url("me/library/contains", "uris" to batch.joinToString(",")))
        JSON.decodeFromString(ListSerializer(Boolean.serializer()), reply.body).also {
            check(it.size == batch.size) { "Spotify answered ${it.size} library states for ${batch.size} URIs" }
        }
    }

    /** Saves to / removes from Your Library (`PUT` / `DELETE /v1/me/library?uris=`; a track → Liked Songs). */
    suspend fun setSaved(uri: String, saved: Boolean) {
        transport.call(if (saved) "PUT" else "DELETE", url("me/library", "uris" to uri))
    }

    // ------------------------------------------------------------------------------- playlist writes

    /** `POST /v1/playlists/{id}/items` with `{"uris": [...]}` (Android `addTracksToPlaylist`, after the February 2026 rename). */
    suspend fun addToPlaylist(playlistId: String, uris: List<String>) {
        uris.chunked(100).forEach { batch ->
            val body = buildJsonObject { put("uris", buildJsonArray { batch.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }) }
            transport.call("POST", url("playlists/${enc(playlistId)}/items"), body.toString())
        }
    }

    /** `DELETE /v1/playlists/{id}/items` with `{"items": [{"uri"}]}` (Android `removeTracksFromPlaylist`, after the February 2026 rename). */
    suspend fun removeFromPlaylist(playlistId: String, uris: List<String>) {
        uris.chunked(100).forEach { batch ->
            val body = buildJsonObject {
                put("items", buildJsonArray { batch.forEach { u -> add(buildJsonObject { put("uri", u) }) } })
            }
            transport.call("DELETE", url("playlists/${enc(playlistId)}/items"), body.toString())
        }
    }

    /** `PUT /v1/playlists/{id}` `{"name"}` (Android `renamePlaylist`). */
    suspend fun renamePlaylist(playlistId: String, name: String) {
        val body = buildJsonObject { put("name", name) }
        transport.call("PUT", url("playlists/${enc(playlistId)}"), body.toString())
    }

    /**
     * `DELETE /v1/playlists/{id}/items` with `{"items": [{"uri", "positions": [n]}], "snapshot_id"}` (Android
     * `removeTracksFromPlaylist` with a row's position): only the copy at [position]. Returns the new snapshot id.
     */
    suspend fun removeAt(playlistId: String, uri: String, position: Int, snapshotId: String?): String? {
        val body = buildJsonObject {
            put("items", buildJsonArray { add(buildJsonObject { put("uri", uri); put("positions", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(position)) }) }) })
            snapshotId?.let { put("snapshot_id", it) }
        }
        return snapshotOf(transport.call("DELETE", url("playlists/${enc(playlistId)}/items"), body.toString()).body)
    }

    /** `POST /v1/playlists/{id}/items` `{"uris": [uri], "position"}`: one song back where it was (the Undo of [removeAt]). */
    suspend fun insertAt(playlistId: String, uri: String, position: Int): String? {
        val body = buildJsonObject {
            put("uris", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(uri)) })
            put("position", position)
        }
        return snapshotOf(transport.call("POST", url("playlists/${enc(playlistId)}/items"), body.toString()).body)
    }

    private fun snapshotOf(body: String): String? = runCatching {
        (JSON.parseToJsonElement(body) as? kotlinx.serialization.json.JsonObject)?.get("snapshot_id")
            ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
    }.getOrNull()

    /** `POST /v1/me/playlists` `{"name", "public": false}` (Android `createPlaylist`); the new playlist. */
    suspend fun createPlaylist(name: String): SpotifyPlaylist {
        val body = buildJsonObject {
            put("name", name)
            put("public", false)
        }
        return JSON.decodeFromString(SpotifyPlaylist.serializer(), transport.call("POST", url("me/playlists"), body.toString()).body)
    }

    // ------------------------------------------------------------------------------- Connect player

    /** `GET /me/player`; null on 204 (nothing active). */
    suspend fun playbackState(): SpotifyPlaybackState? {
        val reply = transport.call("GET", url("me/player", "additional_types" to "track"))
        return if (reply.status == 204 || reply.body.isBlank()) null else JSON.decodeFromString(SpotifyPlaybackState.serializer(), reply.body)
    }

    suspend fun devices(): List<SpotifyDevice> = get("me/player/devices", SpotifyDevices.serializer()).devices

    suspend fun queue(): SpotifyQueue = get("me/player/queue", SpotifyQueue.serializer())

    /** `PUT /me/player/play` with a context (+ offset uri or position) or a list of uris (Android `startPlaybackBody`). */
    suspend fun startPlayback(
        deviceId: String?,
        contextUri: String? = null,
        uris: List<String>? = null,
        offsetUri: String? = null,
        offsetPosition: Int? = null,
        positionMs: Long? = null,
    ) {
        require((contextUri == null) != (uris == null)) { "Pass exactly one of contextUri / uris" }
        val body = buildJsonObject {
            if (contextUri != null) put("context_uri", contextUri)
            if (uris != null) put("uris", buildJsonArray { uris.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
            when {
                offsetUri != null -> put("offset", buildJsonObject { put("uri", offsetUri) })
                offsetPosition != null -> put("offset", buildJsonObject { put("position", offsetPosition) })
            }
            if (positionMs != null && positionMs > 0) put("position_ms", positionMs)
        }
        transport.call("PUT", url("me/player/play", "device_id" to deviceId), body.toString())
    }

    suspend fun resume(deviceId: String?) = transport.call("PUT", url("me/player/play", "device_id" to deviceId))
    suspend fun pause(deviceId: String?) = transport.call("PUT", url("me/player/pause", "device_id" to deviceId))
    suspend fun next(deviceId: String?) = transport.call("POST", url("me/player/next", "device_id" to deviceId))
    suspend fun previous(deviceId: String?) = transport.call("POST", url("me/player/previous", "device_id" to deviceId))
    suspend fun seek(positionMs: Long, deviceId: String?) =
        transport.call("PUT", url("me/player/seek", "position_ms" to positionMs.coerceAtLeast(0), "device_id" to deviceId))
    suspend fun shuffle(on: Boolean, deviceId: String?) = transport.call("PUT", url("me/player/shuffle", "state" to on, "device_id" to deviceId))

    /** "off", "track" or "context". */
    suspend fun repeat(state: String, deviceId: String?) = transport.call("PUT", url("me/player/repeat", "state" to state, "device_id" to deviceId))
    suspend fun volume(percent: Int, deviceId: String?) =
        transport.call("PUT", url("me/player/volume", "volume_percent" to percent.coerceIn(0, 100), "device_id" to deviceId))

    /** `POST /me/player/queue?uri=`: Spotify appends to its own queue (after earlier queued songs, before the rest). */
    suspend fun addToQueue(uri: String, deviceId: String?) = transport.call("POST", url("me/player/queue", "uri" to uri, "device_id" to deviceId))

    /** `PUT /me/player` {device_ids, play}: moves playback to [deviceId]. */
    suspend fun transfer(deviceId: String, play: Boolean) {
        val body = buildJsonObject {
            put("device_ids", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(deviceId)) })
            put("play", play)
        }
        transport.call("PUT", url("me/player"), body.toString())
    }

    // ------------------------------------------------------------------------------------- paging

    private suspend fun <T> pages(
        item: KSerializer<T>,
        max: Int,
        first: SpotifyPage<T>? = null,
        pageSize: Int = PAGE,
        pageUrl: (offset: Int) -> String,
    ): List<T> {
        val pageSer = SpotifyPage.serializer(item)
        val head = first ?: JSON.decodeFromString(pageSer, transport.call("GET", pageUrl(0)).body)
        val total = (head.total ?: head.items.size).coerceAtMost(max)
        if (head.next == null || head.items.size >= total) return head.items.take(max)
        val offsets = (head.items.size until total step pageSize).toList()
        val permits = Semaphore(4)
        val rest = coroutineScope {
            offsets.map { o -> async { permits.withPermit { JSON.decodeFromString(pageSer, transport.call("GET", pageUrl(o)).body).items } } }.awaitAll()
        }
        return (head.items + rest.flatten()).take(max)
    }

    private fun Int.nz(): Int? = takeIf { it > 0 }

    private fun enc(v: String) = URLEncoder.encode(v, Charsets.UTF_8).replace("+", "%20")

    companion object {
        private const val PAGE = 50
    }
}
