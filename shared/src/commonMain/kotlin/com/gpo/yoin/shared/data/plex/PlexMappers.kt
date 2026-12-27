package com.gpo.yoin.shared.data.plex

import com.gpo.yoin.shared.data.TrackRatingScale
import com.gpo.yoin.shared.data.model.AlbumInfo
import com.gpo.yoin.shared.data.model.ArtistIndex
import com.gpo.yoin.shared.data.model.ArtistInfo
import com.gpo.yoin.shared.data.model.PlaylistSummary
import com.gpo.yoin.shared.data.model.SongAudio
import com.gpo.yoin.shared.data.model.SongInfo
import com.gpo.yoin.shared.release.ReleaseMarkRules
import kotlin.math.roundToInt
import kotlin.time.Instant

/*
 * Wire → neutral. A `coverArtId` is the artwork's path on the server (`/library/metadata/265/thumb/1715112705`), which
 * changes with the picture; PlexClient.artwork makes an address of it.
 */

/** Plex rates 0–10 in half stars; Yoin scores 0–10 in tenths ([TrackRatingScale]). */
object PlexRating {
    /** Clears the rating. The documentation only lists 0–10; Plex's own way to clear it, as python-plexapi sends it. */
    const val CLEAR: Int = -1

    /** What to send for Yoin's [score]: the nearest half star, or [CLEAR] for null. 0 is a rating, as in Yoin. */
    fun fromScore(score: Float?): Int = score?.let { TrackRatingScale.clamp(it).roundToInt() } ?: CLEAR

    /** A Plex rating as Yoin's score; null when the server has none. */
    fun toScore(rating: Double?): Float? = rating?.takeIf { it >= 0 }?.let { TrackRatingScale.clamp(it.toFloat()) }
}

private fun stars(score: Float?): Int? = score?.let { TrackRatingScale.serverStars(it) }?.takeIf { it > 0 }

private fun iso(epochSec: Long?): String? = epochSec?.takeIf { it > 0 }?.let { Instant.fromEpochSeconds(it).toString() }

private fun String?.orNull(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

private fun rawId(serverId: String, ratingKey: String?): String? =
    ratingKey.orNull()?.let { PlexItemId(serverId, it, null).rawId }

/** An item without a `ratingKey` can't be opened, played or stored, so it has no id and is left out. */
private fun MetadataDto.itemId(serverId: String): PlexItemId? =
    ratingKey.orNull()?.let { PlexItemId(serverId, it, guid.orNull()) }

/** The container's items, each with what the container says for all of them. */
internal fun ContainerDto.items(): List<MetadataDto> = (metadata + directory).map { item ->
    item.copy(
        librarySectionID = item.librarySectionID ?: librarySectionID,
        parentRatingKey = item.parentRatingKey ?: parentRatingKey,
        parentTitle = item.parentTitle ?: parentTitle,
        parentThumb = item.parentThumb ?: parentThumb,
        parentYear = item.parentYear ?: parentYear,
        grandparentRatingKey = item.grandparentRatingKey ?: grandparentRatingKey,
        grandparentTitle = item.grandparentTitle ?: grandparentTitle,
        grandparentThumb = item.grandparentThumb ?: grandparentThumb,
    )
}

internal fun MetadataDto.toTrack(serverId: String): PlexTrack? {
    val id = itemId(serverId) ?: return null
    val score = PlexRating.toScore(userRating)
    val file = media.firstOrNull()
    val part = file?.parts?.firstOrNull()
    val albumArtist = grandparentTitle.orNull()
    // originalTitle is the track's own artist where it differs from the album's ("A feat. B", a compilation).
    val trackArtist = originalTitle.orNull()
    val song = SongInfo(
        ref = id.ref,
        id = id.rawId,
        title = title.orNull() ?: fileName(part?.file ?: part?.key),
        artist = trackArtist ?: albumArtist,
        // The only artist page Plex links is the album artist's: right for "A feat. B", wrong for another name.
        artistId = rawId(serverId, grandparentRatingKey).takeIf {
            trackArtist == null || (albumArtist != null && trackArtist.contains(albumArtist, ignoreCase = true))
        },
        album = parentTitle.orNull(),
        albumId = rawId(serverId, parentRatingKey),
        // -1 is a file with no number.
        track = index?.takeIf { it > 0 },
        disc = (absoluteIndex ?: parentIndex)?.takeIf { it > 0 },
        durationSec = seconds(duration),
        coverArtId = thumb.orNull() ?: parentThumb.orNull() ?: grandparentThumb.orNull(),
        year = year ?: parentYear,
        genre = genres.firstNotNullOfOrNull { it.tag.orNull() },
        starred = false,
        starredAt = null,
        userRating = stars(score),
        suffix = extension(part?.key) ?: extension(part?.file) ?: (part?.container ?: file?.container).orNull(),
        // Its name doesn't say what is in an .m4a.
        contentType = file?.audioCodec?.takeIf { it in setOf("alac", "ac3", "eac3") }?.let { "audio/$it" },
        bitRate = file?.bitrate?.takeIf { it > 0 },
        size = part?.size?.takeIf { it > 0 },
        path = part?.file,
        playCount = viewCount,
        played = iso(lastViewedAt),
        artists = emptyList(),
        audio = file?.audio(),
        created = iso(addedAt),
    )
    return PlexTrack(id, song, score, part?.key.orNull())
}

/** 0 is a file the server hasn't read yet. */
private fun seconds(durationMs: Long?): Int? = durationMs?.takeIf { it > 0 }?.let { ((it + 500) / 1000).toInt() }

/** A song without tags goes by its file, as Plex's own apps show it. */
private fun fileName(path: String?): String? =
    path?.substringAfterLast('/')?.substringAfterLast('\\')?.substringBeforeLast('.').orNull()

private fun extension(path: String?): String? = path?.substringAfterLast('/')
    ?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.length in 1..5 }

