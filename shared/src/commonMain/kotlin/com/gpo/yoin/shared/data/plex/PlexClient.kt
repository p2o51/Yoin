package com.gpo.yoin.shared.data.plex

import com.gpo.yoin.shared.data.StreamQuality
import com.gpo.yoin.shared.data.StreamQualityPolicy
import com.gpo.yoin.shared.data.lyrics.LrcParser
import com.gpo.yoin.shared.data.model.ArtistIndex
import com.gpo.yoin.shared.data.model.Lyrics
import io.ktor.client.engine.HttpClientEngine
import io.ktor.http.HttpMethod
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlin.coroutines.cancellation.CancellationException

/**
 * One Plex Media Server, at the address [PlexConnector] found. Make a new one when the address changes.
 *
 * - Ids are raw ids ([PlexItemId.rawId]): they name the server, and one from another server throws
 *   [PlexErrorKind.WRONG_SERVER] rather than open the wrong song.
 * - Every suspend call throws [PlexException] or [CancellationException] and nothing else. A missing item throws
 *   [PlexErrorKind.NOT_FOUND]. On [PlexException.isAuthFailure], read [PlexAccountClient.servers] again: the server's
 *   token may have changed.
 * - Safe to call from any thread, any number of calls at once.
 */
class PlexClient internal constructor(
    val server: PlexServer,
    val connection: PlexConnection,
    private val identity: PlexIdentity,
    engine: HttpClientEngine?,
) {
    constructor(server: PlexServer, connection: PlexConnection, identity: PlexIdentity) :
        this(server, connection, identity, null)

    private val http = PlexHttp(identity, engine)
    private val baseUrl = connection.uri.trimEnd('/')

    // ---------------------------------------------------------------- library

    /** The server's music libraries. */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun libraries(): List<PlexLibrary> = get("/library/sections/all").items()
        .filter { it.type == "artist" }
        .mapNotNull { section -> section.key?.let { PlexLibrary(it, section.title.orEmpty()) } }

    /** Artists by name, a page at a time. */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun artists(libraryId: String, start: Int, size: Int): PlexPage<PlexArtist> =
        page(sectionPath(libraryId), listOf("type" to ARTIST, "sort" to "titleSort"), start, size)
            .map { it.toArtist(server.id) }

    /** Every artist, in letter groups. */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun artistIndex(libraryId: String): List<ArtistIndex> =
        all(sectionPath(libraryId), listOf("type" to ARTIST, "sort" to "titleSort"))
            .mapNotNull { it.toArtist(server.id) }.toIndex()

    /**
     * Albums in [order]. The played orders hold only albums that were played, and the rated one only rated albums:
     * the server puts the others after them, so the list ends there.
     */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun albums(libraryId: String, order: PlexAlbumOrder, start: Int, size: Int): PlexPage<PlexAlbum> =
        page(sectionPath(libraryId), listOf("type" to ALBUM, "sort" to order.sort), start, size)
            .endingWhere(
                when (order) {
                    PlexAlbumOrder.RECENT -> { album -> album.lastViewedAt == null }
                    PlexAlbumOrder.FREQUENT -> { album -> (album.viewCount ?: 0) <= 0 }
                    PlexAlbumOrder.HIGHEST -> { album -> album.userRating == null }
                    else -> null
                },
            )
            .map { it.toAlbum(server.id) }

    /** Songs in [order]; the played and rated orders end as those of [albums] do. */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun tracks(libraryId: String, order: PlexTrackOrder, start: Int, size: Int): PlexPage<PlexTrack> =
        page(sectionPath(libraryId), listOf("type" to TRACK, "sort" to order.sort), start, size)
            .endingWhere(
                when (order) {
                    PlexTrackOrder.RECENT -> { track -> track.lastViewedAt == null }
                    PlexTrackOrder.FREQUENT -> { track -> (track.viewCount ?: 0) <= 0 }
                    PlexTrackOrder.HIGHEST -> { track -> track.userRating == null }
                    else -> null
                },
            )
            .map { it.toTrack(server.id) }

    /** An album with its songs. */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun album(id: String): PlexAlbum? = coroutineScope {
        val path = metadataPath(id)
        val songs = async { all("$path/children", emptyList()) }
        val album = get(path).items().firstOrNull()
        album?.toAlbum(server.id, songs.await().filter { it.isTrack() }.mapNotNull { it.toTrack(server.id) })
    }

    /** An artist with every album, singles and EPs included. */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun artist(id: String): PlexArtist? {
        val key = ratingKey(id)
        val artist = get(metadataPath(id)).items().firstOrNull() ?: return null
        // Checked here too: a server that didn't know the filter would answer with the whole library.
        fun List<MetadataDto>.own() = filter { it.parentRatingKey == null || it.parentRatingKey == key }
        val byArtist = artist.librarySectionID?.let { libraryId ->
            try {
                all(sectionPath(libraryId), listOf("type" to ALBUM, "artist.id" to key)).own()
            } catch (e: PlexException) {
                if (e.kind != PlexErrorKind.HTTP && e.kind != PlexErrorKind.NOT_FOUND) throw e
                null
            }
        }
        // Some servers can't filter at all. The children always come, but may lack the singles and EPs.
        val own = byArtist.orEmpty().ifEmpty { all("${metadataPath(id)}/children", emptyList()).own() }
        return artist.toArtist(server.id, own.mapNotNull { it.toAlbum(server.id) })
    }

    @Throws(PlexException::class, CancellationException::class)
    suspend fun track(id: String): PlexTrack? = get(metadataPath(id)).items().firstOrNull()?.toTrack(server.id)

    /**
     * The song Plex knows as [guid] ([PlexItemId.guid]), for one whose id is gone because its file was deleted and
     * added again. Null when the library hasn't it, or the guid isn't one that lasts.
     */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun trackByGuid(guid: String, libraryId: String): PlexTrack? {
        if (!PlexItemId.isLasting(guid)) return null
        val params = listOf("type" to TRACK, "guid" to guid)
        return page(sectionPath(libraryId), params, start = 0, size = 5).items
            .firstOrNull { it.guid == guid }?.toTrack(server.id)
    }

    /** The first [limit] of each kind in [libraryId]. Plex also finds related ones: an artist's albums, say. */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun search(query: String, libraryId: String, limit: Int): PlexSearchResult {
        val hubs = if (query.isBlank()) {
            emptyList()
        } else {
            get("/hubs/search", listOf("query" to query.trim(), "sectionId" to libraryId, "limit" to "$limit")).hubs
        }
        // `sectionId` only puts the library's hits first; those of the others come too.
        fun hits(type: String): List<MetadataDto> = hubs.filter { it.type == type }.flatMap { it.metadata + it.directory }
        fun MetadataDto.isOurs() = librarySectionID == null || librarySectionID == libraryId
        fun found(type: String): List<MetadataDto> = hits(type).filter { it.isOurs() }.distinctBy { it.ratingKey }
        // Once another library's have begun, ours are all here.
        fun more(type: String): Boolean =
            hubs.any { it.type == type && it.more == true } && hits(type).all { it.isOurs() }
        return PlexSearchResult(
            artists = found("artist").mapNotNull { it.toArtist(server.id) },
            albums = found("album").mapNotNull { it.toAlbum(server.id) },
            tracks = found("track").mapNotNull { it.toTrack(server.id) },
            moreArtists = more("artist"),
            moreAlbums = more("album"),
            moreTracks = more("track"),
        )
    }

    // --------------------------------------------------------------- playlists

    /** The user's audio playlists, smart ones included. They belong to the server, not to one library. */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun playlists(): List<PlexPlaylist> =
        all("/playlists", listOf("type" to PLAYLIST, "playlistType" to AUDIO))
            .filter { it.playlistType == null || it.playlistType == AUDIO }
            .mapNotNull { it.toPlaylist(server.id) }

    /** A playlist with every song, in its order. */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun playlist(id: String): PlexPlaylist? = coroutineScope {
        val path = "/playlists/" + ratingKey(id).encodeURLPathPart()
        val songs = async { all("$path/items", emptyList()) }
        val playlist = get(path).items().firstOrNull()
        playlist?.toPlaylist(server.id, songs.await().filter { it.isTrack() }.mapNotNull { it.toTrack(server.id) })
    }

    // ----------------------------------------------------------------- playing

    /**
     * Asks the server how it will send [trackId] and returns the address to play. [quality] is the choice after
     * [StreamQualityPolicy.resolve]; [sourceKbps] the file's own rate (`song.bitRate`), which that policy uses to leave
     * a small file alone. A file the server won't send as it is (the relay's bandwidth, say) comes as an mp3 instead.
     *
     * [sessionId] is a new random string for each playback. [offsetMs]: where to start a converted song; the file
     * itself seeks by byte.
     */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun stream(
        trackId: String,
        quality: StreamQuality,
        sourceKbps: Int?,
        network: PlexNetwork,
        sessionId: String,
        offsetMs: Long,
    ): PlexStream {
        val key = ratingKey(trackId)
        val cap = StreamQualityPolicy.plan(quality, sourceKbps).maxBitRateKbps
        if (cap == null) {
            val decision = try {
                decide(directPlayParams(key, network, sessionId))
            } catch (e: PlexException) {
                // A file just added, which the server hasn't looked into yet: it can still be sent as it is.
                if (e.kind != PlexErrorKind.HTTP) throw e
                track(trackId)?.partKey?.let { return fileStream(it, sessionId) }
                throw e
            }
            val part = decision.items().firstOrNull()?.media?.firstOrNull()?.parts?.firstOrNull()
            val direct = part?.decision?.let { it == "directplay" } ?: decision.directPlayDecisionCode.isYes()
            val file = if (direct) part?.key ?: track(trackId)?.partKey else null
            if (file != null) return fileStream(file, sessionId)
        }
        val kbps = cap ?: PlexTranscode.FALLBACK_KBPS
        val startMs = offsetMs.coerceAtLeast(0)
        val params = transcodeParams(key, kbps, network, sessionId, startMs)
        val decision = decide(params)
        if (!decision.generalDecisionCode.isYes()) {
            val reason = decision.generalDecisionText ?: "code ${decision.generalDecisionCode}"
            throw PlexException(PlexErrorKind.PLAYBACK_REFUSED, "The Plex server won't play this: $reason")
        }
        val start = "$TRANSCODE/start.${StreamQualityPolicy.TRANSCODE_FORMAT}?" + plexQuery(params)
        val duration = decision.items().firstOrNull()?.duration?.takeIf { it > 0 }
        return PlexStream(address(start, sessionId), true, kbps, sessionId, startMs, duration)
    }

    private fun fileStream(partKey: String, sessionId: String) =
        PlexStream(address(partKey, sessionId), false, bitRateKbps = null, sessionId, startsAtMs = 0)

    private suspend fun decide(params: List<Pair<String, String>>): ContainerDto = get("$TRANSCODE/decision", params)

    /** 1xxx: playback can go ahead. 2xxx, 3xxx and 4xxx are reasons why not. */
    private fun Int?.isYes(): Boolean = this in 1000..1999

    // hasMDE: the player decodes the file itself, so Plex's client profiles have no say.
    private fun directPlayParams(key: String, network: PlexNetwork, sessionId: String) =
        playParams(key, network, sessionId) + listOf("directPlay" to "1", "hasMDE" to "1")

    private fun transcodeParams(key: String, kbps: Int, network: PlexNetwork, sessionId: String, startMs: Long) =
        playParams(key, network, sessionId) + buildList {
            add("directPlay" to "0")
            add("musicBitrate" to kbps.toString())
            if (startMs > 0) add("offset" to seconds(startMs))
        }

    // The decision holds for the address that follows it, so both get the same parameters.
    private fun playParams(key: String, network: PlexNetwork, sessionId: String) = listOf(
        "path" to "/library/metadata/$key",
        "mediaIndex" to "0",
        "partIndex" to "0",
        "protocol" to "http",
        "directStream" to "0",
        "directStreamAudio" to "0",
        "location" to network.wire,
        "transcodeSessionId" to sessionId,
        PlexIdentity.CLIENT_IDENTIFIER to identity.clientIdentifier,
        SESSION_IDENTIFIER to sessionId,
        "X-Plex-Client-Profile-Name" to "Generic",
        "X-Plex-Client-Profile-Extra" to PlexTranscode.PROFILE_EXTRA,
    )

    private fun seconds(ms: Long): String = "${ms / 1000}.${(ms % 1000).toString().padStart(3, '0')}"

    /**
     * Tells the server what the player is doing: on every change, and every 10 seconds while playing (20 on mobile
     * data). Returns why to stop when the server's owner ended the playback, else null.
     */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun timeline(
        trackId: String,
        state: PlexPlayState,
        positionMs: Long,
        durationMs: Long,
        sessionId: String,
    ): PlexTermination? {
        val key = ratingKey(trackId)
        val params = listOf(
            "ratingKey" to key,
            "key" to "/library/metadata/$key",
            "state" to state.wire,
            "time" to positionMs.coerceAtLeast(0).toString(),
            "duration" to durationMs.coerceAtLeast(0).toString(),
        )
        val headers = mapOf(SESSION_IDENTIFIER to sessionId)
        val reply = send(HttpMethod.Post, "/:/timeline?" + plexQuery(params), headers)
        if (reply.text.isBlank()) return null
        val answer = reply.container()
        return answer.terminationCode?.let { PlexTermination(it, answer.terminationText) }
    }

    /** Marks [trackId] played, now. The server keeps no history entry for it, and takes no time. */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun scrobble(trackId: String) {
        val params = listOf("identifier" to LIBRARY_PROVIDER, "key" to ratingKey(trackId))
        send(HttpMethod.Put, "/:/scrobble?" + plexQuery(params))
    }

    /** Rates a song, album or artist with Yoin's 0–10 score; null takes the rating away ([PlexRating]). */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun rate(id: String, score: Float?) {
        val params = listOf(
            "identifier" to LIBRARY_PROVIDER,
            "key" to ratingKey(id),
            "rating" to PlexRating.fromScore(score).toString(),
        )
        send(HttpMethod.Put, "/:/rate?" + plexQuery(params))
    }

    // ------------------------------------------------------------------ lyrics

    /**
     * The words beside the file on the server (`.lrc`, `.txt`), timed ones first. Not those Plex gets from LyricFind,
     * which are licensed to its own apps. Null when there are none.
     */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun lyrics(trackId: String): Lyrics? {
        val streams = get(metadataPath(trackId)).items().firstOrNull()?.media.orEmpty()
            .flatMap { it.parts }.flatMap { it.streams }
            .filter { it.streamType == StreamDto.LYRICS && it.key != null }
            .filterNot { it.provider.orEmpty().contains("lyricfind", ignoreCase = true) }
        val best = streams.firstOrNull { it.timed == true || (it.format ?: it.codec) == "lrc" }
            ?: streams.firstOrNull() ?: return null
        val reply = send(HttpMethod.Get, best.key.orEmpty(), accept = "text/plain, */*")
        val text = reply.text.removePrefix("\uFEFF").trim()
        // An answer in Plex's own format would otherwise show up as the song's words.
        if (text.startsWith("<?xml") || text.startsWith("<MediaContainer") || text.startsWith("{\"MediaContainer\"")) {
            throw reply.notPlex()
        }
        return LrcParser.parse(text).takeIf { it.lines.isNotEmpty() }
    }

    // ----------------------------------------------------------------- artwork

    /**
     * The address of the picture at [coverArtId] (as the models carry it), no smaller than [sizePx] on its short side;
     * null for the original. Null when there is no picture, or the server's address may not carry a token. No network.
     */
    fun artwork(coverArtId: String?, sizePx: Int?): PlexMediaAddress? {
        val path = coverArtId?.takeIf { it.isNotBlank() } ?: return null
        if (!PlexAddressRules.mayCarryToken(baseUrl)) return null
        val elsewhere = PlexAddressRules.pathAndQuery(path) != null
        if (!elsewhere && !path.startsWith('/')) return null
        if (sizePx == null) {
            // A picture on another host is fetched without the token.
            return if (elsewhere) PlexMediaAddress(path, emptyMap()) else PlexMediaAddress(baseUrl + path, tokenHeader)
        }
        val params = listOf(
            "url" to path,
            "width" to sizePx.toString(),
            "height" to sizePx.toString(),
            "minSize" to "1",
            "upscale" to "0",
        )
        return PlexMediaAddress("$baseUrl/photo/:/transcode?" + plexQuery(params), tokenHeader)
    }

    /** [PlexSecrets.cacheKey] for an address of this server. */
    fun cacheKey(address: PlexMediaAddress): String? = PlexSecrets.cacheKey(address.url, server.id)

    /** Releases the HTTP engine. Calls after this fail. */
    fun close() = http.close()

    // ---------------------------------------------------------------- plumbing

    private val tokenHeader = mapOf(PlexSecrets.TOKEN to server.accessToken.value)

    /** Anything but a path from the root (`@other.host/a`) would send the token to another host. */
    private fun onServer(path: String): String {
        if (!path.startsWith('/')) throw PlexException(PlexErrorKind.PARSE, "Not a path on the Plex server")
        return baseUrl + path
    }

    private fun address(path: String, sessionId: String) = PlexMediaAddress(
        onServer(path),
        identity.headers + (SESSION_IDENTIFIER to sessionId) + tokenHeader,
    )

    private fun ratingKey(rawId: String): String =
        PlexItemId.parse(rawId)?.takeIf { it.serverId == server.id }?.ratingKey
            ?: throw PlexException(PlexErrorKind.WRONG_SERVER, "Not an id of this Plex server")

    private fun metadataPath(rawId: String) = "/library/metadata/" + ratingKey(rawId).encodeURLPathPart()

    private fun sectionPath(libraryId: String) = "/library/sections/${libraryId.encodeURLPathPart()}/all"

    private fun MetadataDto.isTrack() = type == null || type == "track"

    private suspend fun send(
        method: HttpMethod,
        pathAndQuery: String,
        headers: Map<String, String> = emptyMap(),
        accept: String = "application/json",
    ): PlexReply = http.send(method, onServer(pathAndQuery), server.accessToken, headers, accept)

    private suspend fun get(path: String, params: List<Pair<String, String>> = emptyList()): ContainerDto =
        send(HttpMethod.Get, withQuery(path, params)).container()

    private fun withQuery(path: String, params: List<Pair<String, String>>): String =
        if (params.isEmpty()) path else path + "?" + plexQuery(params)

    private suspend fun page(
        path: String,
        params: List<Pair<String, String>>,
        start: Int,
        size: Int,
    ): PlexPage<MetadataDto> {
        val headers = mapOf("X-Plex-Container-Start" to "$start", "X-Plex-Container-Size" to "$size")
        val reply = send(HttpMethod.Get, withQuery(path, params), headers)
        val container = reply.container()
        val items = container.items()
        val end = start + items.size
        val offset = container.offset ?: reply.offset
        val total = container.totalSize ?: reply.totalSize
        val hasMore = when {
            items.isEmpty() -> false
            // It answered with some other part of the list: going on would repeat it for ever.
            offset != null && offset != start -> false
            total != null -> end < total
            // Without a total, a full page may have another after it; a longer one is the whole list, unpaged.
            else -> items.size == size
        }
        return PlexPage(items, if (hasMore) end else null, total)
    }

    private suspend fun all(path: String, params: List<Pair<String, String>>): List<MetadataDto> {
        val items = mutableListOf<MetadataDto>()
        var last = emptyList<String?>()
        var next: Int? = 0
        while (next != null) {
            val page = page(path, params, next, PAGE)
            // A server that doesn't know paging sends the same one for ever.
            val keys = page.items.map { it.ratingKey }
            if (keys == last) break
            last = keys
            items += page.items
            next = page.nextStart
        }
        return items
    }

    private fun <R : Any> PlexPage<MetadataDto>.map(transform: (MetadataDto) -> R?): PlexPage<R> =
        PlexPage(items.mapNotNull(transform), nextStart, total)

    /** The list up to the first item [isPast] says yes to; its total is then unknown. */
    private fun PlexPage<MetadataDto>.endingWhere(isPast: ((MetadataDto) -> Boolean)?): PlexPage<MetadataDto> {
        if (isPast == null) return this
        val kept = items.takeWhile { !isPast(it) }
        return PlexPage(kept, nextStart.takeIf { kept.size == items.size }, total = null)
    }

    private companion object {
        const val ARTIST = "8"
        const val ALBUM = "9"
        const val TRACK = "10"
        const val PLAYLIST = "15"
        const val AUDIO = "audio"
        const val TRANSCODE = "/music/:/transcode/universal"
        const val SESSION_IDENTIFIER = "X-Plex-Session-Identifier"
        const val LIBRARY_PROVIDER = "com.plexapp.plugins.library"
        const val PAGE = 500
    }
}
