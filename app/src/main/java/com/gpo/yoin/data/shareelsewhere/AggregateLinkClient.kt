package com.gpo.yoin.data.shareelsewhere

import com.gpo.yoin.data.lyrics.awaitResponse
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * song.link (Odesli)'s answer for one link: its page for every app ([pageUrl]), each platform's own link by
 * Odesli's platform key ("spotify", "appleMusic", "tidal", "amazonMusic"…), and the ISRC when Odesli names it.
 */
data class AggregateLinks(
    val pageUrl: String,
    val platforms: Map<String, String>,
    val isrc: String? = null,
) {
    fun urlFor(service: YoinMusicLinkService): String? = platformKey(service)?.let(platforms::get)

    companion object {
        /** Odesli's key for [service]; null for the services it doesn't cover (Qobuz, QQ Music, NetEase, LINE). */
        fun platformKey(service: YoinMusicLinkService): String? = when (service) {
            YoinMusicLinkService.Spotify -> "spotify"
            YoinMusicLinkService.AppleMusic -> "appleMusic"
            YoinMusicLinkService.Tidal -> "tidal"
            YoinMusicLinkService.AmazonMusic -> "amazonMusic"
            YoinMusicLinkService.Deezer -> "deezer"
            YoinMusicLinkService.Qobuz,
            YoinMusicLinkService.QQMusic,
            YoinMusicLinkService.NetEaseMusic,
            YoinMusicLinkService.LineMusic -> null
        }
    }
}

/** Thrown for a 429: song.link asks us to slow down; the card retries on the next open. */
class AggregateRateLimitedException : IOException("song.link rate limited")

/** Reads song.link's page for a Spotify / Apple Music / TIDAL… link. */
interface AggregateLinkClient {
    /** song.link's links for [sourceUrl], or null when it knows nothing of it. Throws [IOException] on failure. */
    suspend fun links(sourceUrl: String, kind: ShareKind, region: String): AggregateLinks?

    companion object {
        /**
         * song.link's page for [sourceUrl] without asking it anything: `song.link/s/<Spotify id>`,
         * `song.link/i/<Apple Music id>` (album.link for albums). Odesli builds the page on its first visit, so
         * this is a working link even when the read fails. Null for other services and for artists.
         */
        fun pageUrlFor(sourceUrl: String, kind: ShareKind): String? {
            if (kind == ShareKind.Artist) return null
            val link = YoinMusicLinkParser.parse(sourceUrl) ?: return null
            val expected = if (kind == ShareKind.Track) YoinMusicLinkKind.Track else YoinMusicLinkKind.Album
            if (link.kind != expected) return null
            val host = if (kind == ShareKind.Track) "song.link" else "album.link"
            return when (link.service) {
                YoinMusicLinkService.Spotify -> "https://$host/s/${link.id}"
                YoinMusicLinkService.AppleMusic -> "https://$host/i/${link.id}"
                else -> null
            }
        }
    }
}

/**
 * [AggregateLinkClient] over HTTP (docs/share-elsewhere.md, "song.link"):
 *
 * 1. The public API, `api.song.link/v1-alpha.1/links?url=…&userCountry=…`. Since late 2026 it answers 401
 *    (`PUBLIC_API_ACCESS_DEPRECATED`) without a key, so a 401/403 retires it for the rest of the process.
 * 2. song.link's own page for the link (`song.link/<url>`, the page a friend opens), whose server-rendered data
 *    lists the same per-platform links. Read in a bounded window; no cookie, no account, a generic user agent.
 *
 * A 429 is [AggregateRateLimitedException]; other failures are [IOException]s.
 */
