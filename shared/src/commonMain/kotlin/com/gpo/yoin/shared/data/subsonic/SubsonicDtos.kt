package com.gpo.yoin.shared.data.subsonic

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Wire shapes of the Subsonic / OpenSubsonic JSON API. Ported from the Android
 * app's data/remote/SubsonicModels.kt (same field names and defaults), plus a
 * few fields Android doesn't read yet (discNumber, playCount, userRating on
 * albums, playlist coverArt, structured-lyrics offset, plain getLyrics).
 * Internal: Swift only sees the neutral models in data.model.
 */

@Serializable
internal data class SubsonicEnvelope(
    @SerialName("subsonic-response") val response: SubsonicBody,
)

@Serializable
internal data class SubsonicBody(
    val status: String,
    val version: String? = null,
    val type: String? = null,
    val serverVersion: String? = null,
    val openSubsonic: Boolean? = null,
    val error: SubsonicErrorDto? = null,
    val album: AlbumDto? = null,
    val artist: ArtistDetailDto? = null,
    val artists: ArtistsDto? = null,
    val albumList2: AlbumListDto? = null,
    val searchResult3: SearchResultDto? = null,
    val starred2: StarredDto? = null,
    val randomSongs: SongListDto? = null,
    val song: SongDto? = null,
    val playlists: PlaylistsDto? = null,
    val playlist: PlaylistDto? = null,
    val lyricsList: LyricsListDto? = null,
    val lyrics: PlainLyricsDto? = null,
    val openSubsonicExtensions: List<OpenSubsonicExtensionDto>? = null,
    val shares: SharesDto? = null,
)

@Serializable
internal data class SharesDto(
    val share: List<ShareDto> = emptyList(),
)

@Serializable
internal data class ShareDto(
    val id: String? = null,
    val url: String? = null,
)

@Serializable
internal data class OpenSubsonicExtensionDto(
    val name: String,
    val versions: List<Int>? = null,
)

@Serializable
internal data class SubsonicErrorDto(
    val code: Int,
    val message: String? = null,
)

@Serializable
internal data class ArtistDto(
    val id: String,
    val name: String,
    val albumCount: Int? = null,
    val coverArt: String? = null,
    val starred: String? = null,
)

@Serializable
internal data class ArtistDetailDto(
    val id: String,
    val name: String,
    val albumCount: Int? = null,
    val coverArt: String? = null,
    val starred: String? = null,
    val album: List<AlbumDto> = emptyList(),
)

@Serializable
internal data class ArtistIndexDto(
    val name: String,
    val artist: List<ArtistDto> = emptyList(),
)

@Serializable
internal data class ArtistsDto(
    val index: List<ArtistIndexDto> = emptyList(),
)

@Serializable
internal data class AlbumDto(
    val id: String,
    val name: String,
    val artist: String? = null,
    val artistId: String? = null,
    val coverArt: String? = null,
    val songCount: Int? = null,
    val duration: Int? = null,
    val playCount: Int? = null,
    val year: Int? = null,
    val genre: String? = null,
    val starred: String? = null,
    val userRating: Int? = null,
    val created: String? = null,
    /** OpenSubsonic (Navidrome): when the user last played it, ISO-8601. */
    val played: String? = null,
    val song: List<SongDto> = emptyList(),
    val releaseTypes: List<String> = emptyList(),
    /** OpenSubsonic: the release's version ("Deluxe", "全景声"), from the files' ALBUMVERSION tag. */
    val version: String? = null,
    /** OpenSubsonic: this release's date (RELEASEDATE tag), as far as the tags give it. */
    val releaseDate: ItemDateDto? = null,
    /** OpenSubsonic: the original release's date (ORIGINALDATE tag). */
    val originalReleaseDate: ItemDateDto? = null,
    /** OpenSubsonic: the record labels (LABEL / PUBLISHER tags); absent on older servers. */
    val recordLabels: List<RecordLabelDto> = emptyList(),
    /** OpenSubsonic: "explicit", "clean", or "" when the tags don't say (Navidrome: ITUNESADVISORY). */
    val explicitStatus: String? = null,
    /** OpenSubsonic: every credited album artist (ArtistID3), with ids; absent on older servers. */
    val artists: List<SongArtistDto> = emptyList(),
)

