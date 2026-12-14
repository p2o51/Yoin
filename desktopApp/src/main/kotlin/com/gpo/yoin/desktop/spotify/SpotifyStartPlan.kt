package com.gpo.yoin.desktop.spotify

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.PlayContext
import com.gpo.yoin.desktop.player.PlayMode

/*
 * How a Yoin queue starts on Spotify (`PUT /me/player/play`), ported from Android's `player/SpotifyStartPlan.kt`
 * and `player/StartWindow.kt`: the album / playlist / Liked Songs context first, then the plain list.
 */

sealed interface SpotifyStartAttempt {
    /** An album, playlist or Liked Songs context, starting at [offsetUri] or [offsetPosition]. */
    data class Context(val contextUri: String, val offsetUri: String? = null, val offsetPosition: Int? = null) : SpotifyStartAttempt

    /** A plain list, played as a temporary context. */
    data class Tracks(val uris: List<String>, val offsetPosition: Int) : SpotifyStartAttempt
}

/** Liked Songs as a start context (Android: `spotify:user:<id>:collection` + a uri offset doesn't start). */
const val SPOTIFY_LIKED_SONGS_CONTEXT_URI = "spotify:collection:tracks"
const val SPOTIFY_START_MAX_URIS = 100
const val SPOTIFY_START_HISTORY = 20

/** A Spotify track's URI; Mac Spotify tracks carry it as their id. */
fun DesktopTrack.spotifyUri(): String? = id.takeIf { source == DesktopSource.SPOTIFY_CONNECT && it.startsWith("spotify:track:") }

/**
 * The part of a [size]-long list a start at [startIndex] hands Spotify: at most [SPOTIFY_START_MAX_URIS], keeping up
 * to [SPOTIFY_START_HISTORY] before the start (Android `startWindow`). Empty when [startIndex] isn't in the list.
 */
fun startWindow(size: Int, startIndex: Int): IntRange {
    if (startIndex !in 0 until size) return IntRange.EMPTY
    val from = (startIndex - SPOTIFY_START_HISTORY).coerceIn(0, maxOf(0, size - SPOTIFY_START_MAX_URIS))
    return from until minOf(size, from + SPOTIFY_START_MAX_URIS)
}

/**
 * The starts to try for [tracks] from [startIndex], best first (Android `spotifyStartAttempts`): an album at the
 * tapped song's URI; a playlist at the raw offset Yoin can prove ([playlistOffset]; playlists may repeat a song),
 * else the URI; Liked Songs as `spotify:collection:tracks`; then the plain list's [startWindow]. Artist pages and
 * other lists play as the plain list (Spotify's artist context is its own order). Empty when the start isn't Spotify's.
 */
fun spotifyStartAttempts(
    context: PlayContext?,
    tracks: List<DesktopTrack>,
    startIndex: Int,
    playlistOffset: (playlistId: String, visibleIndex: Int) -> Int? = { _, _ -> null },
): List<SpotifyStartAttempt> {
    val startUri = tracks.getOrNull(startIndex)?.spotifyUri() ?: return emptyList()
    val window = startWindow(tracks.size, startIndex)
    val list = tracks.slice(window).map { it.spotifyUri() }
        .takeIf { uris -> uris.all { it != null } }
        ?.let { SpotifyStartAttempt.Tracks(it.filterNotNull(), startIndex - window.first) }
    val ctx = when (context) {
        is PlayContext.Album -> SpotifyStartAttempt.Context("spotify:album:${context.id}", offsetUri = startUri)
        is PlayContext.Playlist -> playlistOffset(context.id, startIndex).let { pos ->
            SpotifyStartAttempt.Context("spotify:playlist:${context.id}", offsetUri = startUri.takeIf { pos == null }, offsetPosition = pos)
        }
        PlayContext.LikedSongs -> SpotifyStartAttempt.Context(SPOTIFY_LIKED_SONGS_CONTEXT_URI, offsetUri = startUri)
        null -> null
    }
    return listOfNotNull(ctx, list)
}

/** Yoin's play mode as Spotify's two settings (Android `PlayMode.repeatMode` → "track" / "context" / "off"). */
fun PlayMode.spotifyRepeat(): String = when {
    repeatOne -> "track"
    this == PlayMode.REPEAT_OFF -> "off"
    else -> "context"
}

/** Spotify's shuffle + repeat as the Mac's modes (shuffle with repeat off has no Mac mode: shuffle). */
fun playModeOf(shuffle: Boolean, repeat: String): PlayMode = when {
    shuffle && repeat == "track" -> PlayMode.SHUFFLE_REPEAT_ONE
    shuffle -> PlayMode.SHUFFLE
    repeat == "track" -> PlayMode.REPEAT_ONE
    repeat == "off" -> PlayMode.REPEAT_OFF
    else -> PlayMode.REPEAT_ALL
}
