package com.gpo.yoin.player

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.source.MusicSource

/**
 * A list put on paused ([PlaybackManager.play]'s startPaused). Spotify always plays what it is started with, so it isn't
 * told before the listener goes on: until then the list is only Yoin's, at [positionMs] of its song.
 */
internal class SpotifyHeldStart(
    tracks: List<Track>,
    startIndex: Int,
    var positionMs: Long,
    val source: MusicSource,
    val activityContext: ActivityContext,
    val shuffled: Boolean,
    var playMode: PlayMode,
    /** What Spotify plays, or is about to, as the list is put on: it is paused. */
    private val quieted: Track?,
    private val atMs: Long,
) {
    private val mirror = SpotifyQueueMirror().apply { reset(tracks, startIndex) }

    /** [quieted] was seen paused. */
    private var quiet = quieted == null

    val track: Track get() = view.let { it.queue[it.currentIndex] }
    val index: Int get() = view.currentIndex
    val upcoming: List<Int> get() = view.upcoming

    private val view: SpotifyQueueView get() = mirror.view(playing = null, shuffle = playMode.shuffle)

    fun restartAt(index: Int): SpotifyRestart? = view.restartAt(index)

    fun add(track: Track) = mirror.add(track, playing = null)

    fun clear() = mirror.reset(listOf(track), 0)

    fun replace(old: MediaId, track: Track) {
        val now = this.track.id == old
        if (mirror.replace(old, track) && now) positionMs = 0L
    }

    enum class Heard { Quiet, Loud, SomethingElse }

    /** What [snapshot] says of the pause: it holds, [quieted] plays on, or the listener plays something in Spotify. */
    fun heard(snapshot: SpotifyRemoteSnapshot, nowMs: Long): Heard {
        if (!snapshot.isPlaying) {
            if (snapshot.observedPlayerState) quiet = true
            return Heard.Quiet
        }
        val playing = snapshot.currentTrack
        return when {
            quieted == null || playing == null || playing.id != quieted.id && !playing.isSameSongAs(quieted) -> Heard.SomethingElse
            !quiet -> Heard.Loud
            // Read before the pause got there.
            nowMs - atMs < SETTLE_MS -> Heard.Quiet
            else -> Heard.SomethingElse
        }
    }

    /** The list as it stands there, in the place of [before]. */
    fun state(before: PlaybackState): PlaybackState {
        val view = view
        val track = view.queue[view.currentIndex]
        return PlaybackState(
            currentTrack = track,
            isPlaying = false,
            position = positionMs,
            duration = track.durationSec?.times(1_000L) ?: 0L,
            queue = view.queue,
            currentIndex = view.currentIndex,
            userQueued = view.userQueued,
            upcoming = view.upcoming,
            queueEdit = QueueEdit.None,
            repeatMode = playMode.repeatMode,
            shuffleEnabled = playMode.shuffle,
            audioSessionId = before.audioSessionId,
            isCasting = before.isCasting,
            castDeviceName = before.castDeviceName,
            connectionPhase = ConnectionPhase.Ready,
        )
    }

    private companion object {
        const val SETTLE_MS = 5_000L
    }
}
