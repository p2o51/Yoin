package com.gpo.yoin.player

import android.util.Log
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.player.scrobble.PendingScrobble
import com.gpo.yoin.player.scrobble.ScrobbleReporter
import com.gpo.yoin.shared.scrobble.ScrobbleSnapshot
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Tracks local play-history recording and Subsonic scrobble snapshots across track transitions,
 * repeat-one replays, and external watch plays.
 */
internal class PlayHistoryScrobbleTracker(
    private val scope: CoroutineScope,
    private val repository: YoinRepository,
    private val scrobbleReporter: ScrobbleReporter?,
    private val activeBackend: () -> PlaybackBackend,
    private val isSpotifyContextSettled: () -> Boolean,
    private val currentActivityContext: () -> ActivityContext,
    private val currentTrackOwnerProfileId: () -> String? = { null },
) {
    private var lastRecordedTrackId: MediaId? = null

    /** Incremented on each repeat-one transition so scrobbling counts replays of the same queue entry. */
    private var repeatPlays: Int = 0
    private var lastKnownDurationSecById: Map<MediaId, Int> = emptyMap()

    fun onQueueStart(tracks: List<Track>) {
        lastRecordedTrackId = null
        lastKnownDurationSecById = tracks
            .mapNotNull { track -> track.durationSec?.let { track.id to it } }
            .toMap()
    }

    /** [track] came into the queue in another's place. */
    fun onQueueReplaced(track: Track) {
        track.durationSec?.let { lastKnownDurationSecById = lastKnownDurationSecById + (track.id to it) }
    }

    fun resetRecordedTrack() {
        lastRecordedTrackId = null
    }

    fun onRepeatTransition() {
        repeatPlays++
    }

    fun onPlaybackStatePublished(state: PlaybackState) {
        recordPlayIfDue(state)
        scrobbleReporter?.onState(scrobbleSnapshotOf(state))
    }

    /**
     * Builds the [ScrobbleSnapshot] for local playback on providers supporting
     * [Capability.PLAY_REPORTING] (Subsonic, Plex); returns null for Spotify and Apple Music.
     */
    fun scrobbleSnapshotOf(state: PlaybackState): ScrobbleSnapshot? {
        val backend = activeBackend()
        val track = state.currentTrack ?: return null
        if (track.isTemporary) return null
        val profileId = when (backend) {
            PlaybackBackend.LOCAL -> {
                if (track.id.provider != repository.currentProviderId()) return null
                if (Capability.PLAY_REPORTING !in repository.currentCapabilities()) return null
                repository.currentProfileId() ?: return null
            }

            PlaybackBackend.BLEND -> {
                if (track.id.provider != MediaId.PROVIDER_SUBSONIC) return null
                state.currentTrackProfileId ?: currentTrackOwnerProfileId() ?: return null
            }

            PlaybackBackend.NONE,
            PlaybackBackend.SPOTIFY_REMOTE,
            -> return null
        }
        val entry = state.queueEntryIds.getOrNull(state.currentIndex) ?: "i${state.currentIndex}"
        return ScrobbleSnapshot(
            profileId = profileId,
            songId = track.id.rawId,
            playKey = "$entry#$repeatPlays",
            isPlaying = state.isPlaying,
            positionMs = state.position,
            durationMs = state.duration.takeIf { it > 0L } ?: ((track.durationSec ?: 0) * 1_000L),
        )
    }

    /**
     * Records [state]'s playing track once under the active context, waiting until Spotify's
     * context has settled before recording remote plays.
     */
    fun recordPlayIfDue(state: PlaybackState) {
        val track = state.currentTrack ?: return
        // An Inbox entry's own audio plays as a temporary track: never listening history, stats or taste.
        if (track.isTemporary) return
        if (track.id == lastRecordedTrackId || !state.isPlaying) return
        if (activeBackend() == PlaybackBackend.SPOTIFY_REMOTE && !isSpotifyContextSettled()) return
        lastRecordedTrackId = track.id
        val fallbackDurationSec = track.durationSec ?: lastKnownDurationSecById[track.id]
        val activityContext = currentActivityContext()
        val ownerProfileId = state.currentTrackProfileId ?: currentTrackOwnerProfileId()
        scope.launch {
            runSuspendCatching {
                val durationMs = state.duration.coerceAtLeast(0L).takeIf { it > 0L }
                    ?: ((fallbackDurationSec ?: 0) * 1_000L)
                if (ownerProfileId != null) {
                    repository.recordPlay(
                        track = track,
                        durationMs = durationMs,
                        completedPercent = 0f,
                        activityContext = activityContext,
                        targetProfileId = ownerProfileId,
                    )
                } else {
                    repository.recordPlay(
                        track = track,
                        durationMs = durationMs,
                        completedPercent = 0f,
                        activityContext = activityContext,
                    )
                }
            }.onFailure { error ->
                Log.w(TAG, "recordPlay failed for ${track.id}", error)
            }
        }
    }

    /** Notifies the scrobble rule that playback ended when state resets without a player listener event. */
    fun endScrobbleSession() {
        scrobbleReporter?.onState(null)
    }

    /** Submits a Subsonic play counted on a companion device (e.g. Wear OS) through the offline queue. */
    fun reportPlayedElsewhere(profileId: String, songId: String, startedAtMs: Long) {
        scrobbleReporter?.submitPlayedElsewhere(PendingScrobble(profileId, songId, startedAtMs))
    }

    private companion object {
        const val TAG = "PlaybackManager"
    }
}
