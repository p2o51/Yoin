package com.gpo.yoin.player

import android.util.Log
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.spotify.SpotifyPlayerQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Coordinates [SpotifyQueueMirror] with Spotify's Web API queue reader so the queue sheet
 * reflects both Yoin-started queues and externally controlled Spotify playback.
 */
internal class SpotifyRemoteQueueSync(
    private val scope: CoroutineScope,
    private val queueReader: suspend () -> SpotifyPlayerQueue?,
    private val lastSnapshot: () -> SpotifyRemoteSnapshot,
    private val hasPendingStart: () -> Boolean,
    private val onPublish: (SpotifyRemoteSnapshot) -> Unit,
) {
    private val tag = "SpotifyAppRemotePlayer"

    val mirror = SpotifyQueueMirror()

    private var queueSyncJob: Job? = null
    private var adoptedFor: MediaId? = null
    private var readingFor: MediaId? = null

    fun reset(tracks: List<Track>, startIndex: Int, queued: List<Track>) {
        mirror.reset(tracks, startIndex, queued)
        queueSyncJob?.cancel()
        adoptedFor = null
    }

    fun add(track: Track) {
        val base = lastSnapshot()
        mirror.add(track, playing = base.currentTrack)
        publishMirror(base)
    }

    /** [track] in [old]'s place in the list Yoin handed over; false when it isn't in it. */
    fun replace(old: MediaId, track: Track): Boolean {
        if (!mirror.replace(old, track)) return false
        publishMirror(lastSnapshot())
        return true
    }

    fun clear() {
        mirror.clear()
        queueSyncJob?.cancel()
        adoptedFor = null
        publishMirror(lastSnapshot())
    }

    fun onDisconnect() {
        mirror.clear()
        queueSyncJob?.cancel()
        adoptedFor = null
    }

    /** Reads Spotify's queue after a short Web API propagation delay and updates [mirror]. */
    fun syncWithSpotify(adopt: Boolean = false) {
        queueSyncJob?.cancel()
        queueSyncJob = scope.launch {
            delay(SPOTIFY_QUEUE_READ_DELAY_MS)
            val reported = try {
                queueReader()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(tag, "Spotify queue read failed: ${error.javaClass.simpleName}: ${error.message}")
                null
            } ?: return@launch
            val snapshot = lastSnapshot()
            val playing = snapshot.currentTrack
            if (reported.playing != null && playing != null && !reported.playing.isSameSongAs(playing)) return@launch
            if (adopt || mirror.tracks.isEmpty() || mirror.adopted) {
                val now = playing ?: reported.playing ?: return@launch
                mirror.adopt(now, reported.next)
                adoptedFor = now.id
                Log.d(tag, "syncQueueWithSpotify: following Spotify's queue (${reported.next.size} next)")
                publishMirror(snapshot)
            } else if (mirror.syncUserQueue(reported.next)) {
                Log.d(tag, "syncQueueWithSpotify: mirror took Spotify's queue (${reported.next.size} reported)")
                publishMirror(snapshot)
            }
        }
    }

    /** Adopts Spotify's queue when following playback not started by Yoin. */
    fun followSpotifyQueue(takeOver: Boolean = false) {
        val snapshot = lastSnapshot()
        val playing = snapshot.currentTrack ?: return
        if (hasPendingStart()) return
        val replacing = takeOver && snapshot.foreignIndex >= 0
        if (mirror.tracks.isNotEmpty() && !mirror.adopted && !replacing) return
        if (playing.id == adoptedFor) return
        if (playing.id == readingFor && queueSyncJob?.isActive == true) return
        readingFor = playing.id
        syncWithSpotify(adopt = replacing)
    }

    /** Computes how to restart playback at [index] in the currently displayed queue. */
    fun restartAt(index: Int): SpotifyRestart? {
        val shown = lastSnapshot()
        if (index !in shown.queue.indices) return null
        if (index in shown.userQueued || index == shown.foreignIndex) {
            return SpotifyRestart(shown.queue, index, emptyList(), byUri = true)
        }
        val context = shown.queue.indices.filter { it !in shown.userQueued && it != shown.foreignIndex }
        return SpotifyRestart(
            tracks = context.map(shown.queue::get),
            startIndex = context.indexOf(index),
            queued = shown.upcoming.filter { it in shown.userQueued }.map(shown.queue::get),
        )
    }

    private fun publishMirror(base: SpotifyRemoteSnapshot) {
        onPublish(base.withView(mirror.view(base.currentTrack, base.shuffleEnabled)))
    }
}
