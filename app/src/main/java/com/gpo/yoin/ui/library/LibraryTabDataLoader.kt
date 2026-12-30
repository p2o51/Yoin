package com.gpo.yoin.ui.library

import android.util.Log
import com.gpo.yoin.R
import com.gpo.yoin.data.library.LibraryLists
import com.gpo.yoin.data.library.LibrarySnapshotStore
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * Owns Library tab caches, initial loading, tab selection, paginated album batching, newest-album
 * songs paging, and list publication; reactive observers and in-place rereads live in
 * [LibraryRevisionObservers]. [libraryDataGeneration] guards against stale writes across reloads.
 * What it reads it publishes as it lands ([publishLists]) with what is still to come ([LibraryLanding]);
 * how the rows on screen take it is [LibrarySortPipeline]'s.
 */
internal class LibraryTabDataLoader(
    private val scope: CoroutineScope,
    private val repository: YoinRepository,
    private val uiState: MutableStateFlow<LibraryUiState>,
    private val messages: MutableSharedFlow<String>,
    private val copyResolver: LibraryCopyResolver,
    private val sortPipeline: LibrarySortPipeline,
    private val albumsReadCeiling: Int,
    private val visiblePlaylists: (List<Playlist>) -> List<Playlist>,
    private val onCancelRefresh: (clearSongsPager: Boolean) -> Unit,
    private val onResetSearchForReload: () -> Unit,
    private val onCancelSearchPaging: () -> Unit,
    private val consumePendingSearchShortcut: () -> PendingSearchShortcut,
    private val dispatchInitialSearch: (PendingSearchShortcut) -> Unit,
    private val canSearchCatalog: (String) -> Boolean,
    snapshots: LibrarySnapshotStore? = null,
) {
    /** What the library held last time, listed until it is read again. */
    private val kept = LibraryKeptLists(scope, snapshots) {
        val profileId = repository.currentProfileId()
        val provider = repository.currentProviderId()
        if (profileId == null || provider == null) null else LibraryKeptLists.Account(profileId, provider)
    }

    /** Each account's page as it was left this time the app ran. */
    private val lastPages = HashMap<LibraryKeptLists.Account, LibraryUiState.Content>()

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

    val hasActiveSongsPager: Boolean get() = songsPager != null

    /** Next offset for incremental album loading; null once the full collection has been read. */
    private var albumsNextOffset: Int? = null
    private var albumsReadJob: Job? = null

    /** The generation this account's lists were last read from nothing in ([LibraryLanding.load]). */
    private var load = 0L

    /** All has waited long enough for its lists ([ALL_WAIT_MS]). */
    private var allDue = false

    /** What the listener made since [load] ([LibraryLanding.made]). */
    private var made: Set<String> = emptySet()

    /** [cachedSongs] is the list kept from an earlier read ([loadSongPages]); the service isn't read yet. */
    private var songsAreKept = false

    private var songsPager: NewestAlbumSongsPager? = null
    private var songsMoreState = LibrarySongsMore.None
    private var songsMoreJob: Job? = null
    private var playlistsStale = false
    private var allSettled = false
    private var initialLoadJob: Job? = null
    private var artistsRead: Deferred<Result<List<Artist>>>? = null
    private var reconnectJob: Job? = null

    /** Completes once the account's lists can be read ([openAccount]); a new one for each load from nothing. */
    private var accountUp = CompletableDeferred<Unit>()
    private var tabLoadJob: Job? = null
    private var reshuffleJob: Job? = null

    /** Monotonic token per [selectTab] request so a stale failure cannot revert a newer selection. */
    private var tabLoadGeneration = 0L

    fun reloadLibrary() {
        kept.owner?.let { owner -> (uiState.value as? LibraryUiState.Content)?.let { lastPages[owner] = it } }
        bumpDataGeneration()
        val blank = libraryBeforeLists(repository.currentProfileId(), libraryDataGeneration)
        // An account that was in use before is back as it was left, and is read again under that.
        uiState.value = kept.knownAccount()?.let(lastPages::get)?.let(blank::withListsOf) ?: blank
        cachedPlaylists = null
        cachedFavorites = null
        playlistsStale = false
        reloadFromColdState(resetSearch = true)
    }

    /**
     * Reads the account up to where Library can be used: its source, then what its service offers ([applyAccount]),
     * then its artists. Albums and playlists wait for Library to be on screen ([ensureSelectedTabLoaded]), which may
     * be before any of this: its reads wait for [accountUp] and share the artists' ([readArtists]).
     */
    fun loadInitialData() {
        initialLoadJob?.cancel()
        val generation = libraryDataGeneration
        accountUp = CompletableDeferred()
        updateContent {
            copy(
                accountId = repository.currentProfileId(),
                accountReady = false,
                listsLoad = generation,
                listsFailure = null,
            )
        }
        initialLoadJob = scope.launch {
            // Wait briefly for ProfileManager to finish building the initial MusicSource on cold start.
            repository.awaitActiveSource(ACTIVE_SOURCE_WAIT_MS)
            val profileId = repository.currentProfileId()
            try {
                if (repository.currentProviderId() != null) {
                    applyAccount(repository.currentProviderId(), repository.currentCapabilities())
                    kept.open(onKept = ::publishLists)
                    if (isSpotifyProvider()) repository.refreshSpotifyLibrary()
                    if (!isDataLoadCurrent(generation, profileId)) return@launch
                    openAccount()
                }
                val artists = readArtists()
                if (!isDataLoadCurrent(generation, profileId)) return@launch
                updateCachedArtists(artists)
                openAccount()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (!isDataLoadCurrent(generation, profileId)) return@launch
                // The view on screen is reading too, and says itself what came of it.
                if (accountUp.isCompleted && tabLoadJob?.isActive == true) return@launch
                val hasSpotifyCache = isSpotifyProvider() && repository.hasSpotifyCachedData()
                if (hasSpotifyCache || !isDataLoadCurrent(generation, profileId)) return@launch
                showListsFailure(e, UiText.Res(R.string.library_error_load_library))
            }
        }
    }

    /** What [providerId]'s service offers: its chips, sorts and search. A view it lacks goes back to All. */
    fun applyAccount(providerId: String?, capabilities: Set<Capability>) {
        val current = uiState.value as? LibraryUiState.Content ?: return
        val profileId = repository.currentProfileId()
        val sortSettings = sortPipeline.sortSettings(providerId, profileId, held = current.sorts)
        val offered = visibleLibraryTabs(capabilities, providerId)
        uiState.value = current.copy(
            accountId = profileId,
            selectedTab = current.selectedTab
                .takeIf { it == LibraryTab.All || it == LibraryTab.Blends || it in offered }
                ?: LibraryTab.All,
            canSearchSpotifyCatalog = canSearchCatalog(MediaId.PROVIDER_SPOTIFY),
            canSearchAppleMusicCatalog = canSearchCatalog(MediaId.PROVIDER_APPLE_MUSIC),
            availableTabs = offered,
            canCreatePlaylists = Capability.PLAYLISTS_WRITE in capabilities,
            canReshuffleSongs = canReshuffleLibrarySongs(capabilities, providerId),
            canAddToLibrary = Capability.LIBRARY_ADD in capabilities,
            sorts = sortSettings.sorts,
            sortOptions = sortSettings.options,
        ).withSearchFilters(capabilities)
        sortPipeline.applySortSettings(sortSettings, capabilities)
    }

    /**
     * The account's lists can be read: whoever waited for [accountUp] goes on, and a search shortcut that came
     * before is opened. Without one, what was typed meanwhile is left as it is.
     */
    private fun openAccount() {
        if (accountUp.isCompleted) return
        // One that answers without naming its service has had nothing applied yet.
        if (repository.currentProviderId() == null) applyAccount(null, repository.currentCapabilities())
        val shortcut = consumePendingSearchShortcut()
        updateContent {
            if (shortcut.focusRequestId == 0L) {
                copy(accountReady = true)
            } else {
                copy(
                    accountReady = true,
                    searchQuery = shortcut.query,
                    searchMemoriesQuery = "",
                    searchResults = null,
                    isSearching = shortcut.query.isNotBlank(),
                    searchError = null,
                    searchScope = shortcut.scope,
                    searchFocusRequestId = shortcut.focusRequestId,
                    searchHideKeyboardRequestId = shortcut.hideKeyboardRequestId,
                    searchUnresolvedUrl = shortcut.unresolvedUrl,
                ).withSearchFilters(repository.currentCapabilities())
            }
        }
        if (shortcut.focusRequestId != 0L) dispatchInitialSearch(shortcut)
        accountUp.complete(Unit)
    }

    /** The account's artists, read once however many ask while the read is out. */
    private suspend fun readArtists(): List<Artist> {
        cachedArtists?.let { return it }
        val read = artistsRead?.takeIf { it.isActive }
            ?: scope.async { runSuspendCatching { loadArtistsFlat() } }.also { artistsRead = it }
        return read.await().getOrThrow()
    }

    /**
     * Says in All that nothing could be read. With no source to read from, why follows [YoinRepository.activeNeedsReconnect]
     * for as long as it is said: that is worked out off the main thread and may land later.
     */
    private fun showListsFailure(error: Throwable, fallback: UiText) {
        // What was kept from last time is still listed; the view's own read says that it isn't news.
        if (kept.fill(LibraryTab.All)) return
        val failure = LibraryListsFailure(copyResolver.uiTextOr(error, fallback), error.diagnosticReport())
        if (repository.currentProviderId() != null) {
            updateContent { copy(listsFailure = failure) }
            return
        }
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            repository.activeNeedsReconnect.collect { needsReconnect ->
                val told = if (needsReconnect) {
                    failure.copy(message = UiText.Res(R.string.home_account_reconnect_needed))
                } else {
                    failure
                }
                updateContent { copy(listsFailure = told) }
            }
        }
    }

    /** Selects [tab] and loads its payload if not already cached. */
    fun selectTab(tab: LibraryTab) {
        val current = uiState.value as? LibraryUiState.Content ?: return
        val offered = when (tab) {
            LibraryTab.All -> true
            LibraryTab.Blends -> current.blends != null
            else -> tab in current.availableTabs
        }
        if (!offered) return
        // No account is coming: nothing to read until it is tried again ([reloadLibrary]).
        if (!accountUp.isCompleted && initialLoadJob?.isActive != true) return
        val previousTab = current.selectedTab
        tabLoadJob?.cancel()
        val loadGeneration = ++tabLoadGeneration
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        fun isCurrent(): Boolean = isDataLoadCurrent(generation, profileId) &&
            loadGeneration == tabLoadGeneration
        uiState.value = current.copy(selectedTab = tab, listsFailure = null)
        listInFull()
        tabLoadJob = scope.launch {
            accountUp.await()
            try {
                when (tab) {
                    LibraryTab.All -> loadAll(::isCurrent)
                    LibraryTab.Artists -> {
                        val artists = readArtists()
                        if (!isCurrent()) return@launch
                        updateCachedArtists(artists)
                    }
                    LibraryTab.Albums -> {
                        val albums = cachedAlbums?.let { AlbumsBatch(it, albumsNextOffset) } ?: loadLibraryAlbums()
                        if (!isCurrent()) return@launch
                        keepAlbums(albums)
                    }
                    LibraryTab.Songs -> {
                        if ((cachedSongs == null || songsAreKept) && librarySongsPage() != null) {
                            loadSongPages(::isCurrent)
                            return@launch
                        }
                        val pager = if (cachedSongs == null && songsFromNewestAlbums()) {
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
                        onPlaylistsLoaded(playlists)
                    }
                    LibraryTab.Favorites -> {
                        val favorites = cachedFavorites ?: repository.getStarred()
                            .applyFavoriteOverrides(repository.favoriteOverrides.value)
                        if (!isCurrent()) return@launch
                        updateCachedFavorites(favorites)
                    }
                    // Read from this device all along ([LibrarySortPipeline.updateBlends]).
                    LibraryTab.Blends -> Unit
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (!isCurrent()) return@launch
                if (isSpotifyProvider() && hasSpotifyTabCache(tab)) return@launch
                if (!kept.fill(tab)) {
                    if (tab == LibraryTab.All && previousTab == LibraryTab.All) {
                        showListsFailure(e, tab.loadFailure())
                        return@launch
                    }
                    // Step back to the previous tab so a failed tab does not stay stuck on a spinner.
                    updateContent { if (selectedTab == tab) copy(selectedTab = previousTab) else this }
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
            LibraryTab.Songs -> cachedSongs != null && !songsAreKept
            LibraryTab.Playlists -> cachedPlaylists != null
            LibraryTab.Favorites -> cachedFavorites != null
            LibraryTab.Blends -> true
        }
        if (!loaded) selectTab(current.selectedTab)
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
                updateCachedSongs(songs)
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

    fun resetPlaylistsByYou() {
        playlistsByYouSelected = false
    }

    /** A view was picked or read again on the listener's asking: the lists stand in their full order again. */
    fun listInFull() = sortPipeline.listInFull()

    fun publishLists() {
        val albumsWhole = albumsNextOffset == null
        val albums = kept.albums(cachedAlbums, whole = albumsWhole)
        sortPipeline.updateLists(
            generation = libraryDataGeneration,
            artists = kept.artists(cachedArtists),
            albums = albums,
            playlists = kept.playlists(cachedPlaylists)?.let(visiblePlaylists),
            allSettled = allSettled,
            landing = landing(albums = !albumsWhole && albums === cachedAlbums),
        )
        kept.onRead(
            LibraryLists(
                artists = cachedArtists,
                albums = cachedAlbums.takeIf { albumsWhole },
                playlists = currentPlaylists(),
            ),
        )
    }

    /**
     * What is still to land. All is read for the first time unless every list it has was kept, or is Spotify's local
     * copy; it waits for all of them only where it has no row to show.
     */
    private fun landing(albums: Boolean): LibraryLanding {
        val opened = kept.opened
        val holdsPlaylists = Capability.PLAYLISTS_READ in repository.currentCapabilities()
        val wasKept = opened?.artists != null && opened.albums != null && (opened.playlists != null || !holdsPlaylists)
        val first = !allSettled && !wasKept && !isSpotifyProvider()
        val hasRows = made.isNotEmpty() ||
            listOf(opened?.artists, opened?.albums, opened?.playlists).any { !it.isNullOrEmpty() }
        return LibraryLanding(load, lists = first, albums = albums, allWaits = first && !allDue && !hasRows, made = made)
    }

    fun isDataLoadCurrent(generation: Long, profileId: String?): Boolean =
        generation == libraryDataGeneration && profileId == repository.currentProfileId()

    fun isSpotifyProvider(): Boolean = repository.currentProviderId() == MediaId.PROVIDER_SPOTIFY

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
        // The only one known of a list that hasn't been read yet: it still has to be.
        if (cachedPlaylists == null) playlistsStale = true
        cachedPlaylists = cachedPlaylists.orEmpty() + created
        made = made + LibraryItem.PlaylistItem(created).key
        publishLists()
    }

    fun applyFavoriteOverridesToCaches(overrides: Map<MediaId, Boolean>, songsAreLikedSongs: Boolean) {
        cachedSongs = cachedSongs?.applySongsOverrides(overrides, songsAreLikedSongs)
        cachedFavorites = cachedFavorites?.applyFavoriteOverrides(overrides)
    }

    fun withSorted(content: LibraryUiState.Content, sorted: SortedLibraryLists): LibraryUiState.Content = content.copy(
        artists = sorted.artists,
        albums = sorted.albums,
        playlists = sorted.playlists,
        playlistItems = sorted.playlistItems,
        blends = sorted.blends,
        // Labs' Blend turned off on its own view: there is nothing left to list there.
        selectedTab = content.selectedTab.takeUnless { it == LibraryTab.Blends && sorted.blends == null } ?: LibraryTab.All,
        allItems = sorted.all,
        scrollSections = sorted.sections,
        pins = sorted.pins,
        listsFailure = content.listsFailure.takeIf { sorted.all == null },
        playlistsByYou = PlaylistsByYou(available = sorted.playlistsMixed, selected = playlistsByYouSelected),
    )

    fun bumpDataGeneration(): Long {
        cancelDataLoads()
        libraryDataGeneration += 1
        return libraryDataGeneration
    }

    fun reloadFromColdState(resetSearch: Boolean = false) {
        cachedArtists = null
        cachedAlbums = null
        albumsNextOffset = null
        forgetSongs()
        allSettled = false
        load = libraryDataGeneration
        allDue = false
        made = emptySet()
        kept.close()
        repository.currentProviderId()?.let { providerId ->
            // First: its own orders sort what is listed next.
            applyAccount(providerId, repository.currentCapabilities())
            kept.open(onKept = ::publishLists)
        }
        publishLists()
        if (resetSearch) onResetSearchForReload()
        loadInitialData()
    }

    fun resetLoadingSongsMore() {
        if (songsMoreState == LibrarySongsMore.Loading) publishSongsMore(LibrarySongsMore.Available)
    }

    fun markAllSettled() {
        allSettled = true
        publishLists()
    }

    fun updateCachedArtists(artists: List<Artist>) {
        cachedArtists = artists
        publishLists()
    }

    fun updateCachedAlbums(albums: List<Album>) {
        cachedAlbums = albums
        publishLists()
    }

    fun updateCachedSongs(songs: List<Track>) {
        cachedSongs = songs
        songsAreKept = false
        updateContent { copy(songs = songs) }
    }

    fun updateCachedFavorites(favorites: Starred) {
        cachedFavorites = favorites
        updateContent { copy(favorites = favorites) }
    }

    fun removeDeletedPlaylists(ids: Set<MediaId>) {
        cachedPlaylists = cachedPlaylists?.filterNot { it.id in ids }
        kept.forgetPlaylists { it.id in ids }
    }

    fun applyRefreshedSongsPage(pager: NewestAlbumSongsPager, tracks: List<Track>) {
        songsMoreJob?.cancel()
        songsPager = pager
        cachedSongs = tracks
        songsMoreState = pager.moreState()
        updateContent { copy(songs = cachedSongs, songsMore = songsMoreState) }
    }

    /**
     * Loads Artists, Albums, and (when supported) Playlists in parallel for the All tab. All appears
     * once each has answered or failed, or after [ALL_WAIT_MS] with those that have; only total
     * failure fails the view.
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
            val longestWait = launch {
                delay(ALL_WAIT_MS)
                allDue = true
                publishLists()
            }
            val artists = allPart(isCurrent, { readArtists() }) { cachedArtists = it }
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
            Triple(artists.await(), albums.await(), playlists?.await()).also { longestWait.cancel() }
        }
        if (!isCurrent()) return
        val (artists, albums, playlists) = loads
        val failures = listOfNotNull(
            artists.exceptionOrNull()?.let { LibraryTab.Artists to it },
            albums.exceptionOrNull()?.let { LibraryTab.Albums to it },
            playlists?.exceptionOrNull()?.let { LibraryTab.Playlists to it },
        )
        if (listOfNotNull(artists, albums, playlists).none { it.isSuccess }) throw failures.first().second
        markAllSettled()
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
     * - Subsonic: `getAlbumList2` `newest`, 500 per batch, one after the other.
     * - Apple Music: library albums, 100 per page, [APPLE_ALBUM_PAGES_AT_ONCE] at a time.
     * - Spotify: `null` (local synced mirror is read whole).
     */
    private fun libraryAlbumsQuery(): LibraryAlbumsQuery? = when (repository.currentProviderId()) {
        MediaId.PROVIDER_SPOTIFY -> null
        MediaId.PROVIDER_APPLE_MUSIC ->
            LibraryAlbumsQuery(APPLE_LIBRARY_ALBUMS, APPLE_ALBUMS_BATCH, atOnce = APPLE_ALBUM_PAGES_AT_ONCE)
        else -> LibraryAlbumsQuery("newest", SUBSONIC_ALBUMS_BATCH, atOnce = 1)
    }

    /** The first of the albums, unless they were read whole meanwhile (a pull): then only what those still lack. */
    private fun keepAlbums(batch: AlbumsBatch) {
        if (cachedAlbums == null) {
            cachedAlbums = batch.albums
            albumsNextOffset = batch.nextOffset
        }
        publishLists()
        readRemainingAlbums()
    }

    private fun readRemainingAlbums() {
        if (albumsReadJob?.isActive == true) return
        val from = albumsNextOffset ?: return
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        albumsReadJob = scope.launch {
            readAlbumBatches(from, isCurrent = { isDataLoadCurrent(generation, profileId) }, onBatch = ::mergeAlbums)
        }
    }

    /** Reads the albums again from the first. The ones listed stay until the last of them is in. */
    fun rereadAlbums(onFailure: (Throwable) -> Unit = {}): Job {
        albumsReadJob?.cancel()
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        fun isCurrent(): Boolean = isDataLoadCurrent(generation, profileId)
        val job = scope.launch {
            val first = runSuspendCatching { loadLibraryAlbums() }.getOrElse { error ->
                Log.w(TAG, "Library albums couldn't be read again; the list stays", error)
                if (isCurrent()) onFailure(error)
                return@launch
            }
            if (!isCurrent()) return@launch
            val replaces = cachedAlbums != null
            val fresh = mutableListOf<Album>()
            var next: Int? = null
            fun land(batch: List<Album>, nextOffset: Int?) {
                fresh += batch
                next = nextOffset
                if (!replaces) mergeAlbums(batch, nextOffset)
            }
            land(first.albums, first.nextOffset)
            val complete = first.nextOffset
                ?.let { from -> readAlbumBatches(from, first.albums, onFailure, ::isCurrent, ::land) }
                ?: true
            if (!isCurrent()) return@launch
            if (complete) {
                cachedAlbums = fresh.distinctBy(Album::id)
                albumsNextOffset = null
                publishLists()
            } else {
                mergeAlbums(fresh, next)
            }
        }
        albumsReadJob = job
        return job
    }

    /**
     * Reads album batches from [from] until a short page, a full page containing zero unseen album
     * IDs (server ignoring `offset`), or [albumsReadCeiling], as many at once as the service's query
     * says. [onBatch] gets them in the collection's order, each with the offset to read on from (null
     * after the last). Returns false on failure or stale generation; what was read past that is dropped.
     */
    private suspend fun readAlbumBatches(
        from: Int,
        known: List<Album> = emptyList(),
        onFailure: (Throwable) -> Unit = {},
        isCurrent: () -> Boolean,
        onBatch: (batch: List<Album>, nextOffset: Int?) -> Unit,
    ): Boolean {
        val query = libraryAlbumsQuery() ?: return true
        val seen = known.mapTo(HashSet(), Album::id)
        val ahead = ArrayDeque<Deferred<Result<List<Album>>>>()
        suspend fun CoroutineScope.readOn(): Boolean {
            var offset = from
            while (true) {
                if (offset >= albumsReadCeiling) {
                    Log.w(TAG, "Library albums stopped at the $albumsReadCeiling-album ceiling")
                    onBatch(emptyList(), null)
                    return true
                }
                while (ahead.size < query.atOnce && offset + ahead.size * query.batch < albumsReadCeiling) {
                    val at = offset + ahead.size * query.batch
                    ahead += async {
                        runSuspendCatching { repository.getAlbumList(query.type, size = query.batch, offset = at) }
                    }
                }
                val batch = ahead.removeFirst().await().getOrElse { error ->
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
                onBatch(batch, offset.takeIf { more })
                if (!more) return true
            }
        }
        return coroutineScope { readOn().also { ahead.forEach { it.cancel() } } }
    }

    private fun mergeAlbums(batch: List<Album>, nextOffset: Int?) {
        albumsNextOffset = nextOffset
        cachedAlbums = (cachedAlbums.orEmpty() + batch).distinctBy(Album::id)
        publishLists()
    }

    private fun currentPlaylists(): List<Playlist>? = cachedPlaylists?.takeUnless { playlistsStale }

    private fun publishSongsMore(more: LibrarySongsMore) {
        songsMoreState = more
        updateContent { copy(songsMore = more) }
    }

    /**
     * Library's Songs, up to [LIBRARY_SONGS_SIZE], in the order Library lists them. Where the service
     * pages them ([ServiceFeatures.librarySongsPage]) the pages are read at once and [onPage] gets the
     * songs read so far, ordered, each time a page lands; a complete read is kept for the account
     * ([YoinRepository.keepLibrarySongs]) so Songs opens with it next time.
     */
    suspend fun readLibrarySongs(onPage: (suspend (List<Track>) -> Unit)? = null): List<Track> {
        val providerId = repository.currentProviderId()
        val features = ServiceFeatureCatalog.forProvider(providerId)
        val articles = if (features.sortIgnoresArticles) LibraryIgnoredArticles else emptyList()
        suspend fun ordered(songs: List<Track>): List<Track> =
            if (features.songsByTitle) sortPipeline.sortSongsByTitle(songs, articles) else songs
        val pageSize = features.librarySongsPage
            ?: return ordered(repository.getLibrarySongs(size = LIBRARY_SONGS_SIZE))
        val profileId = repository.currentProfileId()
        val songs = ordered(readSongPages(pageSize) { soFar -> onPage?.let { show -> show(ordered(soFar)) } })
        if (profileId != null && providerId != null) repository.keepLibrarySongs(profileId, providerId, songs)
        return songs
    }

    /**
     * Reads [LIBRARY_SONGS_SIZE] songs as pages of [pageSize], at most [LIBRARY_SONGS_PAGE_PARALLELISM]
     * at once, handing [onArrived] the songs read so far (in page order) as each lands. A short page
     * is the library's end: the reads past it are cancelled and whatever they bring (or fail with)
     * is dropped. Any other failed page fails the read once the rest have settled; cancelling the
     * caller cancels every read still out.
     */
    private suspend fun readSongPages(pageSize: Int, onArrived: suspend (List<Track>) -> Unit): List<Track> {
        val pageCount = (LIBRARY_SONGS_SIZE + pageSize - 1) / pageSize
        val lock = Mutex()
        val arrived = sortedMapOf<Int, List<Track>>()
        val failures = sortedMapOf<Int, Throwable>()
        var lastPage = pageCount - 1
        fun soFar(): List<Track> = arrived.filterKeys { it <= lastPage }.values.flatten().distinctBy(Track::id)
        val permits = Semaphore(LIBRARY_SONGS_PAGE_PARALLELISM)
        coroutineScope {
            lateinit var reads: List<Job>
            reads = List(pageCount) { index ->
                launch(start = CoroutineStart.LAZY) {
                    val page = permits.withPermit {
                        runSuspendCatching { repository.getLibrarySongs(size = pageSize, offset = index * pageSize) }
                    }
                    lock.withLock {
                        if (index > lastPage) return@withLock
                        page.onSuccess { songs ->
                            arrived[index] = songs
                            if (songs.size < pageSize) {
                                lastPage = index
                                reads.drop(index + 1).forEach(Job::cancel)
                            }
                            onArrived(soFar())
                        }.onFailure { error -> failures[index] = error }
                    }
                }
            }
            reads.forEach(Job::start)
        }
        failures.entries.firstOrNull { it.key <= lastPage }?.let { throw it.value }
        return soFar()
    }

    /**
     * Songs for a service that pages them: the list kept from the last read shows at once, then the
     * service is read again and replaces it. With nothing kept, each page shows as it lands. A failed
     * read leaves a kept list as it is; one that failed part-way keeps the pages read and says so.
     */
    private suspend fun loadSongPages(isCurrent: () -> Boolean) {
        val profileId = repository.currentProfileId()
        val providerId = repository.currentProviderId()
        if (cachedSongs == null && profileId != null && providerId != null) {
            val kept = repository.readKeptLibrarySongs(profileId, providerId)?.takeIf { it.isNotEmpty() }
            if (!isCurrent()) return
            if (kept != null) showSongs(kept, kept = true)
        }
        val refreshesKept = songsAreKept
        val songs = try {
            readLibrarySongs(
                onPage = { soFar -> if (!refreshesKept && isCurrent()) showSongs(soFar, kept = false) },
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            if (!isCurrent() || cachedSongs == null) throw e
            Log.w(TAG, "Library songs couldn't be read in full; the list on screen stays", e)
            if (!refreshesKept) {
                messages.tryEmit(
                    copyResolver.snackbarOr(e, LibraryTab.Songs.loadFailureRes(), "Failed to load Songs"),
                )
            }
            return
        }
        if (!isCurrent()) return
        showSongs(songs, kept = false)
    }

    private fun showSongs(songs: List<Track>, kept: Boolean) {
        cachedSongs = songs.applySongsOverrides(repository.favoriteOverrides.value, songsAreLikedSongs())
        songsAreKept = kept
        updateContent { copy(songs = cachedSongs, songsMore = songsMoreState) }
    }

    private fun forgetSongs() {
        cachedSongs = null
        songsAreKept = false
        songsPager = null
        onCancelRefresh(true)
        songsMoreState = LibrarySongsMore.None
    }

    private fun NewestAlbumSongsPager.moreState(): LibrarySongsMore =
        if (reachedEnd) LibrarySongsMore.None else LibrarySongsMore.Available

    private fun librarySongsPage(): Int? =
        ServiceFeatureCatalog.forProvider(repository.currentProviderId()).librarySongsPage

    fun songsFromNewestAlbums(): Boolean =
        ServiceFeatureCatalog.forProvider(repository.currentProviderId()).songsFromNewestAlbums

    fun newestAlbumSongsPager(): NewestAlbumSongsPager = NewestAlbumSongsPager(
        loadAlbums = { offset, size -> repository.getAlbumList("newest", size = size, offset = offset) },
        loadAlbum = { id -> repository.getAlbum(id) },
    )

    fun favoritesAreLibrary(): Boolean =
        ServiceFeatureCatalog.forProvider(repository.currentProviderId()).favoritesAreLibrary

    private fun cancelDataLoads() {
        initialLoadJob?.cancel()
        artistsRead?.cancel()
        reconnectJob?.cancel()
        tabLoadJob?.cancel()
        reshuffleJob?.cancel()
        songsMoreJob?.cancel()
        onCancelSearchPaging()
        albumsReadJob?.cancel()
        onCancelRefresh(false)
        tabLoadGeneration += 1
    }

    suspend fun loadArtistsFlat(): List<Artist> = repository.getArtists().flatMap(ArtistIndex::artists)

    private fun hasSpotifyTabCache(tab: LibraryTab): Boolean = when (tab) {
        LibraryTab.All -> !cachedArtists.isNullOrEmpty() || !cachedAlbums.isNullOrEmpty() ||
            !cachedPlaylists.isNullOrEmpty()
        LibraryTab.Artists -> !cachedArtists.isNullOrEmpty()
        LibraryTab.Albums -> !cachedAlbums.isNullOrEmpty()
        LibraryTab.Songs -> !cachedSongs.isNullOrEmpty()
        LibraryTab.Playlists -> !cachedPlaylists.isNullOrEmpty()
        LibraryTab.Favorites -> cachedFavorites != null
        LibraryTab.Blends -> true
    }

    private inline fun updateContent(
        transform: LibraryUiState.Content.() -> LibraryUiState.Content,
    ) {
        val current = uiState.value as? LibraryUiState.Content ?: return
        uiState.value = current.transform()
    }

    companion object {
        private const val TAG = "LibraryTabDataLoader"
        private const val ACTIVE_SOURCE_WAIT_MS = 4_000L
        internal const val LIBRARY_SONGS_SIZE = 500

        /** Song pages read at once: Apple Music's other fan-outs (ISRCs, regional names) also stop at 4. */
        internal const val LIBRARY_SONGS_PAGE_PARALLELISM = 4
        private const val SUBSONIC_ALBUMS_BATCH = 500
        private const val APPLE_ALBUMS_BATCH = 100
        internal const val APPLE_ALBUM_PAGES_AT_ONCE = 4

        /** The longest All waits for the last of its lists before it appears with the others. */
        internal const val ALL_WAIT_MS = 3_000L
        private const val APPLE_LIBRARY_ALBUMS = "alphabeticalByName"
        internal const val ALBUMS_READ_CEILING = 100_000
        private const val ALBUMS_READ_WHOLE = 500
    }
}

private class AlbumsBatch(val albums: List<Album>, val nextOffset: Int?)

private class LibraryAlbumsQuery(val type: String, val batch: Int, val atOnce: Int)
