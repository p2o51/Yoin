package com.gpo.yoin.data.source.spotify

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.ArtistCredit
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.ContentRating
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.ReleaseDate
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.PlaylistUnreadableItem
import com.gpo.yoin.data.model.SearchResultType
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.shared.release.YoinReleaseMarks

internal fun SpotifyTrackObject.toTrack(
    savedTrackIds: Set<String> = emptySet(),
    albumOverride: SpotifySimplifiedAlbumObject? = album,
): Track {
    val trackId = requireNotNull(id) { "Spotify track is missing id" }
    val primaryArtist = artists.firstOrNull()
    return Track(
        id = MediaId.spotify(trackId),
        title = name,
        artist = primaryArtist?.name,
        artistId = primaryArtist?.id?.takeIf(String::isNotEmpty)?.let(MediaId::spotify),
        album = albumOverride?.name,
        albumId = albumOverride?.id?.takeIf(String::isNotEmpty)?.let(MediaId::spotify),
        coverArt = albumOverride?.bestImageUrl()?.let(CoverRef::Url),
        durationSec = durationMs?.let { (it / 1_000L).toInt() },
        trackNumber = trackNumber,
        year = albumOverride?.releaseYear(),
        genre = null,
        userRating = null,
        isStarred = trackId in savedTrackIds,
        extras = buildMap {
            externalIds?.isrc?.trim()?.takeIf(String::isNotEmpty)?.let { put(Track.EXTRA_ISRC, it.uppercase()) }
            // Every credited artist, for a playlist backup (Track.artist is the first).
            if (artists.size > 1) put(Track.EXTRA_ARTISTS, Track.joinArtists(artists.map { it.name }))
        },
        contentRating = ContentRating.fromExplicitFlag(explicit),
    )
}

internal fun SpotifyAlbumObject.toAlbum(
    savedAlbumIds: Set<String> = emptySet(),
    savedTrackIds: Set<String> = emptySet(),
    tracksOverride: List<SpotifyTrackObject> = tracks?.items.orEmpty(),
): Album = Album(
    id = MediaId.spotify(id),
    name = name,
    artist = artists.firstOrNull()?.name,
    artistId = artists.firstOrNull()?.id?.let(MediaId::spotify),
    coverArt = bestImageUrl()?.let(CoverRef::Url),
    songCount = totalTracks,
    durationSec = tracksOverride.sumOf { track -> track.durationMs ?: 0L }
        .takeIf { it > 0L }
        ?.let { (it / 1_000L).toInt() },
    year = releaseYear(),
    genre = null,
    isStarred = id in savedAlbumIds,
    releaseDate = releaseDate(),
    recordLabels = listOfNotNull(label?.trim()?.takeIf(String::isNotEmpty)),
    releaseType = spotifyReleaseType(albumType, totalTracks),
    contentRating = contentRating(tracksOverride),
    artistCredits = artists.toArtistCredits(),
    tracks = tracksOverride.map { track ->
        track.toTrack(
            savedTrackIds = savedTrackIds,
            albumOverride = toSimplifiedAlbum(),
        )
    },
)

/**
 * The album's rating from its tracks (Spotify rates tracks, not albums): explicit when one of
 * [tracks] is; clean only when [tracks] is the whole tracklist (`total_tracks`, else the embedded
 * page's `total`) and none is; else unknown. Nothing is read just for this (owner 2026-11-26): the
 * album page (its whole tracklist) and Library (a saved album's embedded tracks) show the badge;
 * search results, artist releases and recently played albums stay unknown rather than cost a tracks
 * request per album.
 */
internal fun SpotifyAlbumObject.contentRating(
    tracks: List<SpotifyTrackObject> = this.tracks?.items.orEmpty(),
): ContentRating? {
    return ContentRating.fromTracks(
        ratings = tracks.map { ContentRating.fromExplicitFlag(it.explicit) },
        complete = YoinReleaseMarks.tracklistComplete(tracks.size, totalTracks, this.tracks?.total),
    )
}

