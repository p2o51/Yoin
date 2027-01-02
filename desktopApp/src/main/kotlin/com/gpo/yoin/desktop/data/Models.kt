package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.filled
import com.gpo.yoin.shared.data.model.Lyrics
import kotlinx.serialization.Serializable

/** What a library cell is; picks its backdrop shape (Android WidgetShapeKind) and what a click opens. */
enum class ItemKind { ALBUM, ARTIST, PLAYLIST, SONG }

/**
 * One album, artist, playlist or song as the desktop pages show it, provider-neutral. [coverUrl] may
 * carry the service's auth (Subsonic's t/s): keep it in memory, never persist or log it; [coverRef]
 * is the persistable form ([MusicLibrary.coverUrl] rebuilds the URL).
 */
data class LibraryItem(
    val id: String,
    val kind: ItemKind,
    val source: DesktopSource,
    val title: String,
    val subtitle: String? = null,
    val coverUrl: String? = null,
    val coverRef: String? = null,
    val year: Int? = null,
    val songCount: Int? = null,
    val durationSec: Int? = null,
    val artistId: String? = null,
    /** ISO-8601 when it came onto the server / into the library. */
    val addedAt: String? = null,
    /** ISO-8601 of the last play the server knows of. */
    val playedAt: String? = null,
    val playCount: Int? = null,
    /** "album" / "ep" / "single" / "compilation" when known. */
    val releaseType: String? = null,
    val starred: Boolean = false,
    /** ISO-8601 of the last change (a playlist's Subsonic `changed`), when the service tells. */
    val updatedAt: String? = null,
    /**
     * A playlist the signed-in user may rename, delete and take songs out of (Android `Playlist.canWrite`: Subsonic not
     * read-only and theirs, Spotify their own; never Apple Music).
     */
    val editable: Boolean = false,
    /**
     * An album's release date, ISO at the precision the service gives ("2014-05-20", "2014-05", "2014"); only a
     * day-precise one takes part in 回响 / Echoes' anniversaries (Android `library_album_dates`).
     */
    val releaseDate: String? = null,
    /** The service marks it Explicit (Android `Album.isExplicit`: OpenSubsonic `explicitStatus`, Apple Music `contentRating`). */
    val explicit: Boolean = false,
    /**
     * The service marks it Clean (OpenSubsonic `explicitStatus` "clean", Apple Music `contentRating` "clean"): the edition
     * an explicit twin pairs with on the artist page ([contentRating], :shared `ExplicitTwins`). False when not said.
     */
    val clean: Boolean = false,
) {
    val key: String get() = itemKey(source, kind, id)

    /** A playlist's name, which its letter cover is made from when it has no artwork (LetterCover.kt); null otherwise. */
    val letterName: String? get() = title.takeIf { kind == ItemKind.PLAYLIST }

    /** Explicit, Clean, or unknown (null) as :shared's release rules read it. */
    val contentRating: com.gpo.yoin.shared.release.ContentRating?
        get() = when {
            explicit -> com.gpo.yoin.shared.release.ContentRating.Explicit
            clean -> com.gpo.yoin.shared.release.ContentRating.Clean
            else -> null
        }

    /**
     * Its release kind as the service gave it (never guessed), through :shared's rules: Subsonic `releaseTypes` (already
     * read), Spotify `album_type` with a "single" of four or more songs an EP, Apple Music `isSingle` / `isCompilation` /
     * the " - EP" / " - Single" suffix (read by the mapper).
     */
    val releaseKind: com.gpo.yoin.shared.release.ReleaseType?
        get() = when (source) {
            DesktopSource.SPOTIFY_CONNECT -> com.gpo.yoin.shared.release.YoinReleaseMarks.spotifyReleaseType(releaseType, songCount)
            else -> com.gpo.yoin.shared.release.ReleaseType.entries.firstOrNull { it.name.equals(releaseType, ignoreCase = true) }
        }
}

fun itemKey(source: DesktopSource, kind: ItemKind, id: String) = "${source.name.lowercase()}:${kind.name.lowercase()}:$id"

