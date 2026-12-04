package com.gpo.yoin.data.remote.musicbrainz

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** The release an album barcode names: its title, first credited artist, year, track count and front cover. */
data class BarcodeRelease(
    val title: String,
    val artist: String,
    val year: Int?,
    val trackCount: Int?,
    /** Cover Art Archive's front cover for the release (may 404 when MusicBrainz has none). */
    val coverUrl: String?,
)

/**
 * An album by its EAN / UPC barcode, from MusicBrainz (`GET /ws/2/release?query=barcode:…`): free, no key, the
 * same service and manners as [MusicBrainzIsrcClient] (one request a second, a User-Agent naming the app). The
 * Inbox's "scan an album barcode" asks it, then finds that album in each account by its title and artist.
 */
class MusicBrainzBarcodeClient(
    private val client: OkHttpClient = defaultClient(),
    private val baseUrl: HttpUrl = "https://musicbrainz.org/".toHttpUrl(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val turn = Mutex()
    private var lastRequestAt = 0L

    /** The release, or null when MusicBrainz doesn't know the code. Throws on a network or server failure. */
    suspend fun release(barcode: String): BarcodeRelease? {
        val code = normalize(barcode) ?: return null
        val body = turn.withLock {
            val wait = lastRequestAt + MIN_GAP_MS - clock()
            if (wait > 0) delay(wait)
            try {
                fetch(code)
            } finally {
                lastRequestAt = clock()
            }
        }
        return body?.let(::parse)
    }

    private suspend fun fetch(code: String): String? {
        val url = baseUrl.newBuilder()
            .addPathSegments("ws/2/release")
            .addQueryParameter("query", "barcode:$code")
            .addQueryParameter("fmt", "json")
            .addQueryParameter("limit", "5")
            .build()
        val request = Request.Builder().url(url)
            .header("User-Agent", MusicBrainzIsrcClient.USER_AGENT)
            .header("Accept", "application/json")
            .build()
        return client.await(request).use { response ->
            when {
                response.code == HTTP_NOT_FOUND -> null
                !response.isSuccessful -> throw IOException("MusicBrainz ${response.code}")
                else -> response.body.string()
            }
        }
    }

    internal fun parse(body: String): BarcodeRelease? {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val releases = (root["releases"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val release = releases.firstOrNull { !it.string("title").isNullOrBlank() } ?: return null
        val credits = (release["artist-credit"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val artist = credits.joinToString("") { credit ->
            (credit.string("name") ?: "") + (credit.string("joinphrase") ?: "")
        }.trim()
        val id = release.string("id")
        return BarcodeRelease(
            title = release.string("title")!!.trim(),
            artist = artist,
            year = release.string("date")?.take(4)?.toIntOrNull(),
            trackCount = (release["track-count"] as? JsonPrimitive)?.intOrNull,
            coverUrl = id?.let { "https://coverartarchive.org/release/$it/front-500" },
        )
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    companion object {
        private const val MIN_GAP_MS = 1_100L
        private const val HTTP_NOT_FOUND = 404

        /** Digits only, as an EAN-13, UPC-A or EAN-8 has them; null for anything else. */
        fun normalize(barcode: String): String? = barcode.filter(Char::isDigit).takeIf { it.length in 8..14 }

        private fun defaultClient(): OkHttpClient = com.gpo.yoin.data.remote.YoinNetworkCore.newApiBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
