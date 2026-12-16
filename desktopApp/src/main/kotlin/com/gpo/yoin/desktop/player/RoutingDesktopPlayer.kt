package com.gpo.yoin.desktop.player

import com.gpo.yoin.desktop.spotify.SpotifyConnectPlayer
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The player the app talks to: this Mac's own [local] player (MusicKit, AVQueuePlayer) and Spotify Connect
 * ([spotify]), as Android's `PlaybackManager` routes a Spotify `ExternalController` to its remote player. A queue
 * whose first song is Spotify's goes to Spotify; any other goes to the local player, and Spotify — if Yoin had
 * it playing — is paused first. While the local player has nothing loaded, what Spotify plays (started in the
 * Spotify app, say) shows. Queue additions go where their songs play.
 */
class RoutingDesktopPlayer(val local: DesktopPlayer, val spotify: SpotifyConnectPlayer) : DesktopPlayer {
    private enum class Backend { LOCAL, SPOTIFY }

    private val active = MutableStateFlow(Backend.LOCAL)

    private fun spotifyShows(a: Backend = active.value, l: DesktopPlaybackState = local.state.value, s: DesktopPlaybackState = spotify.state.value) =
        a == Backend.SPOTIFY || (l.current == null && s.current != null)

    /** Spotify drives the bar now. */
    val onSpotify: Boolean get() = spotifyShows()

    @OptIn(ExperimentalForInheritanceCoroutinesApi::class)
    override val state: StateFlow<DesktopPlaybackState> = object : StateFlow<DesktopPlaybackState> {
        override val value: DesktopPlaybackState get() = if (spotifyShows()) spotify.state.value else local.state.value
        override val replayCache: List<DesktopPlaybackState> get() = listOf(value)
        override suspend fun collect(collector: FlowCollector<DesktopPlaybackState>): Nothing {
            combine(active, local.state, spotify.state) { a, l, s -> if (spotifyShows(a, l, s)) s else l }
                .distinctUntilChanged()
                .collect(collector)
            awaitCancellation()
        }
    }

    private val target: DesktopPlayer get() = if (spotifyShows()) spotify else local

    override fun play(queue: List<DesktopTrack>, startIndex: Int, positionMs: Long) = play(queue, startIndex, positionMs, null)

    override fun play(queue: List<DesktopTrack>, startIndex: Int, positionMs: Long, context: PlayContext?) {
        val start = queue.getOrNull(startIndex)
        if (start?.source == DesktopSource.SPOTIFY_CONNECT) {
            if (local.state.value.isPlaying) local.pause()
            active.value = Backend.SPOTIFY
            spotify.play(queue, startIndex, positionMs, context)
        } else {
            if (spotify.state.value.isPlaying && spotifyShows()) spotify.pause()
            active.value = Backend.LOCAL
            local.play(queue, startIndex, positionMs, context)
        }
    }

    override fun pause() = target.pause()
    override fun resume() = target.resume()
    override fun togglePlayPause() = target.togglePlayPause()
    override fun next() = target.next()
    override fun previous() = target.previous()
    override fun seekTo(positionMs: Long) = target.seekTo(positionMs)
    override fun setVolume(volume: Float) = target.setVolume(volume)

    /** The mode is the app's: the local player keeps it, and Spotify gets it while it plays (Android `applyPlayMode`). */
    override fun setPlayMode(mode: PlayMode) {
        local.setPlayMode(mode)
        spotify.setPlayMode(mode)
    }

    override fun playNext(tracks: List<DesktopTrack>) = queueTo(tracks).playNext(tracks)
    override fun addToQueue(tracks: List<DesktopTrack>) = queueTo(tracks).addToQueue(tracks)

    /** Spotify songs go to Spotify's queue, the others to this Mac's player. */
    private fun queueTo(tracks: List<DesktopTrack>): DesktopPlayer =
        if (tracks.firstOrNull()?.source == DesktopSource.SPOTIFY_CONNECT) spotify else local

    override fun removeAt(index: Int) = target.removeAt(index)
    override fun move(from: Int, to: Int) = target.move(from, to)
    override fun clearQueued() = target.clearQueued()
    override fun skipToIndex(index: Int) = target.skipToIndex(index)

    /** Subsonic streams play on this Mac's player only. */
    override fun setStreamQuality(quality: com.gpo.yoin.shared.data.StreamQuality) = local.setStreamQuality(quality)
    override fun setReplayGainMode(mode: ReplayGainMode) = local.setReplayGainMode(mode)
    override fun setLocalAudio(local: LocalAudio?) = this.local.setLocalAudio(local)

    override val notices: kotlinx.coroutines.flow.Flow<PlayerNotice> get() = local.notices

    /** Spotify stopped being the account: back to this Mac's player. */
    fun leaveSpotify() {
        active.value = Backend.LOCAL
    }

    override fun release() {
        local.release()
        spotify.release()
    }
}
