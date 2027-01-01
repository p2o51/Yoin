package com.gpo.yoin.shared.portability.memories

/** A song as a service describes it. */
data class FoundTrack(
    val ref: TargetRef,
    val title: String?,
    val artist: String?,
    /** The first artist's id, when the service names it. */
    val artistId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val durationSec: Int? = null,
    val isrc: String? = null,
)

data class FoundAlbum(val ref: TargetRef, val name: String, val artist: String?)

data class FoundArtist(val ref: TargetRef, val name: String)

/**
 * The two services as a transfer asks them: the target's search and ISRC lookup, and what the source knows of its
 * own songs and albums. Null or empty means the service answered and has nothing. When it couldn't answer (a limit,
 * no network, signed out) it throws [TransferPause], so that is never taken for "not found".
 */
interface TransferCatalog {
    suspend fun describeTrack(ref: SourceRef): FoundTrack? = null

    suspend fun describeAlbum(ref: SourceRef): FoundAlbum? = null

    suspend fun tracksByIsrc(isrcs: List<String>): Map<String, List<FoundTrack>> = emptyMap()

    suspend fun searchTracks(query: String): List<FoundTrack>

    suspend fun searchAlbums(query: String): List<FoundAlbum>

    suspend fun searchArtists(query: String): List<FoundArtist> = emptyList()
}

enum class PauseReason {
    /** Too many requests (429). */
    Limited,
    Offline,
    SignedOut,
}

/** A service that can't answer now. [retryAfterMs]: how long it asked to be left alone, when it says. */
class TransferPause(val reason: PauseReason, val retryAfterMs: Long? = null) : Exception("The service can't answer: $reason")

/** A run gave up for now: what was copied stays, and the next run goes on from there. */
class TransferStopped(val reason: PauseReason) : Exception("The transfer stopped: $reason")
