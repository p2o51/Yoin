package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.share.ShareSong
import com.gpo.yoin.shared.tidecode.SongTideCodes
import com.gpo.yoin.shared.tidecode.TideCatalog
import com.gpo.yoin.shared.tidecode.TideCode
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideCodeKind
import com.gpo.yoin.shared.tidecode.TideGray
import com.gpo.yoin.shared.tidecode.TideTrack
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.Base64
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect

/*
 * Tide codes (YOI-246, docs/tidecode-prototype.md) on the desktop: the codes share images print and the codes in Inbox
 * pictures. The rules are :shared's, as on Android; here are the catalogue's HTTP, this computer's songs and Skia's pixels.
 */

/** The codes a song's share images print. [item]: the song known here by its key. */
fun songTideCodes(catalog: TideCatalog, item: (key: String) -> TrackItem?): SongTideCodes = SongTideCodes(
    catalog = catalog,
    storefront = ::regionStorefront,
    ownNumber = { key -> key.removePrefix(APPLE_KEY).takeIf { it != key } },
    // A Subsonic server that says nothing of a song's rating isn't told from one that calls it clean.
    track = { key -> item(key)?.let { TideTrack(explicit = it.explicit.takeIf { said -> said || it.track.source != DesktopSource.SUBSONIC }) } },
)

private val APPLE_KEY = trackKeyOf(DesktopSource.APPLE_MUSIC, "")

/** The song as its share image has it. */
fun TrackItem.shareSong(): ShareSong =
    ShareSong(songId = key, title = track.title, artist = track.artist, coverArtUrl = null, albumName = track.album.orEmpty(), durationMs = track.durationMs ?: 0L)

/** The tide code of an album's images: an Apple Music album's own number. Another service's album isn't looked for. */
fun albumTideCode(album: LibraryItem): Long? =
    if (album.source == DesktopSource.APPLE_MUSIC) TideCodeContent.of(TideCodeKind.Album, album.id)?.id else null

/** This computer's region as an Apple Music storefront ("jp"; "us" when it names none). */
fun regionStorefront(): String = Locale.getDefault().country.takeIf { it.length == 2 }?.lowercase(Locale.ROOT) ?: "us"

/** One GET, with [bearer] in its Authorization header. */
fun interface CatalogHttp {
    suspend fun get(url: String, bearer: String?): InboxHttpReply
}

internal class JdkCatalogHttp : CatalogHttp {
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(TIMEOUT).build()

    override suspend fun get(url: String, bearer: String?): InboxHttpReply {
        val request = HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT).header("Accept", "application/json")
            .apply { bearer?.let { header("Authorization", "Bearer $it") } }.GET().build()
        val response = runInterruptible(Dispatchers.IO) { client.send(request, HttpResponse.BodyHandlers.ofString()) }
        return InboxHttpReply(response.statusCode(), response.body().orEmpty())
    }

    private companion object {
        val TIMEOUT: Duration = Duration.ofSeconds(4)
    }
}

/**
 * Apple Music's public catalogue, with a developer token from Yoin's token service (services/apple-music-token), as the
 * phone asks it: no account, so it works on Windows too. The token is kept in memory until a minute before it expires.
 */
class PublicAppleMusicCatalog(
    private val http: CatalogHttp = JdkCatalogHttp(),
    private val nowMs: () -> Long = System::currentTimeMillis,
) : TideCatalog {
    private class Token(val value: String, val expiresAtSec: Long)

    private val mutex = Mutex()
    private var token: Token? = null

    override suspend fun read(path: List<String>, query: Map<String, String>): JsonObject? {
        val url = buildString {
            append("https://api.music.apple.com/v1/catalog/").append(path.joinToString("/", transform = ::encoded))
            if (query.isNotEmpty()) append('?').append(query.entries.joinToString("&") { (k, v) -> "${encoded(k)}=${encoded(v)}" })
        }
        val first = token(refused = null)
        var reply = http.get(url, first)
        if (reply.status == 401) reply = http.get(url, token(refused = first))
        return when (reply.status) {
            200 -> objectOf(reply.body) ?: throw IOException("Apple Music returned no JSON")
            400, 404 -> null
            else -> throw IOException("Apple Music ${reply.status}")
        }
    }

    /** The token kept, or a new one when it has run out or was [refused]. */
    private suspend fun token(refused: String?): String = mutex.withLock {
        val now = nowMs() / 1000
        token?.takeIf { it.value != refused && it.expiresAtSec > now + 60 }?.let { return@withLock it.value }
        val fresh = TOKEN_ADDRESSES.firstNotNullOfOrNull { address ->
            val body = try {
                http.get(address, null).takeIf { it.status == 200 }?.body
            } catch (_: IOException) {
                null
            }
            body?.let(::objectOf)?.text("developerToken")?.let { jwt -> expiryOf(jwt)?.takeIf { it > now + 60 }?.let { Token(jwt, it) } }
        } ?: throw IOException("No developer token")
        token = fresh
        fresh.value
    }

    companion object {
        /** Yoin's token service in the order it is asked (services/apple-music-token/README.md, "Addresses"). */
        val TOKEN_ADDRESSES = listOf(
            "https://token.gojyuplus.com/token",
            "https://yoin-apple-music-token.p2o51willam.workers.dev/token",
        )

        private fun encoded(text: String): String = URLEncoder.encode(text, Charsets.UTF_8).replace("+", "%20")

        private fun objectOf(body: String): JsonObject? = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()

        private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

        private fun expiryOf(jwt: String): Long? = runCatching {
            objectOf(String(Base64.getUrlDecoder().decode(jwt.split('.')[1])))?.let { (it["exp"] as? JsonPrimitive)?.longOrNull }
        }.getOrNull()
    }
}

/** Reads the tide code in a picture, as the phone does: at most [MAX_SIDE] on its long side, any place in it. */
object PictureTideCodes {
    private const val MAX_SIDE = 1600

    /** What the code in the picture at [path] says; null without one Yoin knows, or when the picture can't be opened. */
    fun read(path: Path): TideCodeContent? = runCatching { read(Files.readAllBytes(path)) }.getOrNull()

    fun read(encoded: ByteArray): TideCodeContent? = Image.makeFromEncoded(encoded).use { image ->
        TideCode.decode(grayOf(image))?.let { TideCodeContent.read(it.id) }
    }

    private fun grayOf(image: Image): TideGray {
        val scale = minOf(1.0, MAX_SIDE.toDouble() / max(image.width, image.height))
        val w = (image.width * scale).roundToInt().coerceAtLeast(1)
        val h = (image.height * scale).roundToInt().coerceAtLeast(1)
        val pixels = Bitmap().use { bitmap ->
            bitmap.allocPixels(ImageInfo.makeN32Premul(w, h))
            Canvas(bitmap).use { canvas ->
                canvas.clear(-1)
                val sampling = FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR)
                canvas.drawImageRect(image, Rect.makeWH(image.width.toFloat(), image.height.toFloat()), Rect.makeWH(w.toFloat(), h.toFloat()), sampling, null, true)
            }
            checkNotNull(bitmap.readPixels(ImageInfo(w, h, org.jetbrains.skia.ColorType.RGBA_8888, org.jetbrains.skia.ColorAlphaType.PREMUL), w * 4))
        }
        return TideGray(
            w, h,
            ByteArray(w * h) { i ->
                val r = pixels[i * 4].toInt() and 0xFF
                val g = pixels[i * 4 + 1].toInt() and 0xFF
                val b = pixels[i * 4 + 2].toInt() and 0xFF
                ((r * 299 + g * 587 + b * 114) / 1000).toByte()
            },
        )
    }
}
