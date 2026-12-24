package com.gpo.yoin.data.inbox

import com.gpo.yoin.data.local.InboxPlaylistMatchRow
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.transfer.MatchDecision
import com.gpo.yoin.data.transfer.ReviewStatus
import com.gpo.yoin.data.transfer.TrackResolution
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * One track's match result inside a shared Inbox playlist for a single account.
 * Explicit `@SerialName`: persisted as JSON in `inbox_playlist_matches`.
 */
@Serializable
data class InboxPlaylistTrackMatch(
    @SerialName("position") val position: Int,
    /** One of [STATUS_MATCHED], [STATUS_PICKED], [STATUS_UNCERTAIN], [STATUS_NOT_FOUND], [STATUS_REMOVED]. */
    @SerialName("status") val status: String,
    @SerialName("trackId") val trackId: String? = null,
    @SerialName("title") val title: String? = null,
    @SerialName("artist") val artist: String? = null,
    @SerialName("album") val album: String? = null,
    @SerialName("albumId") val albumId: String? = null,
    @SerialName("coverKey") val coverKey: String? = null,
    @SerialName("durationSec") val durationSec: Int? = null,
) {
    val isPlayable: Boolean
        get() = (status == STATUS_MATCHED || status == STATUS_PICKED) && !trackId.isNullOrBlank()

    val isRemoved: Boolean
        get() = status == STATUS_REMOVED

    val isUnmatched: Boolean
        get() = status == STATUS_NOT_FOUND || status == STATUS_UNCERTAIN

    fun toTrack(): Track? {
        if (!isPlayable) return null
        val id = trackId?.let(MediaId::parseOrNull) ?: return null
        return Track(
            id = id,
            title = title,
            artist = artist,
            artistId = null,
            album = album,
            albumId = albumId?.let(MediaId::parseOrNull),
            coverArt = CoverRef.fromStorageKey(coverKey),
            durationSec = durationSec,
            trackNumber = null,
            year = null,
            genre = null,
            userRating = null,
        )
    }

    fun toReviewStatus(): ReviewStatus = when (status) {
        STATUS_MATCHED -> ReviewStatus.Matched
        STATUS_PICKED -> ReviewStatus.Picked
        STATUS_UNCERTAIN -> ReviewStatus.Uncertain
        else -> ReviewStatus.NotFound
    }

    companion object {
        const val STATUS_MATCHED = "matched"
        const val STATUS_PICKED = "picked"
        const val STATUS_UNCERTAIN = "uncertain"
        const val STATUS_NOT_FOUND = "not_found"
        const val STATUS_REMOVED = "removed"

        fun fromTrack(position: Int, track: Track, status: String = STATUS_PICKED): InboxPlaylistTrackMatch =
            InboxPlaylistTrackMatch(
                position = position,
                status = status,
                trackId = track.id.toString(),
                title = track.title,
                artist = track.artist,
                album = track.album,
                albumId = track.albumId?.toString(),
                coverKey = CoverRef.toStorageKey(track.coverArt),
                durationSec = track.durationSec,
            )

        fun fromResolution(position: Int, resolution: TrackResolution): InboxPlaylistTrackMatch =
            when (val decision = resolution.decision) {
                is MatchDecision.Matched -> fromTrack(position, decision.track, STATUS_MATCHED)
                is MatchDecision.Ambiguous -> {
                    val best = decision.candidates.firstOrNull()
                    if (best != null) {
                        InboxPlaylistTrackMatch(
                            position = position,
                            status = STATUS_UNCERTAIN,
                            trackId = best.id.toString(),
                            title = best.title,
                            artist = best.artist,
                            album = best.album,
                            albumId = best.albumId?.toString(),
                            coverKey = CoverRef.toStorageKey(best.coverArt),
                            durationSec = best.durationSec,
                        )
                    } else {
                        InboxPlaylistTrackMatch(position = position, status = STATUS_NOT_FOUND)
                    }
                }
                MatchDecision.NotFound -> InboxPlaylistTrackMatch(position = position, status = STATUS_NOT_FOUND)
            }
    }
}

/** Per-account auto-match snapshot of a shared playlist in the Inbox. */
data class InboxPlaylistMatch(
    val entryId: String,
    val profileId: String,
    val provider: String,
    val checkedCount: Int,
    val totalTracks: Int,
    val tracks: List<InboxPlaylistTrackMatch>,
    val completed: Boolean,
    val updatedAt: Long,
) {
    val byPosition: Map<Int, InboxPlaylistTrackMatch>
        get() = tracks.associateBy { it.position }

    val playableMatches: List<InboxPlaylistTrackMatch>
        get() = tracks.filter { it.isPlayable }.sortedBy { it.position }

    val playableTracks: List<Track>
        get() = playableMatches.mapNotNull { it.toTrack() }

    val unmatchedPositions: List<InboxPlaylistTrackMatch>
        get() = tracks.filter { it.isUnmatched }.sortedBy { it.position }

    val removedCount: Int
        get() = tracks.count { it.isRemoved }

    val foundCount: Int
        get() = playableMatches.size

    val effectiveTotal: Int
        get() = (totalTracks - removedCount).coerceAtLeast(0)

    val remainingUnchecked: Int
        get() = (totalTracks - checkedCount).coerceAtLeast(0)

    /** The run that starts by itself went as far as it goes; else it was cut short (offline), and the next goes on. */
    val autoRunDone: Boolean
        get() = checkedCount >= minOf(totalTracks, InboxPlaylistMatcher.AUTO_MATCH_CAP)

    /** Every song was looked for and found for sure (or taken out by hand): the playlist can be made as it is. */
    val addsWhole: Boolean
        get() = remainingUnchecked == 0 && tracks.none { it.isUnmatched } && tracks.any { it.isPlayable }
}

/** A playlist made on [profileId] with [added] songs of the [requested]. */
data class InboxPlaylistSaved(val profileId: String, val title: String, val added: Int, val requested: Int) {
    val whole: Boolean get() = added >= requested
}

/** The playlist of entry [entryId] on the account [profileId]. */
data class InboxPlaylistOn(val entryId: String, val profileId: String)

/** The service made the playlist and stopped before all its songs were in it. */
class InboxPlaylistCutShort(val saved: InboxPlaylistSaved) : Exception("Playlist made with ${saved.added} of ${saved.requested}")

internal object InboxPlaylistMatchCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val TRACKS = ListSerializer(InboxPlaylistTrackMatch.serializer())

    fun toRow(match: InboxPlaylistMatch): InboxPlaylistMatchRow = InboxPlaylistMatchRow(
        entryId = match.entryId,
        profileId = match.profileId,
        provider = match.provider,
        checkedCount = match.checkedCount,
        totalTracks = match.totalTracks,
        tracksJson = json.encodeToString(TRACKS, match.tracks),
        completed = match.completed,
        updatedAt = match.updatedAt,
    )

    fun fromRow(row: InboxPlaylistMatchRow): InboxPlaylistMatch? = runCatching {
        InboxPlaylistMatch(
            entryId = row.entryId,
            profileId = row.profileId,
            provider = row.provider,
            checkedCount = row.checkedCount,
            totalTracks = row.totalTracks,
            tracks = json.decodeFromString(TRACKS, row.tracksJson),
            completed = row.completed,
            updatedAt = row.updatedAt,
        )
    }.getOrNull()
}