/**
 * [contentRating] is the release's when the caller knows it (a saved album's embedded tracks,
 * [SpotifyAlbumObject.contentRating]); a simplified album says nothing of its tracks, so unknown.
 */
internal fun SpotifySimplifiedAlbumObject.toAlbum(
    savedAlbumIds: Set<String> = emptySet(),
    contentRating: ContentRating? = null,
): Album = Album(
    id = MediaId.spotify(id),
    name = name,
    artist = artists.firstOrNull()?.name,
    artistId = artists.firstOrNull()?.id?.let(MediaId::spotify),
    coverArt = bestImageUrl()?.let(CoverRef::Url),
    songCount = totalTracks,
    durationSec = null,
    year = releaseYear(),
    genre = null,
    isStarred = id in savedAlbumIds,
    releaseType = spotifyReleaseType(albumType, totalTracks),
    releaseDate = releaseDate(),
    contentRating = contentRating,
    artistCredits = artists.toArtistCredits(),
)

/** Every credited artist with its page; empty for a lone artist ([Album.artist] / [Album.artistId] say it). */
internal fun List<SpotifySimplifiedArtistObject>.toArtistCredits(): List<ArtistCredit> =
    if (size < 2) {
        emptyList()
    } else {
        filter { it.name.isNotBlank() }.map { ArtistCredit(it.name, it.id.takeIf(String::isNotBlank)?.let(MediaId::spotify)) }
    }

/**
 * Spotify `album_type` → [ReleaseType]. Spotify files EPs under "single"; its
 * own clients show a "single" with 4+ tracks as an EP, so this does too.
 */
internal fun spotifyReleaseType(albumType: String?, totalTracks: Int?): ReleaseType? =
    YoinReleaseMarks.spotifyReleaseType(albumType, totalTracks)

internal fun SpotifyArtistObject.toArtist(
    isStarred: Boolean = false,
    albumCount: Int? = null,
): Artist = Artist(
    id = MediaId.spotify(id),
    name = name,
    albumCount = albumCount,
    coverArt = bestImageUrl()?.let(CoverRef::Url),
    isStarred = isStarred,
)

internal fun SpotifyArtistObject.toArtistDetail(
    albums: List<Album>,
    isStarred: Boolean = false,
): ArtistDetail = ArtistDetail(
    id = MediaId.spotify(id),
    name = name,
    albumCount = albums.size,
    coverArt = bestImageUrl()?.let(CoverRef::Url),
    isStarred = isStarred,
    albums = albums,
)

internal fun List<Artist>.toArtistIndices(): List<ArtistIndex> =
    filter { artist -> artist.name.isNotBlank() }
        .sortedBy { artist -> artist.name.lowercase() }
        .groupBy { artist ->
            artist.name.firstOrNull()?.uppercaseChar()?.takeIf(Char::isLetter)?.toString() ?: "#"
        }
        .toSortedMap()
        .map { (name, artists) -> ArtistIndex(name = name, artists = artists) }

/**
 * @param canWrite Pass `true` only when the current profile user owns this
 *   playlist. Source is responsible for comparing `owner.id` against
 *   `apiClient.getCurrentUserId()`; the mapper does not reach out to the
 *   network.
 * @param ownedByMe [ownedBy] the current profile user; `null` where Yoin
 *   doesn't ask (search results).
 */
internal fun SpotifyPlaylistObject.toPlaylist(
    tracks: List<Track> = emptyList(),
    canWrite: Boolean = false,
    ownedByMe: Boolean? = null,
): Playlist = Playlist(
    id = MediaId.spotify(id),
    name = name,
    owner = owner?.displayName ?: owner?.id,
    coverArt = bestImageUrl()?.let(CoverRef::Url),
    songCount = tracks.size.takeIf { it > 0 } ?: entries?.total,
    durationSec = tracks.sumOf { track -> track.durationSec ?: 0 }
        .takeIf { it > 0 },
    tracks = tracks,
    canWrite = canWrite,
    snapshotId = snapshotId,
    // Spotify sends "" (not null) for playlists without a description, and
    // editorial playlists carry an HTML fragment rather than plain text.
    comment = description?.let(::spotifyDescriptionToPlainText),
    ownedByMe = ownedByMe,
    collaborative = collaborative == true,
)

