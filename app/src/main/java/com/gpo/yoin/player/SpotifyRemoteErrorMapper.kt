package com.gpo.yoin.player

import android.content.res.Resources
import androidx.media3.common.Player
import com.gpo.yoin.R
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.spotify.EXTRA_SPOTIFY_URI_TYPE
import com.gpo.yoin.data.source.spotify.SpotifyAuthException
import com.gpo.yoin.data.source.spotify.spotifyUriType
import com.spotify.android.appremote.api.error.AuthenticationFailedException
import com.spotify.android.appremote.api.error.CouldNotFindSpotifyApp
import com.spotify.android.appremote.api.error.NotLoggedInException
import com.spotify.android.appremote.api.error.OfflineModeException
import com.spotify.android.appremote.api.error.SpotifyDisconnectedException
import com.spotify.android.appremote.api.error.SpotifyRemoteServiceException
import com.spotify.android.appremote.api.error.UnsupportedFeatureVersionException
import com.spotify.android.appremote.api.error.UserNotAuthorizedException
import com.spotify.protocol.client.CallResult
import com.spotify.protocol.types.Empty
import com.spotify.protocol.types.PlayerState
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

internal fun failureFor(error: Throwable, resources: Resources): SpotifyConnectFailure = when (error) {
    is CouldNotFindSpotifyApp -> SpotifyConnectFailure.SpotifyAppMissing
    is UserNotAuthorizedException ->
        userNotAuthorizedFailure(error.message, resources)
    is NotLoggedInException ->
        SpotifyConnectFailure.AuthFailure(
            resources.getString(R.string.player_spotify_log_in),
        )
    is AuthenticationFailedException ->
        SpotifyConnectFailure.AuthFailure(
            resources.getString(R.string.player_spotify_auth_reconnect),
        )
    is OfflineModeException ->
        SpotifyConnectFailure.TransportFailure(
            resources.getString(R.string.player_spotify_offline),
        )
    is UnsupportedFeatureVersionException ->
        SpotifyConnectFailure.TransportFailure(
            resources.getString(R.string.player_spotify_update_app),
        )
    is SpotifyDisconnectedException, is SpotifyRemoteServiceException ->
        SpotifyConnectFailure.TransportFailure(
            error.message ?: resources.getString(R.string.player_spotify_disconnected),
        )
    else -> SpotifyConnectFailure.TransportFailure(
        error.message ?: resources.getString(R.string.player_spotify_unavailable),
    )
}

internal fun contextPlaybackActionFailure(error: Throwable, resources: Resources): SpotifyConnectFailure? =
    when (error) {
        is SpotifyAuthException -> when (error.code) {
            HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> SpotifyConnectFailure.AuthFailure(
                resources.getString(R.string.player_spotify_track_only_fallback),
            )
            else -> null
        }
        else -> null
    }

/** True when the Spotify app failed to answer at all, rather than rejecting for an explicit reason. */
internal fun isUnreachableError(error: Throwable, resources: Resources): Boolean =
    failureFor(error, resources) is SpotifyConnectFailure.TransportFailure &&
        error !is OfflineModeException &&
        error !is UnsupportedFeatureVersionException

internal fun userNotAuthorizedFailure(
    rawMessage: String?,
    resources: Resources? = null,
): SpotifyConnectFailure {
    val normalized = rawMessage.normalizedSpotifyErrorMessage()
    return when {
        normalized?.contains("premium", ignoreCase = true) == true ->
            SpotifyConnectFailure.PremiumRequired

        normalized?.contains("authorization is required", ignoreCase = true) == true ||
            normalized?.contains("auth-flow", ignoreCase = true) == true ||
            normalized?.contains("authorize", ignoreCase = true) == true ->
            SpotifyConnectFailure.AuthFailure(
                resources?.getString(R.string.player_spotify_needs_permission)
                    ?: "Spotify needs permission in the Spotify app. Open Spotify, approve access if prompted, and try again.", // i18n-allow: SpotifyTypedFailureMappingTest and SpotifyAppRemotePlayerMappingTest assert this English
            )

        else -> SpotifyConnectFailure.AuthFailure(
            normalized ?: resources?.getString(R.string.player_spotify_needs_authorization)
                ?: "Spotify needs authorization in the Spotify app. Open Spotify and try again.",
        )
    }
}

internal fun String?.normalizedSpotifyErrorMessage(): String? {
    val raw = this?.trim().orEmpty()
    if (raw.isBlank()) return null
    val embeddedMessage = Regex("\"message\"\\s*:\\s*\"([^\"]+)\"")
        .find(raw)
        ?.groupValues
        ?.getOrNull(1)
    return (embeddedMessage ?: raw)
        .replace("\\\"", "\"")
        .trim()
        .ifBlank { null }
}

internal fun buildErrorSnapshot(
    lastSnapshot: SpotifyRemoteSnapshot,
    failure: SpotifyConnectFailure,
    message: String,
): SpotifyRemoteSnapshot = if (lastSnapshot.observedPlayerState) {
    lastSnapshot.copy(
        connectionPhase = ConnectionPhase.Error,
        connectionErrorMessage = message,
        connectionFailure = failure,
    )
} else {
    SpotifyRemoteSnapshot(
        currentTrack = null,
        pendingTrack = lastSnapshot.pendingTrack,
        queue = lastSnapshot.queue,
        currentIndex = lastSnapshot.currentIndex,
        userQueued = lastSnapshot.userQueued,
        upcoming = lastSnapshot.upcoming,
        foreignIndex = lastSnapshot.foreignIndex,
        connectionPhase = ConnectionPhase.Error,
        connectionErrorMessage = message,
        connectionFailure = failure,
        observedPlayerState = false,
    )
}

