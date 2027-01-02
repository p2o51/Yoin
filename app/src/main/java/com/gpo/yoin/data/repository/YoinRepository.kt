package com.gpo.yoin.data.repository

import com.gpo.yoin.data.album.AlbumScrapbookAboutRef
import com.gpo.yoin.data.cache.DetailCacheStore
import com.gpo.yoin.data.integration.neodb.NeoDBSyncService
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.data.local.AiProviderStore
import com.gpo.yoin.data.local.AlbumAboutEntry
import com.gpo.yoin.data.local.AlbumNote
import com.gpo.yoin.data.local.AlbumNoteDao
import com.gpo.yoin.data.local.AlbumRating
import com.gpo.yoin.data.local.AlbumRatingDao
import com.gpo.yoin.data.local.GeminiConfigDao
import com.gpo.yoin.data.local.LocalRating
import com.gpo.yoin.data.local.LyricsCacheDao
import com.gpo.yoin.data.local.LyricsTranslationCacheDao
import com.gpo.yoin.data.local.MemoryCopyCacheDao
import com.gpo.yoin.data.local.PlayHistory
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.local.SongAboutEntryDao
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.local.SongNoteDao
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.lyrics.LyricsProviderRegistry
import com.gpo.yoin.data.memory.AlbumMemoryCandidate
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.PlaylistItemRef
import com.gpo.yoin.data.model.SearchResultType
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.model.YoinDevice
import com.gpo.yoin.data.remote.AskContext
import com.gpo.yoin.data.remote.GeminiService
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.chatgpt.ChatGptProblem
import com.gpo.yoin.data.remote.musicbrainz.MusicBrainzIsrcClient
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.PlaylistContents
import com.gpo.yoin.data.playlist.PlaylistMembershipIndex
import com.gpo.yoin.data.source.SongLinks
import com.gpo.yoin.data.source.TrackNames
import com.gpo.yoin.data.source.WebLinkKind
import com.gpo.yoin.data.source.spotify.SpotifyLibrarySyncCoordinator
import com.gpo.yoin.data.source.spotify.SpotifyPortraitPassEnd
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitGate
import com.gpo.yoin.shared.notes.MentionKind
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Provider-agnostic facade coordinating local Room state and the active [MusicSource].
 *
 * Domain responsibilities are delegated to focused single-responsibility collaborators in this
 * package: [AiSettingsResolver], [DetailCacheCoordinator], [HomePoolCacheRepository],
 * [LibraryCatalogRepository], [LyricsRepository], [AboutRepository], [NotesAndMemoriesRepository],
 * [PlaybackActivityRepository], [FavoritesAndRatingsRepository], and [PlaylistRepository].
 */
