package com.gpo.yoin.shared.tidecode

import com.gpo.yoin.shared.share.ShareSong
import com.gpo.yoin.shared.transfer.MatchTrack
import com.gpo.yoin.shared.transfer.TrackMatcher
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

/** A song as its service has it, where that says more than the card. [number]: Apple Music's own, when it has one. */
class TideTrack(
    val number: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val durationSec: Int? = null,
    val isrc: String? = null,
    /** Null: the service doesn't say. */
    val explicit: Boolean? = null,
)

/**
 * The tide code a share card prints for its song (YOI-246, docs/tidecode-prototype.md): Apple Music's own songs carry
 * their number; any other is looked for in the public catalogue by its ISRC, then by title and artist, and nothing else
 * about it is sent. Null for a song not surely found ([TideSongMatcher]), offline, refused or too slow: the card has no
 * code then.
 */
class SongTideCodes(
    private val catalog: TideCatalog,
    /** The listener's region, as a storefront ("jp"). */
    private val storefront: () -> String,
    /** Off: nothing is looked up. */
    private val enabled: () -> Boolean = { true },
    /** The number an Apple Music song's ID ([ShareSong.songId]) says by itself. */
    private val ownNumber: (songId: String) -> String?,
    /** The song as its service has it; null when it can't be had. */
    private val track: suspend (songId: String) -> TideTrack?,
    private val timeoutMs: Long = TIMEOUT_MS,
) : ShareCodeSource {
    /** The answers so far, "none" too ([NONE]), while the app runs. A look-up that didn't go through isn't one. */
    private val answers = ConcurrentHashMap<String, Long>()

    override fun known(song: ShareSong): Long? = ownNumber(song.songId)?.let(::code) ?: answers[song.songId]?.takeIf { it != NONE }

    override suspend fun codeFor(song: ShareSong): Long? {
        known(song)?.let { return it }
        if (song.songId.isBlank() || answers[song.songId] == NONE) return null
        val answer = try {
            withTimeoutOrNull(timeoutMs) { find(song) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            null
        } ?: return null
        answers[song.songId] = answer
        return answer.takeIf { it != NONE }
    }

    /** The code, [NONE] when the catalogue has no such song, null when nothing could be asked. */
    private suspend fun find(song: ShareSong): Long? {
        val known = service(song.songId)
        known?.number?.let(::code)?.let { return it }
        if (!enabled()) return null
        val wanted = TideSong(
            title = known?.title?.takeIf(String::isNotBlank) ?: song.title,
            artist = known?.artist?.takeIf(String::isNotBlank) ?: song.artist,
            album = known?.album?.takeIf(String::isNotBlank) ?: song.albumName.takeIf(String::isNotBlank),
            durationSec = known?.durationSec?.takeIf { it > 0 } ?: (song.durationMs / 1000).toInt().takeIf { it > 0 },
            isrc = known?.isrc,
            explicit = known?.explicit,
        )
        if (!TideSongMatcher.askable(wanted)) return null
        val stores = TideSongMatcher.stores(wanted, storefront())
        wanted.isrc?.trim()?.uppercase()?.takeIf(ISRC::matches)?.let { isrc ->
            number(wanted, stores.take(ISRC_STORES)) { store -> catalog.read(listOf(store, "songs"), mapOf("filter[isrc]" to isrc)) }
                ?.let { return it }
        }
        val term = TrackMatcher.searchQuery(MatchTrack("", wanted.title, wanted.artist, null, null, null)) ?: return null
        return number(wanted, stores) { store ->
            val page = catalog.read(listOf(store, "search"), mapOf("term" to term, "types" to "songs", "limit" to "25"))
            (page?.get("results") as? JsonObject)?.get("songs") as? JsonObject
        } ?: NONE
    }

    /** The first of [stores] whose [page] of songs has [wanted]. Throws at the first that can't be reached. */
    private suspend fun number(wanted: TideSong, stores: List<String>, page: suspend (String) -> JsonObject?): Long? =
        stores.firstNotNullOfOrNull { store ->
            val candidates = page(store)?.resources().orEmpty().mapNotNull(::tideCandidate)
            TideSongMatcher.choose(wanted, candidates)?.let { code(it.number) }
        }

    private suspend fun service(songId: String): TideTrack? = try {
        track(songId)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private fun code(number: String): Long? = TideCodeContent.of(TideCodeKind.Song, number)?.id

    private companion object {
        /** No code is 0 ([TideCodeContent]). */
        const val NONE = 0L
        const val TIMEOUT_MS = 8_000L

        /** An ISRC reads the same in every store: the listener's own and one more. */
        const val ISRC_STORES = 2
        val ISRC = Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")
    }
}
