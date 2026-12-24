package com.gpo.yoin.data.openin

import com.gpo.yoin.data.lyrics.awaitResponse
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * One song of a playlist read from a link: what matching it in an account needs. NetEase and QQ Music give no more
 * than its names and length; a Spotify or Apple Music playlist ([com.gpo.yoin.data.inbox.LinkedPlaylistReader]) also
 * its [isrc] and, read through an account, its [id] there ([idProfile]: the only account that id is sure in; null
 * where it is the same in all of them) with its [coverKey].
 */
data class SharedPlaylistTrack(
    val title: String,
    val artists: List<String>,
    val album: String? = null,
    val durationSec: Int? = null,
    val isrc: String? = null,
    val id: MediaId? = null,
    val idProfile: String? = null,
    val coverKey: String? = null,
) {
    val artist: String get() = artists.joinToString(", ")
}

/**
 * A playlist read from its link (YOI-63): a NetEase Cloud Music or QQ Music playlist, a NetEase radio program
 * ([episode], 电台节目 / "声音", whose songs are its track list), or a Spotify or Apple Music playlist. [owner] is
 * the playlist's creator, or the program's radio. [tracks] is at most [SharedPlaylistReader.MAX_TRACKS] long from
 * NetEase and QQ Music; [totalTracks] is how many the service says it holds.
 */
data class SharedPlaylist(
    val service: YoinMusicLinkService,
    val title: String,
    val owner: String?,
    val artworkUrl: String?,
    val description: String?,
    val totalTracks: Int,
    val tracks: List<SharedPlaylistTrack>,
    val episode: Boolean = false,
) {
    /** The card's lines: its title, its owner as the artist line, its cover. */
    fun toMetadata(): MusicLinkMetadata = MusicLinkMetadata(
        kind = YoinMusicLinkKind.Playlist,
        title = title,
        artist = owner,
        artworkUrl = artworkUrl,
    )
}

/**
 * Reads NetEase Cloud Music and QQ Music playlists (and NetEase radio programs) whole, without any login
 * (docs/open-in-yoin.md, YOI-63). No cookie, token or identifier is sent: a generic browser user agent and the
 * service's own Referer.
 *
 * - NetEase playlist: `/api/v6/playlist/detail` (name, cover, creator, every track id; only the first few tracks
 *   in full without a login), the rest through `/api/v3/song/detail` in batches; the older `/api/playlist/detail`
 *   (every track in full, up to its own cap) when either fails.
 * - NetEase program: `/api/dj/program/detail` (`program.songs`; `program.mainSong` is the episode's own audio).
 * - QQ Music playlist: the `musicu.fcg` gateway's `music.srfDissInfo.aiDissInfo.uniform_get_Dissinfo` on
 *   `u.y.qq.com` / `u6.y.qq.com`, then `fcg_ucc_getcdinfo_byids_cp.fcg` on `c.y.qq.com` / `c6.y.qq.com` /
 *   `shc.y.qq.com` (the hosts answer and fail independently, YOI-64), starting with the route that last answered.
 *
 * Every read is bounded ([TIMEOUT_MS] in all); a failure is null.
 */
