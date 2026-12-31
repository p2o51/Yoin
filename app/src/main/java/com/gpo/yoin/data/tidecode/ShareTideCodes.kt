package com.gpo.yoin.data.tidecode

import com.gpo.yoin.data.model.ContentRating
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.data.remote.applemusic.AppleMusicSong
import com.gpo.yoin.shared.share.ShareSong
import com.gpo.yoin.shared.tidecode.TideCandidate
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideCodeKind
import com.gpo.yoin.shared.tidecode.TideSong
import com.gpo.yoin.shared.tidecode.TideSongMatcher
import com.gpo.yoin.shared.transfer.MatchTrack
import com.gpo.yoin.shared.transfer.TrackMatcher
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** Where a share card's code comes from. */
interface ShareCodeSource {
    /** [song]'s code when no look-up is needed. */
    fun known(song: ShareSong): Long?

    /** [song]'s code, looked up at most once; null for none. */
    suspend fun codeFor(song: ShareSong): Long?
}

/** The tide code of an album's cards: an Apple Music album's own number. Another service's album isn't looked for. */
internal fun albumTideCode(albumId: String?): Long? = MediaId.parseOrNull(albumId)
    ?.takeIf { it.provider == MediaId.PROVIDER_APPLE_MUSIC }
    ?.let { TideCodeContent.of(TideCodeKind.Album, it.rawId)?.id }

/**
 * The tide code a share card prints for its song (YOI-246, docs/tidecode-prototype.md): Apple Music's own songs carry
 * their number; any other is looked for in the public catalogue by its ISRC, then by title and artist, and nothing else
 * about it is sent. Null for a song not surely found ([TideSongMatcher]), offline, refused or too slow: the card has no
 * code then.
 */
class ShareTideCodes(
    private val catalog: AppleMusicApiClient,
    /** The device's region, as a storefront. */
    private val storefront: () -> String,
    /** Settings › Smart assist › Magic links › Apple Music: off, nothing is looked up. */
    private val enabled: () -> Boolean,
    /** The song as its service has it (ISRC, length, Apple Music's catalogue ID); null when it can't be had. */
    private val track: suspend (MediaId) -> Track? = { null },
    private val timeoutMs: Long = TIMEOUT_MS,
) : ShareCodeSource {
    /** The answers so far, "none" too ([NONE]), while the app runs. A look-up that didn't go through isn't one. */
    private val answers = ConcurrentHashMap<String, Long>()

    override fun known(song: ShareSong): Long? = ownNumber(MediaId.parseOrNull(song.songId), null) ?: answers[song.songId]?.takeIf { it != NONE }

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
        val id = MediaId.parseOrNull(song.songId)
        val known = id?.let { read(it) }
        ownNumber(id, known)?.let { return it }
        if (!enabled()) return null
        val wanted = TideSong(
            title = known?.title?.takeIf(String::isNotBlank) ?: song.title,
            artist = known?.artist?.takeIf(String::isNotBlank) ?: song.artist,
            album = known?.album?.takeIf(String::isNotBlank) ?: song.albumName.takeIf(String::isNotBlank),
            durationSec = known?.durationSec?.takeIf { it > 0 } ?: (song.durationMs / 1000).toInt().takeIf { it > 0 },
            isrc = known?.extras?.get(Track.EXTRA_ISRC),
            explicit = known?.contentRating?.let { it == ContentRating.Explicit },
        )
        if (!TideSongMatcher.askable(wanted)) return null
        val stores = TideSongMatcher.stores(wanted, storefront())
        wanted.isrc?.let { isrc ->
            number(wanted, stores.take(ISRC_STORES)) { store -> catalog.catalogSongsByIsrc(store, listOf(isrc)).values.flatten() }?.let { return it }
        }
        val term = TrackMatcher.searchQuery(MatchTrack("", wanted.title, wanted.artist, null, null, null)) ?: return null
        return number(wanted, stores) { store -> catalog.searchSongs(store, term) } ?: NONE
    }

    /** The first of [stores] whose [songs] have [wanted]. Throws at the first that can't be reached. */
    private suspend fun number(wanted: TideSong, stores: List<String>, songs: suspend (String) -> List<AppleMusicSong>): Long? =
        stores.firstNotNullOfOrNull { store ->
            val candidates = orNullWithoutStore { songs(store) }.orEmpty().mapNotNull(::candidate)
            TideSongMatcher.choose(wanted, candidates)?.let { code(it.number) }
        }

    private suspend fun read(id: MediaId): Track? = try {
        track(id)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private fun ownNumber(id: MediaId?, track: Track?): Long? {
        if (id?.provider != MediaId.PROVIDER_APPLE_MUSIC) return null
        return code(id.rawId) ?: track?.extras?.get(AppleMusicSong.EXTRA_CATALOG_ID)?.let(::code)
    }

    private fun code(number: String): Long? = TideCodeContent.of(TideCodeKind.Song, number)?.id

    private fun candidate(song: AppleMusicSong): TideCandidate? {
        if (song.catalogUnavailable) return null
        return TideCandidate(
            number = song.catalogId ?: return null,
            title = song.title ?: return null,
            artist = song.artist,
            album = song.album,
            durationSec = song.durationMs?.div(1000),
            isrc = song.isrc,
            released = song.releaseDate,
            explicit = song.contentRating == ContentRating.Explicit,
        )
    }

    private companion object {
        /** No code is 0 ([TideCodeContent]). */
        const val NONE = 0L
        const val TIMEOUT_MS = 8_000L

        /** An ISRC reads the same in every store: the listener's own and one more. */
        const val ISRC_STORES = 2
    }
}