/**
 * Whether the user [meId] made this playlist: its owner is them. A playlist
 * they only collaborate on is someone else's. `null` when the playlist names
 * no owner id.
 */
internal fun SpotifyPlaylistObject.ownedBy(meId: String): Boolean? = owner?.id?.let { it == meId }

/**
 * Editorial playlist descriptions arrive as an HTML fragment: entity-encoded
 * (`&amp;`, `&#x27;`) and sometimes wrapping playlist links in
 * `<a href="spotify:playlist:…">` anchors. The UI renders plain text, so
 * strip tags, decode entities, and collapse whitespace. Returns `null` when
 * nothing displayable remains (Spotify sends `""`, not `null`, for none).
 */
internal fun spotifyDescriptionToPlainText(description: String): String? =
    description
        // Break-like tags separate words; inline anchors must not leave a gap
        // ("…<a>Top Hits</a>." → "…Top Hits.", not "…Top Hits .").
        .replace(HTML_BREAK_TAG_REGEX, " ")
        .replace(HTML_TAG_REGEX, "")
        .replace(HTML_ENTITY_REGEX) { match ->
            val body = match.groupValues[1]
            when {
                body.startsWith("#x", ignoreCase = true) -> body.drop(2).decodeCodePoint(radix = 16)
                body.startsWith("#") -> body.drop(1).decodeCodePoint(radix = 10)
                else -> HTML_NAMED_ENTITIES[body]
            } ?: match.value
        }
        .replace(WHITESPACE_RUN_REGEX, " ")
        .trim()
        .takeIf { it.isNotEmpty() }

private fun String.decodeCodePoint(radix: Int): String? =
    toIntOrNull(radix)
        ?.takeIf(Character::isValidCodePoint)
        ?.let { codePoint -> String(Character.toChars(codePoint)) }

private val HTML_BREAK_TAG_REGEX = Regex("</?(?:br|p|div|li)\\b[^>]*>", RegexOption.IGNORE_CASE)
private val HTML_TAG_REGEX = Regex("<[^>]*>")
private val HTML_ENTITY_REGEX = Regex("&(#[xX]?[0-9a-fA-F]+|[a-zA-Z]+);")
private val WHITESPACE_RUN_REGEX = Regex("\\s+")
private val HTML_NAMED_ENTITIES = mapOf(
    "amp" to "&",
    "lt" to "<",
    "gt" to ">",
    "quot" to "\"",
    "apos" to "'",
    "nbsp" to " ",
)

internal fun List<SpotifyPlaylistItemObject>.toTracksWithPlaylistOffsets(
    savedTrackIds: Set<String> = emptySet(),
): List<Pair<Int, Track>> = mapIndexedNotNull { rawOffset, item ->
    val track = item.playable ?: return@mapIndexedNotNull null
    if (track.isLocal || track.type == "episode") return@mapIndexedNotNull null
    runCatching { track.toTrack(savedTrackIds = savedTrackIds) }
        .getOrNull()
        ?.let { rawOffset to it }
}

/**
 * The entries [toTracksWithPlaylistOffsets] leaves out, at their raw offsets,
 * for a playlist backup: local files and episodes by what they are, entries
 * with no track (removed, or unavailable here) as unavailable.
 */
