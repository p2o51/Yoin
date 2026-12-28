package com.gpo.yoin.data.source.plex

import com.gpo.yoin.data.lyrics.LyricCreditsExtractor
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.AudioFormat
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.LyricLine
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.ReleaseDate
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.model.discTrackOrder
import com.gpo.yoin.data.source.subsonic.EXTRA_BIT_RATE
import com.gpo.yoin.data.source.subsonic.EXTRA_CREATED
import com.gpo.yoin.data.source.subsonic.EXTRA_PATH
import com.gpo.yoin.data.source.subsonic.EXTRA_PLAY_COUNT
import com.gpo.yoin.data.source.subsonic.EXTRA_SIZE
import com.gpo.yoin.data.source.subsonic.EXTRA_SUFFIX
import com.gpo.yoin.shared.data.model.AlbumInfo
import com.gpo.yoin.shared.data.model.ArtistInfo
import com.gpo.yoin.shared.data.model.SongInfo
import com.gpo.yoin.shared.data.plex.PlexPlaylist
import com.gpo.yoin.shared.data.model.ArtistIndex as SharedArtistIndex
import com.gpo.yoin.shared.data.model.Lyrics as SharedLyrics

/*
 * :shared's Plex models as the app's own. The file's facts go under the same `extras` keys as a Subsonic song's, which
 * is where Now Playing's file details read them.
 */

private fun String?.plexId(): MediaId? = this?.takeIf(String::isNotEmpty)?.let(MediaId::plex)

internal fun SongInfo.toTrack(): Track = Track(
    id = MediaId.plex(id),
    title = title,
    artist = artist,
    artistId = artistId.plexId(),
    album = album,
    albumId = albumId.plexId(),
    coverArt = CoverRef.fromStorageKey(coverArtId),
    durationSec = durationSec,
    trackNumber = track,
    year = year,
    genre = genre,
    userRating = userRating,
    extras = buildMap {
        bitRate?.let { put(EXTRA_BIT_RATE, it.toString()) }
        // Said in full: a bare `size` is this map's.
        this@toTrack.size?.let { put(EXTRA_SIZE, it.toString()) }
        suffix?.let { put(EXTRA_SUFFIX, it) }
        path?.let { put(EXTRA_PATH, it) }
        playCount?.takeIf { it > 0 }?.let { put(EXTRA_PLAY_COUNT, it.toString()) }
        created?.let { put(EXTRA_CREATED, it) }
    },
    audioFormat = audioFormat(),
    discNumber = disc?.takeIf { it > 0 },
)

private fun SongInfo.audioFormat(): AudioFormat? {
    val codec = AudioFormat.codecForMime(contentType) ?: AudioFormat.codecForSuffix(suffix, audio?.bitDepth)
    if (codec == null && bitRate == null && audio == null) return null
    return AudioFormat(
        codec = codec,
        bitRateKbps = bitRate,
        bitDepth = audio?.bitDepth,
        sampleRateHz = audio?.samplingRate,
        channels = audio?.channelCount,
    )
}

internal fun AlbumInfo.toAlbum(): Album = Album(
    id = MediaId.plex(id),
    name = name,
    artist = artist,
    artistId = artistId.plexId(),
    coverArt = CoverRef.fromStorageKey(coverArtId),
    songCount = songCount,
    durationSec = durationSec,
    year = year,
    genre = genre,
    tracks = discTrackOrder(songs.map { it.toTrack() }),
    releaseType = releaseType?.let { type -> ReleaseType.entries.firstOrNull { it.name.equals(type, ignoreCase = true) } },
    libraryAddedAt = created,
    releaseDate = ReleaseDate.parseIso(releaseDate),
    recordLabels = recordLabels,
)

internal fun ArtistInfo.toArtist(): Artist = Artist(
    id = MediaId.plex(id),
    name = name,
    albumCount = albumCount,
    coverArt = CoverRef.fromStorageKey(coverArtId),
)

internal fun ArtistInfo.toArtistDetail(): ArtistDetail = ArtistDetail(
    id = MediaId.plex(id),
    name = name,
    albumCount = albumCount,
    coverArt = CoverRef.fromStorageKey(coverArtId),
    albums = albums.map { it.toAlbum() },
)

internal fun SharedArtistIndex.toArtistIndex(): ArtistIndex = ArtistIndex(name, artists.map { it.toArtist() })

internal fun PlexPlaylist.toPlaylist(): Playlist = Playlist(
    id = MediaId.plex(id.rawId),
    name = summary.name,
    owner = summary.owner,
    coverArt = CoverRef.fromStorageKey(summary.coverArtId),
    songCount = summary.songCount,
    durationSec = summary.durationSec,
    tracks = tracks.map { it.song.toTrack() },
    canWrite = false,
    comment = summary.comment,
    libraryAddedAt = summary.created,
    updatedAt = summary.changed,
)

internal fun SharedLyrics.toLyrics(): Lyrics? = LyricCreditsExtractor.extract(
    if (synced) {
        Lyrics.Synced(lines = lines.map { LyricLine(startMs = it.timeMs, text = it.text) }, language = language)
    } else {
        Lyrics.Unsynced(text = text, language = language)
    },
)
