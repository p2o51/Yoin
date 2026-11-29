package com.gpo.yoin.widget

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.player.ConnectionPhase
import com.gpo.yoin.player.PlaybackManager
import com.gpo.yoin.player.continueon.rawContextId
import com.gpo.yoin.player.playableQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The widgets' invisible host: an Activity that shows nothing, so playback can start from a foreground context
 * (no background foreground-service start) and Spotify's App Remote — which only connects while a Yoin Activity is
 * started — has a host. It finishes as soon as the request is done; a failure or a timeout opens the page instead.
 *
 * - Continue playing's key with nothing loaded ([WidgetTransport.Resume]): reads the album / playlist / Liked Songs the
 *   user stopped in again and plays from the song and the spot ([widgetResumeStart]).
 * - Pause / play / next on Spotify, or on a player that went away since the widget was drawn.
 * - A recent album or playlist (before any resume point exists): plays it from the top. Artists have no single
 *   queue, so they open the artist page.
 */
class WidgetPlayActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val transport = intent.getStringExtra(WidgetPlayIntents.EXTRA_TRANSPORT)
            ?.let { runCatching { WidgetTransport.valueOf(it) }.getOrNull() }
        if (transport != null) {
            lifecycleScope.launch {
                val done = try {
                    runTransport(transport)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    Log.w(TAG, "widget $transport failed", error)
                    false
                }
                if (!done) startActivity(WidgetIntents.openApp(this@WidgetPlayActivity))
                finishQuietly()
            }
            return
        }
        val entity = intent.getStringExtra(WidgetIntents.EXTRA_ENTITY)?.let { runCatching { WidgetEntity.valueOf(it) }.getOrNull() }
        val id = MediaId.parseOrNull(intent.getStringExtra(WidgetIntents.EXTRA_ID))
        if (entity == null || id == null) {
            finishQuietly()
            return
        }
        if (entity == WidgetEntity.ARTIST) {
            startActivity(WidgetIntents.openDetail(this, entity, id))
            finishQuietly()
            return
        }
        lifecycleScope.launch {
            val started = startPlayback(entity, id)
            if (!started) startActivity(WidgetIntents.openDetail(this@WidgetPlayActivity, entity, id))
            finishQuietly()
        }
    }

    private suspend fun runTransport(command: WidgetTransport): Boolean {
        val playback = yoinContainer.playbackManager
        val loaded = playback.playbackState.value.let { it.currentTrack ?: it.pendingTrack } != null
        if (!loaded) return if (command == WidgetTransport.Next) true else resumeWhereStopped(playback)
        // Spotify's App Remote connects now that a Yoin Activity is started: let it be ready before the command.
        withTimeoutOrNull(CONNECT_TIMEOUT_MS) { playback.playbackState.first { it.connectionPhase == ConnectionPhase.Ready } }
            ?: return false
        val before = playback.playbackState.value
        when (command) {
            WidgetTransport.Next -> playback.skipNext()
            WidgetTransport.Toggle -> if (before.playWhenReady) playback.pause() else playback.resume()
            WidgetTransport.Resume -> playback.resume()
        }
        // Stay (invisibly) until the player shows the change: Spotify sends it over this Activity's connection.
        withTimeoutOrNull(EFFECT_TIMEOUT_MS) {
            playback.playbackState.first { now ->
                now.currentTrack?.id != before.currentTrack?.id || now.playWhenReady != before.playWhenReady
            }
        }
        return true
    }

    /** Plays the queue the user stopped in from the song and spot; without a resume point, the latest play. */
    private suspend fun resumeWhereStopped(playback: PlaybackManager): Boolean {
        val repository = yoinContainer.repository
        val source = repository.awaitActiveSource(SOURCE_TIMEOUT_MS) ?: return false
        val point = WidgetResumeStore(this).read(repository.currentProfileId())
        if (point == null || point.provider != source.id) {
            val latest = WidgetData.playItems(this, limit = 1).firstOrNull() ?: return false
            if (latest.entity == WidgetEntity.ARTIST) return false
            return startPlayback(latest.entity, latest.id)
        }
        val tracks = readQueue(source, point)
        val start = widgetResumeStart(point, tracks) ?: return false
        val wanted = tracks[start.index].id
        playback.play(
            tracks = tracks,
            startIndex = start.index,
            source = source,
            activityContext = point.activityContext(),
            explicitStart = true,
            startPositionMs = start.positionMs,
        )
        val spotify = wanted.provider == MediaId.PROVIDER_SPOTIFY
        val outcome = withTimeoutOrNull(PLAY_TIMEOUT_MS) {
            playback.playbackState.first { state ->
                val aboutWanted = state.currentTrack?.id == wanted || state.pendingTrack?.id == wanted
                aboutWanted && (state.isPlaying || state.connectionPhase == ConnectionPhase.Error)
            }
        }
        // Spotify starts a song from its top: move to the spot once it plays (as a Continue On hand-off does).
        if (spotify && start.positionMs > 0L && outcome?.connectionPhase == ConnectionPhase.Ready) {
            playback.seekTo(start.positionMs)
        }
        return outcome != null && outcome.connectionPhase != ConnectionPhase.Error
    }

    /** The point's album / playlist / Liked Songs read again; else the song alone. */
    private suspend fun readQueue(source: MusicSource, point: WidgetResumePoint): List<Track> {
        val repository = yoinContainer.repository
        val contextId = point.contextId?.takeIf(String::isNotBlank)
            ?.let { MediaId(point.provider, rawContextId(it, point.provider)) }
        val whole = runCatching {
            when (point.context) {
                WidgetResumePoint.Kind.Album -> contextId?.let { repository.getAlbum(it)?.tracks }
                WidgetResumePoint.Kind.Playlist -> contextId?.let {
                    source.library().getPlaylistInFull(it)?.tracks ?: repository.getPlaylist(it)?.tracks
                }
                WidgetResumePoint.Kind.LikedSongs -> repository.getStarred().tracks
                WidgetResumePoint.Kind.Artist, WidgetResumePoint.Kind.None -> null
            }
        }.onFailure { if (it is CancellationException) throw it }.getOrNull().orEmpty()
        if (whole.isNotEmpty()) return whole
        val track = point.track ?: return emptyList()
        return listOfNotNull(
            runCatching { source.library().getTrack(track) }.onFailure { if (it is CancellationException) throw it }.getOrNull(),
        )
    }

    private suspend fun startPlayback(entity: WidgetEntity, id: MediaId): Boolean {
        val container = yoinContainer
        val repository = container.repository
        val source = repository.awaitActiveSource(SOURCE_TIMEOUT_MS) ?: return false
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val subtitle = intent.getStringExtra(EXTRA_SUBTITLE)?.takeIf { it.isNotBlank() }
        val (tracks: List<Track>, context: ActivityContext) = when (entity) {
            WidgetEntity.ALBUM -> {
                val album = runCatching { repository.getAlbum(id) }.getOrNull() ?: return false
                album.tracks to ActivityContext.Album(
                    albumId = id.toString(),
                    albumName = album.name.ifBlank { title },
                    artistName = album.artist ?: subtitle,
                    artistId = album.artistId?.toString(),
                    coverArtId = CoverRef.toStorageKey(album.coverArt),
                )
            }
            WidgetEntity.PLAYLIST -> {
                val playlist = runCatching { repository.getPlaylist(id) }.getOrNull() ?: return false
                playlist.tracks to ActivityContext.Playlist(
                    playlistId = id.toString(),
                    playlistName = playlist.name.ifBlank { title },
                    owner = playlist.owner?.takeIf { it.isNotBlank() },
                    coverArtId = CoverRef.toStorageKey(playlist.coverArt),
                )
            }
            WidgetEntity.ARTIST -> return false
        }
        if (tracks.isEmpty()) return false
        val playback = container.playbackManager
        // The widget picks no song: an Apple Music import first in line gives way to the next that plays, and
        // that song is the one to wait for.
        val wanted = playableQueue(tracks, startIndex = 0, explicitStart = false).let { it.tracks[it.startIndex].id }
        playback.play(
            tracks = tracks,
            startIndex = 0,
            source = source,
            activityContext = context,
            explicitStart = false
        )
        // Stay (invisibly) until the REQUESTED track plays — Spotify needs this Activity as its App Remote host
        // meanwhile. Only states about that track count: something already playing (or an old error) must not
        // end the wait before the request lands. An error or a timeout falls back to the detail page.
        val outcome = withTimeoutOrNull(PLAY_TIMEOUT_MS) {
            playback.playbackState.first { state ->
                val aboutWanted = state.currentTrack?.id == wanted || state.pendingTrack?.id == wanted
                aboutWanted && (state.isPlaying || state.connectionPhase == ConnectionPhase.Error)
            }
        }
        return outcome != null && outcome.connectionPhase != ConnectionPhase.Error
    }

    private fun finishQuietly() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    companion object {
        const val EXTRA_TITLE = "widget_title"
        const val EXTRA_SUBTITLE = "widget_subtitle"
        private const val TAG = "WidgetPlayActivity"
        private const val SOURCE_TIMEOUT_MS = 8_000L
        private const val PLAY_TIMEOUT_MS = 8_000L
        private const val CONNECT_TIMEOUT_MS = 6_000L
        private const val EFFECT_TIMEOUT_MS = 3_000L
    }
}
