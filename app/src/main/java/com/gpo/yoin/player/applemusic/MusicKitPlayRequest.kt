package com.gpo.yoin.player.applemusic

/**
 * Tracks an in-flight play or pause command until MusicKit catches up.
 *
 * `play()` / `pause()` return asynchronously before MusicKit updates its own
 * playback state, while MediaSession publishes player state immediately after
 * each command. Publishing the requested `playWhenReady` until MusicKit reports
 * the matching state (or [clear] is called) prevents a transient new → old → new
 * flip in the transport UI. When a quick reversal matches MusicKit's stale state,
 * the request waits for the first command to depart before retiring so a late
 * callback cannot undo the user's second tap.
 */
internal class MusicKitPlayRequest {
    private var wanted: Boolean? = null
    private var waitingForDeparture = false

    val pending: Boolean get() = wanted != null

    /** A reversal must outlive the previous command's late answer, even if the current state matches. */
    fun request(play: Boolean, musicKitPlaying: Boolean) {
        waitingForDeparture = (waitingForDeparture && wanted == play) ||
            (wanted != null && wanted != play && play == musicKitPlaying)
        wanted = play.takeIf { it != musicKitPlaying || waitingForDeparture }
    }

    /**
     * The playWhenReady to publish while MusicKit reports [musicKitPlaying]:
     * the request until MusicKit reaches it, MusicKit's own state after that.
     */
    fun resolve(musicKitPlaying: Boolean): Boolean {
        if (waitingForDeparture && wanted != musicKitPlaying) waitingForDeparture = false
        if (!waitingForDeparture && wanted == musicKitPlaying) wanted = null
        return wanted ?: musicKitPlaying
    }

    fun clear() {
        wanted = null
        waitingForDeparture = false
    }
}