class YoinRepository(
    private val activeSource: StateFlow<MusicSource?>,
    private val activeProfileId: StateFlow<String?>,
    /** True once the active profile's source is built or known to be unavailable. */
    val activeSourceSettled: Flow<Boolean> = flowOf(false),
    /** True when the active account requires user re-authentication before requests can succeed. */
    val activeNeedsReconnect: StateFlow<Boolean> = MutableStateFlow(false),
    private val database: YoinDatabase,
    private val geminiService: GeminiService,
    private val songAboutEntryDao: SongAboutEntryDao,
    private val geminiConfigDao: GeminiConfigDao,
    private val lyricsCacheDao: LyricsCacheDao,
    private val lyricsTranslationCacheDao: LyricsTranslationCacheDao,
    private val songNoteDao: SongNoteDao,
    private val albumNoteDao: AlbumNoteDao,
    private val albumRatingDao: AlbumRatingDao,
    private val memoryCopyCacheDao: MemoryCopyCacheDao,
    private val neoDbSyncService: NeoDBSyncService,
    private val lyricsProviderRegistry: LyricsProviderRegistry = LyricsProviderRegistry(),
    private val spotifyLibrarySyncCoordinator: SpotifyLibrarySyncCoordinator? = null,
    private val spotifyRateLimitGate: SpotifyRateLimitGate? = null,
    private val repositoryScope: CoroutineScope = CoroutineScope(SupervisorJob()),
    private val clock: () -> Long = System::currentTimeMillis,
    private val detailCacheStore: DetailCacheStore? = null,
    /** AI settings v2 choices; null falls back to legacy Gemini-only configuration. */
    private val aiProviderStore: AiProviderStore? = null,
    /** Resolves release names for an ISRC during lyrics lookup fallback. */
    private val isrcReleaseNames: suspend (isrc: String, durationMs: Long?) -> TrackNames? =
        MusicBrainzIsrcClient()::names,
    /** Cross-account source borrower for Blend write-backs without switching `activeProfileId`. */
    private val profileSourceProvider: ProfileSourceProvider = ProfileSourceProvider.None,
) {
    private val lyricsReplacedListeners = CopyOnWriteArrayList<(MediaId) -> Unit>()
    private val aiSettings = AiSettingsResolver(geminiConfigDao, aiProviderStore)
    private val detailCache = DetailCacheCoordinator(activeProfileId, detailCacheStore, repositoryScope, clock)
    private val homePoolCache = HomePoolCacheRepository(database, activeSource, activeProfileId, clock)
    private val libraryCatalog = LibraryCatalogRepository(
        activeSource = activeSource,
        activeProfileId = activeProfileId,
        database = database,
        spotifyLibrarySyncCoordinator = spotifyLibrarySyncCoordinator,
        clock = clock,
    )
    private val lyricsRepository = LyricsRepository(
        requireSource = libraryCatalog::requireSource,
        lyricsCacheDao = lyricsCacheDao,
        lyricsTranslationCacheDao = lyricsTranslationCacheDao,
        lyricsProviderRegistry = lyricsProviderRegistry,
        geminiService = geminiService,
        aiSettings = aiSettings,
        isrcReleaseNames = isrcReleaseNames,
        clock = clock,
        onLyricsReplaced = { trackId -> lyricsReplacedListeners.forEach { it(trackId) } },
    )
    private val aboutRepository = AboutRepository(database, songAboutEntryDao, geminiService, aiSettings, clock)
    private val favoritesAndRatings = FavoritesAndRatingsRepository(
        activeSource = activeSource,
        activeProfileId = activeProfileId,
        database = database,
        spotifyLibrarySyncCoordinator = spotifyLibrarySyncCoordinator,
        spotifyRateLimitGate = spotifyRateLimitGate,
        repositoryScope = repositoryScope,
        clock = clock,
        onInvalidateAlbumDetail = detailCache::invalidateAlbum,
        onInvalidateArtistDetail = detailCache::invalidateArtist,
        profileSourceProvider = profileSourceProvider,
    )
    private val playlistRepository = PlaylistRepository(
        activeSource = activeSource,
        activeProfileId = activeProfileId,
        database = database,
        onMarkSpotifyLibraryStale = libraryCatalog::markSpotifyLibraryStaleIfNeeded,
        onInvalidatePlaylistDetail = detailCache::invalidatePlaylist,
    )
    private val notesAndMemories = NotesAndMemoriesRepository(
        activeSource = activeSource,
        activeProfileId = activeProfileId,
        database = database,
        songNoteDao = songNoteDao,
        albumNoteDao = albumNoteDao,
        albumRatingDao = albumRatingDao,
        songAboutEntryDao = songAboutEntryDao,
        memoryCopyCacheDao = memoryCopyCacheDao,
        neoDbSyncService = neoDbSyncService,
        geminiService = geminiService,
        aiSettings = aiSettings,
        repositoryScope = repositoryScope,
        clock = clock,
        getAlbum = ::getAlbum,
        getArtist = ::getArtist,
        getCachedAlbumFor = detailCache::getCachedAlbumFor,
        resolveCoverUrl = ::resolveCoverUrl,
    )
    private val playbackActivity = PlaybackActivityRepository(
        activeSource = activeSource,
        activeProfileId = activeProfileId,
        database = database,
        detailCacheStore = detailCacheStore,
        spotifyRateLimitGate = spotifyRateLimitGate,
        clock = clock,
    )

    init {
        repositoryScope.launch {
            var lastProfileId: String? = activeProfileId.value
            activeProfileId.collect { profileId ->
                if (profileId != lastProfileId) {
                    favoritesAndRatings.clearOnProfileSwitch()
                    detailCache.clearInMemory()
                    lastProfileId = profileId
                }
            }
        }
        detailCache.purgeExpiredAsync()
    }

    data class SpotifyHomeJumpBackInCacheSnapshot(
        val albums: List<Album>,
        val artists: List<com.gpo.yoin.data.model.Artist>,
    )

    data class HomeGridPoolSnapshot(
        val albums: List<Album>,
        val tracks: List<Track>,
        val playlists: List<Playlist>,
        val cachedAt: Long,
    )

    data class PlaylistRename(val profileId: String?, val id: MediaId, val name: String)

    // What the AI can answer with. `Error.chatGpt` is set when it was ChatGPT that couldn't, or wasn't asked:
    // that one is told in words, as its message is for developers.
    sealed interface AboutLoadResult {
        data object Success : AboutLoadResult
        data object ApiKeyMissing : AboutLoadResult
        data class Error(val message: String, val chatGpt: ChatGptProblem? = null) : AboutLoadResult
    }

    sealed interface AskAboutResult {
        data class Success(val answer: String) : AskAboutResult
        data object ApiKeyMissing : AskAboutResult
        data class Error(val message: String, val chatGpt: ChatGptProblem? = null) : AskAboutResult
    }

    sealed interface AskTitleResult {
        data class Success(val title: String) : AskTitleResult
        data object ApiKeyMissing : AskTitleResult
        data class Error(val message: String, val chatGpt: ChatGptProblem? = null) : AskTitleResult
    }

    sealed interface AboutRegenerateResult {
        data class Success(val beforeTitle: String?, val beforeAnswer: String) : AboutRegenerateResult
        data object NothingNew : AboutRegenerateResult
        data object ApiKeyMissing : AboutRegenerateResult
        data class Error(val message: String, val chatGpt: ChatGptProblem? = null) : AboutRegenerateResult
    }

    sealed interface AlbumAboutRegenerateResult {
        data class Success(val before: List<AlbumAboutEntry>) : AlbumAboutRegenerateResult
        data object NothingNew : AlbumAboutRegenerateResult
        data object ApiKeyMissing : AlbumAboutRegenerateResult
        data class Error(val message: String, val chatGpt: ChatGptProblem? = null) : AlbumAboutRegenerateResult
    }

    sealed interface LyricsTranslationResult {
        data class Success(
            val translations: Map<Int, String>,
            val lyrics: Lyrics? = null,
            val providerName: String? = null,
            val providerSongId: String? = null,
        ) : LyricsTranslationResult

        data class ProviderSwitchAvailable(val offer: LyricsTranslationProviderSwitchOffer) : LyricsTranslationResult
        data class AlreadyTargetLanguage(val targetLanguage: String) : LyricsTranslationResult
        data object ApiKeyMissing : LyricsTranslationResult
        data object NothingToTranslate : LyricsTranslationResult

        /** The AI didn't answer; [message] is for developers, not for the screen. */
        data class Error(val message: String, val chatGpt: ChatGptProblem? = null) : LyricsTranslationResult
    }

    data class LyricsTranslationProviderSwitchOffer(
        val providerName: String,
        val providerSongId: String,
        val lyrics: Lyrics,
        val rawLrc: String,
        val translations: Map<Int, String>,
    )

    data class LyricsApplyResult(val lyrics: Lyrics, val providerName: String, val providerSongId: String?)

    /** [userChosen]: the user's own pick for the track, not what it gets on its own. */
    data class LoadedLyrics(
        val lyrics: Lyrics,
        val providerName: String?,
        val providerSongId: String?,
        val userChosen: Boolean = false,
    )

    data class LyricsSearchCandidate(
        val providerName: String,
        val songId: String,
        val title: String,
        val artist: String,
    )

    data class LyricsSearchProviderSection(
        val providerName: String,
        val candidates: List<LyricsSearchCandidate>,
        val errorMessage: String?,
    )

    // Session & capability state

    val isConfigured: Boolean
        get() = activeSource.value != null

    val favoriteOverrides: StateFlow<Map<MediaId, Boolean>> = favoritesAndRatings.favoriteOverrides
    val libraryRevision: Flow<Long> = favoritesAndRatings.libraryRevision
    val libraryAlbumsRevision: Flow<Long> = favoritesAndRatings.libraryAlbumsRevision
    val trackLibraryStates: Flow<Map<MediaId, LibraryMembership>> = favoritesAndRatings.trackLibraryStates
    val playlistRenames: SharedFlow<PlaylistRename> = playlistRepository.playlistRenames
    val spotifyLibrarySynced: Flow<Long> = libraryCatalog.spotifyLibrarySynced
    val capabilities: Flow<Set<Capability>> = activeSource.map { it?.capabilities ?: emptySet() }
    val activeProviderId: Flow<String?> = activeSource.map { it?.id }
    val currentProfileIdFlow: Flow<String?> = activeProfileId

    fun currentCapabilities(): Set<Capability> = activeSource.value?.capabilities ?: emptySet()
    fun currentProviderId(): String? = activeSource.value?.id
    fun activeSourceIdentity(): Any? = activeSource.value
    fun currentProfileId(): String? = activeProfileId.value

    suspend fun awaitActiveSource(timeoutMs: Long): MusicSource? {
        activeSource.value?.let { return it }
        withTimeoutOrNull(timeoutMs) {
            combine(activeSource, activeSourceSettled) { source, settled -> source != null || settled }
                .first { it }
        }
        return activeSource.value
    }

    fun invalidateReadCache() {
        activeSource.value?.invalidateReadCache()
    }

    fun resolveCoverUrl(ref: CoverRef?, size: Int? = null): String? =
        ref?.let { activeSource.value?.resolveCoverUrl(it, size) }

    fun resolveSubsonicCoverUrl(coverArtId: String?, size: Int? = null): String? =
        coverArtId?.let { resolveCoverUrl(CoverRef.SourceRelative(it), size) }

    suspend fun testConnection(): Boolean = libraryCatalog.requireSource().library().ping()

    // Library catalog, detail cache & devices

    suspend fun getAlbumList(type: String, size: Int = 20, offset: Int = 0): List<Album> =
        libraryCatalog.getAlbumList(type, size, offset)

    suspend fun getTrack(id: MediaId): Track? = libraryCatalog.getTrack(id)

    suspend fun getAlbum(id: MediaId): Album? = detailCache.getAlbum(id) {
        libraryCatalog.requireSource().library().getAlbum(id)
    }?.also { album ->
        favoritesAndRatings.seedLibraryMembership(album)
        libraryCatalog.linkAlbumTracks(album)
    }

    suspend fun getArtists(): List<ArtistIndex> = libraryCatalog.getArtists()
    suspend fun readCachedFollowedArtists(): List<ArtistIndex>? = libraryCatalog.readCachedFollowedArtists()
    suspend fun isInLibrary(kind: WebLinkKind, id: MediaId): Boolean = libraryCatalog.isInLibrary(kind, id)
    suspend fun getArtist(id: MediaId): ArtistDetail? =
        detailCache.getArtist(id) { libraryCatalog.requireSource().library().getArtist(id) }

    suspend fun search(query: String): SearchResults = libraryCatalog.search(query)
    suspend fun searchMore(query: String, type: SearchResultType, offset: Int): SearchResults =
        libraryCatalog.searchMore(query, type, offset)

    suspend fun searchCurrentLibrary(query: String): SearchResults = libraryCatalog.searchCurrentLibrary(query)
    suspend fun getLibrarySongs(size: Int = 100, offset: Int = 0): List<Track> =
        libraryCatalog.getLibrarySongs(size, offset)

    suspend fun readCachedLikedSongs(size: Int = 100, offset: Int = 0): List<Track>? =
        libraryCatalog.readCachedLikedSongs(size, offset)

    /** Library's Songs as last kept for [profileId]'s [provider] account ([keepLibrarySongs]), or null. */
    suspend fun readKeptLibrarySongs(profileId: String, provider: String): List<Track>? =
        detailCache.readLibrarySongs(profileId, provider)

    /** Keeps [songs] so Library's Songs opens with them next time (written in the background). */
    fun keepLibrarySongs(profileId: String, provider: String, songs: List<Track>) =
        detailCache.keepLibrarySongs(profileId, provider, songs)

    suspend fun getStarred(): Starred = libraryCatalog.getStarred()
    suspend fun getRandomSongs(size: Int = 20): List<Track> = libraryCatalog.getRandomSongs(size)
    suspend fun getRecentlyPlayedAlbums(size: Int): List<Album> = libraryCatalog.getRecentlyPlayedAlbums(size)
    suspend fun getPlaylists(): List<Playlist> = libraryCatalog.getPlaylists()
    suspend fun getPlaylist(id: MediaId): Playlist? =
        detailCache.getPlaylist(id) { libraryCatalog.requireSource().library().getPlaylist(id) }

    suspend fun refreshSpotifyLibrary(force: Boolean = false): Result<Unit> =
        libraryCatalog.refreshSpotifyLibrary(force)
    suspend fun hasSpotifyCachedData(): Boolean = libraryCatalog.hasSpotifyCachedData()
    suspend fun getSpotifyLocalSearchSnapshot(): SpotifyLibrarySyncCoordinator.SpotifyLocalSearchSnapshot? =
        libraryCatalog.getSpotifyLocalSearchSnapshot()

    suspend fun getSpotifyLocalSearchSnapshot(profileId: String): SpotifyLibrarySyncCoordinator.SpotifyLocalSearchSnapshot? =
        libraryCatalog.getSpotifyLocalSearchSnapshot(profileId)

    suspend fun isSpotifyLibraryCacheFresh(): Boolean = libraryCatalog.isSpotifyLibraryCacheFresh()
    suspend fun webUrl(kind: WebLinkKind, id: MediaId): String? = libraryCatalog.webUrl(kind, id)
    suspend fun createShareLink(kind: WebLinkKind, id: MediaId, description: String?): Result<String?> =
        libraryCatalog.createShareLink(kind, id, description)

    suspend fun songLinks(track: Track): SongLinks = libraryCatalog.songLinks(track)
    suspend fun listSpotifyDevices(): List<YoinDevice.SpotifyConnect> = libraryCatalog.listSpotifyDevices()
    suspend fun transferSpotifyPlayback(deviceId: String, play: Boolean = true) =
        libraryCatalog.transferSpotifyPlayback(deviceId, play)

    suspend fun forgetDetails(profileId: String) = detailCache.forgetDetails(profileId)
    suspend fun getCachedAlbumFor(profileId: String, id: MediaId): Album? = detailCache.getCachedAlbumFor(profileId, id)
    fun prefetchAlbum(id: MediaId) = detailCache.prefetchAlbum(id) { getAlbum(id) }
    fun prefetchArtist(id: MediaId) = detailCache.prefetchArtist(id) { getArtist(id) }
    fun prefetchPlaylist(id: MediaId) = detailCache.prefetchPlaylist(id) { getPlaylist(id) }

    // Home pool caches

    suspend fun getCachedSpotifyHomeJumpBackIn(
        profileId: String,
        maxAgeMs: Long,
    ): SpotifyHomeJumpBackInCacheSnapshot = homePoolCache.getCachedSpotifyHomeJumpBackIn(profileId, maxAgeMs)

    suspend fun replaceSpotifyHomeJumpBackInCache(
        profileId: String,
        albums: List<Album>,
        artists: List<com.gpo.yoin.data.model.Artist>,
        cachedAt: Long = System.currentTimeMillis(),
    ) = homePoolCache.replaceSpotifyHomeJumpBackInCache(profileId, albums, artists, cachedAt)

    suspend fun getCachedHomeGridPools(maxAgeMs: Long?): HomeGridPoolSnapshot? =
        homePoolCache.getCachedHomeGridPools(maxAgeMs)

    suspend fun replaceHomeGridPools(albums: List<Album>, tracks: List<Track>, playlists: List<Playlist>) =
        homePoolCache.replaceHomeGridPools(albums, tracks, playlists)

    // Playlist writes

    suspend fun createPlaylist(name: String, description: String? = null): Result<Playlist> =
        playlistRepository.createPlaylist(name, description)

    suspend fun renamePlaylist(id: MediaId, name: String, description: String? = null): Result<Unit> =
        playlistRepository.renamePlaylist(id, name, description)

    suspend fun deletePlaylist(id: MediaId): Result<Unit> = playlistRepository.deletePlaylist(id)
    fun playlistDeleterForCurrentAccount(): suspend (MediaId) -> Result<Unit> =
        playlistRepository.playlistDeleterForCurrentAccount()

    suspend fun addTracksToPlaylist(playlistId: MediaId, tracks: List<MediaId>): Result<String?> =
        playlistRepository.addTracksToPlaylist(playlistId, tracks)

    suspend fun removeTracksFromPlaylist(
        playlistId: MediaId,
        items: List<PlaylistItemRef>,
        snapshotId: String? = null,
    ): Result<String?> = playlistRepository.removeTracksFromPlaylist(playlistId, items, snapshotId)

    // Add to playlist (YOI-49)

    /** What the user's playlists hold, for Add to playlist's Saved in; kept for the app's life. */
    val playlistMembership: PlaylistMembershipIndex = PlaylistMembershipIndex(clock = clock)

    suspend fun addablePlaylists(): List<Playlist> = libraryCatalog.requireSource().library().addablePlaylists()

    suspend fun playlistContents(playlist: Playlist): PlaylistContents? =
        libraryCatalog.requireSource().library().playlistContents(playlist)

    suspend fun removeTracksEverywhere(playlistId: MediaId, tracks: List<MediaId>): Result<Unit> =
        playlistRepository.removeTracksEverywhere(playlistId, tracks)

    // Favorites, library membership & ratings

    fun observeLibraryMembership(id: MediaId): Flow<LibraryMembership> =
        favoritesAndRatings.observeLibraryMembership(id)

    fun observeLibraryMembershipForProfile(id: MediaId, targetProfileId: String?): Flow<LibraryMembership> =
        if (targetProfileId == null) {
            favoritesAndRatings.observeLibraryMembership(id)
        } else {
            favoritesAndRatings.crossAccount.observeLibraryMembershipForProfile(id, targetProfileId)
        }

    suspend fun refreshLibraryMembership(track: Track): Result<LibraryMembership> =
        favoritesAndRatings.refreshLibraryMembership(track)

    suspend fun refreshLibraryMembershipForProfile(track: Track, targetProfileId: String): Result<LibraryMembership> =
        if (targetProfileId == activeProfileId.value) {
            favoritesAndRatings.refreshLibraryMembership(track)
        } else {
            favoritesAndRatings.crossAccount.updateLibraryMembershipForProfile(track, targetProfileId, add = false)
        }

    suspend fun addToLibrary(track: Track): Result<LibraryMembership> = favoritesAndRatings.addToLibrary(track)

    suspend fun addToLibraryForProfile(track: Track, targetProfileId: String): Result<LibraryMembership> =
        if (targetProfileId == activeProfileId.value) {
            favoritesAndRatings.addToLibrary(track)
        } else {
            favoritesAndRatings.crossAccount.updateLibraryMembershipForProfile(track, targetProfileId, add = true)
        }

    suspend fun setFavorite(id: MediaId, favorite: Boolean): Result<Unit> =
        favoritesAndRatings.setFavorite(id, favorite)

    suspend fun setFavorite(track: Track, favorite: Boolean): Result<Unit> =
        favoritesAndRatings.setFavorite(track, favorite)

    suspend fun setFavoriteForProfile(track: Track, favorite: Boolean, targetProfileId: String): Result<Unit> =
        if (targetProfileId == activeProfileId.value) {
            favoritesAndRatings.setFavorite(track, favorite)
        } else {
            favoritesAndRatings.crossAccount.setFavoriteForProfile(track.id, favorite, targetProfileId)
        }

    suspend fun setFavoriteForProfile(id: MediaId, favorite: Boolean, targetProfileId: String): Result<Unit> =
        if (targetProfileId == activeProfileId.value) {
            favoritesAndRatings.setFavorite(id, favorite)
        } else {
            favoritesAndRatings.crossAccount.setFavoriteForProfile(id, favorite, targetProfileId)
        }

    suspend fun setArtistFollowed(id: MediaId, followed: Boolean, artist: ArtistDetail? = null): Result<Unit> =
        favoritesAndRatings.setArtistFollowed(id, followed, artist)

    fun observeFavoriteStates(tracks: List<Track>): Flow<Map<MediaId, FavoriteState>> =
        favoritesAndRatings.observeFavoriteStates(tracks)

    fun observeFavoriteState(track: Track): Flow<FavoriteState> = favoritesAndRatings.observeFavoriteState(track)

    fun observeFavoriteStateForProfile(track: Track, targetProfileId: String?): Flow<FavoriteState> =
        if (targetProfileId == null) {
            favoritesAndRatings.observeFavoriteState(track)
        } else {
            favoritesAndRatings.crossAccount.observeFavoriteStateForProfile(track, targetProfileId)
        }

    suspend fun refreshFavoriteStates(
        tracks: List<Track>,
        minIntervalMs: Long = FAVORITE_RECHECK_INTERVAL_MS,
        album: Album? = null,
    ) = favoritesAndRatings.refreshFavoriteStates(tracks, minIntervalMs, album)

    suspend fun refreshFavoriteStateForProfile(
        track: Track,
        targetProfileId: String,
        minIntervalMs: Long = FAVORITE_RECHECK_INTERVAL_MS,
    ) {
        if (targetProfileId == activeProfileId.value) {
            favoritesAndRatings.refreshFavoriteStates(listOf(track), minIntervalMs = minIntervalMs)
        } else {
            favoritesAndRatings.crossAccount.refreshFavoriteStateForProfile(track, targetProfileId, minIntervalMs)
        }
    }

    fun observeAlbumSaved(albumId: MediaId): Flow<AlbumSavedState> = favoritesAndRatings.observeAlbumSaved(albumId)

    /** Asks what the library has of [album] now, past anything known (Apple Music); see [ConfirmedAlbumSaves]. */
    suspend fun refreshAlbumInLibrary(album: Album) = favoritesAndRatings.refreshAlbumInLibrary(album)
    suspend fun setAlbumSaved(album: Album, saved: Boolean): Result<Unit> =
        favoritesAndRatings.setAlbumSaved(album, saved)
    suspend fun setAlbumFavorite(album: Album, favorite: Boolean): Result<Unit> =
        favoritesAndRatings.setAlbumFavorite(album, favorite)

    fun recordFavoriteState(profileId: String, trackId: MediaId, saved: Boolean) =
        favoritesAndRatings.recordFavoriteState(profileId, trackId, saved)

    fun setRating(trackId: MediaId, rating: Float): Job = favoritesAndRatings.setRating(trackId, rating)
    fun clearRating(trackId: MediaId): Job = favoritesAndRatings.clearRating(trackId)
    fun setRatingForProfile(trackId: MediaId, rating: Float, targetProfileId: String): Job =
        favoritesAndRatings.setRatingForProfile(trackId, rating, targetProfileId)

    fun clearRatingForProfile(trackId: MediaId, targetProfileId: String): Job =
        favoritesAndRatings.clearRatingForProfile(trackId, targetProfileId)

    fun getRating(trackId: MediaId): Flow<LocalRating?> = favoritesAndRatings.getRating(trackId)
    fun getRatingForProfile(trackId: MediaId, targetProfileId: String?): Flow<LocalRating?> =
        favoritesAndRatings.getRatingForProfile(trackId, targetProfileId)
    suspend fun getRatings(trackIds: Collection<MediaId>, profileId: String? = null): Map<MediaId, LocalRating> =
        favoritesAndRatings.getRatings(trackIds, profileId)

    suspend fun syncPendingRatings() = favoritesAndRatings.syncPendingRatings()

    // Notes, album ratings & memories

    fun observeNotes(trackId: MediaId): Flow<List<SongNote>> = notesAndMemories.observeNotes(trackId)
    fun observeNotesForProfile(trackId: MediaId, targetProfileId: String?): Flow<List<SongNote>> =
        notesAndMemories.observeNotesForProfile(trackId, targetProfileId)

    fun observeCrossProviderNotes(trackId: MediaId, title: String, artist: String): Flow<List<SongNote>> =
        notesAndMemories.observeCrossProviderNotes(trackId, title, artist)

    fun observeTracksWithNotes(trackIds: Collection<MediaId>): Flow<Set<MediaId>> =
        notesAndMemories.observeTracksWithNotes(trackIds)

    suspend fun addNote(track: Track, content: String, positionMs: Long? = null): SongNote? =
        notesAndMemories.addNote(track, content, positionMs)

    suspend fun addNoteForProfile(
        track: Track,
        content: String,
        targetProfileId: String,
        positionMs: Long? = null,
    ): SongNote? = notesAndMemories.addNoteForProfile(track, content, targetProfileId, positionMs)

    suspend fun updateNote(note: SongNote, content: String) = notesAndMemories.updateNote(note, content)
    fun deleteNoteById(id: String): Job = notesAndMemories.deleteNoteById(id)
    suspend fun editNoteById(id: String, content: String): SongNote? = notesAndMemories.editNoteById(id, content)
    suspend fun editNoteById(id: String, content: String, positionMs: Long?): SongNote? =
        notesAndMemories.editNoteById(id, content, positionMs)

    suspend fun toggleNoteChecklist(id: String, lineIndex: Int) = notesAndMemories.toggleNoteChecklist(id, lineIndex)
    suspend fun toggleAlbumNoteChecklist(id: String, lineIndex: Int) =
        notesAndMemories.toggleAlbumNoteChecklist(id, lineIndex)

    suspend fun restoreNote(note: SongNote) = notesAndMemories.restoreNote(note)
    suspend fun findTrackAlbum(trackId: MediaId): MediaId? = notesAndMemories.findTrackAlbum(trackId)
    suspend fun mentionArtworkUrl(kind: MentionKind, id: MediaId, size: Int): String? =
        notesAndMemories.mentionArtworkUrl(kind, id, size)

    fun observeAlbumNotes(albumId: MediaId): Flow<List<AlbumNote>> = notesAndMemories.observeAlbumNotes(albumId)
    fun observeAlbumsWithNotes(albumIds: Collection<MediaId>): Flow<Set<MediaId>> =
        notesAndMemories.observeAlbumsWithNotes(albumIds)

    suspend fun addAlbumNote(album: Album, content: String): AlbumNote? = notesAndMemories.addAlbumNote(album, content)
    suspend fun updateAlbumNote(note: AlbumNote, content: String) = notesAndMemories.updateAlbumNote(note, content)
    suspend fun deleteAlbumNoteById(id: String) = notesAndMemories.deleteAlbumNoteById(id)
    suspend fun editAlbumNoteById(id: String, content: String): AlbumNote? =
        notesAndMemories.editAlbumNoteById(id, content)

    suspend fun restoreAlbumNote(note: AlbumNote) = notesAndMemories.restoreAlbumNote(note)
    suspend fun aggregateSongNotesForAlbum(album: Album): String = notesAndMemories.aggregateSongNotesForAlbum(album)
    fun observeAlbumRating(albumId: MediaId): Flow<AlbumRating?> = notesAndMemories.observeAlbumRating(albumId)
    suspend fun setAlbumRating(album: Album, rating: Float) = notesAndMemories.setAlbumRating(album, rating)
    suspend fun setAlbumReview(album: Album, review: String?) = notesAndMemories.setAlbumReview(album, review)
    suspend fun pushAlbumToNeoDB(album: Album): Result<Unit> = notesAndMemories.pushAlbumToNeoDB(album)
    suspend fun pullAlbumFromNeoDB(album: Album): Result<AlbumRating?> = notesAndMemories.pullAlbumFromNeoDB(album)
    suspend fun isNeoDBConfigured(): Boolean = notesAndMemories.isNeoDBConfigured()

    suspend fun getAlbumMemoryCandidates(
        limit: Int = 48,
        includeIneligible: Boolean = false,
    ): List<AlbumMemoryCandidate> = notesAndMemories.getAlbumMemoryCandidates(limit, includeIneligible)

    suspend fun getOtherProfileAlbumMemoryCandidates(
        profileId: String,
        provider: String,
        resolveCoverUrl: (CoverRef, Int) -> String?,
        limit: Int = 24,
    ): List<AlbumMemoryCandidate> =
        notesAndMemories.getOtherProfileAlbumMemoryCandidates(profileId, provider, resolveCoverUrl, limit)

    suspend fun withoutTransferCopies(candidates: List<AlbumMemoryCandidate>): List<AlbumMemoryCandidate> =
        notesAndMemories.withoutTransferCopies(candidates)

    suspend fun coverForTrack(trackId: MediaId, allowNetwork: Boolean = false): CoverRef? =
        notesAndMemories.coverForTrack(trackId, allowNetwork)

    suspend fun getTopAlbumMemoryCandidate(): AlbumMemoryCandidate? = notesAndMemories.getTopAlbumMemoryCandidate()
    suspend fun getRecentSongNotes(limit: Int = 8): List<SongNote> = notesAndMemories.getRecentSongNotes(limit)
    suspend fun countNotes(): Int? = notesAndMemories.countNotes()
    fun observeMemorySignalStamp(): Flow<Long> = notesAndMemories.observeMemorySignalStamp()

    suspend fun getOrGenerateAlbumMemoryCopy(
        album: Album,
        averageRating: Float?,
        ratedSongCount: Int,
        totalSongCount: Int,
    ): String? = notesAndMemories.getOrGenerateAlbumMemoryCopy(album, averageRating, ratedSongCount, totalSongCount)

    suspend fun getOrGenerateAlbumMemoryTitle(
        album: Album,
        writingKind: String?,
        writingText: String?,
    ): String? = notesAndMemories.getOrGenerateAlbumMemoryTitle(album, writingKind, writingText)

    suspend fun getCachedAlbumMemoryTitle(albumId: MediaId, profileId: String? = null): String? =
        notesAndMemories.getCachedAlbumMemoryTitle(albumId, profileId)

    suspend fun getAlbumRatingRow(albumId: MediaId, profileId: String? = null): AlbumRating? =
        notesAndMemories.getAlbumRatingRow(albumId, profileId)

    suspend fun getAlbumNotesOnce(albumId: MediaId, profileId: String? = null): List<AlbumNote> =
        notesAndMemories.getAlbumNotesOnce(albumId, profileId)

    suspend fun getSongNotesOnce(trackIds: List<MediaId>, profileId: String? = null): List<SongNote> =
        notesAndMemories.getSongNotesOnce(trackIds, profileId)

    // Lyrics

    suspend fun getLyrics(
        trackId: MediaId,
        title: String? = null,
        artist: String? = null,
        durationMs: Long? = null,
    ): Lyrics? = lyricsRepository.getLyrics(trackId, title, artist, durationMs)

    suspend fun getLoadedLyrics(
        trackId: MediaId,
        title: String? = null,
        artist: String? = null,
        durationMs: Long? = null,
        album: String? = null,
        askAi: Boolean = false,
        anyOrder: Boolean = false,
    ): LoadedLyrics? = lyricsRepository.getLoadedLyrics(trackId, title, artist, durationMs, album, askAi, anyOrder)

    /** The cached lyrics to show while [getLoadedLyrics] looks them up again under a new source order; else null. */
    suspend fun lyricsFromOlderOrder(trackId: MediaId): LoadedLyrics? = lyricsRepository.lyricsFromOlderOrder(trackId)

    suspend fun searchAndApplyLyrics(
        trackId: MediaId,
        title: String?,
        artist: String?,
        durationMs: Long? = null,
        album: String? = null,
    ): Result<LyricsApplyResult> = lyricsRepository.searchAndApplyLyrics(trackId, title, artist, durationMs, album)

    /**
     * [listener] hears every track whose cached lyrics were replaced by hand (a search pick, pasted
     * lyrics, a translation source switch), so a copy held in memory can be dropped.
     */
    fun addLyricsReplacedListener(listener: (MediaId) -> Unit) {
        lyricsReplacedListeners += listener
    }

    fun lyricsProviderNames(): List<String> = lyricsRepository.lyricsProviderNames()
    fun searchLyrics(query: String, song: LyricsRequest?): Flow<List<LyricsSearchProviderSection>> =
        lyricsRepository.searchLyrics(query, song)

    suspend fun applyLyricsSearchResult(
        trackId: MediaId,
        providerName: String,
        songId: String,
    ): Result<LyricsApplyResult> = lyricsRepository.applyLyricsSearchResult(trackId, providerName, songId)

    suspend fun applyLyrics(trackId: MediaId, rawLrc: String): Result<LyricsApplyResult> =
        lyricsRepository.applyLyrics(trackId, rawLrc)

    suspend fun restoreOriginalLyrics(
        trackId: MediaId,
        title: String?,
        artist: String?,
        durationMs: Long? = null,
        album: String? = null,
    ): Result<LoadedLyrics> = lyricsRepository.restoreOriginalLyrics(trackId, title, artist, durationMs, album)

    suspend fun translateLyrics(
        trackId: MediaId,
        title: String?,
        artist: String?,
        lines: List<String>,
        currentLyricsProviderName: String?,
        currentLyricsProviderSongId: String?,
    ): LyricsTranslationResult = lyricsRepository.translateLyrics(
        trackId,
        title,
        artist,
        lines,
        currentLyricsProviderName,
        currentLyricsProviderSongId,
    )

    suspend fun applyLyricsTranslationProviderSwitch(
        trackId: MediaId,
        offer: LyricsTranslationProviderSwitchOffer,
    ) = lyricsRepository.applyLyricsTranslationProviderSwitch(trackId, offer)

    // About & AI

    fun observeAbout(title: String, artist: String, album: String): Flow<List<SongAboutEntry>> =
        aboutRepository.observeAbout(title, artist, album)

    suspend fun editAboutEntry(ref: AlbumScrapbookAboutRef, title: String?, answer: String) =
        aboutRepository.editAboutEntry(ref, title, answer)

    suspend fun writeOwnAboutEntry(title: String, artist: String, album: String, heading: String, text: String) =
        aboutRepository.writeOwnAboutEntry(title, artist, album, heading, text)

    suspend fun regenerateAboutEntry(ref: AlbumScrapbookAboutRef): AboutRegenerateResult =
        aboutRepository.regenerateAboutEntry(ref)

    suspend fun ensureCanonicalAbout(
        title: String,
        artist: String,
        album: String,
        retry: Boolean = false,
    ): AboutLoadResult = aboutRepository.ensureCanonicalAbout(title, artist, album, retry)

    suspend fun generateAskTitle(title: String, artist: String, album: String, question: String): AskTitleResult =
        aboutRepository.generateAskTitle(title, artist, album, question)

    suspend fun askAboutSong(
        title: String,
        artist: String,
        album: String,
        question: String,
        context: AskContext = AskContext.None,
    ): AskAboutResult = aboutRepository.askAboutSong(title, artist, album, question, context)

    fun activeAiProvider(): AiProvider = aiSettings.activeAiProvider()
    suspend fun isAiReady(byItself: Boolean = false): Boolean = aiSettings.isAiReady(byItself)
    fun observeAlbumAbout(albumId: MediaId): Flow<List<AlbumAboutEntry>> = aboutRepository.observeAlbumAbout(albumId)
    suspend fun ensureAlbumAbout(album: Album, retry: Boolean = false): AboutLoadResult =
        aboutRepository.ensureAlbumAbout(album, retry)

    suspend fun regenerateAlbumAbout(album: Album): AlbumAboutRegenerateResult =
        aboutRepository.regenerateAlbumAbout(album)

    suspend fun restoreAlbumAbout(rows: List<AlbumAboutEntry>) = aboutRepository.restoreAlbumAbout(rows)
    suspend fun askAboutAlbum(album: Album, question: String): AskAboutResult =
        aboutRepository.askAboutAlbum(album, question)

    // Play history & activity

    suspend fun recordPlay(
        track: Track,
        durationMs: Long,
        completedPercent: Float,
        activityContext: ActivityContext = ActivityContext.None,
        playedAtMs: Long? = null,
        targetProfileId: String? = null,
    ) = playbackActivity.recordPlay(track, durationMs, completedPercent, activityContext, playedAtMs, targetProfileId)

    fun getRecentHistory(limit: Int = 50): Flow<List<PlayHistory>> = playbackActivity.getRecentHistory(limit)
    fun observeMostRecentPlay(): Flow<PlayHistory?> = playbackActivity.observeMostRecentPlay()
    fun getRecentActivities(limit: Int = 20): Flow<List<ActivityEvent>> = playbackActivity.getRecentActivities(limit)
    suspend fun getSpotifyRecentActivities(limit: Int = 20): List<ActivityEvent> =
        playbackActivity.getSpotifyRecentActivities(limit)

    suspend fun fillSpotifyActivityArtistPortraits(
        artistIds: List<String>,
        awaitTurn: suspend () -> Unit,
        onPortrait: (artistId: String, url: String) -> Unit,
    ): SpotifyPortraitPassEnd =
        playbackActivity.fillSpotifyActivityArtistPortraits(artistIds, awaitTurn, onPortrait)

    suspend fun getRecentMemoryActivities(limit: Int = 48): List<ActivityEvent> =
        playbackActivity.getRecentMemoryActivities(limit)

    suspend fun getMostRecentPlay(trackId: MediaId): PlayHistory? = playbackActivity.getMostRecentPlay(trackId)
    suspend fun getAlbumLastPlayed(albumId: MediaId): Long? = playbackActivity.getAlbumLastPlayed(albumId)

    suspend fun getArtistListening(
        artistId: MediaId,
        artistName: String,
        albumIds: List<MediaId>,
        topLimit: Int = 5,
    ): ArtistListening? = playbackActivity.getArtistListening(artistId, artistName, albumIds, topLimit)

    suspend fun getAlbumEngagement(albumIds: List<MediaId>): Map<MediaId, AlbumEngagement> =
        playbackActivity.getAlbumEngagement(albumIds)

    suspend fun recordAlbumVisit(album: Album) = playbackActivity.recordAlbumVisit(album)
    suspend fun recordArtistVisit(artist: ArtistDetail) = playbackActivity.recordArtistVisit(artist)
}
