package com.gpo.yoin.data.source

import androidx.annotation.StringRes
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId

data class ServiceFeatures(
    val id: String,
    @param:StringRes @get:StringRes val nameRes: Int,
    val integrated: Boolean,
    val capabilities: Set<Capability>,
    /**
     * Now Playing offers Devices (the pill, the top-bar icon): Spotify Connect's
     * devices, or this phone with the Chromecasts and DLNA speakers Yoin can
     * play a server's stream on. Not Apple Music (owner 2026-12-01 「Apple music的
     * devices 应该删掉」): MusicKit plays on this phone only, so its sheet only
     * ever said "No devices found."
     */
    val hasDevices: Boolean = true,
    /**
     * The service's favorites are its library: a liked song, a saved album and
     * a followed artist are what the library holds (Spotify). Library then has
     * no Favorites tab of its own — Songs is the liked list, newest like first,
     * and plays as that collection; Artists keeps only the followed ones. Set
     * here, never inferred from [capabilities]: Subsonic has favorites and a
     * library too, and keeps its Favorites tab.
     */
    val favoritesAreLibrary: Boolean = false,
    /**
     * The service lists no songs of its own to page through, so Library's
     * Songs is its albums' songs: the most recently added album first, each
     * in its track order, a page of albums at a time as the list scrolls
     * (Subsonic: `getAlbumList2` type=newest, then each album). Set here, as
     * [favoritesAreLibrary] is: [Capability.RANDOM_SONGS] stays for Home's
     * grid and says nothing about Library.
     */
    val songsFromNewestAlbums: Boolean = false,
    /**
     * Library's Songs is the service's library songs in title order, which the
     * service doesn't send them in, so Library sorts them itself, as
     * Alphabetical sorts the other views (Apple Music: `/v1/me/library/songs`
     * came in two A–Z runs, the second from row 234). Not Spotify's, whose
     * Songs is Liked Songs newest first ([favoritesAreLibrary]).
     */
    val songsByTitle: Boolean = false,
    /**
     * Library's Songs is read from the service this many at a time (its page
     * limit), the pages all asked for at once and each shown as it lands; the
     * last list read is kept per account and shown at once the next time Songs
     * opens, while the service is read again (Apple Music: `/v1/me/library/songs`
     * answers 100 at most, with catalog, album and artist includes, so 500 songs
     * one page after another took ~15 s on the Pixel Tablet). Null where Songs
     * comes in one read (Spotify's Liked Songs, from its synced local mirror).
     */
    val librarySongsPage: Int? = null,
    /**
     * Library lists whose items carry the date they joined the library
     * ([com.gpo.yoin.data.model.Album.libraryAddedAt],
     * [com.gpo.yoin.data.model.Playlist.libraryAddedAt]), so Library offers
     * Recently added for them. Followed and library artists carry no such
     * date on any service.
     */
    val albumsHaveLibraryDates: Boolean = false,
    val playlistsHaveLibraryDates: Boolean = false,
    /**
     * The service only accepts a library add and puts it in later, or not at all (Apple Music's 202), so an album
     * being saved shows as on its way until the library has it. Off where the write's answer is the last word
     * (Spotify): there the row turns at once.
     */
    val confirmsAlbumSaves: Boolean = false,
    /**
     * Library's Alphabetical and Creator sorts skip a leading article ("The
     * Beatles" under B), as the service's own lists do (Subsonic's
     * `ignoredArticles`).
     */
    val sortIgnoresArticles: Boolean = false,
    // Home's Activities come from the service's own history, which names
    // artists without portraits: Home looks them up (owner Q16). Off where
    // the Activities are Yoin's local records, which carry their covers.
    val activityArtistPortraits: Boolean = false,
    @param:StringRes @get:StringRes val saveLabel: Int = R.string.settings_feature_save_favorites,
    @param:StringRes @get:StringRes val removeLabel: Int = R.string.settings_feature_remove_favorites,
) {
    val supportsFavorites: Boolean get() = Capability.FAVORITES in capabilities
    val supportsLibraryAdd: Boolean get() = Capability.LIBRARY_ADD in capabilities
}