/**
 * Sample rate, depth and channels; the first two come only with a single track. No gains: Plex's loudness fields
 * aren't documented, nor what level they are measured against.
 */
private fun MediaDto.audio(): SongAudio? {
    val stream = parts.firstOrNull()?.streams?.firstOrNull { it.streamType == StreamDto.AUDIO }
    val rate = stream?.samplingRate?.takeIf { it > 0 }
    val depth = stream?.bitDepth?.takeIf { it > 0 }
    val channels = (stream?.channels ?: audioChannels)?.takeIf { it > 0 }
    if (rate == null && depth == null && channels == null) return null
    return SongAudio(null, null, null, null, samplingRate = rate, bitDepth = depth, channelCount = channels)
}

internal fun MetadataDto.toAlbum(serverId: String, tracks: List<PlexTrack> = emptyList()): PlexAlbum? {
    val id = itemId(serverId) ?: return null
    val score = PlexRating.toScore(userRating)
    val durations = tracks.mapNotNull { it.song.durationSec }
    val album = AlbumInfo(
        ref = id.ref,
        id = id.rawId,
        name = title.orEmpty(),
        artist = parentTitle.orNull(),
        artistId = rawId(serverId, parentRatingKey),
        year = year,
        songCount = leafCount ?: tracks.size.takeIf { it > 0 },
        durationSec = durations.takeIf { it.isNotEmpty() && it.size == tracks.size }?.sum(),
        coverArtId = thumb.orEmpty(),
        starred = false,
        starredAt = null,
        userRating = stars(score),
        playCount = viewCount,
        created = iso(addedAt),
        genre = genres.firstNotNullOfOrNull { it.tag.orNull() },
        // Subformat is the narrower one ("Compilation" where Format says "Album").
        releaseType = ReleaseMarkRules.subsonicReleaseType((subformats + formats).mapNotNull { it.tag })
            ?.name?.lowercase(),
        songs = tracks.map { it.song },
        played = iso(lastViewedAt),
        recordLabels = listOfNotNull(studio.orNull()),
        releaseDate = originallyAvailableAt?.take(ISO_DATE_LENGTH).orNull() ?: year?.toString(),
    )
    return PlexAlbum(id, album, score, tracks)
}

private const val ISO_DATE_LENGTH = 10

internal fun MetadataDto.toArtist(serverId: String, albums: List<PlexAlbum>? = null): PlexArtist? {
    val id = itemId(serverId) ?: return null
    val artist = ArtistInfo(
        ref = id.ref,
        id = id.rawId,
        name = title.orEmpty(),
        albumCount = albums?.size ?: childCount,
        coverArtId = thumb.orNull(),
        starred = false,
        starredAt = null,
        albums = albums.orEmpty().map { it.album },
    )
    return PlexArtist(id, artist, titleSort.orNull() ?: title.orEmpty(), albums.orEmpty())
}

/** Letter groups by the server's sort name, "#" for the rest, which comes first (as the apps' other services do). */
internal fun List<PlexArtist>.toIndex(): List<ArtistIndex> = this
    .groupBy { it.sortName.firstOrNull()?.uppercaseChar()?.takeIf(Char::isLetter)?.toString() ?: "#" }
    .entries.sortedBy { it.key }
    .map { (letter, artists) -> ArtistIndex(letter, artists.map { it.artist }) }

internal fun MetadataDto.toPlaylist(serverId: String, tracks: List<PlexTrack>? = null): PlexPlaylist? {
    val id = itemId(serverId) ?: return null
    val count = tracks?.size ?: leafCount
    val summary = PlaylistSummary(
        ref = id.ref,
        id = id.rawId,
        name = title.orEmpty(),
        owner = null,
        isPublic = null,
        comment = summary.orNull(),
        coverArtId = (composite.orNull() ?: thumb.orNull()).takeUnless { count == 0 },
        songCount = count,
        durationSec = seconds(duration),
        created = iso(addedAt),
        changed = iso(updatedAt),
        canWrite = false,
        ownedByMe = null,
    )
    return PlexPlaylist(id, summary, smart == true, tracks.orEmpty())
}