internal fun buildSnapshotFromPlayerState(
    playerState: PlayerState,
    lastSnapshot: SpotifyRemoteSnapshot,
    mirror: SpotifyQueueMirror,
    playModeOverride: PlayMode?,
): SpotifyRemoteSnapshot {
    val mirroredQueue = mirror.tracks
    val mappedTrack = playerState.track?.toYoinTrack(mirroredQueue, lastSnapshot.currentTrack)
        ?: lastSnapshot.currentTrack
    val mirrorIndex = mappedTrack?.let(mirror::onPlaying) ?: -1
    val currentTrack = mirroredQueue.getOrNull(mirrorIndex)?.takeIf { it.id == mappedTrack?.id }
        ?: mappedTrack
        ?: lastSnapshot.currentTrack
    val shuffleEnabled = playModeOverride?.shuffle ?: (playerState.playbackOptions?.isShuffling == true)
    val view = mirror.view(currentTrack, shuffleEnabled)
    return lastSnapshot.copy(
        currentTrack = currentTrack,
        pendingTrack = null,
        isPlaying = !playerState.isPaused,
        positionMs = playerState.playbackPosition.coerceAtLeast(0L),
        durationMs = currentTrack?.durationSec?.times(1_000L)
            ?: playerState.track?.duration?.coerceAtLeast(0L)
            ?: lastSnapshot.durationMs,
        repeatMode = playModeOverride?.repeatMode ?: playerState.playbackOptions?.repeatMode ?: Player.REPEAT_MODE_ALL,
        shuffleEnabled = shuffleEnabled,
        connectionPhase = ConnectionPhase.Ready,
        connectionErrorMessage = null,
        observedPlayerState = true,
    ).withView(view)
}

internal fun com.spotify.protocol.types.Track.toYoinTrack(
    mirroredQueue: List<Track>,
    fallbackTrack: Track?,
): Track {
    val fallback = fallbackTrack ?: mirroredQueue.firstOrNull()
    val rawId = uri
        ?.substringAfterLast(':')
        ?.takeIf(String::isNotBlank)
        ?: fallback?.id
            ?.takeIf { it.provider == MediaId.PROVIDER_SPOTIFY }
            ?.rawId
        ?: "spotify-remote-unknown"
    return mirroredQueue.firstOrNull { track ->
        track.id.provider == MediaId.PROVIDER_SPOTIFY && track.id.rawId == rawId
    } ?: fallback?.takeIf { it.id.provider == MediaId.PROVIDER_SPOTIFY && it.id.rawId == rawId } ?: Track(
        id = MediaId.spotify(rawId),
        title = name,
        artist = artists.firstOrNull()?.name ?: artist?.name,
        artistId = (artists.firstOrNull()?.uri ?: artist?.uri)?.substringAfterLast(':')
            ?.takeIf(String::isNotBlank)
            ?.let(MediaId::spotify),
        album = album?.name,
        albumId = album?.uri?.substringAfterLast(':')?.takeIf(String::isNotBlank)?.let(MediaId::spotify),
        coverArt = imageUri?.raw?.takeIf(String::isNotBlank)?.let(::spotifyImageUrlFromProtocolUri)
            ?.let(CoverRef::Url),
        durationSec = (duration / 1_000L).toInt(),
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
        isStarred = false,
        // Preserve episode/local URI kinds so callers never query track library state for them.
        extras = spotifyUriType(uri)?.let { type -> mapOf(EXTRA_SPOTIFY_URI_TYPE to type) }.orEmpty(),
    )
}

internal fun Track.spotifyUri(): String {
    require(id.provider == MediaId.PROVIDER_SPOTIFY) {
        "SpotifyAppRemotePlayer received a non-Spotify track: $id"
    }
    return "spotify:track:${id.rawId}"
}

/** Matches Spotify's market-relinked copy without accepting a paused pre-start state. */
internal fun spotifyPlays(state: PlayerState, track: Track): Boolean {
    if (state.isPaused) return false
    val playing = state.track ?: return false
    if (track.id.provider == MediaId.PROVIDER_SPOTIFY && playing.uri == "spotify:track:${track.id.rawId}") return true
    val title = track.title?.takeIf(String::isNotBlank) ?: return false
    val artist = track.artist?.takeIf(String::isNotBlank) ?: return false
    val playingArtist = playing.artists?.firstOrNull()?.name ?: playing.artist?.name
    return title.equals(playing.name, ignoreCase = true) && artist.equals(playingArtist, ignoreCase = true)
}

/**
 * Converts a Spotify App Remote [com.spotify.protocol.types.ImageUri.raw] value
 * (e.g. `"spotify:image:ab67616d0000b273..."`) into a public CDN URL Coil can fetch directly.
 * Returns null for blank input and passes through existing HTTP(S) URLs unchanged.
 */
internal fun spotifyImageUrlFromProtocolUri(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return null
    if (trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    ) return trimmed
    val imageId = trimmed.substringAfterLast(':').trim()
    if (imageId.isBlank()) return null
    return "https://i.scdn.co/image/$imageId"
}

/** Suspends for a [CallResult]'s payload, returning null if Spotify answers without data. */
internal suspend fun <T> CallResult<T>.awaitData(): T? = suspendCancellableCoroutine { continuation ->
    setResultCallback { data -> continuation.resume(data) }
    setErrorCallback { throwable -> continuation.resumeWithException(throwable) }
    continuation.invokeOnCancellation { cancel() }
}

internal suspend fun CallResult<Empty>.awaitUnit() {
    suspendCancellableCoroutine { continuation ->
        setResultCallback {
            continuation.resume(Unit)
        }
        setErrorCallback { throwable ->
            continuation.resumeWithException(throwable)
        }
        continuation.invokeOnCancellation {
            cancel()
        }
    }
}

private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_FORBIDDEN = 403