/** Shared by MusicSource implementations and service explanations. No credentials or live account state. */
object ServiceFeatureCatalog {
    val subsonic = ServiceFeatures(
        id = MediaId.PROVIDER_SUBSONIC,
        nameRes = R.string.settings_feature_name_subsonic,
        songsFromNewestAlbums = true,
        // AlbumID3.created and a playlist's created.
        albumsHaveLibraryDates = true,
        playlistsHaveLibraryDates = true,
        sortIgnoresArticles = true,
        integrated = true,
        capabilities = setOf(
            Capability.FAVORITES,
            Capability.ALBUM_FAVORITE,
            Capability.SEARCH,
            Capability.RANDOM_SONGS,
            Capability.PLAYLISTS_READ,
            Capability.PLAYLISTS_WRITE,
            Capability.PLAYLIST_IMPORT,
            Capability.LYRICS,
            Capability.STREAM_QUALITY,
            Capability.REPLAY_GAIN,
            Capability.OFFLINE_DOWNLOAD,
            Capability.PLAY_REPORTING,
            Capability.SING,
        ),
    )
    val spotify = ServiceFeatures(
        id = MediaId.PROVIDER_SPOTIFY,
        nameRes = R.string.settings_feature_name_spotify,
        saveLabel = R.string.settings_feature_save_spotify,
        removeLabel = R.string.settings_feature_remove_spotify,
        favoritesAreLibrary = true,
        // A saved album's added_at; /me/playlists carries no date.
        albumsHaveLibraryDates = true,
        integrated = true,
        // recently-played names each play's artists without images.
        activityArtistPortraits = true,
        capabilities = setOf(
            Capability.FAVORITES,
            Capability.SEARCH,
            Capability.CATALOG_SEARCH,
            Capability.SEARCH_PLAYLISTS,
            Capability.ALBUM_SAVE,
            Capability.ALBUM_REMOVE,
            // Library Songs is Liked Songs, read from the synced cache by
            // YoinRepository; RANDOM_SONGS stays for Home's grid.
            Capability.LIBRARY_SONGS,
            Capability.RANDOM_SONGS,
            Capability.PLAYLISTS_READ,
            Capability.PLAYLISTS_WRITE,
            Capability.PLAYLIST_IMPORT,
            Capability.PLAYLIST_SAVE,
        ),
    )

    val appleMusic = ServiceFeatures(
        id = MediaId.PROVIDER_APPLE_MUSIC,
        nameRes = R.string.settings_feature_name_apple,
        // Library albums' and library playlists' dateAdded.
        albumsHaveLibraryDates = true,
        playlistsHaveLibraryDates = true,
        songsByTitle = true,
        confirmsAlbumSaves = true,
        librarySongsPage = 100,
        hasDevices = false,
        integrated = true,
        capabilities = setOf(
            Capability.SEARCH,
            Capability.CATALOG_SEARCH,
            Capability.SEARCH_PLAYLISTS,
            Capability.LIBRARY_ADD,
            // Not ALBUM_REMOVE: Apple's API refuses to take anything out of a library.
            Capability.ALBUM_SAVE,
            Capability.LIBRARY_SONGS,
            Capability.PLAYLISTS_READ,
            // A new library playlist with songs in it, the end of a copy from
            // another profile. Not PLAYLISTS_WRITE: Apple's API has no rename,
            // delete or remove for them (docs/playlist-transfer.md).
            Capability.PLAYLIST_IMPORT,
            Capability.PLAYLIST_SAVE,
        ),
    )

    /**
     * No favorites: Plex has no hearts, only ratings, which every service has here. Playlists are read-only, and
     * downloads, Blend and playing on other devices aren't there yet (YOI-175). Sing is always on this device.
     */
    val plex = ServiceFeatures(
        id = MediaId.PROVIDER_PLEX,
        nameRes = R.string.settings_feature_name_plex,
        songsFromNewestAlbums = true,
        // An item's addedAt.
        albumsHaveLibraryDates = true,
        playlistsHaveLibraryDates = true,
        // The server sorts by titleSort, "Beatles" for "The Beatles".
        sortIgnoresArticles = true,
        hasDevices = false,
        integrated = true,
        capabilities = setOf(
            Capability.SEARCH,
            Capability.RANDOM_SONGS,
            Capability.PLAYLISTS_READ,
            Capability.LYRICS,
            Capability.STREAM_QUALITY,
            Capability.PLAY_REPORTING,
            Capability.SING,
        ),
    )
    val local = ServiceFeatures(
        id = MediaId.PROVIDER_LOCAL,
        nameRes = R.string.settings_feature_name_local,
        integrated = false,
        capabilities = emptySet(),
    )
    val entries = listOf(subsonic, spotify, appleMusic, plex, local)

    fun forProvider(id: String?): ServiceFeatures = entries.firstOrNull { it.id == id }
        ?: ServiceFeatures(
            id = id.orEmpty(),
            nameRes = R.string.settings_feature_name_unknown,
            integrated = false,
            capabilities = emptySet(),
        )
}
