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
    val playMode: PlayMode = PlayMode.REPEAT_OFF,
    /** 0…1, the app's own volume (AVQueuePlayer; Apple Music follows the system volume). */
    val volume: Float = 1f,
) {
    val current: DesktopTrack? get() = queue.getOrNull(index)
}

/**
 * Shuffle × repeat, as on Android (`player/PlayMode.kt`): the bar's one play-mode button steps
 * repeat all → shuffle → shuffle + repeat one → repeat one → repeat all ([next]). [REPEAT_OFF] (play to
 * the end and stop) is the player's own default until the app applies the saved mode.
 */
enum class PlayMode(val shuffle: Boolean, val repeatOne: Boolean) {
    REPEAT_ALL(shuffle = false, repeatOne = false),
    SHUFFLE(shuffle = true, repeatOne = false),
    SHUFFLE_REPEAT_ONE(shuffle = true, repeatOne = true),
    REPEAT_ONE(shuffle = false, repeatOne = true),
    REPEAT_OFF(shuffle = false, repeatOne = false),
    ;

    /** The queue starts over after its last track. */
    val loops: Boolean get() = this != REPEAT_OFF

    /** The mode the play-mode button's next press moves to. */
    fun next(): PlayMode = when (this) {
        REPEAT_ALL -> SHUFFLE
        SHUFFLE -> SHUFFLE_REPEAT_ONE
        SHUFFLE_REPEAT_ONE -> REPEAT_ONE
        REPEAT_ONE, REPEAT_OFF -> REPEAT_ALL
    }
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
    /**
     * Shuffle reorders the queue (the current track first, the rest shuffled; [DesktopPlaybackState.queue] is
     * the play order) and turning it off restores the order it was given in; repeat one plays the current
     * track again at its end; every mode but [PlayMode.REPEAT_OFF] starts the queue over after its last track.
     */
    fun setPlayMode(mode: PlayMode)
    fun release()
}
