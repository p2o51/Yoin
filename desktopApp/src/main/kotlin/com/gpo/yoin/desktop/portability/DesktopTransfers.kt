package com.gpo.yoin.desktop.portability

import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryException
import com.gpo.yoin.desktop.data.MusicLibrary
import com.gpo.yoin.desktop.data.androidAlbumId
import com.gpo.yoin.desktop.data.androidSongId
import com.gpo.yoin.desktop.data.provider
import com.gpo.yoin.desktop.spotify.SpotifyRateLimitException
import com.gpo.yoin.shared.portability.memories.FileTransferRecordStore
import com.gpo.yoin.shared.portability.memories.FoundAlbum
import com.gpo.yoin.shared.portability.memories.FoundArtist
import com.gpo.yoin.shared.portability.memories.FoundTrack
import com.gpo.yoin.shared.portability.memories.MemorySource
import com.gpo.yoin.shared.portability.memories.MemoryTransferRunner
import com.gpo.yoin.shared.portability.memories.MemoryTransfers
import com.gpo.yoin.shared.portability.memories.PauseReason
import com.gpo.yoin.shared.portability.memories.StoredTransferBackend
import com.gpo.yoin.shared.portability.memories.TargetRef
import com.gpo.yoin.shared.portability.memories.TransferCatalog
import com.gpo.yoin.shared.portability.memories.TransferDevice
import com.gpo.yoin.shared.portability.memories.TransferPause
import com.gpo.yoin.shared.portability.memories.TransferStores
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * 转移 Memories without its page (YOI-248): :shared's runner over this computer's accounts, kept going by [scope] and
 * picked up from [record] at the next start. The pages still run [TransferFlow]; they move over to this one.
 *
 * @param libraryFor an account's music service, opened for one run; null when it can't be (signed out, no secret).
 */
fun desktopTransfers(
    portability: DesktopPortability,
    libraryFor: (accountId: String) -> MusicLibrary?,
    record: File,
    scope: CoroutineScope,
    clock: () -> Long = System::currentTimeMillis,
): MemoryTransfers {
    val backend = StoredTransferBackend(DesktopTransferDevice(portability, libraryFor), clock)
    return MemoryTransferRunner(scope, { backend }, FileTransferRecordStore { record }, clock = clock, io = Dispatchers.IO)
}

private class DesktopTransferDevice(
    private val portability: DesktopPortability,
    private val libraryFor: (accountId: String) -> MusicLibrary?,
) : TransferDevice {
    override suspend fun <T> withStores(block: suspend (TransferStores) -> T): T = portability.withStores(block)

    override suspend fun trackFacts(profileId: String) = portability.trackFacts(profileId)

    override suspend fun accountKey(profileId: String) = portability.accountKey(profileId)

    override suspend fun <T> withCatalog(source: MemorySource, targetProfileId: String, block: suspend (TransferCatalog) -> T): T? =
        libraryFor(targetProfileId)?.use { block(LibraryTransferCatalog(it)) }

    override fun onWritten() = portability.onTransferred()

    private inline fun <T> MusicLibrary.use(block: (MusicLibrary) -> T): T = try {
        block(this)
    } finally {
        close()
    }
}

/**
 * [TransferCatalog] over the target account's own search. The desktop's libraries have no ISRC lookup, so matching goes
 * by title, artist and length. What a service can't answer is a [TransferPause], never "nothing found".
 */
class LibraryTransferCatalog(private val library: MusicLibrary) : TransferCatalog {
    override suspend fun searchTracks(query: String): List<FoundTrack> = asked {
        library.search(query).songs.map { item ->
            val t = item.track
            val provider = t.source.provider()
            FoundTrack(
                ref = TargetRef(provider, androidSongId(t.source, t.id)),
                title = t.title,
                artist = t.artist,
                artistId = item.artistId?.takeIf(String::isNotBlank),
                album = t.album,
                albumId = item.albumId?.takeIf(String::isNotBlank)?.let { androidAlbumId(t.source, it) },
                durationSec = t.durationMs?.let { (it / 1000).toInt() },
            )
        }
    }

    override suspend fun searchAlbums(query: String): List<FoundAlbum> = asked {
        library.search(query).albums.filter { it.kind == ItemKind.ALBUM }.map { a ->
            FoundAlbum(TargetRef(a.source.provider(), androidAlbumId(a.source, a.id)), a.title, a.subtitle?.takeIf(String::isNotBlank))
        }
    }

    override suspend fun searchArtists(query: String): List<FoundArtist> = asked {
        library.search(query).artists.map { FoundArtist(TargetRef(it.source.provider(), it.id), it.title) }
    }

    private inline fun <T> asked(block: () -> List<T>): List<T> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw pauseOf(e) ?: return emptyList()
    }

    companion object {
        /** [error] as a pause when the service couldn't answer; null when it did, with a no. */
        internal fun pauseOf(error: Throwable): TransferPause? = when (error) {
            is LibraryException -> {
                val status = error.status
                val limited = error.cause as? SpotifyRateLimitException
                when {
                    limited != null || status == 429 -> TransferPause(PauseReason.Limited, limited?.retryAfterMs)
                    status != null && status >= 500 -> TransferPause(PauseReason.Offline)
                    error.reason == LibraryException.Reason.UNREACHABLE -> TransferPause(PauseReason.Offline)
                    error.reason == LibraryException.Reason.SIGN_IN_AGAIN -> TransferPause(PauseReason.SignedOut)
                    // Apple Music without its tokens.
                    error.reason == LibraryException.Reason.NOT_AVAILABLE -> TransferPause(PauseReason.SignedOut)
                    else -> null
                }
            }
            is IOException -> TransferPause(PauseReason.Offline)
            else -> null
        }
    }
}
