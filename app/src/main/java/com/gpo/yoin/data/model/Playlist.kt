package com.gpo.yoin.data.model

/**
 * Provider-agnostic playlist returned by a [com.gpo.yoin.data.source.MusicSource].
 *
 * @property canWrite Whether the active profile may mutate this playlist (false for readonly or
 *   other users' public Subsonic playlists, followed Spotify playlists, and all Apple Music
 *   playlists). UI must check this before showing edit affordances.
 * @property snapshotId Optimistic-concurrency token for Spotify playlist mutations; `null` elsewhere.
 * @property comment Server-authored description (Subsonic `comment` / Spotify `description`).
 * @property libraryAddedAt ISO-8601 timestamp when added to the library (Subsonic `created` /
 *   Apple Music `dateAdded`; `null` on Spotify).
 * @property ownedByMe Whether the active user created this playlist (for Library's "By You" filter);
 *   `null` when unknown (Spotify compares owner id, Apple Music uses library `canEdit`, Subsonic
 *   compares `owner` case-insensitively). List-level only; not persisted in detail disk cache.
 * @property tracksUnavailable True when the service returned playlist metadata but refused its
 *   track items (e.g. Spotify development-mode 403 on non-owned playlists).
 * @property unreadable Non-track or unavailable items skipped during full playlist reads
 *   (Spotify [com.gpo.yoin.data.source.MusicLibrary.getPlaylistInFull] and Apple Music; empty on Subsonic).
 * @property updatedAt ISO-8601 time the playlist last changed, where the service says (Subsonic
 *   `changed`); `null` on Spotify, whose Web API keeps no such time, and on Apple Music.
 * @property collaborative Spotify collaborative playlist: its collaborators may add and remove
 *   songs (Add to playlist offers it) though only the owner may rename or delete it ([canWrite]).
 * @property entryCount How many entries the service says it holds, songs or not, on a read meant to be whole
 *   (Spotify): more than [tracks] and [unreadable] together means part of it wasn't read. `null` elsewhere.
 */
data class Playlist(
    val id: MediaId,
    val name: String,
    val owner: String?,
    val coverArt: CoverRef?,
    val songCount: Int?,
    val durationSec: Int?,
    val tracks: List<Track> = emptyList(),
    val canWrite: Boolean = false,
    val snapshotId: String? = null,
    val comment: String? = null,
    val libraryAddedAt: String? = null,
    val ownedByMe: Boolean? = null,
    val tracksUnavailable: Boolean = false,
    val unreadable: List<PlaylistUnreadableItem> = emptyList(),
    val updatedAt: String? = null,
    val collaborative: Boolean = false,
    val entryCount: Int? = null,
)

/**
 * An entry of a playlist that the read couldn't turn into a [Track]
 * ([Playlist.unreadable]): a playlist backup records it so the user can see
 * what didn't come along (docs/playlist-transfer.md). [position] is the
 * entry's zero-based place among all the playlist's entries, as the service
 * lists them; [title] and [artist] are whatever the service still says.
 */
data class PlaylistUnreadableItem(
    val position: Int,
    val title: String?,
    val artist: String?,
    val reason: Reason,
) {
    enum class Reason {
        /** A file from the user's own device, added to a Spotify playlist. */
        LocalFile,

        /** A podcast episode. */
        Episode,

        /** A music video (Apple Music). */
        Video,

        /** Removed from the service, or not available to this account. */
        Unavailable,
    }
}

/**
 * Identifies a single track occurrence inside a playlist for a remove
 * operation. [position] is the zero-based index in server order, necessary
 * because Subsonic's `updatePlaylist.view` removes by index and because
 * Spotify's `DELETE /playlists/{id}/items` needs `positions` to
 * disambiguate duplicate tracks.
 */
data class PlaylistItemRef(
    val trackId: MediaId,
    val position: Int,
)
