package com.gpo.yoin.data.shareelsewhere

import com.gpo.yoin.data.lyrics.awaitResponse
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicIntegerArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** Searches one service for the subject; see [NetworkShareElsewhereSearcher]. */
interface ShareElsewhereSearcher {
    /** Whether Yoin can search [service] for a [kind] right now (a public catalogue, or the account in use). */
    fun canSearch(service: YoinMusicLinkService, kind: ShareKind): Boolean

    /** [service]'s results for [query], unranked. Throws [IOException] (or [ShareRateLimitedException]) on failure. */
    suspend fun search(service: YoinMusicLinkService, subject: ShareSubject, query: String): List<ShareCandidate>

    /** A link song.link paired with the subject, read as a candidate (its own cover and title); null if unreadable. */
    suspend fun describe(service: YoinMusicLinkService, kind: ShareKind, url: String): ShareCandidate?
}

/** A service asked us to slow down (HTTP 429). */
class ShareRateLimitedException : IOException("rate limited")

/**
 * [ShareElsewhereSearcher] over each service's public search (docs/share-elsewhere.md, "Which services resolve
 * how"); nothing here signs in or sends the listener's identity:
 *
 * - Apple Music: the catalog search API with Yoin's developer token only (no Music User Token), in [storefront];
 *   a song with an ISRC is also looked up by ISRC, so the same recording is found even under a localized title.
 * - Spotify: only through the Spotify account in use ([activeSource]); without one Spotify has no public search,
 *   and its link comes from song.link or the "Search on Spotify" row.
 * - QQ Music: `client_search_cp` on `c.y.qq.com` / `shc.y.qq.com`, else the `u.y.qq.com` gateway ([qqMusic]);
 *   NetEase Cloud Music: `music.163.com/api/cloudsearch/pc`; Deezer: `api.deezer.com/search` (+ `/album`,
 *   `/artist`), whose songs carry their ISRC.
 * - TIDAL, Amazon Music, Qobuz, LINE MUSIC: no public search; their links come from song.link where it lists
 *   them ([describe] reads the page through [lookup], PR #420's reader), otherwise a "Search on …" row.
 */
