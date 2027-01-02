package com.gpo.yoin.data.source

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaybackHandle
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.ReleaseDate
import com.gpo.yoin.data.model.PlaylistItemRef
import com.gpo.yoin.data.model.SearchResultType
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track

/**
 * A backend that provides music to Yoin (Subsonic, Spotify, …).
 *
 * The interface is sliced by concern so implementations can selectively support
 * features and UI can gate affordances via [capabilities]. Adding a new
 * provider means implementing this interface and declaring supported
 * capabilities — nothing else in the Repository/ViewModel/Composable layers
 * should need to change.
 */
interface MusicSource {
    /** Provider id matching [MediaId.provider] for entities this source emits. */
    val id: String

    val capabilities: Set<Capability>

    /**
     * The profile this source was built for (set by ProfileManager); null for
     * probes and tests. Work tied to an account, such as queued play reports,
     * keys on it rather than on the active profile id, which can disagree with
     * the active source for a beat during a switch.
     */
    val profileId: String? get() = null

    fun library(): MusicLibrary
    fun metadata(): MusicMetadata
    fun writeActions(): MusicWriteActions
    fun playback(): MusicPlayback

    /** How long a switch to this account waits for `library().ping()` before giving up. */
    val pingTimeoutMs: Long get() = DEFAULT_PING_TIMEOUT_MS

    /** Resolve a [CoverRef] this source emitted into a loadable URL. */
    fun resolveCoverUrl(ref: CoverRef, size: Int? = null): String?

    /**
     * Provider-specific warm-up run after a successful `library().ping()` in
     * [com.gpo.yoin.data.profile.ProfileManager.switchTo]. Best-effort — errors
     * are swallowed by the caller, a cold cache does not count as a failed
     * switch. Default no-op so providers can opt out.
     */
    suspend fun prime() = Unit

    /**
     * Forget any short-lived read cache, so the next reads ask the server.
     * Called on an explicit user refresh (pull-to-refresh, Retry), never on
     * navigation. Default no-op for sources without one.
     */
    fun invalidateReadCache() = Unit

    /** Release any long-lived resources (connection pools, open sockets). */
    fun dispose() = Unit

    companion object {
        const val DEFAULT_PING_TIMEOUT_MS: Long = 8_000L
    }
}

/**
 * Feature flags a [MusicSource] can declare. UI checks the active source's
 * capability set to decide whether to render entry points for features that
 * only some backends implement.
 *
 * Notes on what's *not* a capability:
 * - 5-star ratings: local-first (`local_ratings` Room table). Every provider
 *   stores ratings locally; Subsonic and Plex additionally push them to the
 *   server, Spotify no-ops server-side. The UI control is always shown.
 */
enum class Capability {
    FAVORITES,
    SEARCH,
    CATALOG_SEARCH,

    /** Search results can hold playlists: the search surface offers its Playlists chip. */
    SEARCH_PLAYLISTS,
    LIBRARY_ADD,

    /**
     * A whole album can be put into the user's library ([MusicWriteActions.saveAlbum]) — "Save to library" on an
     * album page: Spotify, Apple Music. Subsonic stars albums through favorites. Says nothing of taking it out
     * again ([ALBUM_REMOVE]).
     */
    ALBUM_SAVE,

    /**
     * An album in the library can be taken out again ([MusicWriteActions.removeAlbum]): Spotify. Apple Music's API
     * only adds, so an album there shows that it is in the library and the way out is Apple Music's own app.
     */
    ALBUM_REMOVE,

    /**
     * An album itself can be a favorite ([MusicWriteActions.setAlbumFavorite]), on a service whose albums are all in
     * the library already, so that there is nothing to save: a Subsonic server's stars.
     */
    ALBUM_FAVORITE,
    LIBRARY_SONGS,
    RANDOM_SONGS,
    PLAYLISTS_READ,
    PLAYLISTS_WRITE,

    /**
     * The service can receive a playlist copied from another profile
     * ([MusicWriteActions.createPlaylistWithTracks]): create one owned by the
     * user and fill it, in order. Narrower than [PLAYLISTS_WRITE], which also
     * lights up rename, delete and remove-track: Apple Music takes a new
     * library playlist through its API but offers no rename or delete there
     * (docs/playlist-transfer.md).
     */
    PLAYLIST_IMPORT,