class SharedPlaylistReader(
    transport: OkHttpClient,
    private val netEaseBase: String = NETEASE_BASE,
    qqGatewayBases: List<String> = QQ_GATEWAY_BASES,
    qqWebBases: List<String> = QQ_WEB_BASES,
) {
    private val http = transport.newBuilder()
        .cookieJar(okhttp3.CookieJar.NO_COOKIES)
        .callTimeout(CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    private class QqRoute(val base: String, val gateway: Boolean)

    private val qqRoutes: List<QqRoute> =
        qqGatewayBases.map { QqRoute(it.trimEnd('/'), gateway = true) } + qqWebBases.map { QqRoute(it.trimEnd('/'), gateway = false) }

    @Volatile
    private var qqPreferred = 0

    /** Whether [link] is one [read] reads. */
    fun reads(link: YoinMusicLink): Boolean = readsSongs(link)

    /**
     * The playlist [link] names, its songs too when [withTracks] (the Inbox keeps them; the clipboard card needs
     * only the title). Null when it isn't one [reads] takes, or can't be read now.
     */
    suspend fun read(link: YoinMusicLink, withTracks: Boolean = true): SharedPlaylist? {
        if (!reads(link)) return null
        return try {
            withTimeoutOrNull(TIMEOUT_MS) {
                when {
                    link.isNetEaseProgram -> netEaseProgram(link.id.removePrefix(YoinMusicLink.NETEASE_PROGRAM_PREFIX))
                    link.service == YoinMusicLinkService.NetEaseMusic -> netEasePlaylist(link.id, withTracks)
                    else -> qqPlaylist(link.id, withTracks)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    // ── NetEase ─────────────────────────────────────────────────────────────────────────────────────

    private suspend fun netEaseProgram(id: String): SharedPlaylist? {
        if (!id.all(Char::isDigit)) return null
        val root = getJson("$netEaseBase/api/dj/program/detail?id=$id", NETEASE_REFERER) ?: return null
        return parseNetEaseProgram(root)
    }

    private suspend fun netEasePlaylist(id: String, withTracks: Boolean): SharedPlaylist? {
        if (!id.all(Char::isDigit)) return null
        val v6Root = orNullOnIo { getJson("$netEaseBase/api/v6/playlist/detail?id=$id", NETEASE_REFERER) }
        val v6 = v6Root?.let(::parseNetEasePlaylist)
        if (v6Root != null && v6 != null) {
            val (playlist, trackIds) = v6
            if (!withTracks) return playlist
            val wanted = trackIds.take(MAX_TRACKS)
            if (playlist.tracks.size >= wanted.size) return playlist
            // Without a login v6 carries only the first few songs in full: the rest by id, in batches.
            val carried = carriedNetEaseTracks(v6Root)
            val fetched = orNullOnIo { netEaseSongs(wanted.filterNot(carried::containsKey)) }
            if (fetched != null) {
                // A song the service no longer has is left out, as the app greys it out.
                return playlist.copy(tracks = wanted.mapNotNull { carried[it] ?: fetched[it] })
            }
        }
        // The older endpoint: every track in full (where v6 failed, or its songs couldn't be read).
        val legacy = orNullOnIo { getJson("$netEaseBase/api/playlist/detail?id=$id", NETEASE_REFERER) }
            ?.let(::parseNetEaseLegacyPlaylist)
        return legacy ?: v6?.first
    }

    private suspend fun <T> orNullOnIo(block: suspend () -> T?): T? = try {
        block()
    } catch (_: IOException) {
        null
    }

    /** [ids]' songs by id; null when a batch can't be read. */
    private suspend fun netEaseSongs(ids: List<Long>): Map<Long, SharedPlaylistTrack>? {
        val byId = HashMap<Long, SharedPlaylistTrack>(ids.size)
        for (batch in ids.chunked(NETEASE_SONG_BATCH)) {
            val c = buildJsonArray { batch.forEach { add(buildJsonObject { put("id", it) }) } }.toString()
            val request = Request.Builder()
                .url("$netEaseBase/api/v3/song/detail")
                .browserHeaders(NETEASE_REFERER)
                .post(FormBody.Builder().add("c", c).build())
                .build()
            val root = fetch(request) ?: return null
            if (root.int("code") != 200) return null
            val songs = root["songs"] as? JsonArray ?: return null
            songs.forEach { element ->
                val song = element as? JsonObject ?: return@forEach
                val songId = (song["id"] as? JsonPrimitive)?.longOrNull ?: return@forEach
                netEaseTrack(song)?.let { byId[songId] = it }
            }
        }
        return byId
    }

    // ── QQ Music ────────────────────────────────────────────────────────────────────────────────────

    private suspend fun qqPlaylist(id: String, withTracks: Boolean): SharedPlaylist? {
        if (!id.all(Char::isDigit)) return null
        val count = if (withTracks) MAX_TRACKS else 1
        val start = qqPreferred
        for (offset in qqRoutes.indices) {
            val index = (start + offset) % qqRoutes.size
            val route = qqRoutes[index]
            val read = try {
                if (route.gateway) qqGateway(route.base, id, count) else qqWeb(route.base, id, count)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                null
            } ?: continue
            qqPreferred = index
            return if (withTracks) read else read.copy(tracks = emptyList())
        }
        return null
    }

    private suspend fun qqGateway(base: String, id: String, count: Int): SharedPlaylist? {
        val disstid = id.toLongOrNull() ?: return null
        val body = buildJsonObject {
            putJsonObject("comm") {
                put("ct", 24)
                put("cv", 0)
            }
            putJsonObject("req") {
                put("module", "music.srfDissInfo.aiDissInfo")
                put("method", "uniform_get_Dissinfo")
                putJsonObject("param") {
                    put("disstid", disstid)
                    put("song_begin", 0)
                    put("song_num", count)
                    put("onlysonglist", 0)
                    put("userinfo", 1)
                    put("tag", 0)
                }
            }
        }
        val request = Request.Builder()
            .url("$base/cgi-bin/musicu.fcg")
            .browserHeaders(QQ_REFERER)
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        return fetch(request)?.let(::parseQqGatewayPlaylist)
    }

    private suspend fun qqWeb(base: String, id: String, count: Int): SharedPlaylist? {
        val url = "$base/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg".toHttpUrl().newBuilder()
            .addQueryParameter("type", "1")
            .addQueryParameter("json", "1")
            .addQueryParameter("utf8", "1")
            .addQueryParameter("onlysong", "0")
            .addQueryParameter("new_format", "1")
            .addQueryParameter("song_begin", "0")
            .addQueryParameter("song_num", count.toString())
            .addQueryParameter("disstid", id)
            .addQueryParameter("format", "json")
            .build()
        return getJson(url.toString(), QQ_REFERER)?.let(::parseQqWebPlaylist)
    }

    // ── HTTP ────────────────────────────────────────────────────────────────────────────────────────

    private suspend fun getJson(url: String, referer: String): JsonObject? =
        fetch(Request.Builder().url(url).browserHeaders(referer).get().build())

    /** The JSON object [request] answers; null for an answer that isn't one; an [IOException] for no answer. */
    private suspend fun fetch(request: Request): JsonObject? = http.awaitResponse(request).use { response ->
        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
        val text = withContext(Dispatchers.IO) {
            val source = response.body.source()
            source.request(BODY_BYTES)
            source.buffer.clone().readByteArray(minOf(source.buffer.size, BODY_BYTES)).decodeToString()
        }
        runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
    }

    private fun Request.Builder.browserHeaders(referer: String): Request.Builder = this
        .header("User-Agent", BROWSER_USER_AGENT)
        .header("Referer", referer)
        .header("Accept", "application/json")

    companion object {
        /** Whether [link] is one [read] reads: a NetEase / QQ Music playlist or a NetEase radio program. */
        fun readsSongs(link: YoinMusicLink): Boolean = link.kind == YoinMusicLinkKind.Playlist &&
            (link.service == YoinMusicLinkService.NetEaseMusic || link.service == YoinMusicLinkService.QQMusic)

        /** The most songs kept of one playlist: enough for nearly any shared one, bounded for the device. */
        const val MAX_TRACKS = 1000
        const val TIMEOUT_MS = 20_000L
        private const val CALL_TIMEOUT_MS = 8_000L
        private const val NETEASE_SONG_BATCH = 400
        private const val BODY_BYTES = 8L * 1024L * 1024L
        private const val DESCRIPTION_CHARS = 600

        const val NETEASE_BASE = "https://music.163.com"
        val QQ_GATEWAY_BASES = listOf("https://u.y.qq.com", "https://u6.y.qq.com")
        val QQ_WEB_BASES = listOf("https://c.y.qq.com", "https://c6.y.qq.com", "https://shc.y.qq.com")
        private const val NETEASE_REFERER = "https://music.163.com/"
        private const val QQ_REFERER = "https://y.qq.com/"
        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val json = Json { ignoreUnknownKeys = true }

        /**
         * `/api/v6/playlist/detail`'s answer: the playlist with the tracks it carries in full, and every track's id
         * in order (`trackIds`). Null when it names no playlist.
         */
        internal fun parseNetEasePlaylist(root: JsonObject): Pair<SharedPlaylist, List<Long>>? {
            if (root.int("code") != 200) return null
            val playlist = root["playlist"] as? JsonObject ?: return null
            val title = playlist.text("name") ?: return null
            val tracks = (playlist["tracks"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonObject)?.let(::netEaseTrack) }
            val ids = (playlist["trackIds"] as? JsonArray).orEmpty()
                .mapNotNull { ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.longOrNull }
            return SharedPlaylist(
                service = YoinMusicLinkService.NetEaseMusic,
                title = title,
                owner = (playlist["creator"] as? JsonObject)?.text("nickname"),
                artworkUrl = playlist.text("coverImgUrl")?.toHttps(),
                description = playlist.text("description")?.take(DESCRIPTION_CHARS),
                totalTracks = playlist.int("trackCount") ?: maxOf(ids.size, tracks.size),
                tracks = tracks.take(MAX_TRACKS),
            ) to ids
        }

        /** The songs v6 carries in full, by id. */
        internal fun carriedNetEaseTracks(root: JsonObject): Map<Long, SharedPlaylistTrack> =
            ((root["playlist"] as? JsonObject)?.get("tracks") as? JsonArray).orEmpty().mapNotNull { element ->
                val song = element as? JsonObject ?: return@mapNotNull null
                val songId = (song["id"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
                netEaseTrack(song)?.let { songId to it }
            }.toMap()

        /** `/api/playlist/detail`'s answer (`result`, the songs in full in the older shape). */
        internal fun parseNetEaseLegacyPlaylist(root: JsonObject): SharedPlaylist? {
            if (root.int("code") != 200) return null
            val playlist = (root["result"] ?: root["playlist"]) as? JsonObject ?: return null
            val title = playlist.text("name") ?: return null
            val tracks = (playlist["tracks"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonObject)?.let(::netEaseTrack) }
            return SharedPlaylist(
                service = YoinMusicLinkService.NetEaseMusic,
                title = title,
                owner = (playlist["creator"] as? JsonObject)?.text("nickname"),
                artworkUrl = playlist.text("coverImgUrl")?.toHttps(),
                description = playlist.text("description")?.take(DESCRIPTION_CHARS),
                totalTracks = playlist.int("trackCount") ?: tracks.size,
                tracks = tracks.take(MAX_TRACKS),
            )
        }

        /**
         * `/api/dj/program/detail`'s answer: the program's songs as its track list, its radio as the owner.
         * `mainSong` (the episode's own audio) is not one of them.
         */
        internal fun parseNetEaseProgram(root: JsonObject): SharedPlaylist? {
            if (root.int("code") != 200) return null
            val program = root["program"] as? JsonObject ?: return null
            val title = program.text("name") ?: return null
            val tracks = (program["songs"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonObject)?.let(::netEaseTrack) }
            return SharedPlaylist(
                service = YoinMusicLinkService.NetEaseMusic,
                title = title,
                owner = (program["radio"] as? JsonObject)?.text("name")
                    ?: (program["dj"] as? JsonObject)?.text("nickname"),
                artworkUrl = program.text("coverUrl")?.toHttps(),
                description = program.text("description")?.take(DESCRIPTION_CHARS),
                totalTracks = tracks.size,
                tracks = tracks.take(MAX_TRACKS),
                episode = true,
            )
        }

        /** A NetEase song in either shape: v3 (`ar`, `al`, `dt`) or the older one (`artists`, `album`, `duration`). */
        internal fun netEaseTrack(song: JsonObject): SharedPlaylistTrack? {
            val title = song.text("name") ?: return null
            val artists = ((song["ar"] ?: song["artists"]) as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonObject)?.text("name") }
            val album = ((song["al"] ?: song["album"]) as? JsonObject)?.text("name")
            val durationMs = (song["dt"] ?: song["duration"])?.let { (it as? JsonPrimitive)?.longOrNull }
            return SharedPlaylistTrack(
                title = title,
                artists = artists,
                album = album,
                durationSec = durationMs?.div(1000)?.toInt()?.takeIf { it > 0 },
            )
        }

        /** The `musicu.fcg` gateway's `req.data`: `dirinfo` and `songlist`. Null when it names no playlist. */
        internal fun parseQqGatewayPlaylist(root: JsonObject): SharedPlaylist? {
            if (root.int("code") != 0) return null
            val req = root["req"] as? JsonObject ?: return null
            if (req.int("code") != 0) return null
            val data = req["data"] as? JsonObject ?: return null
            val info = data["dirinfo"] as? JsonObject ?: return null
            val title = info.text("title")?.let(::decodeHtml) ?: return null
            val tracks = (data["songlist"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonObject)?.let(::qqTrack) }
            return SharedPlaylist(
                service = YoinMusicLinkService.QQMusic,
                title = title,
                owner = (info["creator"] as? JsonObject)?.text("nick")?.let(::decodeHtml),
                artworkUrl = info.text("picurl")?.toHttps(),
                description = info.text("desc")?.let(::decodeHtml)?.take(DESCRIPTION_CHARS),
                totalTracks = data.int("total_song_num") ?: info.int("songnum") ?: tracks.size,
                tracks = tracks.take(MAX_TRACKS),
            )
        }

        /** `fcg_ucc_getcdinfo_byids_cp.fcg`'s `cdlist[0]` (its text HTML-escaped). Null when it names no playlist. */
        internal fun parseQqWebPlaylist(root: JsonObject): SharedPlaylist? {
            if (root.int("code") != 0) return null
            val cd = (root["cdlist"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
            val title = cd.text("dissname")?.let(::decodeHtml) ?: return null
            val tracks = (cd["songlist"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonObject)?.let(::qqTrack) }
            return SharedPlaylist(
                service = YoinMusicLinkService.QQMusic,
                title = title,
                owner = (cd.text("nickname") ?: cd.text("nick"))?.let(::decodeHtml),
                artworkUrl = cd.text("logo")?.toHttps(),
                description = cd.text("desc")?.let(::decodeHtml)?.take(DESCRIPTION_CHARS),
                totalTracks = cd.int("total_song_num") ?: cd.int("songnum") ?: tracks.size,
                tracks = tracks.take(MAX_TRACKS),
            )
        }

        /** A QQ Music song in the new shape (`name`, `singer`, `album`, `interval`) or the old (`songname`, `albumname`). */
        internal fun qqTrack(song: JsonObject): SharedPlaylistTrack? {
            val title = (song.text("name") ?: song.text("songname") ?: song.text("title"))?.let(::decodeHtml) ?: return null
            val artists = (song["singer"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonObject)?.text("name")?.let(::decodeHtml) }
            val album = ((song["album"] as? JsonObject)?.text("name") ?: song.text("albumname"))?.let(::decodeHtml)
            return SharedPlaylistTrack(
                title = title,
                artists = artists,
                album = album,
                durationSec = song.int("interval")?.takeIf { it > 0 },
            )
        }

        /** QQ Music's HTML escapes (`&#127808;`, `&amp;`, `<br>`) as plain text. */
        internal fun decodeHtml(text: String): String {
            if ('&' !in text && '<' !in text) return text.trim()
            val withBreaks = text.replace(BREAK, "\n")
            return ENTITY.replace(withBreaks) { match ->
                val body = match.groupValues[1]
                when {
                    body.startsWith("#x", ignoreCase = true) -> body.drop(2).toIntOrNull(16)?.let(::codePoint)
                    body.startsWith("#") -> body.drop(1).toIntOrNull()?.let(::codePoint)
                    else -> NAMED_ENTITIES[body]
                } ?: match.value
            }.trim()
        }

        private fun codePoint(value: Int): String? =
            if (Character.isValidCodePoint(value)) String(Character.toChars(value)) else null

        private val BREAK = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
        private val ENTITY = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]{2,6});")
        private val NAMED_ENTITIES = mapOf(
            "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        )

        private fun JsonObject.text(key: String): String? =
            (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)?.trim()

        private fun JsonObject.int(key: String): Int? = (get(key) as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }

        private fun String.toHttps(): String = if (startsWith("http://")) "https://${removePrefix("http://")}" else this
    }
}
