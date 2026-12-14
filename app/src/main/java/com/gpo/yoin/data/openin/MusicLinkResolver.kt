package com.gpo.yoin.data.openin

import com.gpo.yoin.data.lyrics.awaitResponse
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.shared.openin.YoinSpotifyPageParser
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
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Follows short links and reads what a link names; see [MusicLinkResolver]. */
interface MusicLinkLookup {
    /** [link] with a short link followed to the item it names; null when it leads nowhere Yoin reads. */
    suspend fun resolve(link: YoinMusicLink): YoinMusicLink?

    /** What [link] names, or null when it can't be read now (offline, a timeout, a page without its tags). */
    suspend fun metadata(link: YoinMusicLink): MusicLinkMetadata?

    /**
     * A NetEase Cloud Music or QQ Music playlist (or NetEase radio program) [link] names, read whole with its songs
     * (YOI-63: the Inbox keeps them); null for any other link, or when it can't be read now.
     */
    suspend fun playlist(link: YoinMusicLink): SharedPlaylist? = null
}

/**
 * Reads music links without the user's login (docs/open-in-yoin.md):
 *
 * - Apple Music: the public catalog API with Yoin's developer token ([appleMusicCatalog]); no Music User
 *   Token is ever sent, so no account is involved.
 * - Spotify: the account's own Web API when a Spotify account is in use ([activeSpotify]); otherwise the
 *   public open.spotify.com page, whose `<meta>` tags [YoinSpotifyPageParser] reads. The request carries no
 *   cookie, token or identifier: a generic browser user agent and `Accept-Language: en`, so the page reads
 *   in the shape the parser knows.
 * - spotify.link short links: followed (redirects, then the landing page's first open.spotify.com link).
 *
 * Every read is short ([TIMEOUT_MS]) and failures come back as null: the card then shows its plain line.
 */