    /**
     * A playlist of the service's own, anyone's, can be saved to the library
     * as it is ([MusicWriteActions.savePlaylist]): it stays the original and
     * follows it. Spotify and Apple Music; a Subsonic server's playlists are
     * all in its library already.
     */
    PLAYLIST_SAVE,
    LYRICS,

    /**
     * The player streams the service's files itself and the server can
     * transcode them to a lower bit rate (Subsonic `stream` with `maxBitRate`),
     * so Settings offers Streaming quality for Wi‑Fi and mobile data.
     */
    STREAM_QUALITY,

    /**
     * The local player decodes the service's files itself and the server
     * reports their ReplayGain (OpenSubsonic `replayGain`), so Settings offers
     * Volume leveling. Spotify and Apple Music level the volume themselves.
     */
    REPLAY_GAIN,

    /**
     * The player streams the service's files itself, so they can be kept on
     * the device (Subsonic): an album, a playlist or a song offers Download,
     * and Settings offers Downloads. Spotify and Apple Music don't allow it.
     */
    OFFLINE_DOWNLOAD,

    /**
     * The app reports plays to the service ([MusicPlayback.submitPlays] and
     * friends): Subsonic's and Plex's scrobble. Spotify and Apple Music count plays
     * themselves, so they don't declare it.
     */
    PLAY_REPORTING,

    /**
     * Sing (karaoke): the local player decodes the service's files itself, so their audio can go
     * through Yoin's vocal mixer — separated on the device or by the Lyra server (player/sing/).
     * Spotify and Apple Music play in their own players and don't declare it.
     */
    SING,
}

interface MusicLibrary {
    suspend fun ping(): Boolean

    suspend fun getAlbumList(type: String, size: Int = 20, offset: Int = 0): List<Album>
    suspend fun getAlbum(id: MediaId): Album?

    suspend fun getArtists(): List<ArtistIndex>
    suspend fun getArtist(id: MediaId): ArtistDetail?

    suspend fun getPlaylists(): List<Playlist>
    suspend fun getPlaylist(id: MediaId): Playlist?

    suspend fun getStarred(): Starred
    suspend fun getRandomSongs(size: Int = 20): List<Track>

    suspend fun search(query: String): SearchResults

    /**
     * [search], asking for up to [songCount] songs where the service's search takes a count past its default
     * (Subsonic's search3 answers 20 unless asked; the Inbox's artist-alone search weighs 25). Only the songs are
     * wanted. The default, for a service whose one page is already all it gives (Apple Music 25, Spotify 10), is
     * [search]'s answer.
     */
    suspend fun searchSongs(query: String, songCount: Int): SearchResults = search(query)

    /**
     * [type]'s results for [query] past the first [offset], for a type [search] said has more
     * ([SearchResults.more]). Only that type's rows; its [SearchResults.more] says whether still
     * more follow. The default, for a search that returns all it ever will, has none.
     */
    suspend fun searchMore(query: String, type: SearchResultType, offset: Int): SearchResults = SearchResults()

    /** Search saved content, distinct from a subscription provider's catalog. */
    suspend fun searchLibrary(query: String): SearchResults = search(query)

    suspend fun getLibrarySongs(size: Int = 100, offset: Int = 0): List<Track> =
        throw UnsupportedOperationException("Library song browsing is unavailable")

    /**
     * Albums the account played lately, newest first, from the provider's own
     * history — not Yoin's local log, so a new device still has them (owner F2,
     * 2026-10-05). Subsonic: the server's play counts; Spotify: recently-played
     * tracks' albums; Apple Music: recent/played.
     */
    suspend fun getRecentlyPlayedAlbums(size: Int = 20): List<Album> =
        throw UnsupportedOperationException("Recently played is unavailable")

    /**
     * One track by id, for what a stored id doesn't say by itself: the album of a track noted or rated but never
     * played in Yoin (docs/spotoolfy-migration.md §4.6). Null when the track is gone, or the provider has no
     * single-track lookup (the default).
     */
    suspend fun getTrack(id: MediaId): Track? = null

