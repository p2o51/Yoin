package com.gpo.yoin.ui.library

import android.util.Log
import com.gpo.yoin.R
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.diagnosticReport
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

/**
 * Owns Library tab caches, paginated album batching, newest-album songs paging, pull-to-refresh,
 * and background rereads triggered by profile switches, library revisions, Spotify mirror syncs,
 * favorite overrides, and playlist deletions.
 *
 * Pagination & cache invariants:
 * - [libraryDataGeneration] increments on every reload or revision reread so stale responses from
 *   cancelled or previous-profile loads never overwrite newer state.
 * - Background album batches whose provider arrival order does not match the active sort are held
 *   in [albumsHeldBack] until the read completes or the view/sort changes, preventing mid-scroll
 *   grid jumps.
 * - Per-profile revision flows (`libraryRevision`, `libraryAlbumsRevision`, `spotifyLibrarySynced`)
 *   re-subscribe per active profile so each profile establishes its own baseline count.
 */
internal class LibraryTabDataLoader(
    private val scope: CoroutineScope,
    private val repository: YoinRepository,
    private val uiState: MutableStateFlow<LibraryUiState>,
    private val messages: MutableSharedFlow<String>,
    private val copyResolver: LibraryCopyResolver,
    private val sortPipeline: LibrarySortPipeline,
    private val playlistDeletions: StateFlow<PlaylistDeletions.State>,
    private val albumsReadCeiling: Int,
    private val onResetSearchForReload: () -> Unit,
    private val onCancelSearchPaging: () -> Unit,
    private val consumePendingSearchShortcut: () -> PendingSearchShortcut,
    private val dispatchInitialSearch: (PendingSearchShortcut) -> Unit,
    private val canSearchCatalog: (String) -> Boolean,
    private val retrySearch: () -> Unit,
    private val onApplyFavoriteOverrides: (Map<MediaId, Boolean>, Boolean) -> Unit,
    private val onProfileChanged: () -> Unit,
) {
    var cachedArtists: List<Artist>? = null
        private set
    var cachedAlbums: List<Album>? = null
        private set
    var cachedSongs: List<Track>? = null
        private set
    var cachedPlaylists: List<Playlist>? = null
        private set
    var cachedFavorites: Starred? = null
        private set

    var playlistsByYouSelected: Boolean = false
        private set

    var libraryDataGeneration: Long = 0L
        private set

    /** Next offset for incremental album loading; null once the full collection has been read. */
    private var albumsNextOffset: Int? = null
    private var albumsReadJob: Job? = null

    /** Album IDs fetched in background batches held out of sorting until [releaseHeldAlbums]. */
    private var albumsHeldBack: Set<MediaId> = emptySet()

    private var libraryRefreshJob: Job? = null
    private var songsPager: NewestAlbumSongsPager? = null
    private var songsMoreState = LibrarySongsMore.None
    private var songsMoreJob: Job? = null
    private var songsRefreshPager: NewestAlbumSongsPager? = null
    private var playlistDeletionState = playlistDeletions.value
    private var playlistsStale = false
    private var allSettled = false
    private var initialLoadJob: Job? = null
    private var tabLoadJob: Job? = null
    private var reshuffleJob: Job? = null
    private var pullRefreshJob: Job? = null

    /** Monotonic token per [selectTab] request so a stale failure cannot revert a newer selection. */
    private var tabLoadGeneration = 0L

    fun startObservers() {
        observeFavoriteOverrides()
        observeProfileChanges()
        observeLibraryRevision()
        observeLibraryAlbumsRevision()
        observeSpotifyLibrarySynced()
        observePlaylistDeletions()
    }

    fun reloadLibrary() {
        cancelDataLoads()
        libraryDataGeneration += 1
        uiState.value = LibraryUiState.Loading
        cachedArtists = null
        cachedAlbums = null
        albumsNextOffset = null
        albumsHeldBack = emptySet()
        forgetSongs()
        cachedPlaylists = null
        cachedFavorites = null
        playlistsStale = false
        allSettled = false
        publishLists()
        onResetSearchForReload()
        loadInitialData()
    }

    fun loadInitialData() {
        initialLoadJob?.cancel()
        val generation = libraryDataGeneration
        initialLoadJob = scope.launch {
            // Wait briefly for ProfileManager to finish building the initial MusicSource on cold start.
            repository.awaitActiveSource(ACTIVE_SOURCE_WAIT_MS)
            val profileId = repository.currentProfileId()
            try {
                if (isSpotifyProvider()) {
                    repository.refreshSpotifyLibrary()
                }
                val artists = loadArtistsFlat()
                if (!isDataLoadCurrent(generation, profileId)) return@launch
                cachedArtists = artists
                val capabilities = repository.currentCapabilities()
                val providerId = repository.currentProviderId()
                val sortSettings = sortPipeline.sortSettings(providerId, profileId)
                val shortcut = consumePendingSearchShortcut()
                uiState.value = buildInitialContent(
                    capabilities = capabilities,
                    providerId = providerId,
                    sortSettings = sortSettings,
                    shortcut = shortcut,
                    canSearchAppleMusicCatalog = canSearchCatalog(MediaId.PROVIDER_APPLE_MUSIC),
                )
                sortPipeline.applySortSettings(sortSettings, capabilities)
                publishLists()
                dispatchInitialSearch(shortcut)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (!isDataLoadCurrent(generation, profileId)) return@launch
                val hasSpotifyCache = isSpotifyProvider() && repository.hasSpotifyCachedData()
                if (!isDataLoadCurrent(generation, profileId)) return@launch
                if (hasSpotifyCache) {
                    val artists = cachedArtists ?: loadArtistsFlat()
                    if (!isDataLoadCurrent(generation, profileId)) return@launch
                    cachedArtists = artists
                    val capabilities = repository.currentCapabilities()
                    val providerId = repository.currentProviderId()
                    val sortSettings = sortPipeline.sortSettings(providerId, profileId)
                    uiState.value = buildInitialContent(
                        capabilities = capabilities,
                        providerId = providerId,
                        sortSettings = sortSettings,
                        shortcut = PendingSearchShortcut(LibrarySearchScope.CurrentLibrary, "", 0L),
                        canSearchAppleMusicCatalog = false,
                    )
                    sortPipeline.applySortSettings(sortSettings, capabilities)
                    publishLists()
                } else if (repository.currentProviderId() == null) {
                    // Follow activeNeedsReconnect while this error state stays displayed.
                    val fallback = copyResolver.uiTextOr(e, UiText.Res(R.string.library_error_load_library))
                    val diagnostics = e.diagnosticReport()
                    var shown: LibraryUiState? = null
                    fun stillShown(): Boolean =
                        isDataLoadCurrent(generation, profileId) && (shown == null || uiState.value == shown)
                    repository.activeNeedsReconnect
                        .takeWhile { stillShown() }
                        .collect { needsReconnect ->
                            val error = LibraryUiState.Error(
                                if (needsReconnect) UiText.Res(R.string.home_account_reconnect_needed) else fallback,
                                diagnostics,
                            )
                            shown = error
                            uiState.value = error
                        }
                } else {
                    uiState.value = LibraryUiState.Error(
                        copyResolver.uiTextOr(e, UiText.Res(R.string.library_error_load_library)),
                        diagnostics = e.diagnosticReport(),
                    )
                }
            }
        }
    }

    /** Selects [tab] and loads its payload if not already cached. */
    fun selectTab(tab: LibraryTab) {
        val current = uiState.value as? LibraryUiState.Content ?: return
        if (tab != LibraryTab.All && tab !in current.availableTabs) return
        val previousTab = current.selectedTab
        tabLoadJob?.cancel()
        val loadGeneration = ++tabLoadGeneration
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        fun isCurrent(): Boolean = isDataLoadCurrent(generation, profileId) &&
            loadGeneration == tabLoadGeneration
        uiState.value = current.copy(selectedTab = tab)
        releaseHeldAlbums()
        tabLoadJob = scope.launch {
            try {
                when (tab) {
                    LibraryTab.All -> loadAll(::isCurrent)
                    LibraryTab.Artists -> {
                        val artists = cachedArtists ?: loadArtistsFlat()
                        if (!isCurrent()) return@launch
                        cachedArtists = artists
                        publishLists()
                    }
                    LibraryTab.Albums -> {
                        val albums = cachedAlbums?.let { AlbumsBatch(it, albumsNextOffset) } ?: loadLibraryAlbums()
                        if (!isCurrent()) return@launch
                        keepAlbums(albums)
                    }
                    LibraryTab.Songs -> {
                        val firstPage = cachedSongs == null && songsFromNewestAlbums()
                        val pager = if (firstPage) {
                            songsPager ?: newestAlbumSongsPager().also { songsPager = it }
                        } else {
                            null
                        }
                        val songs = cachedSongs ?: run {
                            val loaded = when {
                                pager != null -> pager.next()
                                Capability.LIBRARY_SONGS in repository.currentCapabilities() -> readLibrarySongs()
                                else -> repository.getRandomSongs(size = 50)
                            }
                            loaded.applySongsOverrides(repository.favoriteOverrides.value, songsAreLikedSongs())
                        }
                        if (!isCurrent()) return@launch
                        cachedSongs = songs
                        if (pager != null) songsMoreState = pager.moreState()
                        updateContent { copy(songs = cachedSongs.orEmpty(), songsMore = songsMoreState) }
                    }
                    LibraryTab.Playlists -> {
                        val playlists = currentPlaylists() ?: loadPlaylists()
                        if (!isCurrent()) return@launch
                        cachedPlaylists = playlists
                        publishLists()
                    }
                    LibraryTab.Favorites -> {
                        val favorites = cachedFavorites ?: repository.getStarred()
                            .applyFavoriteOverrides(repository.favoriteOverrides.value)
                        if (!isCurrent()) return@launch
                        cachedFavorites = favorites
                        updateContent { copy(favorites = cachedFavorites) }
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (!isCurrent()) return@launch
                if (isSpotifyProvider() && hasSpotifyTabCache(tab)) {
                    return@launch
                }
                val content = uiState.value as? LibraryUiState.Content
                val nowhereBack = tab == LibraryTab.All && previousTab == LibraryTab.All
                if (content == null || nowhereBack) {
                    uiState.value = LibraryUiState.Error(
                        copyResolver.uiTextOr(e, tab.loadFailure()),
                        diagnostics = e.diagnosticReport(),
                    )
                    return@launch
                }
                // Step back to the previous tab so a failed tab does not stay stuck on a spinner.
                if (content.selectedTab == tab && loadGeneration == tabLoadGeneration) {
                    uiState.value = content.copy(selectedTab = previousTab)
                }
                messages.tryEmit(
                    copyResolver.snackbarOr(e, tab.loadFailureRes(), "Failed to load ${tab.name}"),
                )
            }
        }
    }

    /** Ensures the currently selected tab has loaded and resumes any paused album batch reads. */
    fun ensureSelectedTabLoaded() {
        val current = uiState.value as? LibraryUiState.Content ?: return
        if (cachedAlbums != null) readRemainingAlbums()
        if (tabLoadJob?.isActive == true) return
        val loaded = when (current.selectedTab) {
            LibraryTab.All -> allSettled
            LibraryTab.Artists -> cachedArtists != null
            LibraryTab.Albums -> cachedAlbums != null
            LibraryTab.Songs -> cachedSongs != null
            LibraryTab.Playlists -> cachedPlaylists != null
            LibraryTab.Favorites -> cachedFavorites != null
        }
        if (!loaded) selectTab(current.selectedTab)
    }

    /**
     * Re-reads the active view in place without clearing visible rows. On Spotify, forces a mirror
     * sync and lets [observeSpotifyLibrarySynced] absorb the updated data.
     */
    fun pullRefresh() {
        val current = uiState.value as? LibraryUiState.Content ?: return
        if (pullRefreshJob?.isActive == true) return
        val view = current.selectedTab
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        fun isCurrent(): Boolean = isDataLoadCurrent(generation, profileId)
        uiState.value = current.copy(isRefreshing = true)
        pullRefreshJob = scope.launch {
            try {
                val failure = if (isSpotifyProvider()) {
                    runSuspendCatching { repository.refreshSpotifyLibrary(force = true).getOrThrow() }
                        .exceptionOrNull()
                        ?.let { LibraryTab.All to it }
                } else {
                    repository.invalidateReadCache()
                    rereadView(view, ::isCurrent)
                }
                if (failure != null && isCurrent()) {
                    val (kind, error) = failure
                    messages.tryEmit(
                        copyResolver.snackbarOr(error, kind.loadFailureRes(), "Failed to load ${kind.name}"),
                    )
                }
            } finally {
                updateContent { copy(isRefreshing = false) }
            }
        }
    }

    /** Loads the next page of newest-album songs when [songsMoreState] allows it. */
    fun loadMoreSongs() {
        val pager = songsPager ?: return
        if (songsMoreState != LibrarySongsMore.Available && songsMoreState != LibrarySongsMore.Failed) return
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        fun isCurrent(): Boolean = isDataLoadCurrent(generation, profileId) && songsPager === pager
        publishSongsMore(LibrarySongsMore.Loading)
        songsMoreJob = scope.launch {
            try {
                val more = pager.next()
                    .applySongsOverrides(repository.favoriteOverrides.value, songsAreLikedSongs())
                if (!isCurrent()) return@launch
                cachedSongs = cachedSongs.orEmpty() + more
                songsMoreState = pager.moreState()
                updateContent { copy(songs = cachedSongs, songsMore = songsMoreState) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (!isCurrent()) return@launch
                publishSongsMore(LibrarySongsMore.Failed)
            }
        }
    }

    /** Discards the current random song sample and draws a fresh one. */
    fun reshuffleSongs() {
        val current = uiState.value as? LibraryUiState.Content ?: return
        if (current.selectedTab != LibraryTab.Songs || !current.canReshuffleSongs) return
        val previousSongs = cachedSongs
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        reshuffleJob?.cancel()
        cachedSongs = null
        updateContent { copy(songs = null) }
        reshuffleJob = scope.launch {
            try {
                val songs = repository.getRandomSongs(size = 50)
                    .applyFavoriteOverrides(repository.favoriteOverrides.value)
                if (!isDataLoadCurrent(generation, profileId)) return@launch
                cachedSongs = songs
                updateContent { copy(songs = cachedSongs.orEmpty()) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (!isDataLoadCurrent(generation, profileId)) return@launch
                cachedSongs = previousSongs
                updateContent { copy(songs = previousSongs) }
                messages.tryEmit(
                    copyResolver.snackbarOr(e, R.string.library_error_reshuffle, "Couldn't reshuffle songs"),
                )
            }
        }
    }

    fun selectPlaylistsByYou(selected: Boolean) {
        val current = uiState.value as? LibraryUiState.Content ?: return
        if (selected && !current.playlistsByYou.available) return
        playlistsByYouSelected = selected
        uiState.value = current.copy(playlistsByYou = current.playlistsByYou.copy(selected = selected))
    }

    /** Releases any held background album batches into All and Albums in one sort pass. */
    fun releaseHeldAlbums() {
        if (albumsHeldBack.isEmpty()) return
        albumsHeldBack = emptySet()
        publishLists()
    }

    fun publishLists() {
        sortPipeline.updateLists(
            generation = libraryDataGeneration,
            artists = cachedArtists,
            albums = cachedAlbums?.let { albums ->
                if (albumsHeldBack.isEmpty()) albums else albums.filterNot { it.id in albumsHeldBack }
            },
            playlists = cachedPlaylists?.let(::visiblePlaylists),
            allSettled = allSettled,
        )
    }

    fun visiblePlaylists(playlists: List<Playlist>): List<Playlist> {
        val hidden = playlistDeletionState.pendingFor(repository.currentProfileId())
        return if (hidden.isEmpty()) playlists else playlists.filterNot { it.id in hidden }
    }

    fun isDataLoadCurrent(generation: Long, profileId: String?): Boolean =
        generation == libraryDataGeneration && profileId == repository.currentProfileId()

    fun isSpotifyProvider(): Boolean =
        repository.currentProviderId() == MediaId.PROVIDER_SPOTIFY

    fun songsAreLikedSongs(): Boolean =
        favoritesAreLibrary() && Capability.LIBRARY_SONGS in repository.currentCapabilities()

    fun markPlaylistsStale() {
        playlistsStale = true
    }

    fun hasCachedPlaylists(): Boolean = cachedPlaylists != null

    suspend fun loadPlaylists(): List<Playlist> = repository.getPlaylists().also { playlistsStale = false }

    fun onPlaylistsLoaded(playlists: List<Playlist>) {
        cachedPlaylists = playlists
        publishLists()
    }

    fun onPlaylistCreated(created: Playlist) {
        cachedPlaylists = cachedPlaylists.orEmpty() + created
        publishLists()
    }

    fun applyFavoriteOverridesToCaches(overrides: Map<MediaId, Boolean>, songsAreLikedSongs: Boolean) {
        cachedSongs = cachedSongs?.applySongsOverrides(overrides, songsAreLikedSongs)
        cachedFavorites = cachedFavorites?.applyFavoriteOverrides(overrides)
    }

    fun visibleTabs(capabilities: Set<Capability>, providerId: String?): List<LibraryTab> {
        val features = ServiceFeatureCatalog.forProvider(providerId)
        val listsSongs = Capability.LIBRARY_SONGS in capabilities || features.songsFromNewestAlbums ||
            Capability.RANDOM_SONGS in capabilities
        return LibraryTab.Chips.filter { tab ->
            when (tab) {
                LibraryTab.Playlists -> Capability.PLAYLISTS_READ in capabilities
                LibraryTab.Favorites -> Capability.FAVORITES in capabilities && !features.favoritesAreLibrary
                LibraryTab.Songs -> listsSongs
                else -> true
            }
        }
    }

    fun canReshuffleSongs(capabilities: Set<Capability>, providerId: String?): Boolean =
        Capability.RANDOM_SONGS in capabilities && Capability.LIBRARY_SONGS !in capabilities &&
            !ServiceFeatureCatalog.forProvider(providerId).songsFromNewestAlbums

    fun withSorted(content: LibraryUiState.Content, sorted: SortedLibraryLists): LibraryUiState.Content = content.copy(
        artists = sorted.artists,
        albums = sorted.albums,
        playlists = sorted.playlists,
        allItems = sorted.all,
        scrollSections = sorted.sections,
        playlistsByYou = PlaylistsByYou(available = sorted.playlistsMixed, selected = playlistsByYouSelected),
    )

    private fun LibraryUiState.Content.withLastSorted(): LibraryUiState.Content =
        sortPipeline.lastSortedFor(libraryDataGeneration)?.let { withSorted(this, it) } ?: this

    private fun buildInitialContent(
        capabilities: Set<Capability>,
        providerId: String?,
        sortSettings: LibrarySortSettings,
        shortcut: PendingSearchShortcut,
        canSearchAppleMusicCatalog: Boolean,
    ): LibraryUiState.Content = LibraryUiState.Content(
        selectedTab = LibraryTab.All,
        artists = null,
        albums = null,
        songs = null,
        playlists = null,
        favorites = null,
        searchQuery = shortcut.query,
        searchResults = null,
        isSearching = shortcut.query.isNotBlank(),
        searchScope = shortcut.scope,
        canSearchSpotifyCatalog = canSearchCatalog(MediaId.PROVIDER_SPOTIFY),
        canSearchAppleMusicCatalog = canSearchAppleMusicCatalog,
        searchFocusRequestId = shortcut.focusRequestId,
        availableSearchFilters = searchFiltersFor(capabilities, shortcut.scope),
        availableTabs = visibleTabs(capabilities, providerId),
        canCreatePlaylists = Capability.PLAYLISTS_WRITE in capabilities,
        canReshuffleSongs = canReshuffleSongs(capabilities, providerId),
        canAddToLibrary = Capability.LIBRARY_ADD in capabilities,
        sorts = sortSettings.sorts,
        sortOptions = sortSettings.options,
        playlistsByYou = PlaylistsByYou(selected = playlistsByYouSelected),
    ).withLastSorted()

    /**
     * Loads Artists, Albums, and (when supported) Playlists in parallel for the All tab. Each list
     * joins All as soon as it arrives; only total failure fails the view.
     */
    private suspend fun loadAll(isCurrent: () -> Boolean) {
        val holdsPlaylists = Capability.PLAYLISTS_READ in repository.currentCapabilities()
        val spotify = isSpotifyProvider()
        publishLists()
        // On Spotify, read from the local mirror without forcing a freshness sync.
        val spotifyCache = if (spotify && (cachedAlbums == null || cachedPlaylists == null)) {
            runSuspendCatching { repository.getSpotifyLocalSearchSnapshot() }.getOrNull()
        } else {
            null
        }
        val loads = coroutineScope {
            val artists = allPart(isCurrent, { cachedArtists ?: loadArtistsFlat() }) { cachedArtists = it }
            val albums = allPart(
                isCurrent,
                {
                    cachedAlbums?.let { AlbumsBatch(it, albumsNextOffset) }
                        ?: spotifyCache?.albums?.let { AlbumsBatch(it, nextOffset = null) }
                        ?: loadLibraryAlbums()
                },
            ) { keepAlbums(it) }
            val playlists = if (holdsPlaylists) {
                val load: suspend () -> List<Playlist> = if (spotify) {
                    { cachedPlaylists ?: spotifyCache?.playlists ?: loadPlaylists() }
                } else {
                    { currentPlaylists() ?: loadPlaylists() }
                }
                allPart(isCurrent, load) { cachedPlaylists = it }
            } else {
                null
            }
            Triple(artists.await(), albums.await(), playlists?.await())
        }
        if (!isCurrent()) return
        val (artists, albums, playlists) = loads
        val failures = listOfNotNull(
            artists.exceptionOrNull()?.let { LibraryTab.Artists to it },
            albums.exceptionOrNull()?.let { LibraryTab.Albums to it },
            playlists?.exceptionOrNull()?.let { LibraryTab.Playlists to it },
        )
        if (listOfNotNull(artists, albums, playlists).none { it.isSuccess }) throw failures.first().second
        allSettled = true
        publishLists()
        failures.firstOrNull()?.let { (kind, error) ->
            messages.tryEmit(copyResolver.snackbarOr(error, kind.loadFailureRes(), "Failed to load ${kind.name}"))
        }
    }

    private fun <T> CoroutineScope.allPart(
        isCurrent: () -> Boolean,
        load: suspend () -> T,
        keep: (T) -> Unit,
    ): Deferred<Result<T>> = async {
        runSuspendCatching { load() }.onSuccess { loaded ->
            if (isCurrent()) {
                keep(loaded)
                publishLists()
            }
        }
    }

    private suspend fun loadLibraryAlbums(): AlbumsBatch {
        val query = libraryAlbumsQuery()
            ?: return AlbumsBatch(repository.getAlbumList("newest", size = ALBUMS_READ_WHOLE), nextOffset = null)
        val albums = repository.getAlbumList(query.type, size = query.batch, offset = 0)
        return AlbumsBatch(albums, nextOffset = albums.size.takeIf { it >= query.batch })
    }

    /**
     * Defines incremental album batching per provider:
     * - Subsonic: `getAlbumList2` `newest`, 500 per batch, arriving in [LibrarySort.RecentlyAdded].
     * - Apple Music: library albums, 100 per page, no Library sort order (`arrivesIn = null`), so
     *   subsequent pages hold until the read completes.
     * - Spotify: `null` (local synced mirror is read whole).
     */
    private fun libraryAlbumsQuery(): LibraryAlbumsQuery? = when (repository.currentProviderId()) {
        MediaId.PROVIDER_SPOTIFY -> null
        MediaId.PROVIDER_APPLE_MUSIC -> LibraryAlbumsQuery(APPLE_LIBRARY_ALBUMS, APPLE_ALBUMS_BATCH, arrivesIn = null)
        else -> LibraryAlbumsQuery("newest", SUBSONIC_ALBUMS_BATCH, arrivesIn = LibrarySort.RecentlyAdded)
    }

    private fun keepAlbums(batch: AlbumsBatch) {
        cachedAlbums = batch.albums
        albumsNextOffset = batch.nextOffset
        publishLists()
        readRemainingAlbums()
    }

    private fun readRemainingAlbums() {
        if (albumsReadJob?.isActive == true) return
        val from = albumsNextOffset ?: return
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        albumsReadJob = scope.launch {
            readAlbumBatches(from) { isDataLoadCurrent(generation, profileId) }
            if (isDataLoadCurrent(generation, profileId)) releaseHeldAlbums()
        }
    }

    private fun rereadAlbums(onFailure: (Throwable) -> Unit = {}): Job {
        albumsReadJob?.cancel()
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        fun isCurrent(): Boolean = isDataLoadCurrent(generation, profileId)
        val job = scope.launch {
            val first = runSuspendCatching { loadLibraryAlbums() }.getOrElse { error ->
                Log.w(TAG, "Library albums couldn't be read again; the list stays", error)
                if (isCurrent()) {
                    releaseHeldAlbums()
                    onFailure(error)
                }
                return@launch
            }
            if (!isCurrent()) return@launch
            val fresh = first.albums.toMutableList()
            val hold = cachedAlbums != null && libraryAlbumsQuery()?.let(::holdsAlbumBatches) == true
            mergeAlbums(first.albums, first.nextOffset, hold)
            val complete = first.nextOffset
                ?.let { from -> readAlbumBatches(from, fresh, onFailure, ::isCurrent) }
                ?: true
            if (!isCurrent()) return@launch
            if (complete) cachedAlbums = fresh.distinctBy(Album::id)
            albumsHeldBack = emptySet()
            publishLists()
        }
        albumsReadJob = job
        return job
    }

    /**
     * Reads album batches from [from] until a short page, a full page containing zero unseen album
     * IDs (server ignoring `offset`), or [albumsReadCeiling]. Returns false on failure or stale
     * generation.
     */
    private suspend fun readAlbumBatches(
        from: Int,
        fresh: MutableList<Album>? = null,
        onFailure: (Throwable) -> Unit = {},
        isCurrent: () -> Boolean,
    ): Boolean {
        val query = libraryAlbumsQuery() ?: return true
        val seen = fresh.orEmpty().mapTo(HashSet(), Album::id)
        var offset = from
        while (true) {
            if (offset >= albumsReadCeiling) {
                Log.w(TAG, "Library albums stopped at the $albumsReadCeiling-album ceiling")
                albumsNextOffset = null
                return true
            }
            val batch = runSuspendCatching {
                repository.getAlbumList(query.type, size = query.batch, offset = offset)
            }.getOrElse { error ->
                Log.w(TAG, "Library albums stopped at $offset; the next look reads on", error)
                onFailure(error)
                return false
            }
            if (!isCurrent()) return false
            offset += batch.size
            val brought = batch.count { seen.add(it.id) } > 0
            val more = batch.size >= query.batch && brought
            if (batch.isNotEmpty() && !brought) {
                Log.w(TAG, "Library albums at $offset repeat the ones read already; the collection counts as read")
            }
            fresh?.addAll(batch)
            mergeAlbums(batch, nextOffset = offset.takeIf { more }, hold = holdsAlbumBatches(query))
            if (!more) return true
        }
    }

    private fun mergeAlbums(batch: List<Album>, nextOffset: Int?, hold: Boolean) {
        albumsNextOffset = nextOffset
        val known = cachedAlbums.orEmpty()
        val ids = known.mapTo(HashSet(), Album::id)
        val added = batch.filter { ids.add(it.id) }
        if (added.isEmpty()) return
        cachedAlbums = known + added
        if (hold) albumsHeldBack = albumsHeldBack + added.map(Album::id)
        publishLists()
    }

    private fun holdsAlbumBatches(query: LibraryAlbumsQuery): Boolean {
        val current = uiState.value as? LibraryUiState.Content ?: return false
        val view = current.selectedTab
        if (view != LibraryTab.All && view != LibraryTab.Albums) return false
        val arrivesIn = query.arrivesIn ?: return true
        return (current.sorts[view] ?: LibrarySort.Recents) != arrivesIn
    }

    private fun currentPlaylists(): List<Playlist>? = cachedPlaylists?.takeUnless { playlistsStale }

    private suspend fun rereadView(view: LibraryTab, isCurrent: () -> Boolean): Pair<LibraryTab, Throwable>? =
        when (view) {
            LibraryTab.All -> coroutineScope {
                val artists = async { rereadArtists(isCurrent) }
                val albums = async { rereadAlbumsWhole() }
                val playlists = if (Capability.PLAYLISTS_READ in repository.currentCapabilities()) {
                    async { rereadPlaylists(isCurrent) }
                } else {
                    null
                }
                val answers = listOfNotNull(
                    LibraryTab.Artists to artists.await(),
                    LibraryTab.Albums to albums.await(),
                    playlists?.let { LibraryTab.Playlists to it.await() },
                )
                if (isCurrent() && answers.any { (_, error) -> error == null }) {
                    allSettled = true
                    publishLists()
                }
                answers.firstNotNullOfOrNull { (kind, error) -> error?.let { kind to it } }
            }
            LibraryTab.Artists -> rereadArtists(isCurrent)?.let { view to it }
            LibraryTab.Albums -> rereadAlbumsWhole()?.let { view to it }
            LibraryTab.Songs -> rereadSongs(isCurrent)?.let { view to it }
            LibraryTab.Playlists -> rereadPlaylists(isCurrent)?.let { view to it }
            LibraryTab.Favorites -> rereadFavorites(isCurrent)?.let { view to it }
        }

    private suspend fun rereadArtists(isCurrent: () -> Boolean): Throwable? =
        runSuspendCatching { loadArtistsFlat() }
            .onSuccess { artists ->
                if (isCurrent()) {
                    cachedArtists = artists
                    publishLists()
                }
            }
            .exceptionOrNull()

    private suspend fun rereadAlbumsWhole(): Throwable? {
        var failure: Throwable? = null
        rereadAlbums(onFailure = { failure = it }).join()
        return failure
    }

    private suspend fun rereadPlaylists(isCurrent: () -> Boolean): Throwable? =
        runSuspendCatching { loadPlaylists() }
            .onSuccess { playlists ->
                if (isCurrent()) {
                    cachedPlaylists = playlists
                    publishLists()
                }
            }
            .exceptionOrNull()

    private suspend fun rereadFavorites(isCurrent: () -> Boolean): Throwable? =
        runSuspendCatching { repository.getStarred().applyFavoriteOverrides(repository.favoriteOverrides.value) }
            .onSuccess { favorites ->
                if (isCurrent()) {
                    cachedFavorites = favorites
                    updateContent { copy(favorites = favorites) }
                }
            }
            .exceptionOrNull()

    private suspend fun rereadSongs(isCurrent: () -> Boolean): Throwable? {
        if (songsFromNewestAlbums()) {
            val pager = songsRefreshPager ?: newestAlbumSongsPager().also { songsRefreshPager = it }
            return runSuspendCatching { pager.next() }
                .onSuccess { firstPage ->
                    if (songsRefreshPager === pager) songsRefreshPager = null
                    if (!isCurrent()) return@onSuccess
                    songsMoreJob?.cancel()
                    songsPager = pager
                    cachedSongs = firstPage.applySongsOverrides(
                        repository.favoriteOverrides.value,
                        songsAreLikedSongs(),
                    )
                    songsMoreState = pager.moreState()
                    updateContent { copy(songs = cachedSongs, songsMore = songsMoreState) }
                }
                .exceptionOrNull()
        }
        return runSuspendCatching {
            val songs = if (Capability.LIBRARY_SONGS in repository.currentCapabilities()) {
                readLibrarySongs()
            } else {
                repository.getRandomSongs(size = 50)
            }
            songs.applySongsOverrides(repository.favoriteOverrides.value, songsAreLikedSongs())
        }
            .onSuccess { songs ->
                if (isCurrent()) {
                    cachedSongs = songs
                    updateContent { copy(songs = songs) }
                }
            }
            .exceptionOrNull()
    }

    private fun publishSongsMore(more: LibrarySongsMore) {
        songsMoreState = more
        updateContent { copy(songsMore = more) }
    }

    private suspend fun readLibrarySongs(): List<Track> {
        val songs = repository.getLibrarySongs(size = LIBRARY_SONGS_SIZE)
        val features = ServiceFeatureCatalog.forProvider(repository.currentProviderId())
        if (!features.songsByTitle) return songs
        val articles = if (features.sortIgnoresArticles) LibraryIgnoredArticles else emptyList()
        return sortPipeline.sortSongsByTitle(songs, articles)
    }

    private fun forgetSongs() {
        cachedSongs = null
        songsPager = null
        songsRefreshPager = null
        songsMoreState = LibrarySongsMore.None
    }

    private fun NewestAlbumSongsPager.moreState(): LibrarySongsMore =
        if (reachedEnd) LibrarySongsMore.None else LibrarySongsMore.Available

    private fun songsFromNewestAlbums(): Boolean =
        ServiceFeatureCatalog.forProvider(repository.currentProviderId()).songsFromNewestAlbums

    private fun newestAlbumSongsPager(): NewestAlbumSongsPager = NewestAlbumSongsPager(
        loadAlbums = { offset, size -> repository.getAlbumList("newest", size = size, offset = offset) },
        loadAlbum = { id -> repository.getAlbum(id) },
    )

    private fun favoritesAreLibrary(): Boolean =
        ServiceFeatureCatalog.forProvider(repository.currentProviderId()).favoritesAreLibrary

    private fun observeFavoriteOverrides() {
        scope.launch {
            var previous: Map<MediaId, Boolean>? = null
            repository.favoriteOverrides.collectLatest { overrides ->
                val changed = previous != null && previous != overrides
                previous = overrides
                onApplyFavoriteOverrides(overrides, songsAreLikedSongs())
                val current = uiState.value as? LibraryUiState.Content ?: return@collectLatest
                if (changed && favoritesAreLibrary()) {
                    rereadCachedLibrary(overrides)
                }
                if (current.selectedTab == LibraryTab.Favorites) {
                    val generation = libraryDataGeneration
                    val profileId = repository.currentProfileId()
                    runSuspendCatching {
                        repository.getStarred().applyFavoriteOverrides(overrides)
                    }.onSuccess { favorites ->
                        if (!isDataLoadCurrent(generation, profileId)) return@onSuccess
                        cachedFavorites = favorites
                        updateContent { copy(favorites = cachedFavorites) }
                    }
                }
            }
        }
    }

    /** Re-reads cached liked Songs and followed Artists on favorites-are-library providers (Spotify). */
    private suspend fun rereadCachedLibrary(overrides: Map<MediaId, Boolean>) {
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        runSuspendCatching {
            val songs = cachedSongs?.takeIf { songsAreLikedSongs() }?.let {
                repository.readCachedLikedSongs(size = LIBRARY_SONGS_SIZE)
                    ?.applySongsOverrides(overrides, songsAreLikedSongs())
            }
            val artists = cachedArtists?.let {
                repository.readCachedFollowedArtists()?.flatMap(ArtistIndex::artists)
            }
            songs to artists
        }.onSuccess { (songs, artists) ->
            if (!isDataLoadCurrent(generation, profileId)) return
            if (songs != null) {
                cachedSongs = songs
                updateContent { copy(songs = songs) }
            }
            if (artists != null) {
                cachedArtists = artists
                publishLists()
            }
        }
    }

    private fun observeProfileChanges() {
        var previousProfileId = repository.currentProfileId()
        scope.launch {
            repository.currentProfileIdFlow.distinctUntilChanged().collectLatest { profileId ->
                if (profileId != previousProfileId) {
                    previousProfileId = profileId
                    playlistsByYouSelected = false
                    onProfileChanged()
                    reloadLibrary()
                }
            }
        }
    }

    /** Re-reads Library when items are added via Yoin; baselines per active profile. */
    private fun observeLibraryRevision() = observeProfileRevision(repository.libraryRevision) {
        rereadForLibraryRevision()
    }

    /** Absorbs background Spotify mirror sync updates in place; baselines per active profile. */
    private fun observeSpotifyLibrarySynced() = observeProfileRevision(repository.spotifyLibrarySynced) {
        val current = uiState.value as? LibraryUiState.Content ?: return@observeProfileRevision
        rereadAfterSpotifySync(current)
    }

    /** Re-reads Spotify saved albums from the local mirror when album saves change; baselines per profile. */
    private fun observeLibraryAlbumsRevision() = observeProfileRevision(repository.libraryAlbumsRevision) {
        rereadSavedAlbums()
    }

    private fun observeProfileRevision(revisions: Flow<Long>, onRise: suspend () -> Unit) {
        scope.launch {
            repository.currentProfileIdFlow.distinctUntilChanged().collectLatest { profileId ->
                var seen: Long? = null
                revisions.collectLatest { revision ->
                    val rose = seen?.let { revision > it } == true
                    if (seen == null || rose) seen = revision
                    if (!rose || profileId != repository.currentProfileId()) return@collectLatest
                    onRise()
                }
            }
        }
    }

    private fun observePlaylistDeletions() {
        scope.launch {
            playlistDeletions.collect { state ->
                val profileId = repository.currentProfileId()
                val gone = state.doneAfter(playlistDeletionState.lastSeq)
                    .filter { it.profileId == profileId }
                    .mapTo(HashSet()) { it.id }
                val hiddenBefore = playlistDeletionState.pendingFor(profileId)
                playlistDeletionState = state
                if (gone.isNotEmpty()) cachedPlaylists = cachedPlaylists?.filterNot { it.id in gone }
                if (gone.isEmpty() && hiddenBefore == state.pendingFor(profileId)) return@collect
                publishLists()
            }
        }
    }

    private fun rereadAfterSpotifySync(current: LibraryUiState.Content) {
        cancelDataLoads()
        libraryDataGeneration += 1
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        val rereadsPlaylists = cachedPlaylists != null
        val rereadsFavorites = cachedFavorites != null
        rereadAfterLibraryChange(current)
        if (!rereadsPlaylists && !rereadsFavorites) return
        scope.launch {
            if (rereadsPlaylists) {
                runSuspendCatching { loadPlaylists() }.onSuccess { playlists ->
                    if (!isDataLoadCurrent(generation, profileId)) return@onSuccess
                    cachedPlaylists = playlists
                    publishLists()
                }
            }
            if (rereadsFavorites) {
                runSuspendCatching { repository.getStarred() }.onSuccess { favorites ->
                    if (!isDataLoadCurrent(generation, profileId)) return@onSuccess
                    cachedFavorites = favorites.applyFavoriteOverrides(repository.favoriteOverrides.value)
                    updateContent { copy(favorites = cachedFavorites) }
                }
            }
        }
    }

    private fun rereadForLibraryRevision() {
        val current = uiState.value as? LibraryUiState.Content
        cancelDataLoads()
        libraryDataGeneration += 1
        if (current == null) {
            cachedArtists = null
            cachedAlbums = null
            albumsNextOffset = null
            albumsHeldBack = emptySet()
            forgetSongs()
            allSettled = false
            publishLists()
            loadInitialData()
        } else {
            rereadAfterLibraryChange(current)
        }
    }

    private fun rereadAfterLibraryChange(current: LibraryUiState.Content) {
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        fun isCurrent(): Boolean = isDataLoadCurrent(generation, profileId)
        publishLists()
        if (songsMoreState == LibrarySongsMore.Loading) publishSongsMore(LibrarySongsMore.Available)
        if (cachedAlbums != null) rereadAlbums()
        val rereadsSongs = cachedSongs != null && songsPager == null &&
            Capability.LIBRARY_SONGS in repository.currentCapabilities()
        val rereadsArtists = cachedArtists != null
        libraryRefreshJob = scope.launch {
            coroutineScope {
                if (rereadsArtists) {
                    launch {
                        runSuspendCatching { loadArtistsFlat() }.onSuccess { artists ->
                            if (!isCurrent()) return@onSuccess
                            cachedArtists = artists
                            publishLists()
                        }
                    }
                }
                if (rereadsSongs) {
                    launch {
                        runSuspendCatching {
                            readLibrarySongs().applySongsOverrides(
                                repository.favoriteOverrides.value,
                                songsAreLikedSongs(),
                            )
                        }.onSuccess { songs ->
                            if (!isCurrent()) return@onSuccess
                            cachedSongs = songs
                            updateContent { copy(songs = songs) }
                        }
                    }
                }
            }
        }
        ensureSelectedTabLoaded()
        if (current.searchQuery.isNotBlank() &&
            (current.searchScope == LibrarySearchScope.CurrentLibrary || current.isSearching)
        ) {
            retrySearch()
        }
    }

    private suspend fun rereadSavedAlbums() {
        if (!isSpotifyProvider()) return
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        val albums = runSuspendCatching { repository.getSpotifyLocalSearchSnapshot()?.albums }.getOrNull() ?: return
        if (!isDataLoadCurrent(generation, profileId)) return
        if (cachedAlbums != null) {
            cachedAlbums = albums
            publishLists()
        }
        val current = uiState.value as? LibraryUiState.Content ?: return
        if (current.searchQuery.isNotBlank() && current.searchScope == LibrarySearchScope.CurrentLibrary) {
            retrySearch()
        }
    }

    private fun cancelDataLoads() {
        initialLoadJob?.cancel()
        tabLoadJob?.cancel()
        pullRefreshJob?.cancel()
        reshuffleJob?.cancel()
        songsMoreJob?.cancel()
        onCancelSearchPaging()
        albumsReadJob?.cancel()
        libraryRefreshJob?.cancel()
        tabLoadGeneration += 1
    }

    private suspend fun loadArtistsFlat(): List<Artist> =
        repository.getArtists().flatMap(ArtistIndex::artists)

    private fun hasSpotifyTabCache(tab: LibraryTab): Boolean = when (tab) {
        LibraryTab.All -> !cachedArtists.isNullOrEmpty() || !cachedAlbums.isNullOrEmpty() ||
            !cachedPlaylists.isNullOrEmpty()
        LibraryTab.Artists -> !cachedArtists.isNullOrEmpty()
        LibraryTab.Albums -> !cachedAlbums.isNullOrEmpty()
        LibraryTab.Songs -> !cachedSongs.isNullOrEmpty()
        LibraryTab.Playlists -> !cachedPlaylists.isNullOrEmpty()
        LibraryTab.Favorites -> cachedFavorites != null
    }

    private inline fun updateContent(
        transform: LibraryUiState.Content.() -> LibraryUiState.Content,
    ) {
        val current = uiState.value as? LibraryUiState.Content ?: return
        uiState.value = current.transform()
    }

    companion object {
        private const val TAG = "LibraryTabDataLoader"

        /** Max wait for the active MusicSource to resolve on a cold start before failing initial load. */
        private const val ACTIVE_SOURCE_WAIT_MS = 4_000L

        /** Songs read for saved-library lists (Apple Music saved songs, Spotify likes). */
        private const val LIBRARY_SONGS_SIZE = 500

        /** Subsonic `getAlbumList2` per-request limit. */
        private const val SUBSONIC_ALBUMS_BATCH = 500

        /** Apple Music library albums per page. */
        private const val APPLE_ALBUMS_BATCH = 100

        /** List type used to fetch Apple Music's full library album collection. */
        private const val APPLE_LIBRARY_ALBUMS = "alphabeticalByName"

        /** Default read ceiling preventing runaway pagination on non-advancing servers. */
        internal const val ALBUMS_READ_CEILING = 100_000

        /** Single-shot read size for providers whose album list is read whole (Spotify mirror). */
        private const val ALBUMS_READ_WHOLE = 500
    }
}

private fun LibraryTab.loadFailureRes(): Int = when (this) {
    LibraryTab.All -> R.string.library_error_load_library
    LibraryTab.Artists -> R.string.library_error_load_tab_artists
    LibraryTab.Albums -> R.string.library_error_load_tab_albums
    LibraryTab.Songs -> R.string.library_error_load_tab_songs
    LibraryTab.Playlists -> R.string.library_error_load_tab_playlists
    LibraryTab.Favorites -> R.string.library_error_load_tab_favorites
}

private fun LibraryTab.loadFailure(): UiText = UiText.Res(loadFailureRes())

private class AlbumsBatch(val albums: List<Album>, val nextOffset: Int?)

private class LibraryAlbumsQuery(val type: String, val batch: Int, val arrivesIn: LibrarySort?)
