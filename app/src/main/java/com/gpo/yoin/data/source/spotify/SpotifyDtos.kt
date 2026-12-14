package com.gpo.yoin.data.source.spotify

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SpotifyImageObject(
    val url: String,
    val width: Int? = null,
    val height: Int? = null,
)

@Serializable
data class SpotifyExternalUrls(
    val spotify: String? = null,
)

@Serializable
data class SpotifyOwnerObject(
    val id: String? = null,
    @SerialName("display_name") val displayName: String? = null,
)

@Serializable
data class SpotifySimplifiedArtistObject(
    // A local file's artist has a null id: coerced to "" so its playlist page still decodes.
    val id: String = "",
    val name: String,
    val uri: String? = null,
    @SerialName("external_urls") val externalUrls: SpotifyExternalUrls? = null,
)

@Serializable
data class SpotifyArtistObject(
    val id: String,
    val name: String,
    val uri: String? = null,
    val images: List<SpotifyImageObject> = emptyList(),
    @SerialName("external_urls") val externalUrls: SpotifyExternalUrls? = null,
)

@Serializable
data class SpotifySimplifiedAlbumObject(
    // A local file's album has a null id: coerced to "" so its playlist page still decodes.
    val id: String = "",
    val name: String,
    val uri: String? = null,
    val artists: List<SpotifySimplifiedArtistObject> = emptyList(),
    val images: List<SpotifyImageObject> = emptyList(),
    @SerialName("total_tracks") val totalTracks: Int? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    /** "year", "month" or "day": how much of [releaseDate] is real. */
    @SerialName("release_date_precision") val releaseDatePrecision: String? = null,
    @SerialName("album_type") val albumType: String? = null,
)

@Serializable
data class SpotifyTrackObject(
    val id: String? = null,
    val name: String,
    val uri: String? = null,
    val artists: List<SpotifySimplifiedArtistObject> = emptyList(),
    val album: SpotifySimplifiedAlbumObject? = null,
    @SerialName("duration_ms") val durationMs: Long? = null,
    @SerialName("track_number") val trackNumber: Int? = null,
    // ISRC for matching on another service (docs/playlist-transfer.md). Listed
    // as removed in the February 2026 changelog, reverted in March 2026.
    @SerialName("external_ids") val externalIds: SpotifyExternalIds? = null,
    /** `track`, or `episode` for a podcast episode in a playlist. */
    val type: String? = null,
    /** A file from the user's device added to a playlist: no id, never playable through the Web API. */
    @SerialName("is_local") val isLocal: Boolean = false,
    /** Spotify marks the track explicit; null when the response left it out. */
    val explicit: Boolean? = null,
)

@Serializable
data class SpotifyExternalIds(
    val isrc: String? = null,
)

@Serializable
data class SpotifyAlbumObject(
    val id: String,
    val name: String,
    val uri: String? = null,
    val artists: List<SpotifySimplifiedArtistObject> = emptyList(),
    val images: List<SpotifyImageObject> = emptyList(),
    @SerialName("total_tracks") val totalTracks: Int? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    /** "year", "month" or "day": how much of [releaseDate] is real. */
    @SerialName("release_date_precision") val releaseDatePrecision: String? = null,
    @SerialName("album_type") val albumType: String? = null,
    val tracks: SpotifyPagingObject<SpotifyTrackObject>? = null,
    /**
     * The record label on the full album object. The February 2026 migration guide lists it among the
     * fields dropped for Development Mode apps, so it is optional; when it is missing the credits
     * line asks the AI for the label instead.
     */
    val label: String? = null,
)

@Serializable
data class SpotifyPlaylistObject(
    val id: String,
    val name: String,
    val uri: String? = null,
    val description: String? = null,
    val images: List<SpotifyImageObject> = emptyList(),
    val owner: SpotifyOwnerObject? = null,
    val public: Boolean? = null,
    /** Collaborators may add and remove its songs (`playlist-modify-*` scopes; not rename it). */
    val collaborative: Boolean? = null,
    /**
     * The playlist's entries: their `total`, and on `GET /playlists/{id}` the
     * first page. The February 2026 migration renamed this from `tracks`
     * (still sent, deprecated) and fills it only for playlists the user owns
     * or collaborates on. Read it through [entries].
     */
    @SerialName("items") val itemsPage: SpotifyPagingObject<SpotifyPlaylistItemObject>? = null,
    val tracks: SpotifyPagingObject<SpotifyPlaylistItemObject>? = null,
    /** Optimistic-concurrency token returned by `/playlists/{id}` and mutations. */
    @SerialName("snapshot_id") val snapshotId: String? = null,
) {
    /** The entries under their current name, else the deprecated one. */
    val entries: SpotifyPagingObject<SpotifyPlaylistItemObject>?
        get() = itemsPage ?: tracks
}

@Serializable
data class SpotifyPlaylistItemObject(
    /** The entry's track; `track` before the February 2026 migration (still sent, deprecated). */
    val item: SpotifyTrackObject? = null,
    val track: SpotifyTrackObject? = null,
) {
    val playable: SpotifyTrackObject?
        get() = item ?: track
}

/**
 * A playlist entry as Add to playlist's Saved in scan reads it ([SpotifyApiClient.getPlaylistIndex]):
 * only what it is and when it was added, so a page stays small.
 */
@Serializable
data class SpotifyPlaylistIndexItem(
    @SerialName("added_at") val addedAt: String? = null,
    val item: SpotifyUriObject? = null,
    val track: SpotifyUriObject? = null,
) {
    /** `spotify:track:…`, `spotify:episode:…` or `spotify:local:…`; the deprecated key as a fallback. */
    val uri: String?
        get() = item?.uri ?: track?.uri
}