    /**
     * The service's tracks for each of [isrcs] (International Standard
     * Recording Codes), for matching a track copied from another service
     * (docs/playlist-transfer.md). One ISRC can name several tracks — the same
     * recording on an album and on a compilation. ISRCs the service doesn't
     * know are left out of the map; a service with no ISRC lookup keeps this
     * default, and matching falls back to search.
     */
    suspend fun tracksByIsrc(isrcs: List<String>): Map<String, List<Track>> = emptyMap()

    /**
     * [id] read whole for a playlist backup (docs/playlist-transfer.md): every
     * entry, however long the playlist, with [Playlist.unreadable] naming the
     * entries that aren't songs this service can give. The default is
     * [getPlaylist], for services whose read is already whole and skips
     * nothing.
     */
    suspend fun getPlaylistInFull(id: MediaId): Playlist? = getPlaylist(id)

    /**
     * Playlists the user can add songs to, for Add to playlist (YOI-49): their own and, where the
     * service has them, collaborative ones ([Playlist.collaborative]); in the service's own list
     * order, which the sheet's Recent sort falls back on; read fresh enough that their
     * [Playlist.snapshotId] / [Playlist.updatedAt] say whether a cached [playlistContents] still holds.
     * The default is [getPlaylists] filtered on [Playlist.canWrite].
     */
    suspend fun addablePlaylists(): List<Playlist> = getPlaylists().filter { it.canWrite }

    /**
     * What [playlist] holds, read as cheaply as the service allows, for the sheet's Saved in group:
     * the raw ids of its songs and, where the service dates its entries, when the newest was added
     * (Spotify `added_at`, the Recent sort's time there). Null when it can't be read. The default
     * reads [getPlaylist] (Subsonic: one `getPlaylist` request with every entry).
     */
    suspend fun playlistContents(playlist: Playlist): PlaylistContents? =
        getPlaylist(playlist.id)?.takeUnless { it.tracksUnavailable }?.let { full ->
            PlaylistContents(trackIds = full.tracks.mapTo(HashSet()) { it.id.rawId }, latestAddedAt = null, complete = true)
        }

    /**
     * Catalog release dates for albums whose library listing came without a day-precise one (回响 / Echoes'
     * background fill, data/echoes/). A batch read, [ids] at most 100. Ids the service can't date are left
     * out; a service with no such lookup keeps this default (its library listing is all there is).
     */
    suspend fun albumReleaseDates(ids: List<MediaId>): Map<MediaId, ReleaseDate> = emptyMap()
}

/**
 * A playlist's songs as Add to playlist's Saved in needs them ([MusicLibrary.playlistContents]).
 * [trackIds] are raw ids ([MediaId.rawId]) of the songs; [latestAddedAt] the ISO-8601 time the newest
 * entry was added, where the service dates entries; [complete] false when the read stopped at a
 * bound, so a song missing from [trackIds] may still be in it.
 */
data class PlaylistContents(
    val trackIds: Set<String>,
    val latestAddedAt: String?,
    val complete: Boolean,
)

interface MusicMetadata {
    suspend fun getLyrics(trackId: MediaId): Lyrics?

    /**
     * [trackId]'s title and artist in English, where the service shows them in another language: Apple Music's
     * Japan storefront writes Kim Petras as キム・ペトラス and "I LUV IT" as アイ・ラヴ・イット. Lyrics sources
     * index the names a song came out under, so a lookup that found nothing under the shown names tries these.
     * Null when there are none (the default).
     */
    suspend fun alternateNames(trackId: MediaId): TrackNames? = null

    /**
     * [trackId]'s title and artist as the service writes them in the languages the song is from, where they
     * differ by language: a Spotify app set to Japanese writes Hebe Tien ヒビ・ティエン, and asked in Taiwanese
     * Chinese Spotify answers 田馥甄. Lyrics sources index the original names, so a lookup that found nothing
     * under the shown names tries these too. Empty when the service has none to offer (the default).
     */
    suspend fun nativeNames(trackId: MediaId): List<TrackNames> = emptyList()

    /**
     * [trackId]'s ISRC, the code a recording keeps on every service, for looking up the names it was released
     * under elsewhere when the service's own names find no lyrics. Null when the service doesn't say (the
     * default). Read after [nativeNames], which may already have it.
     */
    suspend fun isrc(trackId: MediaId): String? = null

