package com.gpo.yoin.data.source.spotify

import com.gpo.yoin.data.model.Track

/**
 * Spotify Connect playback snapshot ([SpotifyMusicSource.connectState]): active device,
 * whether playback is on this device, current track (null for episodes/ads), progress, and modes.
 */
data class SpotifyConnectState(
    val deviceId: String?,
    val deviceName: String,
    val isThisDevice: Boolean,
    val isPlaying: Boolean,
    val track: Track?,
    val progressMs: Long,
    val shuffle: Boolean,
    /** `"off"`, `"track"`, or `"context"`. */
    val repeatState: String,
) {
    /** Playing on another of the account's devices: Yoin controls it remotely rather than taking over. */
    val playsElsewhere: Boolean get() = isPlaying && !isThisDevice
}

/** A Spotify Connect command dispatched via [SpotifyMusicSource.connectCommand]. */
sealed interface SpotifyConnectCommand {
    data object Pause : SpotifyConnectCommand
    data object Resume : SpotifyConnectCommand
    data object Next : SpotifyConnectCommand
    data object Previous : SpotifyConnectCommand
    data class Seek(val positionMs: Long) : SpotifyConnectCommand
    data class Shuffle(val on: Boolean) : SpotifyConnectCommand

    /** `"off"`, `"track"`, or `"context"`. */
    data class Repeat(val state: String) : SpotifyConnectCommand
}

/** Maps a Web API playback snapshot into [SpotifyConnectState], matching local device names in [localNames]. */
internal fun connectState(
    state: SpotifyPlaybackStateResponse?,
    localNames: List<String>,
    savedTrackIds: Set<String> = emptySet(),
): SpotifyConnectState? {
    val device = state?.device ?: return null
    val names = localNames.map(String::trim).filter(String::isNotEmpty)
    val item = state.item?.takeUnless { it.isLocal || (it.type != null && it.type != "track") || it.id == null }
    return SpotifyConnectState(
        deviceId = device.id,
        deviceName = device.name.trim(),
        isThisDevice = names.any { it.equals(device.name.trim(), ignoreCase = true) },
        isPlaying = state.isPlaying,
        track = item?.let {
            try {
                it.toTrack(savedTrackIds = savedTrackIds)
            } catch (_: Exception) {
                null
            }
        },
        progressMs = (state.progressMs ?: 0L).coerceAtLeast(0L),
        shuffle = state.shuffleState,
        repeatState = state.repeatState,
    )
}

/** Picks the Connect device matching any of [localNames]; prefers an active device when several match. */
internal fun pickLocalSpotifyDevice(devices: List<SpotifyDevice>, localNames: List<String>): SpotifyDevice? {
    val names = localNames.map(String::trim).filter(String::isNotEmpty)
    val named = devices.filter { device ->
        device.id != null && names.any { it.equals(device.name.trim(), ignoreCase = true) }
    }
    return named.firstOrNull(SpotifyDevice::isActive) ?: named.firstOrNull()
}

/** [SpotifyMusicSource.playerQueue]: currently playing track and upcoming tracks in Spotify's order. */
data class SpotifyPlayerQueue(
    val playing: Track?,
    val next: List<Track>,
)