/** A song row: the playable [track] plus what the album page, About and the scrapbook show. */
data class TrackItem(
    val track: DesktopTrack,
    val number: Int? = null,
    val disc: Int? = null,
    val albumId: String? = null,
    val artistId: String? = null,
    val coverRef: String? = null,
    val year: Int? = null,
    val genre: String? = null,
    val starred: Boolean = false,
    /** The server's own 1–5 rating, when it has one. */
    val serverRating: Int? = null,
    val playCount: Int? = null,
    val format: String? = null,
    val bitRate: Int? = null,
    val sampleRate: Int? = null,
    val bitDepth: Int? = null,
    val composer: String? = null,
    val addedAt: String? = null,
    /** The service marks the song Explicit (OpenSubsonic `explicitStatus`, Spotify `explicit`, Apple Music `contentRating`). */
    val explicit: Boolean = false,
) {
    val key: String get() = trackKey(track)
}

/**
 * Whether the song lacks something its rows and the player show: whoever queued it (an Inbox entry, a song list) knew only
 * part of it. An Inbox entry's own audio is what its file says; no service knows more of it.
 */
val TrackItem.lacksDetails: Boolean
    get() = !InboxAudio.isInbox(track.id) && (
        track.title.isBlank() || track.artist.isBlank() || track.album.isNullOrBlank() || track.coverUrl == null || coverRef == null ||
            (track.durationMs ?: 0) <= 0
        )

/** This row with what it lacks from [known], the same song as its service tells it; what is there stays ([DesktopTrack.filled]). */
fun TrackItem.filled(known: TrackItem): TrackItem = known.copy(
    track = track.filled(known.track),
    albumId = albumId ?: known.albumId,
    artistId = artistId ?: known.artistId,
    coverRef = coverRef ?: known.coverRef,
)

fun trackKey(t: DesktopTrack) = trackKeyOf(t.source, t.id)

fun trackKeyOf(source: DesktopSource, id: String) = "${source.name.lowercase()}:$id"

/** An album or playlist page: its head and its songs. */
data class TrackCollection(
    val head: LibraryItem,
    val tracks: List<TrackItem>,
    val releaseDate: String? = null,
    val genre: String? = null,
    val labels: List<String> = emptyList(),
    /**
     * The service's own notes on the album, as plain text (Apple Music `editorialNotes`, the catalog's for a library
     * album; Android `Album.editorialNotes`): the scrapbook's About paragraph when present.
     */
    val editorialNotes: String? = null,
)

data class ArtistPage(
    val artist: LibraryItem,
    val albums: List<LibraryItem>,
    val topTracks: List<TrackItem> = emptyList(),
)

data class SearchHits(
    val songs: List<TrackItem> = emptyList(),
    val albums: List<LibraryItem> = emptyList(),
    val artists: List<LibraryItem> = emptyList(),
    val playlists: List<LibraryItem> = emptyList(),
    /** The kinds the service has more of ([MusicLibrary.searchMore]); a search's answer only. */
    val more: Set<ItemKind> = emptySet(),
) {
    val isEmpty: Boolean get() = songs.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty()
}

/**
 * A track as the local store keeps it (recent plays): no stream URL and no cover URL, which carry a
 * Subsonic account's token; [coverRef] is rebuilt into a URL by the account's library.
 */
@Serializable
data class TrackSnapshot(
    val id: String,
    val source: DesktopSource,
    val title: String,
    val artist: String,
    val album: String? = null,
    val albumId: String? = null,
    val artistId: String? = null,
    val coverRef: String? = null,
    val durationMs: Long? = null,
)

fun TrackItem.snapshot() = TrackSnapshot(
    id = track.id, source = track.source, title = track.title, artist = track.artist, album = track.album,
    albumId = albumId, artistId = artistId, coverRef = coverRef, durationMs = track.durationMs,
)

/**
 * Lyrics for the playing track, with where they came from ([provider] "server", "qq", "netease", "huawei", "lrclib";
 * [providerSongId] the provider's own id, for its translation) and, once Translate found one, each line's translation
 * by index into [lyrics]' lines (Android `LyricLine.translation`; lines the source left untranslated are absent).
 */
data class TrackLyrics(
    val lyrics: Lyrics?,
    val provider: String?,
    val providerSongId: String? = null,
    val translations: Map<Int, String> = emptyMap(),
) {
    val hasTranslation: Boolean get() = translations.values.any { it.isNotBlank() }
}
