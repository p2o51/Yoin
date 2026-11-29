package com.gpo.yoin.wear

import com.gpo.yoin.data.model.Track
import com.gpo.yoin.player.ConnectionPhase
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.shared.wear.WearClock
import com.gpo.yoin.shared.wear.WearNowPlaying

/** What the phone knows about the playing track beyond [PlaybackState]: its rating, heart and cover. */
internal data class TrackExtras(
    val rating: Float?,
    val favorite: Boolean,
    val canFavorite: Boolean,
    val seedArgb: Int?,
    val coverKey: String?,
)

internal object WearSnapshots {

    /** The track Now Playing shows: the confirmed one, else the one Yoin is still connecting to. */
    fun shownTrack(state: PlaybackState): Track? = state.currentTrack ?: state.pendingTrack

    /**
     * A Spotify track started outside Yoin can arrive without a usable id (SpotifyAppRemotePlayer's
     * placeholder): nothing can be rated or hearted against it.
     */
    fun hasUsableId(track: Track): Boolean = track.id.rawId.isNotBlank() && track.id.rawId != REMOTE_UNKNOWN_TRACK_ID

    fun nowPlaying(
        state: PlaybackState,
        profileId: String?,
        extras: TrackExtras?,
        output: PhoneAudio.Output,
        volume: PhoneAudio.Volume,
        positionMs: Long,
        nowMs: Long,
    ): WearNowPlaying {
        val track = shownTrack(state) ?: return WearNowPlaying(
            snapshotAtMs = nowMs,
            outputKind = output.kind,
            outputName = output.name,
            volume = volume.level,
            maxVolume = volume.max,
        )
        val usable = hasUsableId(track) && profileId != null
        val connecting = state.currentTrack == null || state.connectionPhase == ConnectionPhase.Connecting
        val durationMs = state.duration.takeIf { it > 0L } ?: ((track.durationSec ?: 0) * 1_000L)
        return WearNowPlaying(
            trackId = track.id.toString(),
            profileId = profileId,
            title = track.title.orEmpty(),
            artist = track.artist,
            album = track.album,
            playing = state.playWhenReady && !connecting,
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = durationMs,
            snapshotAtMs = nowMs,
            rating = extras?.rating,
            canRate = usable,
            favorite = extras?.favorite ?: track.isStarred,
            canFavorite = usable && extras?.canFavorite == true,
            seedArgb = extras?.seedArgb,
            outputKind = output.kind,
            outputName = output.name,
            volume = volume.level,
            maxVolume = volume.max,
            connecting = connecting,
            coverKey = extras?.coverKey,
        )
    }

    /**
     * Whether [next] is worth sending: anything but the running clock and the volume changed, or the
     * position left the clock [last] set the watch running ([WearClock.jumped]) — a seek, a restart.
     */
    fun shouldPublish(last: WearNowPlaying?, next: WearNowPlaying): Boolean {
        last ?: return true
        if (last.withoutClock() != next.withoutClock()) return true
        return next.trackId != null && WearClock.jumped(last, next.positionMs, next.snapshotAtMs)
    }

    private fun WearNowPlaying.withoutClock() = copy(positionMs = 0L, snapshotAtMs = 0L, volume = 0, maxVolume = 0)

    /** SpotifyAppRemotePlayer's id for a track App Remote reported without a uri. */
    const val REMOTE_UNKNOWN_TRACK_ID = "spotify-remote-unknown"
}