@Serializable
data class SpotifyUriObject(val uri: String? = null)

@Serializable
data class SpotifySavedTrackObject(
    @SerialName("added_at") val addedAt: String? = null,
    val track: SpotifyTrackObject? = null,
)

@Serializable
data class SpotifySavedAlbumObject(
    @SerialName("added_at") val addedAt: String? = null,
    val album: SpotifyAlbumObject? = null,
)

@Serializable
data class SpotifyPlayHistoryObject(
    val track: SpotifyTrackObject? = null,
    @SerialName("played_at") val playedAt: String? = null,
    val context: SpotifyPlayContextObject? = null,
)

@Serializable
data class SpotifyPlayContextObject(
    /** "album" | "artist" | "playlist" | "show". */
    val type: String? = null,
    val uri: String? = null,
    @SerialName("external_urls") val externalUrls: SpotifyExternalUrls? = null,
)

@Serializable
data class SpotifyPagingObject<T>(
    val items: List<T> = emptyList(),
    val next: String? = null,
    val total: Int? = null,
    val limit: Int? = null,
    val offset: Int? = null,
)

@Serializable
data class SpotifyCursorPageCursors(
    val after: String? = null,
    val before: String? = null,
)

@Serializable
data class SpotifyCursorPagingObject<T>(
    val items: List<T> = emptyList(),
    val next: String? = null,
    val total: Int? = null,
    val limit: Int? = null,
    val cursors: SpotifyCursorPageCursors? = null,
)

@Serializable
data class SpotifyFollowedArtistsResponse(
    val artists: SpotifyCursorPagingObject<SpotifyArtistObject>,
)

@Serializable
data class SpotifySearchResponse(
    val tracks: SpotifyPagingObject<SpotifyTrackObject>? = null,
    val albums: SpotifyPagingObject<SpotifySimplifiedAlbumObject>? = null,
    val artists: SpotifyPagingObject<SpotifyArtistObject>? = null,
    val playlists: SpotifyPagingObject<SpotifyPlaylistObject?>? = null,
)

/**
 * `GET /me/player/queue`: the song playing and what Spotify plays after it,
 * the user's queue first, then the rest of the album or playlist. Nothing
 * says which entries are which; a podcast episode is an entry like a song.
 */
@Serializable
data class SpotifyQueueResponse(
    @SerialName("currently_playing") val currentlyPlaying: SpotifyTrackObject? = null,
    val queue: List<SpotifyTrackObject> = emptyList(),
)

/** `GET /me/player`, the parts Yoin reads: where Spotify plays, whether it plays, and what. */
@Serializable
data class SpotifyPlaybackStateResponse(
    val device: SpotifyDevice? = null,
    @SerialName("is_playing") val isPlaying: Boolean = false,
    @SerialName("progress_ms") val progressMs: Long? = null,
    @SerialName("shuffle_state") val shuffleState: Boolean = false,
    /** "off", "track" or "context". */
    @SerialName("repeat_state") val repeatState: String = "off",
    /** The track (an episode or ad leaves it null or of another type). */
    val item: SpotifyTrackObject? = null,
)

@Serializable
data class SpotifyDevicesResponse(
    val devices: List<SpotifyDevice> = emptyList(),
)

@Serializable
data class SpotifyDevice(
    val id: String? = null,
    val name: String,
    val type: String,
    @SerialName("is_active") val isActive: Boolean = false,
    @SerialName("is_private_session") val isPrivateSession: Boolean = false,
    @SerialName("is_restricted") val isRestricted: Boolean = false,
    @SerialName("volume_percent") val volumePercent: Int? = null,
)

// ── Playlist write request / response bodies ────────────────────────────
//
// Sent to / returned by `POST /v1/me/playlists`, `PUT /v1/playlists/{id}`,
// `POST /v1/playlists/{id}/items`, `DELETE /v1/playlists/{id}/items`.

@Serializable
data class SpotifyCreatePlaylistRequest(
    val name: String,
    // `public` has no Kotlin default — its Spotify server-side default is
    // `true`, so omitting it would silently create public playlists. Callers
    // must pass the intended value explicitly.
    val public: Boolean,
    val description: String? = null,
)

@Serializable
data class SpotifyRenamePlaylistRequest(
    val name: String,
    val description: String? = null,
)

@Serializable
data class SpotifyAddTracksRequest(
    val uris: List<String>,
)

@Serializable
data class SpotifyRemoveTrackItem(
    val uri: String,
    // Not in the current DELETE /items reference (only `uri` is), but the
    // old /tracks endpoint honoured it to target one copy of a duplicate.
    // Sent anyway: if Spotify ignores it, removal falls back to by-uri.
    val positions: List<Int>? = null,
)

@Serializable
data class SpotifyRemoveTracksRequest(
    // DELETE /v1/playlists/{id}/items wants `items`; the `tracks` key
    // belonged to the removed /tracks endpoint (Feb 2026 migration).
    val items: List<SpotifyRemoveTrackItem>,
    @SerialName("snapshot_id") val snapshotId: String? = null,
)

@Serializable
data class SpotifySnapshotResponse(
    @SerialName("snapshot_id") val snapshotId: String,
)

@Serializable
data class SpotifyTransferPlaybackRequest(
    @SerialName("device_ids") val deviceIds: List<String>,
    val play: Boolean,
)
