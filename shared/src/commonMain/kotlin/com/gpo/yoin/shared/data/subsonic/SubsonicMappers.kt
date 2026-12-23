package com.gpo.yoin.shared.data.subsonic

import com.gpo.yoin.shared.data.lyrics.LrcParser
import com.gpo.yoin.shared.data.lyrics.LyricCreditsExtractor
import com.gpo.yoin.shared.data.model.AlbumInfo
import com.gpo.yoin.shared.data.model.ArtistIndex
import com.gpo.yoin.shared.data.model.ArtistInfo
import com.gpo.yoin.shared.data.model.LyricLine
import com.gpo.yoin.shared.data.model.Lyrics
import com.gpo.yoin.shared.data.model.MediaRef
import com.gpo.yoin.shared.data.model.PlaylistDetail
import com.gpo.yoin.shared.data.model.PlaylistSummary
import com.gpo.yoin.shared.data.model.SearchResult
import com.gpo.yoin.shared.data.model.SongArtist
import com.gpo.yoin.shared.data.model.SongAudio
import com.gpo.yoin.shared.data.model.SongInfo
import com.gpo.yoin.shared.data.model.Starred
import com.gpo.yoin.shared.release.ContentRating
import com.gpo.yoin.shared.release.ReleaseMarkRules

/*
 * Wire → neutral. Same semantics as the Android app's
 * data/source/subsonic/SubsonicMappers.kt: `starred` is "non-empty
 * timestamp", album and playlist art fall back to their own id, ratings stay
 * raw, dates stay the server's ISO strings, playlist canWrite / ownedByMe use
 * the same ownership rule.
 */

private fun ref(rawId: String) = MediaRef(MediaRef.PROVIDER_SUBSONIC, rawId)

internal fun SongDto.toSongInfo(): SongInfo = SongInfo(
    ref = ref(id),
    id = id,
    title = title,
    artist = artist,
    artistId = artistId,
    album = album,
    albumId = albumId,
    track = track,
    disc = discNumber,
    durationSec = duration,
    coverArtId = coverArt,
    year = year,
    genre = genre,
    starred = !starred.isNullOrEmpty(),
    starredAt = starred?.takeIf { it.isNotEmpty() },
    userRating = userRating,
    suffix = suffix,
    contentType = contentType,
    bitRate = bitRate,
    size = size,
    path = path,
    playCount = playCount,
    played = played?.takeIf { it.isNotEmpty() },
    // Carried only when there is more than the one in `artist` (Android SubsonicMappers.toTrack).
    artists = artists.filter { it.name.isNotBlank() }.takeIf { it.size > 1 }
        ?.map { SongArtist(it.name.trim(), it.id?.takeIf(String::isNotEmpty)) }.orEmpty(),
    audio = songAudio(),
    bpm = bpm?.takeIf { it > 0 },
    comment = comment?.trim()?.takeIf { it.isNotEmpty() },
    created = created?.takeIf { it.isNotEmpty() },
    composer = displayComposer?.trim()?.takeIf { it.isNotEmpty() },
    contentRating = ContentRating.fromOpenSubsonic(explicitStatus),
)

/** The audio facts, null when the server sent none (a Subsonic that isn't OpenSubsonic). */
internal fun SongDto.songAudio(): SongAudio? {
    val g = replayGain
    // A zero sample rate or depth is a server that doesn't know, not a value.
    val rate = samplingRate?.takeIf { it > 0 }
    val depth = bitDepth?.takeIf { it > 0 }
    val channels = channelCount?.takeIf { it > 0 }
    if (g?.trackGain == null && g?.albumGain == null && rate == null && depth == null && channels == null) return null
    return SongAudio(
        trackGainDb = g?.trackGain,
        albumGainDb = g?.albumGain,
        trackPeak = g?.trackPeak?.takeIf { it > 0 },
        albumPeak = g?.albumPeak?.takeIf { it > 0 },
        samplingRate = rate,
        bitDepth = depth,
        channelCount = channels,
    )
}

internal fun AlbumDto.toAlbumInfo(): AlbumInfo = AlbumInfo(
    ref = ref(id),
    id = id,
    name = name,
    artist = artist,
    artistId = artistId,
    year = year,
    songCount = songCount,
    durationSec = duration,
    coverArtId = coverArt ?: id,
    starred = !starred.isNullOrEmpty(),
    starredAt = starred?.takeIf { it.isNotEmpty() },
    userRating = userRating,
    playCount = playCount,
    created = created,
    genre = genre,
    releaseType = subsonicReleaseType(releaseTypes),
    songs = song.map { it.toSongInfo() },
    played = played?.takeIf { it.isNotEmpty() },
    version = version?.trim()?.takeIf { it.isNotEmpty() },
    recordLabels = recordLabels.mapNotNull { it.name?.trim()?.takeIf(String::isNotEmpty) }.distinct(),
    // Android subsonicReleaseDate: this release's date, else the original's, else the year.
    releaseDate = releaseDate?.toIso() ?: originalReleaseDate?.toIso() ?: isoDate(year, null, null),
    originalReleaseDate = originalReleaseDate?.toIso(),
    contentRating = ContentRating.fromOpenSubsonic(explicitStatus),
    // Android SubsonicMappers.toAlbum: every credited album artist with its page, in the server's order.
    artists = artists.filter { it.name.isNotBlank() }
        .map { SongArtist(it.name.trim(), it.id?.takeIf(String::isNotEmpty)) },
)

