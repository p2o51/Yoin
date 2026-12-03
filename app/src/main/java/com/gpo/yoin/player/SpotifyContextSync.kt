package com.gpo.yoin.player

import android.os.SystemClock
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext

/**
 * Reconciles the displayed "playing from" [ActivityContext] with App Remote's
 * independent `PlayerState` and `PlayerContext` subscriptions. Each call returns
 * the updated context to display, or null to keep the current one.
 * Owned by [PlaybackManager] on the main thread.
 *
 * State transitions:
 * - **Unconfirmed Yoin start**: ignores incoming reports until Spotify plays the
 *   requested start track (or a relinked copy via [isSameSongAs]), preventing
 *   pre-start state from overwriting the new context. Gives up and follows
 *   Spotify after [SPOTIFY_START_CONFIRM_TIMEOUT_MS] or
 *   [SPOTIFY_START_OVERRIDE_SONGS] distinct non-start tracks.
 * - **Confirmed Yoin start**: preserves Yoin's context while playback stays on
 *   the mirrored queue (unnamed `uris` starts never replace Yoin's label; Liked
 *   Songs stays anchored while Spotify reports a Liked Songs collection URI).
 *   A track outside the mirrored queue switches to following Spotify.
 * - **Disconnect / conflicting album**: marks the last reported context stale
 *   and defers history recording ([settled] = false) until a fresh `PlayerContext`
 *   arrives or [SPOTIFY_CONTEXT_REPORT_GRACE_MS] elapses ([onReportOverdue]).
 *   Only a known conflicting Spotify album ID invalidates an existing album
 *   report; missing album metadata and playlist reports do not.
 */
internal class SpotifyContextSync(private val clock: () -> Long = SystemClock::elapsedRealtime) {

    /** The context a Yoin play set, while Spotify plays its queue; null while following Spotify. */
    private var yoinContext: ActivityContext? = null

    /** The song the start started: until Spotify plays it, what it reports is from before the start. */
    private var startTrack: Track? = null

    /** Spotify has played [startTrack] since the start. */
    private var confirmed = false

    /** What Spotify last said it plays from, on this connection; null once it drops. */
    private var reported: SpotifyPlaybackContext? = null

    /** The last report was invalidated by a dropped connection or a conflicting album. */
    private var reportStale = false

    /** A song needs fresh context after a disconnect or an explicit conflict with the old album. */
    private var takeoverPending = false

    /** While unconfirmed: when Spotify was first heard on this connection ([clock]), and the songs other than [startTrack]. */
    private var firstHeardAtMs: Long? = null
    private val strangers = HashSet<MediaId>()

    /** No Yoin play's context stands: Spotify plays what the user picked there ([followSpotify]). */
    val followingSpotify: Boolean
        get() = yoinContext == null

    /** Waiting for Spotify's fresh PlayerContext to say whether it moved on ([onReportOverdue] if none). */
    val awaitingReport: Boolean
        get() = takeoverPending

    /**
     * The song Spotify plays now may be recorded under the context shown: not while a Yoin start
     * is unconfirmed (the song Spotify played before the start isn't one of the album or artist
     * Yoin started), nor while a song outside Yoin's queue waits for Spotify's word.
     */
    val settled: Boolean
        get() = !takeoverPending && (yoinContext == null || confirmed)

    /** A Yoin play set [context] and handed Spotify (or a local player) its queue, starting at [startTrack]. */
    fun onYoinStart(context: ActivityContext, startTrack: Track) {
        yoinContext = context
        this.startTrack = startTrack
        confirmed = false
        takeoverPending = false
        firstHeardAtMs = null
        strangers.clear()
    }

    /** Playback Spotify started on its own was adopted: its context is Spotify's to name. */
    fun followSpotify() {
        yoinContext = null
        startTrack = null
        confirmed = false
        takeoverPending = false
    }

    /** The App Remote connection dropped (host stopped, an error): Spotify may move on unheard. */
    fun onDisconnected() {
        reported = null
        reportStale = true
        // A start still queued for the next connection lands then: its wait starts over.
        firstHeardAtMs = null
    }

