package com.gpo.yoin.desktop.player

import kotlinx.coroutines.flow.StateFlow

/** Where a track plays from on the Mac. */
enum class DesktopSource { APPLE_MUSIC, SUBSONIC, SPOTIFY_CONNECT }

/** One playable item. [id] is the service's own id (Apple Music catalog/library id, Subsonic song id, Spotify URI). */
data class DesktopTrack(
    val id: String,
    val source: DesktopSource,
    val title: String,
    val artist: String,
    val album: String? = null,
    val coverUrl: String? = null,
    val durationMs: Long? = null,
    /** Subsonic: a ready stream URL (auth params included); null for other sources. */
    val streamUrl: String? = null,
)

data class DesktopPlaybackState(
    val queue: List<DesktopTrack> = emptyList(),
    val index: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0,
    /** Monotonic ms (System.nanoTime()/1e6) when [positionMs] was sampled; UI extrapolates while playing. */
    val positionSampledAtMs: Long = 0,
    val durationMs: Long? = null,
    val error: String? = null,
) {
    val current: DesktopTrack? get() = queue.getOrNull(index)
}

/**
 * The Mac player the UI talks to. Implementations: the Swift bridge (MusicKit ApplicationMusicPlayer for
 * Apple Music, AVQueuePlayer for Subsonic streams, system Now Playing + media keys), and FakeDesktopPlayer
 * for previews and tests. All calls return immediately; state arrives through [state].
 */
interface DesktopPlayer {
    val state: StateFlow<DesktopPlaybackState>
    fun play(queue: List<DesktopTrack>, startIndex: Int = 0, positionMs: Long = 0)
    fun pause()
    fun resume()
    fun togglePlayPause()
    fun next()
    fun previous()
    fun seekTo(positionMs: Long)
    fun setVolume(volume: Float)
    fun release()
}