class OdesliHttpClient(
    transport: OkHttpClient,
    private val apiBase: String = "https://api.song.link/v1-alpha.1/links",
    private val pageBase: String = "https://song.link/",
) : AggregateLinkClient {
    private val http = transport.newBuilder()
        .cookieJar(okhttp3.CookieJar.NO_COOKIES)
        .followRedirects(true)
        .followSslRedirects(true)
        .callTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    @Volatile private var apiRetired = false

    override suspend fun links(sourceUrl: String, kind: ShareKind, region: String): AggregateLinks? {
        if (!apiRetired) {
            val api = apiBase.toHttpUrl().newBuilder()
                .addQueryParameter("url", sourceUrl)
                .addQueryParameter("userCountry", region.uppercase())
                .addQueryParameter("songIfSingle", "true")
                .build()
            val request = Request.Builder().url(api).header("Accept", "application/json").get().build()
            val fromApi = http.awaitResponse(request).use { response ->
                when (response.code) {
                    200 -> parseApi(readBounded(response, API_BYTES))
                    401, 403 -> {
                        apiRetired = true
                        null
                    }
                    404, 400 -> return null
                    429 -> throw AggregateRateLimitedException()
                    else -> throw IOException("song.link answered ${response.code}")
                }
            }
            if (fromApi != null) return fromApi
        }
        val request = Request.Builder()
            .url(pageBase + sourceUrl)
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Accept", "text/html")
            .header("Accept-Language", "en")
            .get()
            .build()
        return http.awaitResponse(request).use { response ->
            when {
                response.code == 429 -> throw AggregateRateLimitedException()
                response.code == 404 -> null
                !response.isSuccessful -> throw IOException("song.link page answered ${response.code}")
                else -> parsePage(readBounded(response, PAGE_BYTES))
            }
        }
    }

    private suspend fun readBounded(response: Response, maxBytes: Long): String = withContext(Dispatchers.IO) {
        val source = response.body.source()
        source.request(maxBytes)
        val count = minOf(source.buffer.size, maxBytes)
        source.buffer.clone().readByteArray(count).decodeToString()
    }

    companion object {
        const val TIMEOUT_MS = 10_000L
        private const val API_BYTES = 1024L * 1024L
        private const val PAGE_BYTES = 1536L * 1024L
        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
        private val json = Json { ignoreUnknownKeys = true }
        private val NEXT_DATA = Regex(
            "<script id=\"__NEXT_DATA__\" type=\"application/json\">(.*?)</script>",
            RegexOption.DOT_MATCHES_ALL,
        )

        /** The API's JSON: `pageUrl` and `linksByPlatform.<key>.url`. */
        internal fun parseApi(body: String): AggregateLinks? {
            val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
            val pageUrl = root.str("pageUrl") ?: return null
            val platforms = (root["linksByPlatform"] as? JsonObject).orEmpty().mapNotNull { (key, value) ->
                (value as? JsonObject)?.str("url")?.let { key to it }
            }.toMap()
            return AggregateLinks(pageUrl, platforms)
        }

        /** The page's server data: `props.pageProps.pageData` with `pageUrl`, `sections[].links[]` and `entityData`. */
        internal fun parsePage(html: String): AggregateLinks? {
            val data = NEXT_DATA.find(html)?.groupValues?.get(1) ?: return null
            val root = runCatching { json.parseToJsonElement(data) as? JsonObject }.getOrNull() ?: return null
            val pageData = root.obj("props")?.obj("pageProps")?.obj("pageData") ?: return null
            val pageUrl = pageData.str("pageUrl") ?: return null
            val platforms = LinkedHashMap<String, String>()
            (pageData["sections"] as? JsonArray).orEmpty().forEach { section ->
                ((section as? JsonObject)?.get("links") as? JsonArray).orEmpty().forEach { link ->
                    val obj = link as? JsonObject ?: return@forEach
                    val platform = obj.str("platform") ?: return@forEach
                    val url = obj.str("url") ?: return@forEach
                    platforms.putIfAbsent(platform, url)
                }
            }
            val isrc = pageData.obj("entityData")?.str("isrc")
            return AggregateLinks(pageUrl, platforms, isrc)
        }

        private fun JsonObject.obj(key: String): JsonObject? = get(key) as? JsonObject
        private fun JsonObject.str(key: String): String? =
            (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
    }
}