    /**
     * The album and artist [trackId] belongs to, for a song that came without them: Apple Music names them only
     * when the request included them, and its playlists, library songs and search rows don't; on every service,
     * Home's cards rebuild songs from local history without them, and Spotify's Made For You rows carry neither.
     * Null when the service can't say (the default).
     */
    suspend fun songLinks(trackId: MediaId): SongLinks? = null

    /**
     * A public web link to [id] (an album, artist, playlist or track) for
     * Share and "Open in …" — the provider's own app opens it where one is
     * installed. Null where there is none: a self-hosted server, or an item
     * that lives only in the user's library.
     */
    suspend fun webUrl(kind: WebLinkKind, id: MediaId): String? = null

    /**
     * A share link made on request, for Share where [webUrl] has none: a
     * Subsonic server's `createShare`, which anyone can open without an
     * account. Called only when the user taps Share, since each call makes a
     * new link on the server. [description] is shown on the share's page.
     * Null where the service makes none (the default); throws when the
     * server refused.
     */
    suspend fun createShareLink(kind: WebLinkKind, id: MediaId, description: String?): String? = null
}

/** What a [MusicMetadata.webUrl] points at; [path] is the URL segment both Spotify and Apple Music use. */
enum class WebLinkKind(val path: String) {
    Album("album"),
    Artist("artist"),
    Playlist("playlist"),
    Track("track"),
}

interface MusicWriteActions {
    suspend fun libraryMembership(trackId: MediaId): Result<LibraryMembership> =
        Result.failure(UnsupportedOperationException("Library membership is unavailable"))

    /** Added is returned only after membership has been confirmed. */
    suspend fun addToLibrary(trackId: MediaId): Result<LibraryMembership> =
        Result.failure(UnsupportedOperationException("Adding to the library is unavailable"))

    /**
     * Whether each of [tracks] is a favorite right now, asked of the service —
     * for one whose own lists can't tell (Spotify's saved-tracks mirror stops
     * at 200 of a library that can hold thousands). Tracks the service can't
     * be asked about are left out of the map. Gated by
     * [Capability.FAVORITES] like [setFavorite]; services whose tracks already
     * carry their exact state (Subsonic) keep this default. A read asked in
     * parts that fails after some answered fails with
     * [FavoriteStatesIncompleteException], which carries those answers.
     *
     * [albums]: albums whose saved state ([Capability.ALBUM_SAVE]) rides the
     * same requests rather than one of its own — the album page asks about
     * its album with its tracks. Their answers sit in the same map, keyed by
     * the album's id. A service without favorites answers [albumInLibrary].
     */
    suspend fun favoriteStates(
        tracks: List<Track>,
        albums: List<MediaId> = emptyList()
    ): Result<Map<MediaId, Boolean>> = Result.failure(UnsupportedOperationException("Favorite lookup is unavailable"))

    /** What the library has of the album [id], asked of the service now. Gated by [Capability.ALBUM_SAVE]. */
    suspend fun albumInLibrary(id: MediaId): Result<AlbumInLibrary> =
        favoriteStates(emptyList(), albums = listOf(id)).map { states ->
            AlbumInLibrary(
                when (states[id]) {
                    true -> LibraryMembership.Added
                    false -> LibraryMembership.NotAdded
                    null -> LibraryMembership.Unknown
                },
            )
        }

    /**
     * Puts the whole of [album] into the user's library. [LibraryMembership.Added]: the library has it, already or
     * now; [LibraryMembership.Pending]: accepted, and the library couldn't be asked. Fails with
     * [AlbumNotSavableException] where the service can't add this one and [LibraryAddUnconfirmedException] where it
     * said yes and the album never came. Gated by [Capability.ALBUM_SAVE].
     */
    suspend fun saveAlbum(album: Album): Result<LibraryMembership> =
        Result.failure(UnsupportedOperationException("Saving albums is unavailable"))

    /** Takes [album] out of the user's library. Gated by [Capability.ALBUM_REMOVE]. */
    suspend fun removeAlbum(album: Album): Result<Unit> =
        Result.failure(UnsupportedOperationException("Removing albums is unavailable"))

