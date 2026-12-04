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
    /** One stable id per [queue] entry, same order ([QueueEntry.id]); empty from a player that has none. */
    val entryIds: List<Long> = emptyList(),
    /** Ids of the entries the user added with Play next / Add to queue (Android's `userQueued`). */
    val queued: Set<Long> = emptySet(),
    /**
     * Whether queue entries can be removed, moved or cleared. Spotify plays its own queue and only takes
     * additions (Android: read only), so a Spotify Connect queue shows without those keys.
     */
    val queueEditable: Boolean = true,
    /** Spotify Connect: the device that plays (the Spotify app on this Mac or elsewhere, a speaker); null for this Mac's own player. */
    val playingOn: String? = null,
) {
    val current: DesktopTrack? get() = queue.getOrNull(index)

    /** The entry id at [i], or a stand-in from the index when the player gave none. */
    fun entryId(i: Int): Long = entryIds.getOrNull(i) ?: -1L - i

    fun isQueued(i: Int): Boolean = entryIds.getOrNull(i)?.let { it in queued } == true
}

/**
 * What a queue was started from (Android's `ActivityContext`): Spotify starts that album, playlist or Liked
 * Songs as its context, so its own "playing from" and what it plays after the list match; null = a plain list.
 */
sealed interface PlayContext {
    data class Album(val id: String) : PlayContext
    data class Playlist(val id: String) : PlayContext
    data object LikedSongs : PlayContext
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

    /** [play] from an album, playlist or Liked Songs ([PlayContext]); players that don't need it just play the list. */
    fun play(queue: List<DesktopTrack>, startIndex: Int, positionMs: Long, context: PlayContext?) = play(queue, startIndex, positionMs)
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

    // Queue editing, with Android's rules (PlayQueue): what plays now never changes and keeps playing.

    /** Puts [tracks] right after the current track (several in a row: the last one added plays first). */
    fun playNext(tracks: List<DesktopTrack>)

    /** Puts [tracks] after the songs already added with Play next / Add to queue, before the rest of the queue. */
    fun addToQueue(tracks: List<DesktopTrack>)

    /** Takes queue entry [index] out; not the current one. */
    fun removeAt(index: Int)

    /** Moves upcoming entry [from] so it ends at [to] (also upcoming); not while shuffled. */
    fun move(from: Int, to: Int)

    /** Takes out every user-added entry still to play (Android's "Clear" in Next in queue). */
    fun clearQueued()

    /** Plays queue entry [index] from its start. */
    fun skipToIndex(index: Int)

    fun release()
}
