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
    /** Subsonic: a ready stream URL for the file as it is (auth params included); null for other sources. */
    val streamUrl: String? = null,
    /** Subsonic: the file's suffix ("flac", "opus") and type, which decide whether AVFoundation plays it ([MacStreams]). */
    val suffix: String? = null,
    val contentType: String? = null,
    /** Subsonic: the file's bit rate as the server lists it (kbps); null when unknown. */
    val bitRateKbps: Int? = null,
    /** Subsonic: the song's ReplayGain tags (OpenSubsonic `replayGain`), for Settings › Volume leveling; null untagged. */
    val replayGain: TrackReplayGain? = null,
)

/**
 * This song with what it lacks (a name, its cover, its length) from [known], the same song as its service tells it. What
 * is there stays, and so do the id and the stream: nothing is loaded again.
 */
fun DesktopTrack.filled(known: DesktopTrack): DesktopTrack = copy(
    title = title.ifBlank { known.title },
    artist = artist.ifBlank { known.artist },
    album = album?.ifBlank { null } ?: known.album,
    coverUrl = coverUrl ?: known.coverUrl,
    durationMs = durationMs?.takeIf { it > 0 } ?: known.durationMs,
)

/** What the player tells the user about by itself (a toast), apart from its state. */
sealed interface PlayerNotice {
    /**
     * [track] couldn't be played and the player moved on to the next song. [restricted]: the Apple Music account's
     * content restrictions (explicit content blocked) held it back; [unavailableIn]: the Apple Music storefront ("jp")
     * whose catalog doesn't have it. The toast says which.
     */
    data class Skipped(val track: DesktopTrack, val restricted: Boolean = false, val unavailableIn: String? = null) : PlayerNotice

    /** [failures] songs in a row couldn't be played: the player stopped at [track] (the reasons as for [Skipped]). */
    data class Stopped(
        val track: DesktopTrack,
        val failures: Int,
        val restricted: Boolean = false,
        val unavailableIn: String? = null,
    ) : PlayerNotice

    /** The stream dropped (no network, the Mac woke up): the song carries on from where it was once it's back. */
    data class Reconnecting(val track: DesktopTrack) : PlayerNotice
}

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
    /**
     * Counts plays of the current entry: bumped when the same entry starts again from its start (repeat one, a
     * one-song queue looping, skipping to the song that plays), so play reporting counts a repeat as a new play.
     */
    val playSerial: Long = 0,
    /** The stream dropped and the player is waiting to carry on from [positionMs] (it tries again by itself). */
    val reconnecting: Boolean = false,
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
 * Shuffle × repeat, as on Android (`player/PlayMode.kt`): the bar's shuffle key and repeat key (YOI-153) and the
 * menu bar's Shuffle / Repeat each change one axis (`YoinApp.toggleShuffle`, `YoinApp.cycleRepeat`). Shuffle always
 * loops. [REPEAT_OFF] (play to the end and stop) is the player's own default until the app applies the saved mode.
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

    /**
     * What the queued songs lack, from [known] by [com.gpo.yoin.desktop.data.trackKey] ([DesktopTrack.filled]). The
     * entries stay the same ones and the sound goes on; only what is shown changes.
     */
    fun fill(known: Map<String, DesktopTrack>) {}

    /**
     * Settings › Streaming quality for Subsonic songs ([MacStreams]); applies from the next song that loads.
     * Players without streams of their own ignore it.
     */
    fun setStreamQuality(quality: com.gpo.yoin.shared.data.StreamQuality) {}

    /** Settings › Volume leveling: applies at once, to the song playing too (the AV player; others level themselves). */
    fun setReplayGainMode(mode: ReplayGainMode) {}

    /** Downloads and the audio cache: songs kept on this computer play from their file (from the next song that loads). */
    fun setLocalAudio(local: LocalAudio?) {}

    /**
     * Media keys, Now Playing and the Windows media flyout reach this player first; [handler] sees each command before
     * it does and takes it by returning true (a DLNA speaker plays: the keys drive it, never this computer's audio).
     * Players without system controls ignore it.
     */
    fun interceptRemoteCommands(handler: ((command: RemoteCommand, positionMs: Long) -> Boolean)?) {}

    /** What the player says by itself (a song skipped after an error, a stream reconnecting). */
    val notices: kotlinx.coroutines.flow.Flow<PlayerNotice> get() = kotlinx.coroutines.flow.emptyFlow()

    fun release()
}