    /** Makes the album [id] a favorite, or no longer one. Gated by [Capability.ALBUM_FAVORITE]. */
    suspend fun setAlbumFavorite(id: MediaId, favorite: Boolean): Result<Unit> =
        Result.failure(UnsupportedOperationException("Favorite albums are unavailable"))

    /** Favourite / like / star — semantics vary, but the UI concept is boolean. */
    suspend fun setFavorite(id: MediaId, favorite: Boolean): Result<Unit>

    /**
     * Follow / unfollow an artist. Distinct from [setFavorite] because some
     * providers separate the two (Spotify: `PUT /me/library` with an artist
     * URI, NOT the saved-tracks like). Defaults to [setFavorite] for providers
     * where starring an artist and following it are the same action (Subsonic).
     */
    suspend fun setArtistFollowed(id: MediaId, followed: Boolean): Result<Unit> =
        setFavorite(id, followed)

    /** 0–5 star rating (Subsonic). Providers without this concept return failure. */
    suspend fun setRating(trackId: MediaId, rating: Int): Result<Unit>

    /**
     * The rating as Yoin holds it: [score] 0–10, null when it was taken away. A service with a finer scale than whole
     * stars (Plex) sends that; the default sends [stars], the same in the 0–5 of [setRating].
     */
    suspend fun setScore(trackId: MediaId, score: Float?, stars: Int): Result<Unit> = setRating(trackId, stars)

    // ── Playlist mutation ───────────────────────────────────────────────
    //
    // Implementations MUST gate UI affordances via [Playlist.canWrite] — some
    // endpoints (e.g. Spotify `PUT /playlists/{id}`) will 403 on a followed-
    // but-not-owned playlist, which the caller cannot distinguish from a
    // transient network failure without the flag.

    /**
     * Saves the service's own playlist [id] to the library: the original, not a copy, whoever made it. One already
     * there (the listener's own too) is done: [LibraryMembership.Added]. [LibraryMembership.Pending] is accepted but
     * not confirmed. Fails with [PlaylistNotSavableException] where the service can't save this one. Gated by
     * [Capability.PLAYLIST_SAVE].
     */
    suspend fun savePlaylist(id: MediaId): Result<LibraryMembership> =
        Result.failure(UnsupportedOperationException("Saving playlists is unavailable"))

    /** Create a new playlist owned by the current profile. */
    suspend fun createPlaylist(name: String, description: String? = null): Result<Playlist>

    /**
     * Create a playlist named [name] holding [tracks] in order — the end of a
     * copy from another profile ([Capability.PLAYLIST_IMPORT]). By default
     * [createPlaylist], then [addTracksToPlaylist] in batches of
     * [PLAYLIST_ADD_BATCH]; a service whose create takes tracks itself
     * (Apple Music) sends the first batch with it. A failure after the
     * playlist was made fails with [PartialPlaylistImportException], which
     * names the playlist and how many tracks it got.
     */
    suspend fun createPlaylistWithTracks(
        name: String,
        description: String?,
        tracks: List<MediaId>,
    ): Result<Playlist> {
        val created = createPlaylist(name, description).getOrElse { return Result.failure(it) }
        var added = 0
        for (batch in tracks.chunked(PLAYLIST_ADD_BATCH)) {
            addTracksToPlaylist(created.id, batch).onFailure { cause ->
                if (cause is kotlinx.coroutines.CancellationException) throw cause
                return Result.failure(PartialPlaylistImportException(created, added, cause))
            }
            added += batch.size
        }
        return Result.success(created.copy(songCount = tracks.size))
    }

    /** Rename (and optionally re-describe) an existing playlist. */
    suspend fun renamePlaylist(
        id: MediaId,
        name: String,
        description: String? = null,
    ): Result<Unit>

    /**
     * Delete a playlist. Spotify has no true delete — this is implemented as
     * "unfollow your own playlist", which behaves the same way from the
     * user's point of view (the playlist disappears from `/me/playlists`).
     */
    suspend fun deletePlaylist(id: MediaId): Result<Unit>

    /**
     * Append tracks to a playlist. Returns the new snapshot id when the
     * provider supports optimistic concurrency (Spotify), or `null`
     * (Subsonic). Callers should pass that id to the next mutation to
     * detect concurrent edits.
     */
    suspend fun addTracksToPlaylist(
        playlistId: MediaId,
        tracks: List<MediaId>,
    ): Result<String?>