class NetworkShareElsewhereSearcher(
    transport: OkHttpClient,
    private val appleMusic: AppleMusicApiClient,
    private val lookup: MusicLinkLookup,
    private val activeSource: () -> MusicSource?,
    private val storefront: () -> String,
    private val deezerBase: String = "https://api.deezer.com/",
    qqWebBases: List<String> = QQ_WEB_BASES,
    qqGatewayBases: List<String> = QQ_GATEWAY_BASES,
) : ShareElsewhereSearcher {
    private val http = transport.newBuilder()
        .cookieJar(okhttp3.CookieJar.NO_COOKIES)
        .callTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    /** QQ Music's routes in the order first tried: web hosts, then gateway hosts. */
    private val qqRoutes: List<QqRoute> =
        qqWebBases.map { QqRoute(it.trimEnd('/'), gateway = false) } + qqGatewayBases.map { QqRoute(it.trimEnd('/'), gateway = true) }

    /** Per [ShareKind] (by ordinal), the index in [qqRoutes] that last answered. */
    private val qqPreferred = AtomicIntegerArray(ShareKind.entries.size)

    private class QqRoute(val base: String, val gateway: Boolean)

    override fun canSearch(service: YoinMusicLinkService, kind: ShareKind): Boolean = when (service) {
        YoinMusicLinkService.AppleMusic,
        YoinMusicLinkService.QQMusic,
        YoinMusicLinkService.NetEaseMusic,
        YoinMusicLinkService.Deezer -> true
        YoinMusicLinkService.Spotify -> activeSource()?.id == MediaId.PROVIDER_SPOTIFY
        else -> false
    }

    override suspend fun search(
        service: YoinMusicLinkService,
        subject: ShareSubject,
        query: String,
    ): List<ShareCandidate> = when (service) {
        YoinMusicLinkService.AppleMusic -> appleMusic(subject, query)
        YoinMusicLinkService.QQMusic -> qqMusic(subject.kind, query)
        YoinMusicLinkService.NetEaseMusic -> netEase(subject.kind, query)
        YoinMusicLinkService.Spotify -> spotify(subject.kind, query)
        YoinMusicLinkService.Deezer -> deezer(subject, query)
        else -> emptyList()
    }

    override suspend fun describe(service: YoinMusicLinkService, kind: ShareKind, url: String): ShareCandidate? {
        val link = YoinMusicLinkParser.parse(url)
        val metadata = link?.let { runCatching { lookup.metadata(it) }.getOrNull() }
        val title = metadata?.title ?: return null
        return ShareCandidate(
            service = service,
            kind = kind,
            title = title,
            artist = metadata.artist,
            url = link.canonicalUrl.takeIf { link.service == service } ?: url,
            album = metadata.album,
            durationSec = metadata.durationSec,
            isrc = metadata.isrc,
            artworkUrl = metadata.artworkUrl,
            viaAggregate = true,
        )
    }

    private suspend fun appleMusic(subject: ShareSubject, query: String): List<ShareCandidate> {
        val sf = storefront()
        return when (subject.kind) {
            ShareKind.Track -> coroutineScope {
                val byIsrc = subject.isrc?.takeIf { query == subject.defaultQuery }?.let { isrc ->
                    async { runCatching { appleMusic.catalogSongsByIsrc(sf, listOf(isrc)).values.flatten() }.getOrDefault(emptyList()) }
                }
                val found = appleMusic.searchSongs(sf, query)
                (byIsrc?.await().orEmpty() + found).mapNotNull { song ->
                    val id = song.catalogId ?: return@mapNotNull null
                    ShareCandidate(
                        service = YoinMusicLinkService.AppleMusic,
                        kind = ShareKind.Track,
                        title = song.title ?: return@mapNotNull null,
                        artist = song.artist,
                        url = "https://music.apple.com/$sf/song/$id",
                        album = song.album,
                        durationSec = song.durationMs?.div(1000),
                        isrc = song.isrc,
                        artworkUrl = song.artworkTemplate?.appleArtwork(),
                        explicit = song.contentRating == com.gpo.yoin.data.model.ContentRating.Explicit,
                    )
                }
            }
            ShareKind.Album, ShareKind.Artist -> {
                val type = if (subject.kind == ShareKind.Album) "albums" else "artists"
                val page = appleMusic.resourcePage(
                    listOf("v1", "catalog", sf, "search"),
                    personal = false,
                    query = mapOf("term" to query, "types" to type, "limit" to "10"),
                )
                parseAppleCatalog(page, type, subject.kind)
            }
        }
    }

    /**
     * QQ Music over its web hosts, then its `musicu.fcg` gateway: `c.y.qq.com` answered every search with HTTP 500 on
     * 2026-12-07 (YOI-64) and `shc.y.qq.com` / the gateway each fail now and then, so every route is tried in turn, starting
     * with the one that last answered for this kind. A route that answers (even with nothing found) ends the search;
     * only when every route fails does the search fail, as a [ShareRateLimitedException] if any route asked us to wait.
     */
    private suspend fun qqMusic(kind: ShareKind, query: String): List<ShareCandidate> {
        val start = qqPreferred[kind.ordinal]
        var failure: IOException? = null
        for (offset in qqRoutes.indices) {
            val index = (start + offset) % qqRoutes.size
            val route = qqRoutes[index]
            val found = try {
                if (route.gateway) qqGateway(route.base, kind, query) else qqWeb(route.base, kind, query)
            } catch (e: IOException) {
                if (failure !is ShareRateLimitedException) failure = e
                continue
            }
            qqPreferred[kind.ordinal] = index
            return found
        }
        throw failure ?: IOException("QQ Music has no route")
    }

    private suspend fun qqWeb(base: String, kind: ShareKind, query: String): List<ShareCandidate> {
        val type = when (kind) {
            ShareKind.Track -> "0"
            ShareKind.Album -> "8"
            ShareKind.Artist -> "9"
        }
        val url = "$base$QQ_WEB_SEARCH_PATH".toHttpUrl().newBuilder()
            .addQueryParameter("w", query)
            .addQueryParameter("p", "1")
            .addQueryParameter("n", RESULTS.toString())
            .addQueryParameter("format", "json")
            .addQueryParameter("t", type)
            .addQueryParameter("new_json", "1")
            .addQueryParameter("cr", "1")
            .build()
        val root = fetchJson(url.toString(), QQ_REFERER)
        if (!root.qqCodeIsZero() || (root["data"] as? JsonObject)?.get(kind.qqListKey()) !is JsonObject) {
            throw IOException("QQ Music web search answered no list")
        }
        return parseQq(root, kind)
    }

    private suspend fun qqGateway(base: String, kind: ShareKind, query: String): List<ShareCandidate> {
        val body = buildJsonObject {
            putJsonObject("comm") {
                put("ct", "19")
                put("cv", "1859")
                put("uin", "0")
            }
            putJsonObject("req_1") {
                put("module", "music.search.SearchCgiService")
                put("method", "DoSearchForQQMusicDesktop")
                putJsonObject("param") {
                    put("query", query)
                    put("search_type", kind.qqGatewaySearchType())
                    put("num_per_page", RESULTS)
                    put("page_num", 1)
                }
            }
        }
        return parseQqGateway(fetchJson("$base$QQ_GATEWAY_PATH", QQ_REFERER, postBody = body), kind)
            ?: throw IOException("QQ Music gateway answered no list")
    }

    private suspend fun netEase(kind: ShareKind, query: String): List<ShareCandidate> {
        val type = when (kind) {
            ShareKind.Track -> "1"
            ShareKind.Album -> "10"
            ShareKind.Artist -> "100"
        }
        val url = "https://music.163.com/api/cloudsearch/pc".toHttpUrl().newBuilder()
            .addQueryParameter("s", query)
            .addQueryParameter("type", type)
            .addQueryParameter("limit", RESULTS.toString())
            .build()
        return parseNetEase(fetchJson(url.toString(), "https://music.163.com/"), kind)
    }

    /**
     * Deezer's public search (no key; about 50 requests per 5 s, which one panel never nears). A song searched for
     * its own title and artist asks with Deezer's fields first (`artist:"…" track:"…"`, the original by the artist
     * rather than every cover), then in plain words if that finds nothing.
     */
    private suspend fun deezer(subject: ShareSubject, query: String): List<ShareCandidate> {
        fun url(path: String, q: String) = (deezerBase + path).toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("limit", RESULTS.toString())
            .build()
            .toString()
        return when (subject.kind) {
            ShareKind.Track -> {
                val structured = deezerFieldQuery(subject).takeIf { query == subject.defaultQuery }
                val first = structured?.let { parseDeezer(fetchJson(url("search", it), DEEZER_REFERER), ShareKind.Track) }.orEmpty()
                first.ifEmpty { parseDeezer(fetchJson(url("search", query), DEEZER_REFERER), ShareKind.Track) }
            }
            ShareKind.Album -> parseDeezer(fetchJson(url("search/album", query), DEEZER_REFERER), ShareKind.Album)
            ShareKind.Artist -> parseDeezer(fetchJson(url("search/artist", query), DEEZER_REFERER), ShareKind.Artist)
        }
    }

    private suspend fun spotify(kind: ShareKind, query: String): List<ShareCandidate> {
        val source = activeSource()?.takeIf { it.id == MediaId.PROVIDER_SPOTIFY } ?: return emptyList()
        val results = source.library().search(query)
        fun cover(ref: com.gpo.yoin.data.model.CoverRef?) = ref?.let { source.resolveCoverUrl(it, ART_PX) }
        return when (kind) {
            ShareKind.Track -> results.tracks.take(RESULTS).map { it.toSpotifyCandidate(cover(it.coverArt)) }
            ShareKind.Album -> results.albums.take(RESULTS).map { it.toSpotifyCandidate(cover(it.coverArt)) }
            ShareKind.Artist -> results.artists.take(RESULTS).map { it.toSpotifyCandidate(cover(it.coverArt)) }
        }
    }

    /** GET [url], or POST [postBody] to it; a 2xx JSON object or an [IOException]. */
    private suspend fun fetchJson(url: String, referer: String, postBody: JsonObject? = null): JsonObject {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Referer", referer)
            .header("Accept", "application/json")
            .apply { if (postBody == null) get() else post(postBody.toString().toRequestBody(JSON_MEDIA_TYPE)) }
            .build()
        return http.awaitResponse(request).use { response ->
            if (response.code == 429) throw ShareRateLimitedException()
            if (!response.isSuccessful) throw IOException("search answered ${response.code}")
            val body = readBounded(response)
            runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
                ?: throw IOException("search answered no JSON")
        }
    }

    private suspend fun readBounded(response: Response): String = withContext(Dispatchers.IO) {
        val source = response.body.source()
        source.request(BODY_BYTES)
        val count = minOf(source.buffer.size, BODY_BYTES)
        source.buffer.clone().readByteArray(count).decodeToString()
    }

    companion object {
        const val TIMEOUT_MS = 8_000L
        private const val RESULTS = 8
        private val QQ_WEB_BASES = listOf("https://c.y.qq.com", "https://shc.y.qq.com")
        private val QQ_GATEWAY_BASES = listOf("https://u.y.qq.com", "https://u6.y.qq.com")
        private const val QQ_WEB_SEARCH_PATH = "/soso/fcgi-bin/client_search_cp"
        private const val QQ_GATEWAY_PATH = "/cgi-bin/musicu.fcg"
        private const val QQ_REFERER = "https://y.qq.com/"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val DEEZER_REFERER = "https://www.deezer.com/"

        /** `artist:"<lead artist>" track:"<bare title>"`, Deezer's field search; null without an artist. */
        internal fun deezerFieldQuery(subject: ShareSubject): String? {
            val artist = subject.artist?.let { com.gpo.yoin.data.transfer.TrackMatcher.splitArtists(it).firstOrNull() } ?: return null
            val title = com.gpo.yoin.data.transfer.TrackMatcher.stripDecorations(subject.title).ifBlank { subject.title }
            fun clean(value: String) = value.replace("\"", " ").trim()
            return "artist:\"${clean(artist)}\" track:\"${clean(title)}\""
        }

        /**
         * Deezer's `search`, `search/album` or `search/artist` answer: `data[]` with each item's own `link` (the clean
         * page a friend opens). A song carries its ISRC and length. An `error` object: code 4 is Deezer's quota
         * ([ShareRateLimitedException]), anything else a failed search.
         */
        internal fun parseDeezer(root: JsonObject, kind: ShareKind): List<ShareCandidate> {
            (root["error"] as? JsonObject)?.let { error ->
                if ((error["code"] as? JsonPrimitive)?.intOrNull == 4) throw ShareRateLimitedException()
                throw IOException("Deezer: " + ((error["message"] as? JsonPrimitive)?.contentOrNull ?: "error"))
            }
            return root.array("data").mapNotNull { item ->
                val link = item.str("link") ?: return@mapNotNull null
                when (kind) {
                    ShareKind.Track -> {
                        val album = item["album"] as? JsonObject
                        ShareCandidate(
                            service = YoinMusicLinkService.Deezer,
                            kind = kind,
                            title = item.str("title") ?: return@mapNotNull null,
                            artist = (item["artist"] as? JsonObject)?.str("name"),
                            url = link,
                            album = album?.str("title"),
                            durationSec = item.int("duration")?.takeIf { it > 0 },
                            isrc = item.str("isrc")?.uppercase(),
                            artworkUrl = album?.str("cover_medium"),
                            explicit = (item["explicit_lyrics"] as? JsonPrimitive)?.contentOrNull == "true",
                        )
                    }
                    ShareKind.Album -> ShareCandidate(
                        service = YoinMusicLinkService.Deezer,
                        kind = kind,
                        title = item.str("title") ?: return@mapNotNull null,
                        artist = (item["artist"] as? JsonObject)?.str("name"),
                        url = link,
                        artworkUrl = item.str("cover_medium"),
                        trackCount = item.int("nb_tracks"),
                    )
                    ShareKind.Artist -> ShareCandidate(
                        service = YoinMusicLinkService.Deezer,
                        kind = kind,
                        title = item.str("name") ?: return@mapNotNull null,
                        artist = null,
                        url = link,
                        artworkUrl = item.str("picture_medium"),
                    )
                }
            }
        }
        private const val ART_PX = 300
        private const val BODY_BYTES = 1024L * 1024L
        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
        private val json = Json { ignoreUnknownKeys = true }

        private fun String.appleArtwork(): String =
            replace("{w}", ART_PX.toString()).replace("{h}", ART_PX.toString()).replace("{f}", "jpg")

        private fun String.https(): String = if (startsWith("http://")) "https://" + removePrefix("http://") else this

        private fun Track.toSpotifyCandidate(art: String?) = ShareCandidate(
            service = YoinMusicLinkService.Spotify,
            kind = ShareKind.Track,
            title = title.orEmpty(),
            artist = artist,
            url = "https://open.spotify.com/track/${id.rawId}",
            album = album,
            durationSec = durationSec,
            isrc = extras[Track.EXTRA_ISRC],
            artworkUrl = art,
            explicit = isExplicit,
        )

        private fun Album.toSpotifyCandidate(art: String?) = ShareCandidate(
            service = YoinMusicLinkService.Spotify,
            kind = ShareKind.Album,
            title = name,
            artist = artist,
            url = "https://open.spotify.com/album/${id.rawId}",
            artworkUrl = art,
            year = year,
            trackCount = songCount,
        )

        private fun Artist.toSpotifyCandidate(art: String?) = ShareCandidate(
            service = YoinMusicLinkService.Spotify,
            kind = ShareKind.Artist,
            title = name,
            artist = null,
            url = "https://open.spotify.com/artist/${id.rawId}",
            artworkUrl = art,
        )

        /** Apple Music `search` results of [type] ("albums" / "artists"). */
        internal fun parseAppleCatalog(page: JsonObject, type: String, kind: ShareKind): List<ShareCandidate> {
            val data = ((page["results"] as? JsonObject)?.get(type) as? JsonObject)?.get("data") as? JsonArray
            return data.orEmpty().mapNotNull { item ->
                val attributes = (item as? JsonObject)?.get("attributes") as? JsonObject ?: return@mapNotNull null
                val name = attributes.str("name") ?: return@mapNotNull null
                val url = attributes.str("url") ?: return@mapNotNull null
                ShareCandidate(
                    service = YoinMusicLinkService.AppleMusic,
                    kind = kind,
                    title = name,
                    artist = attributes.str("artistName"),
                    url = url,
                    artworkUrl = (attributes["artwork"] as? JsonObject)?.str("url")?.appleArtwork(),
                    year = attributes.str("releaseDate")?.take(4)?.toIntOrNull(),
                    trackCount = attributes.int("trackCount"),
                )
            }
        }

        /**
         * QQ Music `client_search_cp`: `data.song.list`, `data.album.list` or `data.singer.list`. Songs come in the
         * new_json keys (`mid`, `title`, `album{mid,title}`) or the old ones (`songmid`, `songname`, `albummid`);
         * albums and singers in the old keys (`albumMID`, `singerMID`, … even with new_json=1) or the new ones.
         */
        internal fun parseQq(root: JsonObject, kind: ShareKind): List<ShareCandidate> {
            val data = root["data"] as? JsonObject ?: return emptyList()
            return parseQqLists(data, kind)
        }

        /**
         * The `musicu.fcg` gateway's `DoSearchForQQMusicDesktop` answer: `req_1.data.body` holds the same lists as
         * [parseQq]. Null when the gateway refused (any `code` other than 0; it answers 2001 now and then) or sent no list.
         */
        internal fun parseQqGateway(root: JsonObject, kind: ShareKind): List<ShareCandidate>? {
            val reply = root["req_1"] as? JsonObject ?: return null
            if (!root.qqCodeIsZero() || (reply["code"] as? JsonPrimitive)?.intOrNull != 0) return null
            val body = (reply["data"] as? JsonObject)?.get("body") as? JsonObject ?: return null
            if (body[kind.qqListKey()] !is JsonObject) return null
            return parseQqLists(body, kind)
        }

        private fun parseQqLists(data: JsonObject, kind: ShareKind): List<ShareCandidate> = when (kind) {
            ShareKind.Track -> data.list("song").mapNotNull { song ->
                val mid = song.str("mid") ?: song.str("songmid") ?: return@mapNotNull null
                val album = song["album"] as? JsonObject
                val albumMid = album?.str("mid") ?: song.str("albummid")
                ShareCandidate(
                    service = YoinMusicLinkService.QQMusic,
                    kind = kind,
                    title = song.str("title") ?: song.str("name") ?: song.str("songname") ?: return@mapNotNull null,
                    artist = (song["singer"] as? JsonArray).names(),
                    url = "https://y.qq.com/n/ryqq/songDetail/$mid",
                    album = album?.str("title") ?: album?.str("name") ?: song.str("albumname"),
                    durationSec = song.int("interval")?.takeIf { it > 0 },
                    artworkUrl = albumMid?.let { "https://y.gtimg.cn/music/photo_new/T002R300x300M000$it.jpg" },
                )
            }
            ShareKind.Album -> data.list("album").mapNotNull { album ->
                val mid = album.str("albumMID") ?: album.str("mid") ?: return@mapNotNull null
                ShareCandidate(
                    service = YoinMusicLinkService.QQMusic,
                    kind = kind,
                    title = album.str("albumName") ?: album.str("title") ?: album.str("name") ?: return@mapNotNull null,
                    artist = album.str("singerName") ?: (album["singer_list"] as? JsonArray ?: album["singer"] as? JsonArray).names(),
                    url = "https://y.qq.com/n/ryqq/albumDetail/$mid",
                    artworkUrl = "https://y.gtimg.cn/music/photo_new/T002R300x300M000$mid.jpg",
                    year = (album.str("publicTime") ?: album.str("time_public"))?.take(4)?.toIntOrNull(),
                    trackCount = album.int("song_count"),
                )
            }
            ShareKind.Artist -> data.list("singer").mapNotNull { singer ->
                val mid = singer.str("singerMID") ?: singer.str("mid") ?: return@mapNotNull null
                ShareCandidate(
                    service = YoinMusicLinkService.QQMusic,
                    kind = kind,
                    title = singer.str("singerName") ?: singer.str("name") ?: singer.str("title") ?: return@mapNotNull null,
                    artist = null,
                    url = "https://y.qq.com/n/ryqq/singer/$mid",
                    artworkUrl = "https://y.gtimg.cn/music/photo_new/T001R300x300M000$mid.jpg",
                )
            }
        }

        /** A QQ answer's top-level `code` is 0, or absent. */
        private fun JsonObject.qqCodeIsZero(): Boolean = get("code").let { it == null || (it as? JsonPrimitive)?.intOrNull == 0 }

        private fun ShareKind.qqListKey(): String = when (this) {
            ShareKind.Track -> "song"
            ShareKind.Album -> "album"
            ShareKind.Artist -> "singer"
        }

        /** The gateway's `search_type`: 0 songs, 1 singers, 2 albums. */
        private fun ShareKind.qqGatewaySearchType(): Int = when (this) {
            ShareKind.Track -> 0
            ShareKind.Artist -> 1
            ShareKind.Album -> 2
        }

        /** NetEase `cloudsearch/pc`: `result.songs` (`ar`, `al`, `dt` ms), `result.albums` or `result.artists`. */
        internal fun parseNetEase(root: JsonObject, kind: ShareKind): List<ShareCandidate> {
            val result = root["result"] as? JsonObject ?: return emptyList()
            fun art(url: String?) = url?.https()?.let { "$it?param=300y300" }
            return when (kind) {
                ShareKind.Track -> result.array("songs").mapNotNull { song ->
                    val id = song.long("id") ?: return@mapNotNull null
                    val album = song["al"] as? JsonObject
                    ShareCandidate(
                        service = YoinMusicLinkService.NetEaseMusic,
                        kind = kind,
                        title = song.str("name") ?: return@mapNotNull null,
                        artist = (song["ar"] as? JsonArray).names(),
                        url = "https://music.163.com/song?id=$id",
                        album = album?.str("name"),
                        durationSec = song.long("dt")?.div(1000)?.toInt()?.takeIf { it > 0 },
                        artworkUrl = art(album?.str("picUrl")),
                    )
                }
                ShareKind.Album -> result.array("albums").mapNotNull { album ->
                    val id = album.long("id") ?: return@mapNotNull null
                    ShareCandidate(
                        service = YoinMusicLinkService.NetEaseMusic,
                        kind = kind,
                        title = album.str("name") ?: return@mapNotNull null,
                        artist = (album["artist"] as? JsonObject)?.str("name"),
                        url = "https://music.163.com/album?id=$id",
                        artworkUrl = art(album.str("picUrl")),
                        trackCount = album.int("size"),
                    )
                }
                ShareKind.Artist -> result.array("artists").mapNotNull { artist ->
                    val id = artist.long("id") ?: return@mapNotNull null
                    ShareCandidate(
                        service = YoinMusicLinkService.NetEaseMusic,
                        kind = kind,
                        title = artist.str("name") ?: return@mapNotNull null,
                        artist = null,
                        url = "https://music.163.com/artist?id=$id",
                        artworkUrl = art(artist.str("picUrl")),
                    )
                }
            }
        }

        private fun JsonObject.list(key: String): List<JsonObject> =
            ((get(key) as? JsonObject)?.get("list") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

        private fun JsonObject.array(key: String): List<JsonObject> =
            (get(key) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

        private fun JsonArray?.names(): String? =
            orEmpty().mapNotNull { (it as? JsonObject)?.str("name") }.joinToString(", ").takeIf(String::isNotBlank)

        private fun JsonObject.str(key: String): String? =
            (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)

        private fun JsonObject.int(key: String): Int? = (get(key) as? JsonPrimitive)?.intOrNull

        private fun JsonObject.long(key: String): Long? = (get(key) as? JsonPrimitive)?.longOrNull
    }
}
