package com.gpo.yoin.wear

import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.player.ConnectionPhase
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.shared.wear.WearClock
import com.gpo.yoin.shared.wear.WearNote
import com.gpo.yoin.shared.wear.WearNowPlaying
import com.gpo.yoin.shared.wear.WearProfile
import com.gpo.yoin.shared.wear.WearProfiles
import com.gpo.yoin.ui.settings.ProfileCard

/** What the phone knows about the playing track beyond [PlaybackState]: its rating, heart and cover. */
internal data class TrackExtras(
    /** The track these describe: right after a skip they still describe the one before. */
    val trackId: MediaId,
    val rating: Float?,
    val favorite: Boolean,
    val canFavorite: Boolean,
    val seedArgb: Int?,
    val coverKey: String?,
    val notes: List<WearNote> = emptyList(),
    val noteCount: Int = 0,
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
        // The playing state moves to the next song before its rating, heart and cover are read.
        val extras = extras?.takeIf { it.trackId == track.id }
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
            albumId = track.albumId?.toString(),
            notes = extras?.notes.orEmpty(),
            noteCount = extras?.noteCount ?: 0,
        )
    }

    /** The newest notes as plain text (light Markdown and mentions flattened), trimmed for the watch. */
    fun notes(notes: List<SongNote>): List<WearNote> = notes
        .sortedByDescending { it.createdAt }
        .asSequence()
        .map { note ->
            WearNote(
                text = NoteMarkup.plainText(note.content).trim().take(WearNote.MAX_CHARS),
                positionMs = note.positionMs,
                createdAtMs = note.createdAt,
            )
        }
        .filter { it.text.isNotEmpty() }
        .take(WearNote.MAX_SENT)
        .toList()

    /**
     * The phone's account cards as the watch lists them. [loginStamps] holds the [WearLoginRules.stamp] of
     * every Subsonic account whose credentials the phone can read: those the watch may stream itself (P2).
     */
    fun profiles(cards: List<ProfileCard>, loginStamps: Map<String, String> = emptyMap()): WearProfiles = WearProfiles(
        items = cards.filter { it.provider != ProviderKind.LOCAL }.map { card ->
            val stamp = loginStamps[card.id]?.takeIf { card.provider == ProviderKind.SUBSONIC }
            WearProfile(
                id = card.id,
                title = card.title,
                subtitle = card.subtitle,
                provider = card.provider.key,
                active = card.isActive,
                available = card.unavailableReason == null,
                watchPlayable = stamp != null,
                loginStamp = stamp,
            )
        },
    )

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