    /**
     * Remove items from a playlist by [PlaylistItemRef.position]. Providers
     * that key removal by track uri (Spotify) will convert
     * [PlaylistItemRef.trackId] + [PlaylistItemRef.position] to their native
     * shape. Pass the [snapshotId] returned by a previous mutation (Spotify)
     * to detect concurrent edits; Subsonic ignores it. Returns the new
     * snapshot id where applicable.
     */
    suspend fun removeTracksFromPlaylist(
        playlistId: MediaId,
        items: List<PlaylistItemRef>,
        snapshotId: String? = null,
    ): Result<String?>
}

interface MusicPlayback {
    suspend fun handleFor(track: Track): PlaybackHandle

    // ── Play reporting ([Capability.PLAY_REPORTING]) ──────────────────
    // Providers without it keep these defaults: a failure, never a silent success.

    /** Tell the service [trackId] started playing ("now playing"); it is not counted as a play. */
    suspend fun reportNowPlaying(trackId: MediaId): Result<Unit> = playReportingUnsupported()

    /**
     * Count [plays], oldest first, each dated when it was heard. Fails with
     * [PlayReportRejectedException] when the service refuses them for good
     * (sending again won't help); any other failure is worth retrying.
     */
    suspend fun submitPlays(plays: List<PlayReport>): Result<Unit> = playReportingUnsupported()

    /**
     * How many plays one [submitPlays] may carry: 1 where the service takes a play a request, so that a batch cut off
     * half way isn't sent, and counted, a second time.
     */
    val playsPerReport: Int get() = Int.MAX_VALUE

    /** Whether [reportPlaybackState] reaches the service (OpenSubsonic `playbackReport`). */
    suspend fun supportsPlaybackStateReport(): Boolean = false

    /**
     * Live player state for the service's now-playing view: [state] is one of
     * starting / playing / paused / stopped. Never counts a play; plays go
     * through [submitPlays] only.
     */
    suspend fun reportPlaybackState(trackId: MediaId, state: String, positionMs: Long): Result<Unit> =
        playReportingUnsupported()
}

private fun playReportingUnsupported(): Result<Unit> =
    Result.failure(UnsupportedOperationException("This service doesn't take play reports"))

/** One play for [MusicPlayback.submitPlays]: [timeMs] is when it was heard (epoch ms). */
data class PlayReport(val trackId: MediaId, val timeMs: Long)

/** The service refused plays for good (a song it no longer has). */
class PlayReportRejectedException(message: String?, cause: Throwable? = null) : Exception(message, cause)

/** A song's title and artist under one set of names; see [MusicMetadata.alternateNames]. */
data class TrackNames(val title: String, val artist: String)

/** Tracks a single add request carries: Spotify's limit for `POST /playlists/{id}/items`. */
const val PLAYLIST_ADD_BATCH = 100

/**
 * [MusicWriteActions.createPlaylistWithTracks] made [playlist] but stopped
 * after [added] tracks: the playlist stays, with what it got.
 */
class PartialPlaylistImportException(
    val playlist: Playlist,
    val added: Int,
    cause: Throwable,
) : Exception("Playlist created with $added tracks before a failure", cause)

/** [MusicWriteActions.savePlaylist]: the service can't put this playlist in the library; a copy of it is all there is. */
class PlaylistNotSavableException(cause: Throwable? = null) : Exception("The service can't save this playlist", cause)

/**
 * What a library has of an album. [membership] speaks of the whole of it: an album only some of whose songs are there
 * is [LibraryMembership.NotAdded]. [songs]: those of its songs that are, where the service tells.
 */
data class AlbumInLibrary(val membership: LibraryMembership, val songs: Set<MediaId> = emptySet())

/** [MusicWriteActions.saveAlbum]: the service can't put this album in the library. */
class AlbumNotSavableException(cause: Throwable? = null) : Exception("The service can't save this album", cause)

/** The service accepted a library add, and the library still didn't have it at the end of the wait. */
class LibraryAddUnconfirmedException : Exception("The service accepted it, but the library doesn't have it")

/** Where a song leads: its album and its (first) artist, either unknown. */
data class SongLinks(val albumId: MediaId?, val artistId: MediaId?)
