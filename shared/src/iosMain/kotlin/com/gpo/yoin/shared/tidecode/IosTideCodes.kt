package com.gpo.yoin.shared.tidecode

import com.gpo.yoin.shared.share.ShareSong
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import platform.Foundation.NSData
import platform.posix.memcpy

/** The catalogue's answer: its HTTP [status] (0: it couldn't be reached) and its [body]. */
class TideCatalogReply(val status: Int, val body: String? = null)

/**
 * What a read code's look-up came to: the item's Apple Music link and Apple's own [resource] of it, as JSON; neither when
 * no store has it. [unreached]: it couldn't be looked up, which says nothing about the code.
 */
class TideCodeAnswer(val link: String? = null, val resource: String? = null, val unreached: Boolean = false)

/**
 * Tide codes for Swift (YOI-246): [SongTideCodes] and [TideCodePages] over the app's own HTTP and accounts, which answer
 * by a callback, from any thread and once. Nothing here throws but a cancellation: a Kotlin exception that Swift doesn't
 * expect ends the app.
 */
class IosTideCodes(
    /** GET `/v1/catalog/<path>?<query>`, neither encoded yet. */
    private val get: (path: List<String>, query: Map<String, String>, done: (TideCatalogReply) -> Unit) -> Unit,
    /** The device's region, as a storefront. */
    storefront: () -> String,
    /** Settings › Smart assist › Magic links › Apple Music: off, nothing is looked up and a code opens nothing. */
    enabled: () -> Boolean,
    /** The song as its service has it, by [ShareSong.songId] (`<provider>:<its ID there>`); null when it can't be had. */
    private val track: (songId: String, done: (TideTrack?) -> Unit) -> Unit,
    timeoutMs: Long,
) : ShareCodeSource {
    private val catalog = TideCatalog { path, query ->
        val reply = answer { done -> get(path, query, done) }
        when (reply.status) {
            200 -> reply.body?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
                ?: throw IOException("Apple Music returned no JSON")
            400, 404 -> null
            else -> throw IOException("Apple Music ${reply.status}")
        }
    }

    private val songs = SongTideCodes(
        catalog = catalog,
        storefront = storefront,
        enabled = enabled,
        ownNumber = { id -> if (id.startsWith(APPLE_MUSIC)) id.removePrefix(APPLE_MUSIC) else null },
        track = { id -> answer { done -> track(id, done) } },
        timeoutMs = timeoutMs,
    )

    private val pages = TideCodePages(catalog, storefront, enabled, timeoutMs)

    override fun known(song: ShareSong): Long? = songs.known(song)

    override suspend fun codeFor(song: ShareSong): Long? = orNull { songs.codeFor(song) }

    /** The song or album the code [id] names; nothing for no code Yoin knows, or with Apple Music's links off. */
    suspend fun find(id: Long): TideCodeAnswer {
        val content = TideCodeContent.read(id) ?: return TideCodeAnswer()
        return try {
            pages.find(content)?.let { TideCodeAnswer(it.link.canonicalUrl, it.resource.toString()) } ?: TideCodeAnswer()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            TideCodeAnswer(unreached = true)
        }
    }

    /** [find]'s link alone: null for none, whatever the reason. */
    suspend fun link(id: Long): String? = find(id).link

    private suspend fun <T> orNull(read: suspend () -> T?): T? = try {
        read()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private suspend fun <T> answer(ask: (done: (T) -> Unit) -> Unit): T =
        suspendCancellableCoroutine { waiting -> ask { if (waiting.isActive) waiting.resume(it) } }

    companion object {
        private const val APPLE_MUSIC = "applemusic:"

        /** [luma], one byte a pixel and row after row, for the reader. */
        @OptIn(ExperimentalForeignApi::class)
        fun gray(luma: NSData, width: Int, height: Int): TideGray {
            val bytes = ByteArray(luma.length.toInt())
            if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), luma.bytes, luma.length) }
            return TideGray(width, height, bytes)
        }
    }
}