class MusicLinkResolver(
    transport: OkHttpClient,
    private val appleMusicCatalog: AppleMusicApiClient,
    private val activeSpotify: () -> MusicSource?,
    private val playlists: SharedPlaylistReader = SharedPlaylistReader(transport),
) : MusicLinkLookup {
    // Its own client: no other provider's interceptors, auth or cookies ride along.
    private val http = transport.newBuilder()
        .cookieJar(okhttp3.CookieJar.NO_COOKIES)
        .followRedirects(true)
        .followSslRedirects(true)
        .callTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()
    private val redirectClient = http.newBuilder().followRedirects(false).followSslRedirects(false).build()

    override suspend fun resolve(link: YoinMusicLink): YoinMusicLink? {
        if (!link.needsRedirectResolution) return link
        return guarded { followShortLink(link) }
    }

    override suspend fun playlist(link: YoinMusicLink): SharedPlaylist? =
        if (playlists.reads(link)) playlists.read(link, withTracks = true) else null

    override suspend fun metadata(link: YoinMusicLink): MusicLinkMetadata? {
        if (link.needsRedirectResolution) return null
        // NetEase / QQ Music playlists and NetEase programs: their own APIs, the title alone (YOI-63).
        if (playlists.reads(link)) {
            playlists.read(link, withTracks = false)?.toMetadata()?.let { return it }
            if (link.isNetEaseProgram) return null
        }
        return guarded {
            when (link.service) {
                YoinMusicLinkService.AppleMusic -> appleMusic(link)
                YoinMusicLinkService.Spotify -> spotifyApi(link) ?: publicHtmlPage(link, useCrawlerUa = false)
                YoinMusicLinkService.Tidal -> publicHtmlPage(link, useCrawlerUa = false)
                YoinMusicLinkService.Qobuz,
                YoinMusicLinkService.AmazonMusic,
                YoinMusicLinkService.LineMusic -> publicHtmlPage(link, useCrawlerUa = true)
                YoinMusicLinkService.QQMusic -> qqMusic(link)
                YoinMusicLinkService.NetEaseMusic -> neteaseMusic(link)
                YoinMusicLinkService.Deezer -> deezer(link) ?: publicHtmlPage(link, useCrawlerUa = true)
            }
        }?.takeUnless { it.isEmpty }
    }

    /**
     * Each redirect followed by hand, restricted to HTTPS and the service's known redirect hosts so a short
     * link can never bounce to HTTP or LAN/arbitrary hosts. A landing page instead of a redirect is scanned
     * for any supported non-short music link.
     */
    private suspend fun followShortLink(link: YoinMusicLink): YoinMusicLink? {
        var url = link.url.toHttpUrlOrNull() ?: return null
        if (!isAllowedShortLinkUrl(link.service, url)) return null
        repeat(MAX_REDIRECTS) {
            val request = Request.Builder().url(url).browserHeaders().get().build()
            redirectClient.awaitResponse(request).use { response ->
                if (response.isRedirect) {
                    val next = response.header("Location")?.let(url::resolve) ?: return null
                    if (!next.isHttps) return null
                    YoinMusicLinkParser.parse(next.toString())
                        ?.takeUnless { it.needsRedirectResolution }
                        ?.let { return it }
                    if (!isAllowedShortLinkUrl(link.service, next)) return null
                    url = next
                    return@repeat
                }
                if (!response.isSuccessful) return null
                val body = readBoundedUtf8(response, SHORT_LINK_BODY_BYTES)
                return URL_IN_BODY.findAll(body)
                    .mapNotNull { YoinMusicLinkParser.parse(it.value) }
                    .firstOrNull { !it.needsRedirectResolution }
            }
        }
        return null
    }

    private suspend fun appleMusic(link: YoinMusicLink): MusicLinkMetadata? {
        val type = when (link.kind) {
            YoinMusicLinkKind.Track -> "songs"
            YoinMusicLinkKind.Album -> "albums"
            YoinMusicLinkKind.Artist -> "artists"
            YoinMusicLinkKind.Playlist -> "playlists"
            YoinMusicLinkKind.ShortLink -> return null
        }
        val storefronts = listOfNotNull(link.storefront, YoinMusicLink.DEFAULT_STOREFRONT).distinct()
        for (storefront in storefronts) {
            val page = try {
                appleMusicCatalog.resourcePage(listOf("v1", "catalog", storefront, type, link.id), personal = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                // Another storefront may carry it (a link from a storefront this one lacks).
                continue
            }
            val resource = (page["data"] as? JsonArray)?.firstOrNull() as? JsonObject ?: continue
            return MusicLinkMetadata.fromAppleMusicResource(link.kind, resource)
        }
        return null
    }

    /** The Spotify account in use reads it through its API; a playlist (whole track list) stays with the page. */
    private suspend fun spotifyApi(link: YoinMusicLink): MusicLinkMetadata? {
        val source = activeSpotify()?.takeIf { it.id == MediaId.PROVIDER_SPOTIFY } ?: return null
        val id = MediaId(MediaId.PROVIDER_SPOTIFY, link.id)
        val library = source.library()
        return guarded {
            when (link.kind) {
                YoinMusicLinkKind.Track -> library.getTrack(id)?.let { track ->
                    MusicLinkMetadata(
                        kind = link.kind,
                        title = track.title,
                        artist = track.artist,
                        album = track.album,
                        isrc = track.extras[com.gpo.yoin.data.model.Track.EXTRA_ISRC],
                        durationSec = track.durationSec,
                        artworkUrl = track.coverArt?.let { source.resolveCoverUrl(it, ARTWORK_PX) },
                    )
                }
                YoinMusicLinkKind.Album -> library.getAlbum(id)?.let { album ->
                    MusicLinkMetadata(
                        kind = link.kind,
                        title = album.name,
                        artist = album.artist,
                        artworkUrl = album.coverArt?.let { source.resolveCoverUrl(it, ARTWORK_PX) },
                    )
                }
                YoinMusicLinkKind.Artist -> library.getArtist(id)?.let { artist ->
                    MusicLinkMetadata(
                        kind = link.kind,
                        title = artist.name,
                        artist = null,
                        artworkUrl = artist.coverArt?.let { source.resolveCoverUrl(it, ARTWORK_PX) },
                    )
                }
                YoinMusicLinkKind.Playlist, YoinMusicLinkKind.ShortLink -> null
            }
        }
    }

    private suspend fun publicHtmlPage(
        link: YoinMusicLink,
        useCrawlerUa: Boolean,
        overrideUrl: String? = null,
    ): MusicLinkMetadata? {
        val target = overrideUrl ?: link.canonicalUrl
        val builder = Request.Builder().url(target)
        val request = (if (useCrawlerUa) builder.crawlerHeaders() else builder.browserHeaders()).get().build()
        return http.awaitResponse(request).use { response ->
            if (!response.isSuccessful) return null
            val html = readBoundedUtf8(response, SPOTIFY_PAGE_BYTES)
            MusicLinkMetadata.fromSpotifyPage(
                link.kind,
                YoinSpotifyPageParser.parseServicePage(link.service, link.kind, html),
            )
        }
    }

    private suspend fun fetchJsonObject(url: String, referer: String): JsonObject? {
        val request = Request.Builder()
            .url(url)
            .browserHeaders()
            .header("Referer", referer)
            .header("Accept", "application/json")
            .get()
            .build()
        return http.awaitResponse(request).use { response ->
            if (!response.isSuccessful) return null
            val body = readBoundedUtf8(response, JSON_BODY_BYTES)
            runCatching { jsonParser.parseToJsonElement(body).jsonObject }.getOrNull()
        }
    }

    private suspend fun readBoundedUtf8(response: Response, maxBytes: Long): String = withContext(Dispatchers.IO) {
        val source = response.body.source()
        source.request(maxBytes)
        val count = minOf(source.buffer.size, maxBytes)
        source.buffer.clone().readByteArray(count).decodeToString()
    }

    private fun isAllowedShortLinkUrl(service: YoinMusicLinkService, url: okhttp3.HttpUrl): Boolean {
        if (!url.isHttps) return false
        val host = url.host.lowercase().removePrefix("www.")
        val allowed = SHORT_LINK_ALLOWED_HOSTS[service] ?: return false
        return host in allowed
    }

    private suspend fun qqMusic(link: YoinMusicLink): MusicLinkMetadata? {
        return when (link.kind) {
            YoinMusicLinkKind.Track -> {
                val param = if (link.id.startsWith("songid:")) "songid=${link.id.removePrefix("songid:")}" else "songmid=${link.id}"
                val obj = fetchJsonObject(
                    "https://c.y.qq.com/v8/fcg-bin/fcg_play_single_song.fcg?$param&tpl=yqq_song_detail&format=json",
                    "https://y.qq.com/",
                )
                val song = (obj?.get("data") as? JsonArray)?.firstOrNull() as? JsonObject
                val title = song?.str("name") ?: song?.str("title")
                if (title != null) {
                    val singers = (song?.get("singer") as? JsonArray)
                        ?.mapNotNull { (it as? JsonObject)?.str("name") }
                        ?.joinToString(", ")
                        ?.takeIf(String::isNotBlank)
                    val albumObj = song?.get("album") as? JsonObject
                    val albumName = albumObj?.str("name") ?: albumObj?.str("title")
                    val pmid = albumObj?.str("pmid")?.takeIf(String::isNotBlank)
                        ?: albumObj?.str("mid")?.takeIf(String::isNotBlank)
                    val duration = (song?.get("interval") as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 }
                    MusicLinkMetadata(
                        kind = link.kind,
                        title = title,
                        artist = singers,
                        album = albumName,
                        durationSec = duration,
                        artworkUrl = pmid?.let { "https://y.gtimg.cn/music/photo_new/T002R500x500M000$it.jpg" },
                    )
                } else {
                    publicHtmlPage(link, useCrawlerUa = false, overrideUrl = "https://i.y.qq.com/v8/playsong.html?$param")
                }
            }
            YoinMusicLinkKind.Album -> {
                val param = if (link.id.startsWith("albumid:")) "albumid=${link.id.removePrefix("albumid:")}" else "albummid=${link.id}"
                val obj = fetchJsonObject(
                    "https://c.y.qq.com/v8/fcg-bin/fcg_v8_album_info_cp.fcg?$param&format=json",
                    "https://y.qq.com/",
                )
                val data = obj?.get("data") as? JsonObject
                val title = data?.str("name")
                if (title != null) {
                    val mid = data.str("mid")
                    MusicLinkMetadata(
                        kind = link.kind,
                        title = title,
                        artist = data.str("singername"),
                        artworkUrl = mid?.let { "https://y.gtimg.cn/music/photo_new/T002R500x500M000$it.jpg" },
                    )
                } else {
                    publicHtmlPage(
                        link,
                        useCrawlerUa = false,
                        overrideUrl = "https://i.y.qq.com/n2/m/share/details/album.html?$param",
                    )
                }
            }
            YoinMusicLinkKind.Artist -> publicHtmlPage(
                link,
                useCrawlerUa = false,
                overrideUrl = "https://i.y.qq.com/n2/m/share/details/singer.html?singermid=${link.id}",
            )
            YoinMusicLinkKind.Playlist -> {
                val obj = fetchJsonObject(
                    "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?disstid=${link.id}&type=1&json=1&utf8=1&onlysong=1&format=json",
                    "https://y.qq.com/",
                )
                val cd = (obj?.get("cdlist") as? JsonArray)?.firstOrNull() as? JsonObject
                val title = cd?.str("dissname")
                if (title != null) {
                    MusicLinkMetadata(
                        kind = link.kind,
                        title = title,
                        artist = cd.str("nickname"),
                        artworkUrl = cd.str("logo")?.toHttps(),
                    )
                } else {
                    publicHtmlPage(
                        link,
                        useCrawlerUa = false,
                        overrideUrl = "https://i.y.qq.com/n2/m/share/details/taoge.html?id=${link.id}",
                    )
                }
            }
            YoinMusicLinkKind.ShortLink -> null
        }
    }

    /** Deezer's public API (`api.deezer.com/{track|album|artist|playlist}/<id>`): no key, no account. */
    private suspend fun deezer(link: YoinMusicLink): MusicLinkMetadata? {
        val type = when (link.kind) {
            YoinMusicLinkKind.Track -> "track"
            YoinMusicLinkKind.Album -> "album"
            YoinMusicLinkKind.Artist -> "artist"
            YoinMusicLinkKind.Playlist -> "playlist"
            YoinMusicLinkKind.ShortLink -> return null
        }
        val obj = fetchJsonObject("https://api.deezer.com/$type/${link.id}", "https://www.deezer.com/") ?: return null
        return deezerMetadata(link.kind, obj)
    }

    private suspend fun neteaseMusic(link: YoinMusicLink): MusicLinkMetadata? {
        return when (link.kind) {
            YoinMusicLinkKind.Track -> {
                val obj = fetchJsonObject("https://music.163.com/api/song/detail/?ids=[${link.id}]", "https://music.163.com/")
                val song = (obj?.get("songs") as? JsonArray)?.firstOrNull() as? JsonObject
                val title = song?.str("name")
                if (title != null) {
                    val artists = (song["artists"] as? JsonArray)
                        ?.mapNotNull { (it as? JsonObject)?.str("name") }
                        ?.joinToString(", ")
                        ?.takeIf(String::isNotBlank)
                    val album = song["album"] as? JsonObject
                    val duration = (song["duration"] as? JsonPrimitive)?.intOrNull?.div(1000)?.takeIf { it > 0 }
                    MusicLinkMetadata(
                        kind = link.kind,
                        title = title,
                        artist = artists,
                        album = album?.str("name"),
                        durationSec = duration,
                        artworkUrl = album?.str("picUrl")?.toHttps(),
                    )
                } else {
                    publicHtmlPage(link, useCrawlerUa = false)
                }
            }
            YoinMusicLinkKind.Album -> {
                val obj = fetchJsonObject("https://music.163.com/api/v1/album/${link.id}", "https://music.163.com/")
                val album = obj?.get("album") as? JsonObject
                val title = album?.str("name")
                if (title != null) {
                    val artist = (album["artist"] as? JsonObject)?.str("name")
                    MusicLinkMetadata(
                        kind = link.kind,
                        title = title,
                        artist = artist,
                        artworkUrl = album.str("picUrl")?.toHttps(),
                    )
                } else {
                    null
                }
            }
            YoinMusicLinkKind.Artist -> {
                val obj = fetchJsonObject("https://music.163.com/api/artist/${link.id}?limit=1", "https://music.163.com/")
                val artist = obj?.get("artist") as? JsonObject
                val name = artist?.str("name") ?: return null
                MusicLinkMetadata(
                    kind = link.kind,
                    title = name,
                    artist = null,
                    artworkUrl = artist.str("picUrl")?.toHttps(),
                )
            }
            YoinMusicLinkKind.Playlist -> {
                val obj = fetchJsonObject("https://music.163.com/api/v6/playlist/detail?id=${link.id}&n=1", "https://music.163.com/")
                val playlist = obj?.get("playlist") as? JsonObject
                val name = playlist?.str("name")
                if (name != null) {
                    val creator = (playlist["creator"] as? JsonObject)?.str("nickname")
                    MusicLinkMetadata(
                        kind = link.kind,
                        title = name,
                        artist = creator,
                        artworkUrl = playlist.str("coverImgUrl")?.toHttps(),
                    )
                } else {
                    publicHtmlPage(link, useCrawlerUa = false)
                }
            }
            YoinMusicLinkKind.ShortLink -> null
        }
    }

    private fun JsonObject.str(key: String): String? =
        (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)

    private fun String.toHttps(): String =
        if (startsWith("http://")) "https://${removePrefix("http://")}" else this

    private fun Request.Builder.browserHeaders(): Request.Builder = this
        .header("User-Agent", BROWSER_USER_AGENT)
        .header("Accept", "text/html,application/xhtml+xml")
        .header("Accept-Language", "en")

    private fun Request.Builder.crawlerHeaders(): Request.Builder = this
        .header("User-Agent", CRAWLER_USER_AGENT)
        .header("Accept", "text/html,application/xhtml+xml")
        .header("Accept-Language", "en,ja;q=0.8")

    private suspend fun <T> guarded(block: suspend () -> T?): T? = try {
        withTimeoutOrNull(TIMEOUT_MS) { block() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    companion object {
        const val TIMEOUT_MS = 6_000L
        private const val ARTWORK_PX = 600

        // The head of a page is what holds its tags; a page is ~300 KB, the tags sit in its first part.
        private const val SPOTIFY_PAGE_BYTES = 512L * 1024L
        private const val JSON_BODY_BYTES = 512L * 1024L
        private const val SHORT_LINK_BODY_BYTES = 64L * 1024L
        private const val MAX_REDIRECTS = 5

        private val SHORT_LINK_ALLOWED_HOSTS = mapOf(
            YoinMusicLinkService.Spotify to setOf(
                "spotify.link", "spoti.fi", "spotify.app.link", "open.spotify.com", "play.spotify.com",
            ),
            YoinMusicLinkService.Tidal to setOf(
                "link.tidal.com", "tidal.com", "listen.tidal.com", "embed.tidal.com",
            ),
            YoinMusicLinkService.QQMusic to setOf("c6.y.qq.com", "y.qq.com", "i.y.qq.com", "i2.y.qq.com"),
            YoinMusicLinkService.NetEaseMusic to setOf(
                "163cn.tv", "music.163.com", "y.music.163.com", "st.music.163.com",
            ),
            YoinMusicLinkService.Deezer to setOf("link.deezer.com", "deezer.page.link", "deezer.com", "www.deezer.com"),
        )

        // Generic, the same for everyone: nothing that tells one user from another.
        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
        // Crawler UA returns SSR OpenGraph meta on Qobuz, Amazon Music, LINE MUSIC, and TIDAL without login.
        private const val CRAWLER_USER_AGENT = "Twitterbot/1.0"

        /**
         * A Deezer API object as the card's lines: a track's title, artist, album, ISRC, length and cover; an
         * album's or a playlist's title and artist (or curator); an artist's name and photo. An `error` object (an
         * unknown id, Deezer's quota) reads as nothing.
         */
        internal fun deezerMetadata(kind: YoinMusicLinkKind, obj: JsonObject): MusicLinkMetadata? {
            if (obj["error"] != null) return null
            fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
            val artist = (obj["artist"] as? JsonObject)?.text("name")
            val album = obj["album"] as? JsonObject
            return when (kind) {
                YoinMusicLinkKind.Track -> MusicLinkMetadata(
                    kind = kind,
                    title = obj.text("title") ?: return null,
                    artist = artist,
                    album = album?.text("title"),
                    isrc = obj.text("isrc")?.uppercase(),
                    durationSec = (obj["duration"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 },
                    artworkUrl = album?.text("cover_big") ?: album?.text("cover_medium"),
                )
                YoinMusicLinkKind.Album -> MusicLinkMetadata(
                    kind = kind,
                    title = obj.text("title") ?: return null,
                    artist = artist,
                    artworkUrl = obj.text("cover_big") ?: obj.text("cover_medium"),
                )
                YoinMusicLinkKind.Artist -> MusicLinkMetadata(
                    kind = kind,
                    title = obj.text("name") ?: return null,
                    artist = null,
                    artworkUrl = obj.text("picture_big") ?: obj.text("picture_medium"),
                )
                YoinMusicLinkKind.Playlist -> MusicLinkMetadata(
                    kind = kind,
                    title = obj.text("title") ?: return null,
                    artist = (obj["creator"] as? JsonObject)?.text("name"),
                    artworkUrl = obj.text("picture_big") ?: obj.text("picture_medium"),
                )
                YoinMusicLinkKind.ShortLink -> null
            }
        }

        private val URL_IN_BODY = Regex("https://[^\\s<>\"']+")
        private val jsonParser = Json { ignoreUnknownKeys = true }
    }
}