internal fun List<SpotifyPlaylistItemObject>.unreadableItems(): List<PlaylistUnreadableItem> =
    mapIndexedNotNull { rawOffset, item ->
        val track = item.playable
            ?: return@mapIndexedNotNull PlaylistUnreadableItem(
                position = rawOffset,
                title = null,
                artist = null,
                reason = PlaylistUnreadableItem.Reason.Unavailable,
            )
        val reason = when {
            track.isLocal -> PlaylistUnreadableItem.Reason.LocalFile
            track.type == "episode" -> PlaylistUnreadableItem.Reason.Episode
            track.id.isNullOrEmpty() -> PlaylistUnreadableItem.Reason.Unavailable
            else -> return@mapIndexedNotNull null
        }
        PlaylistUnreadableItem(
            position = rawOffset,
            title = track.name.takeIf(String::isNotBlank),
            artist = track.artists.map { it.name }.filter(String::isNotBlank).takeIf { it.isNotEmpty() }
                ?.joinToString(", "),
            reason = reason,
        )
    }

internal fun SpotifySearchResponse.toSearchResults(
    savedTrackIds: Set<String> = emptySet(),
    savedAlbumIds: Set<String> = emptySet(),
    followedArtistIds: Set<String> = emptySet(),
): SearchResults = SearchResults(
    tracks = tracks?.items.orEmpty().mapNotNull { track ->
        runCatching { track.toTrack(savedTrackIds = savedTrackIds) }.getOrNull()
    },
    albums = albums?.items.orEmpty().mapNotNull { album ->
        runCatching { album.toAlbum(savedAlbumIds = savedAlbumIds) }.getOrNull()
    },
    artists = artists?.items.orEmpty().mapNotNull { artist ->
        runCatching { artist.toArtist(isStarred = artist.id in followedArtistIds) }.getOrNull()
    },
    playlists = playlists?.items.orEmpty().mapNotNull { playlist ->
        playlist?.let { runCatching { it.toPlaylist(canWrite = false) }.getOrNull() }
    },
    more = buildSet {
        if (tracks?.next != null) add(SearchResultType.Tracks)
        if (albums?.next != null) add(SearchResultType.Albums)
        if (artists?.next != null) add(SearchResultType.Artists)
        if (playlists?.next != null) add(SearchResultType.Playlists)
    },
)

internal fun toStarred(
    tracks: List<Track>,
    albums: List<Album>,
    artists: List<Artist>,
): Starred = Starred(
    tracks = tracks.filter(Track::isStarred),
    albums = albums.filter(Album::isStarred),
    artists = artists.filter(Artist::isStarred),
)

internal fun SpotifyAlbumObject.toSimplifiedAlbum(): SpotifySimplifiedAlbumObject =
    SpotifySimplifiedAlbumObject(
        id = id,
        name = name,
        uri = uri,
        artists = artists,
        images = images,
        totalTracks = totalTracks,
        releaseDate = releaseDate,
        releaseDatePrecision = releaseDatePrecision,
        albumType = albumType,
    )

internal fun SpotifySimplifiedAlbumObject.releaseYear(): Int? = releaseDate()?.year

internal fun SpotifyAlbumObject.releaseYear(): Int? = releaseDate()?.year

/** `release_date` at its `release_date_precision` ("2023-10-27" / "2023-10" / "2023"); null for "0000". */
internal fun SpotifySimplifiedAlbumObject.releaseDate(): ReleaseDate? =
    ReleaseDate.parseIso(releaseDate, releaseDatePrecision)

internal fun SpotifyAlbumObject.releaseDate(): ReleaseDate? = ReleaseDate.parseIso(releaseDate, releaseDatePrecision)

internal fun SpotifySimplifiedAlbumObject.bestImageUrl(): String? = images.firstOrNull()?.url

internal fun SpotifyAlbumObject.bestImageUrl(): String? = images.firstOrNull()?.url

internal fun SpotifyArtistObject.bestImageUrl(): String? = images.firstOrNull()?.url

internal fun SpotifyPlaylistObject.bestImageUrl(): String? = images.firstOrNull()?.url