    /** Spotify reported playing [track] while Yoin mirrors [queue] for it. */
    fun onPlayerState(current: ActivityContext, track: Track?, queue: List<Track>): ActivityContext? {
        track ?: return null
        val yoin = yoinContext
        if (yoin == null) {
            awaitConflictingAlbum(track)
            if (reportStale) takeoverPending = true
            return null
        }
        if (!confirmed && startTrack?.isSameSongAs(track) == true) {
            confirmed = true
            takeoverPending = false
            // Said before the start landed: about what Spotify played before, unless it
            // already names Yoin's own album, playlist or Liked Songs.
            if (!reported.names(yoin)) reported = null
            return null
        }
        if (confirmed && queue.any { queued -> queued.isSameSongAs(track) }) {
            // Back on Yoin's queue: whatever played outside it is no question any more.
            takeoverPending = false
            return null
        }
        // A song from before the start, still playing while the start lands: one outside Yoin's
        // queue, or another of its songs (the album's row above the one tapped).
        if (!confirmed && !startOverriddenBy(track)) return null
        // The subscriptions are independent even without a disconnect: an external song can
        // arrive before its new context. A known different album disproves the old report.
        if (confirmed) awaitConflictingAlbum(track)
        // What Spotify said before the connection dropped is void: its fresh word decides.
        if (reportStale) {
            takeoverPending = true
            return null
        }
        return movedOn(current, yoin)
    }

    /** Spotify reported playing from [context] (App Remote's PlayerContext). */
    fun onReported(current: ActivityContext, context: SpotifyPlaybackContext?): ActivityContext? {
        reported = context
        reportStale = false
        val yoin = yoinContext
        if (takeoverPending) {
            takeoverPending = false
            if (yoin != null) return movedOn(current, yoin)
        }
        val next = when {
            yoin == null -> deriveSpotifyActivityContext(context) ?: ActivityContext.None
            !confirmed -> return null
            else -> deriveSpotifyActivityContext(context)?.takeUnless { it.namesSameAs(yoin) } ?: yoin
        }
        return next.takeUnless { it.namesSameAs(current) }
    }

    /**
     * [track], not the start's song, plays while the start is unconfirmed: whether Spotify has
     * long since moved past the start ([SPOTIFY_START_CONFIRM_TIMEOUT_MS] after it was first heard
     * on this connection, or the [SPOTIFY_START_OVERRIDE_SONGS]th such song).
     */
    private fun startOverriddenBy(track: Track): Boolean {
        val now = clock()
        val heardAt = firstHeardAtMs ?: now.also { firstHeardAtMs = it }
        strangers += track.id
        return now - heardAt >= SPOTIFY_START_CONFIRM_TIMEOUT_MS || strangers.size >= SPOTIFY_START_OVERRIDE_SONGS
    }

    /**
     * No PlayerContext came [SPOTIFY_CONTEXT_REPORT_GRACE_MS] after a song needed a fresh
     * report: Spotify plays from somewhere it doesn't name.
     */
    fun onReportOverdue(current: ActivityContext): ActivityContext? {
        val yoin = yoinContext
        if (!takeoverPending) return null
        takeoverPending = false
        reportStale = false
        reported = null
        return if (yoin != null) movedOn(current, yoin) else ActivityContext.None.takeUnless { it == current }
    }

    /** Only album identity can disprove an old album report; playlists and missing metadata cannot. */
    private fun awaitConflictingAlbum(track: Track) {
        val album = track.albumId?.takeIf { it.provider == MediaId.PROVIDER_SPOTIFY && it.rawId.isNotBlank() } ?: return
        val reportedAlbum = (deriveSpotifyActivityContext(reported) as? ActivityContext.Album)
            ?.albumId?.let(::spotifyRawId) ?: return
        if (album.rawId == reportedAlbum) return
        reported = null
        reportStale = true
        takeoverPending = true
    }

    /**
     * Spotify played a song outside Yoin's queue after the start was confirmed, or any song but
     * the start's long after an unconfirmed one: unless it still plays from [yoin] past the songs
     * Yoin mirrors (Liked Songs), the context follows Spotify.
     */
    private fun movedOn(current: ActivityContext, yoin: ActivityContext): ActivityContext? {
        // Past Yoin's window of Liked Songs, still in the collection Yoin started.
        if (yoin is ActivityContext.LikedSongs && reported.names(yoin)) {
            confirmed = true
            return null
        }
        followSpotify()
        val next = deriveSpotifyActivityContext(reported) ?: ActivityContext.None
        return next.takeUnless { it.namesSameAs(current) }
    }
}

/** How long a fresh connection's PlayerContext may trail its PlayerState ([SpotifyContextSync.onReportOverdue]). */
internal const val SPOTIFY_CONTEXT_REPORT_GRACE_MS = 2_000L

