package com.gpo.yoin.data.transfer.memories

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiFailure
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.spotify.SpotifyAuthException
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitException
import com.gpo.yoin.shared.portability.memories.CatalogAlbum
import com.gpo.yoin.shared.portability.memories.CatalogArtist
import com.gpo.yoin.shared.portability.memories.CatalogTrack
import com.gpo.yoin.shared.portability.memories.PauseReason
import com.gpo.yoin.shared.portability.memories.SourceRef
import com.gpo.yoin.shared.portability.memories.TargetRef
import com.gpo.yoin.shared.portability.memories.TransferCatalog
import com.gpo.yoin.shared.portability.memories.TransferPause
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * [TransferCatalog] from the two profiles' own services: the target's search and ISRC lookup, and what the source
 * service says of its songs and albums ([source] null: the account isn't on this device, so nothing). A limit, a
 * missing network or a signed-out account is a [TransferPause], any other refusal reads as "nothing found".
 */
class ServiceTransferCatalog(
    private val target: MusicSource,
    private val source: MusicSource?,
) : TransferCatalog {
    override suspend fun describeTrack(ref: SourceRef): CatalogTrack? {
        val from = source?.takeIf { it.id == ref.provider } ?: return null
        val id = mediaId(ref) ?: return null
        val track = asked { from.library().getTrack(id) } ?: return null
        if (track.extras[Track.EXTRA_ISRC] != null) return track.toCatalog()
        return track.toCatalog().copy(isrc = asked { from.metadata().isrc(id) })
    }

    override suspend fun describeAlbum(ref: SourceRef): CatalogAlbum? {
        val from = source?.takeIf { it.id == ref.provider } ?: return null
        val id = mediaId(ref) ?: return null
        return asked { from.library().getAlbum(id) }?.toCatalog()
    }

    override suspend fun tracksByIsrc(isrcs: List<String>): Map<String, List<CatalogTrack>> =
        asked { target.library().tracksByIsrc(isrcs) }.orEmpty().mapValues { (_, tracks) -> tracks.map { it.toCatalog() } }

    override suspend fun searchTracks(query: String): List<CatalogTrack> =
        asked { target.library().search(query).tracks }.orEmpty().map { it.toCatalog() }

    override suspend fun searchAlbums(query: String): List<CatalogAlbum> =
        asked { target.library().search(query).albums }.orEmpty().map { it.toCatalog() }

    override suspend fun searchArtists(query: String): List<CatalogArtist> =
        asked { target.library().search(query).artists }.orEmpty().map { CatalogArtist(TargetRef(it.id.provider, it.id.rawId), it.name) }

    private suspend fun <T> asked(block: suspend () -> T): T? = try {
        withContext(Dispatchers.IO) { block() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        throw pauseOf(error) ?: return null
    }

    companion object {
        private fun mediaId(ref: SourceRef): MediaId? = runCatching { MediaId(ref.provider, ref.id) }.getOrNull()

        internal fun Track.toCatalog() = CatalogTrack(
            ref = TargetRef(id.provider, id.rawId),
            title = title,
            artist = artist,
            artistId = artistId?.rawId,
            album = album,
            albumId = albumId?.rawId,
            durationSec = durationSec,
            isrc = extras[Track.EXTRA_ISRC],
        )

        internal fun Album.toCatalog() = CatalogAlbum(TargetRef(id.provider, id.rawId), name, artist)

        /** [error] as a pause when the service couldn't answer; null when it did, with a no. */
        internal fun pauseOf(error: Throwable): TransferPause? = when (error) {
            is SpotifyRateLimitException -> TransferPause(PauseReason.Limited, error.retryAfterSeconds.coerceAtLeast(1) * 1_000)
            is SpotifyAuthException -> when {
                error.code == 401 || error.isRefreshTokenRevoked -> TransferPause(PauseReason.SignedOut)
                error.code == 429 -> TransferPause(PauseReason.Limited)
                error.code >= 500 -> TransferPause(PauseReason.Offline)
                else -> null
            }
            // Before IOException, which it is: a refusal isn't a missing network.
            is AppleMusicApiException -> when (val failure = error.failure) {
                AppleMusicApiFailure.RateLimited -> TransferPause(PauseReason.Limited)
                AppleMusicApiFailure.UserAuthorizationRequired -> TransferPause(PauseReason.SignedOut)
                // Yoin's own token for Apple's catalogue: fetched again on the next question.
                AppleMusicApiFailure.DeveloperTokenRequired, AppleMusicApiFailure.DeveloperTokenRejected -> TransferPause(PauseReason.Offline)
                AppleMusicApiFailure.AccessDenied -> TransferPause(PauseReason.SignedOut)
                is AppleMusicApiFailure.Http -> if (failure.status >= 500) TransferPause(PauseReason.Offline) else null
            }
            is IOException -> TransferPause(PauseReason.Offline)
            else -> null
        }
    }
}
