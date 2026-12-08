package com.gpo.yoin.desktop.spotify

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/* The Web API's JSON, the parts Yoin reads: a trimmed copy of Android's `data/source/spotify/SpotifyDtos.kt`. */

@Serializable
data class SpotifyImage(val url: String, val width: Int? = null, val height: Int? = null)

@Serializable
data class SpotifyOwner(val id: String? = null, @SerialName("display_name") val displayName: String? = null)

@Serializable
data class SpotifySimpleArtist(val id: String = "", val name: String, val uri: String? = null)

@Serializable
data class SpotifyArtist(
    val id: String,
    val name: String,
    val uri: String? = null,
    val images: List<SpotifyImage> = emptyList(),
)

@Serializable
data class SpotifySimpleAlbum(
    val id: String = "",
    val name: String,
    val uri: String? = null,
    val artists: List<SpotifySimpleArtist> = emptyList(),
    val images: List<SpotifyImage> = emptyList(),
    @SerialName("total_tracks") val totalTracks: Int? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("album_type") val albumType: String? = null,
)

@Serializable
data class SpotifyTrack(
    val id: String? = null,
    val name: String,
    val uri: String? = null,
    val artists: List<SpotifySimpleArtist> = emptyList(),
    val album: SpotifySimpleAlbum? = null,
    @SerialName("duration_ms") val durationMs: Long? = null,
    @SerialName("track_number") val trackNumber: Int? = null,
    @SerialName("disc_number") val discNumber: Int? = null,
    val type: String? = null,
    @SerialName("is_local") val isLocal: Boolean = false,
    val explicit: Boolean? = null,
)

@Serializable
data class SpotifyAlbum(
    val id: String,
    val name: String,
    val uri: String? = null,
    val artists: List<SpotifySimpleArtist> = emptyList(),
    val images: List<SpotifyImage> = emptyList(),
    @SerialName("total_tracks") val totalTracks: Int? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("album_type") val albumType: String? = null,
    val tracks: SpotifyPage<SpotifyTrack>? = null,
    val label: String? = null,
    val genres: List<String> = emptyList(),
) {
    fun simple() = SpotifySimpleAlbum(id, name, uri, artists, images, totalTracks, releaseDate, albumType)
}

@Serializable
data class SpotifyPlaylist(
    val id: String,
    val name: String,
    val uri: String? = null,
    val description: String? = null,
    val images: List<SpotifyImage> = emptyList(),
    val owner: SpotifyOwner? = null,
    /** The playlist's version (writes by position name it, as Android's page does). */
    @SerialName("snapshot_id") val snapshotId: String? = null,
    /** The entries; `tracks` before the February 2026 migration (still sent, deprecated). */
    @SerialName("items") val itemsPage: SpotifyPage<SpotifyPlaylistItem>? = null,
    val tracks: SpotifyPage<SpotifyPlaylistItem>? = null,
) {
    val entries: SpotifyPage<SpotifyPlaylistItem>? get() = itemsPage ?: tracks
}

@Serializable
data class SpotifyPlaylistItem(
    val item: SpotifyTrack? = null,
    val track: SpotifyTrack? = null,
    @SerialName("added_at") val addedAt: String? = null,
) {
    val playable: SpotifyTrack? get() = item ?: track
}

@Serializable
data class SpotifySavedTrack(@SerialName("added_at") val addedAt: String? = null, val track: SpotifyTrack? = null)

@Serializable
data class SpotifySavedAlbum(@SerialName("added_at") val addedAt: String? = null, val album: SpotifyAlbum? = null)

@Serializable
data class SpotifyPlayHistory(val track: SpotifyTrack? = null, @SerialName("played_at") val playedAt: String? = null)

@Serializable
data class SpotifyPage<T>(
    val items: List<T> = emptyList(),
    val next: String? = null,
    val total: Int? = null,
)

@Serializable
data class SpotifyCursorPage<T>(val items: List<T> = emptyList(), val next: String? = null)

@Serializable
data class SpotifyFollowedArtists(val artists: SpotifyCursorPage<SpotifyArtist>)

@Serializable
data class SpotifySearch(
    val tracks: SpotifyPage<SpotifyTrack>? = null,
    val albums: SpotifyPage<SpotifySimpleAlbum>? = null,
    val artists: SpotifyPage<SpotifyArtist>? = null,
    val playlists: SpotifyPage<SpotifyPlaylist?>? = null,
)

@Serializable
data class SpotifyMe(
    val id: String,
    @SerialName("display_name") val displayName: String? = null,
    /** "premium", "free", "open"; playback through the Web API needs "premium". */
    val product: String? = null,
)

/** `GET /me/player/queue`: what plays now and next (the user's queue first, then the album or playlist). */
@Serializable
data class SpotifyQueue(
    @SerialName("currently_playing") val currentlyPlaying: SpotifyTrack? = null,
    val queue: List<SpotifyTrack> = emptyList(),
)

/** `GET /me/player`. */
@Serializable
data class SpotifyPlaybackState(
    val device: SpotifyDevice? = null,
    @SerialName("is_playing") val isPlaying: Boolean = false,
    @SerialName("progress_ms") val progressMs: Long? = null,
    @SerialName("shuffle_state") val shuffleState: Boolean = false,
    /** "off", "track" or "context". */
    @SerialName("repeat_state") val repeatState: String = "off",
    val item: SpotifyTrack? = null,
    val context: SpotifyPlayContext? = null,
)

@Serializable
data class SpotifyPlayContext(val type: String? = null, val uri: String? = null)

@Serializable
data class SpotifyDevices(val devices: List<SpotifyDevice> = emptyList())

@Serializable
data class SpotifyDevice(
    val id: String? = null,
    val name: String,
    val type: String = "Unknown",
    @SerialName("is_active") val isActive: Boolean = false,
    @SerialName("is_restricted") val isRestricted: Boolean = false,
    @SerialName("volume_percent") val volumePercent: Int? = null,
    @SerialName("supports_volume") val supportsVolume: Boolean = true,
)