/** OpenSubsonic ItemDate: every part optional (Navidrome sends `{}` or just a year when that's all it has). */
@Serializable
internal data class ItemDateDto(
    val year: Int? = null,
    val month: Int? = null,
    val day: Int? = null,
)

/** OpenSubsonic RecordLabel: just its name. */
@Serializable
internal data class RecordLabelDto(
    val name: String? = null,
)

@Serializable
internal data class AlbumListDto(
    val album: List<AlbumDto> = emptyList(),
)

@Serializable
internal data class SongDto(
    val id: String,
    val parent: String? = null,
    val title: String? = null,
    val album: String? = null,
    val artist: String? = null,
    val track: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val genre: String? = null,
    val coverArt: String? = null,
    val size: Long? = null,
    val contentType: String? = null,
    val suffix: String? = null,
    val duration: Int? = null,
    val bitRate: Int? = null,
    val path: String? = null,
    val albumId: String? = null,
    val artistId: String? = null,
    val starred: String? = null,
    val userRating: Int? = null,
    val playCount: Int? = null,
    /** OpenSubsonic (Navidrome): when the user last played it, ISO-8601. */
    val played: String? = null,
    /** OpenSubsonic `artists`: every credited artist of the song, one by one. */
    val artists: List<SongArtistDto> = emptyList(),
    /** OpenSubsonic `replayGain` (#139). */
    val replayGain: ReplayGainDto? = null,
    /** OpenSubsonic audio format (#121). */
    val samplingRate: Int? = null,
    val bitDepth: Int? = null,
    val channelCount: Int? = null,
    /** OpenSubsonic: beats per minute (0: the server doesn't know). */
    val bpm: Int? = null,
    /** The file's comment tag. */
    val comment: String? = null,
    /** When the file was added to the library, ISO-8601. */
    val created: String? = null,
    /** OpenSubsonic: the song's composers as one line. */
    val displayComposer: String? = null,
    /** OpenSubsonic: "explicit", "clean", or "" when the tags don't say (Navidrome: ITUNESADVISORY). */
    val explicitStatus: String? = null,
)

/** OpenSubsonic `ReplayGain`: gains in dB, peaks linear. */
@Serializable
internal data class ReplayGainDto(
    val trackGain: Double? = null,
    val albumGain: Double? = null,
    val trackPeak: Double? = null,
    val albumPeak: Double? = null,
)

/** OpenSubsonic `ArtistID3` as a song's `artists` entry. */
@Serializable
internal data class SongArtistDto(
    val id: String? = null,
    val name: String = "",
)

@Serializable
internal data class SearchResultDto(
    val artist: List<ArtistDto> = emptyList(),
    val album: List<AlbumDto> = emptyList(),
    val song: List<SongDto> = emptyList(),
)

@Serializable
internal data class StarredDto(
    val artist: List<ArtistDto> = emptyList(),
    val album: List<AlbumDto> = emptyList(),
    val song: List<SongDto> = emptyList(),
)

@Serializable
internal data class SongListDto(
    val song: List<SongDto> = emptyList(),
)

@Serializable
internal data class PlaylistsDto(
    val playlist: List<PlaylistDto> = emptyList(),
)

@Serializable
internal data class PlaylistDto(
    val id: String,
    val name: String,
    val owner: String? = null,
    @SerialName("public") val isPublic: Boolean? = null,
    @SerialName("readonly") val isReadOnly: Boolean? = null,
    val comment: String? = null,
    val coverArt: String? = null,
    val created: String? = null,
    val changed: String? = null,
    val songCount: Int? = null,
    val duration: Int? = null,
    val entry: List<SongDto> = emptyList(),
)

@Serializable
internal data class LyricsListDto(
    val structuredLyrics: List<StructuredLyricsDto> = emptyList(),
)

@Serializable
internal data class StructuredLyricsDto(
    val lang: String? = null,
    val synced: Boolean = false,
    /** OpenSubsonic: milliseconds; positive shows lines sooner. */
    val offset: Long? = null,
    val line: List<SyncedLineDto> = emptyList(),
)

@Serializable
internal data class SyncedLineDto(
    val start: Long? = null,
    val value: String = "",
)

/** Classic `getLyrics` (artist + title): one plain text blob. */
@Serializable
internal data class PlainLyricsDto(
    val artist: String? = null,
    val title: String? = null,
    val value: String? = null,
)
