package com.gpo.yoin.testutil

import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.ArtistCredit
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.AudioFormat
import com.gpo.yoin.data.model.ContentRating
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.PlaylistUnreadableItem
import com.gpo.yoin.data.model.ReleaseDate
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.data.model.ReplayGain
import com.gpo.yoin.data.model.Track

/** Reusable domain model builders with sensible defaults for unit tests. */

fun testTrack(
    id: MediaId = MediaId.subsonic("t1"),
    title: String? = "Track ${id.rawId}",
    artist: String? = "Artist",
    artistId: MediaId? = null,
    album: String? = "Album",
    albumId: MediaId? = null,
    coverArt: CoverRef? = null,
    durationSec: Int? = 200,
    trackNumber: Int? = null,
    year: Int? = null,
    genre: String? = null,
    userRating: Int? = null,
    isStarred: Boolean = false,
    extras: Map<String, String> = emptyMap(),
    addedAt: String? = null,
    audioFormat: AudioFormat? = null,
    discNumber: Int? = null,
    replayGain: ReplayGain? = null,
    contentRating: ContentRating? = null,
): Track = Track(
    id = id,
    title = title,
    artist = artist,
    artistId = artistId,
    album = album,
    albumId = albumId,
    coverArt = coverArt,
    durationSec = durationSec,
    trackNumber = trackNumber,
    year = year,
    genre = genre,
    userRating = userRating,
    isStarred = isStarred,
    extras = extras,
    addedAt = addedAt,
    audioFormat = audioFormat,
    discNumber = discNumber,
    replayGain = replayGain,
    contentRating = contentRating,
)

fun testAlbum(
    id: MediaId = MediaId.subsonic("al1"),
    name: String = "Album ${id.rawId}",
    artist: String? = "Artist",
    artistId: MediaId? = null,
    coverArt: CoverRef? = null,
    songCount: Int? = null,
    durationSec: Int? = null,
    year: Int? = null,
    genre: String? = null,
    isStarred: Boolean = false,
    tracks: List<Track> = emptyList(),
    addedAt: String? = null,
    releaseType: ReleaseType? = null,
    libraryAddedAt: String? = null,
    version: String? = null,
    releaseDate: ReleaseDate? = null,
    recordLabels: List<String> = emptyList(),
    originalReleaseDate: ReleaseDate? = null,
    editorialNotes: String? = null,
    contentRating: ContentRating? = null,
    artistCredits: List<ArtistCredit> = emptyList(),
): Album = Album(
    id = id,
    name = name,
    artist = artist,
    artistId = artistId,
    coverArt = coverArt,
    songCount = songCount,
    durationSec = durationSec,
    year = year,
    genre = genre,
    isStarred = isStarred,
    tracks = tracks,
    addedAt = addedAt,
    releaseType = releaseType,
    libraryAddedAt = libraryAddedAt,
    version = version,
    releaseDate = releaseDate,
    recordLabels = recordLabels,
    originalReleaseDate = originalReleaseDate,
    editorialNotes = editorialNotes,
    contentRating = contentRating,
    artistCredits = artistCredits,
)

fun testArtist(
    id: MediaId = MediaId.subsonic("ar1"),
    name: String = "Artist ${id.rawId}",
    albumCount: Int? = null,
    coverArt: CoverRef? = null,
    isStarred: Boolean = false,
): Artist = Artist(
    id = id,
    name = name,
    albumCount = albumCount,
    coverArt = coverArt,
    isStarred = isStarred,
)

fun testArtistDetail(
    id: MediaId = MediaId.subsonic("ar1"),
    name: String = "Artist ${id.rawId}",
    albumCount: Int? = null,
    coverArt: CoverRef? = null,
    isStarred: Boolean = false,
    albums: List<Album> = emptyList(),
): ArtistDetail = ArtistDetail(
    id = id,
    name = name,
    albumCount = albumCount,
    coverArt = coverArt,
    isStarred = isStarred,
    albums = albums,
)

fun testPlaylist(
    id: MediaId = MediaId.subsonic("pl1"),
    name: String = "Playlist ${id.rawId}",
    owner: String? = "tester",
    coverArt: CoverRef? = null,
    songCount: Int? = null,
    durationSec: Int? = null,
    tracks: List<Track> = emptyList(),
    canWrite: Boolean = true,
    snapshotId: String? = null,
    comment: String? = null,
    libraryAddedAt: String? = null,
    ownedByMe: Boolean? = null,
    tracksUnavailable: Boolean = false,
    unreadable: List<PlaylistUnreadableItem> = emptyList(),
): Playlist = Playlist(
    id = id,
    name = name,
    owner = owner,
    coverArt = coverArt,
    songCount = songCount,
    durationSec = durationSec,
    tracks = tracks,
    canWrite = canWrite,
    snapshotId = snapshotId,
    comment = comment,
    libraryAddedAt = libraryAddedAt,
    ownedByMe = ownedByMe,
    tracksUnavailable = tracksUnavailable,
    unreadable = unreadable,
)

fun testProfile(
    id: String = "profile-1",
    provider: String = MediaId.PROVIDER_SUBSONIC,
    displayName: String = "Test Profile",
    credentialsJson: String = "{}",
    createdAt: Long = 1_000L,
): Profile = Profile(
    id = id,
    provider = provider,
    displayName = displayName,
    credentialsJson = credentialsJson,
    createdAt = createdAt,
)