/**
 * How long an unconfirmed start may wait for Spotify to play its song, from when Spotify was
 * first heard on the connection: a Web API start (and its App Remote fallback) lands well within it.
 */
internal const val SPOTIFY_START_CONFIRM_TIMEOUT_MS = 15_000L

/**
 * Songs other than its own an unconfirmed start sees before it gives up: the one Spotify played
 * before the start, and the next if it ended while the start was landing, are no proof yet.
 */
internal const val SPOTIFY_START_OVERRIDE_SONGS = 3

/**
 * Spotify's report names [yoin]: the same album or playlist, or (Yoin's Liked Songs) the user's
 * collection, which Spotify calls by more than one uri.
 */
private fun SpotifyPlaybackContext?.names(yoin: ActivityContext): Boolean =
    deriveSpotifyActivityContext(this)?.namesSameAs(yoin) == true ||
        (yoin is ActivityContext.LikedSongs && isSpotifyLikedSongsUri(this?.uri))

/**
 * Spotify's Liked Songs collection: `spotify:collection:tracks` (what Yoin starts), and the forms
 * Spotify reports back, `spotify:collection`, `spotify:user:<id>:collection` and
 * `spotify:user:<id>:collection:tracks`. Not a collection's other shelves (episodes, an artist's
 * liked songs).
 */
internal fun isSpotifyLikedSongsUri(uri: String?): Boolean {
    val parts = uri?.trim()?.split(':') ?: return false
    if (parts.firstOrNull() != "spotify") return false
    val rest = if (parts.getOrNull(1) == "user") {
        if (parts.getOrNull(2).isNullOrBlank()) return false
        parts.drop(3)
    } else {
        parts.drop(1)
    }
    return rest == listOf("collection") || rest == listOf("collection", "tracks")
}

/** The same song: the same id, or (a relinked copy) the same title and artist. */
internal fun Track.isSameSongAs(other: Track): Boolean {
    if (id == other.id) return true
    val title = title?.takeIf { it.isNotBlank() } ?: return false
    val artist = artist?.takeIf { it.isNotBlank() } ?: return false
    return title.equals(other.title, ignoreCase = true) && artist.equals(other.artist, ignoreCase = true)
}

/** Map a Spotify "playing from" context to an [ActivityContext]; null if unrecognised. */
internal fun deriveSpotifyActivityContext(context: SpotifyPlaybackContext?): ActivityContext? {
    val uri = context?.uri?.trim().orEmpty()
    val title = context?.title?.takeIf(String::isNotBlank).orEmpty()
    return when {
        uri.startsWith(SPOTIFY_ALBUM_URI_PREFIX) ->
            uri.removePrefix(SPOTIFY_ALBUM_URI_PREFIX).takeIf { it.isNotBlank() }?.let {
                ActivityContext.Album(albumId = MediaId.spotify(it).toString(), albumName = title)
            }
        uri.startsWith(SPOTIFY_PLAYLIST_URI_PREFIX) ->
            uri.removePrefix(SPOTIFY_PLAYLIST_URI_PREFIX).takeIf { it.isNotBlank() }?.let {
                ActivityContext.Playlist(playlistId = MediaId.spotify(it).toString(), playlistName = title)
            }
        else -> null
    }
}

/**
 * Same context: equal, or the same Spotify album or playlist (Spotify's own reading of Yoin's
 * album carries a bare title; Yoin's keeps its artist and cover).
 */
private fun ActivityContext.namesSameAs(other: ActivityContext): Boolean =
    this == other || spotifyContextUri(this)?.let { it == spotifyContextUri(other) } == true

/** URI of the Spotify album / playlist an [ActivityContext] names, to compare against Spotify's. */
private fun spotifyContextUri(context: ActivityContext): String? = when (context) {
    is ActivityContext.Album -> spotifyRawId(context.albumId)?.let { "$SPOTIFY_ALBUM_URI_PREFIX$it" }
    is ActivityContext.Playlist -> spotifyRawId(context.playlistId)?.let { "$SPOTIFY_PLAYLIST_URI_PREFIX$it" }
    else -> null
}

private fun spotifyRawId(id: String): String? =
    MediaId.parseOrNull(id)?.takeIf { it.provider == MediaId.PROVIDER_SPOTIFY }?.rawId

private const val SPOTIFY_ALBUM_URI_PREFIX = "spotify:album:"
private const val SPOTIFY_PLAYLIST_URI_PREFIX = "spotify:playlist:"