private fun ItemDateDto.toIso(): String? = isoDate(year, month, day)

/**
 * "2014-05-20" / "2014-05" / "2014" as far as the parts make a real date (Android `ReleaseDate.of`): an invalid
 * month drops the month and day, an invalid day drops the day; null without a usable year.
 */
internal fun isoDate(year: Int?, month: Int?, day: Int?): String? {
    val y = year?.takeIf { it in 1..9999 } ?: return null
    val yy = y.toString().padStart(4, '0')
    val m = month?.takeIf { it in 1..12 } ?: return yy
    val mm = "$yy-${m.toString().padStart(2, '0')}"
    val d = day?.takeIf { it in 1..daysIn(y, m) } ?: return mm
    return "$mm-${d.toString().padStart(2, '0')}"
}

private fun daysIn(year: Int, month: Int): Int = when (month) {
    2 -> if ((year % 4 == 0 && year % 100 != 0) || year % 400 == 0) 29 else 28
    4, 6, 9, 11 -> 30
    else -> 31
}

/** OpenSubsonic `releaseTypes` → lower-case type; the first recognised value wins (Android: `subsonicReleaseType`). */
internal fun subsonicReleaseType(releaseTypes: List<String>): String? =
    ReleaseMarkRules.subsonicReleaseType(releaseTypes)?.name?.lowercase()

internal fun ArtistDto.toArtistInfo(): ArtistInfo = ArtistInfo(
    ref = ref(id),
    id = id,
    name = name,
    albumCount = albumCount,
    coverArtId = coverArt,
    starred = !starred.isNullOrEmpty(),
    starredAt = starred?.takeIf { it.isNotEmpty() },
    albums = emptyList(),
)

internal fun ArtistDetailDto.toArtistInfo(): ArtistInfo = ArtistInfo(
    ref = ref(id),
    id = id,
    name = name,
    albumCount = albumCount,
    coverArtId = coverArt,
    starred = !starred.isNullOrEmpty(),
    starredAt = starred?.takeIf { it.isNotEmpty() },
    albums = album.map { it.toAlbumInfo() },
)

internal fun ArtistIndexDto.toArtistIndex(): ArtistIndex = ArtistIndex(
    name = name,
    artists = artist.map { it.toArtistInfo() },
)

internal fun PlaylistDto.toPlaylistSummary(currentUsername: String?): PlaylistSummary = PlaylistSummary(
    ref = ref(id),
    id = id,
    name = name,
    owner = owner,
    isPublic = isPublic,
    comment = comment,
    coverArtId = (coverArt ?: id).takeUnless { songCount == 0 },
    songCount = songCount,
    durationSec = duration,
    created = created,
    changed = changed,
    // getPlaylists returns public playlists of other users too. An explicit
    // OpenSubsonic readonly flag wins; legacy servers may omit owner/readonly.
    canWrite = isReadOnly != true && (owner.isNullOrBlank() || owner == currentUsername),
    // Ownership, not access; servers may echo the login name in another case.
    ownedByMe = owner?.takeUnless(String::isBlank)?.let { playlistOwner ->
        currentUsername?.let { playlistOwner.equals(it, ignoreCase = true) }
    },
)

internal fun PlaylistDto.toPlaylistDetail(currentUsername: String?): PlaylistDetail = PlaylistDetail(
    summary = toPlaylistSummary(currentUsername),
    entries = entry.map { it.toSongInfo() },
)

internal fun SearchResultDto.toSearchResult(): SearchResult = SearchResult(
    artists = artist.map { it.toArtistInfo() },
    albums = album.map { it.toAlbumInfo() },
    songs = song.map { it.toSongInfo() },
)

internal fun StarredDto.toStarred(): Starred = Starred(
    artists = artist.map { it.toArtistInfo() },
    albums = album.map { it.toAlbumInfo() },
    songs = song.map { it.toSongInfo() },
)

/**
 * OpenSubsonic structured lyrics → [Lyrics]. Android's rule: the first entry;
 * synced when it says so and at least one line has a start, lines sorted by
 * time (servers may send them out of order); the credit lines go into
 * [Lyrics.credits] ([LyricCreditsExtractor]), as for every other source.
 * Additionally applies the entry's `offset` (positive = sooner), clamped at 0.
 */
internal fun LyricsListDto.toLyrics(): Lyrics? {
    val structured = structuredLyrics.firstOrNull() ?: return null
    if (structured.line.isEmpty()) return null
    val lyrics = if (structured.synced && structured.line.any { it.start != null }) {
        val offset = structured.offset ?: 0L
        Lyrics(
            synced = true,
            language = structured.lang,
            lines = structured.line
                .map { LyricLine(timeMs = ((it.start ?: 0L) - offset).coerceAtLeast(0L), text = it.value) }
                .sortedBy { it.timeMs },
        )
    } else {
        Lyrics(
            synced = false,
            language = structured.lang,
            lines = structured.line.map { LyricLine(timeMs = 0L, text = it.value) },
        )
    }
    return LyricCreditsExtractor.extract(lyrics)
}

/** Classic `getLyrics`: the value may itself be LRC, so run it through [LrcParser]. */
internal fun PlainLyricsDto.toLyrics(): Lyrics? {
    val raw = value?.takeIf { it.isNotBlank() } ?: return null
    return LrcParser.parse(raw)
}
