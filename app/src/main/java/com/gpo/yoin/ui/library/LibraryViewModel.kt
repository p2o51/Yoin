package com.gpo.yoin.ui.library

import android.content.res.Resources
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.SearchResultType
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInMatcher
import com.gpo.yoin.data.openin.OpenInRouting
import com.gpo.yoin.data.search.MemorySearchSource
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.search.MemorySearchMatches
import com.gpo.yoin.shared.search.MemoryAttachment
import com.gpo.yoin.shared.search.SearchPageBest
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.repository.LibraryRecents
import com.gpo.yoin.data.repository.LibraryRecentsSource
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.FastScrollSection
import com.gpo.yoin.ui.component.diagnosticReport
import com.gpo.yoin.ui.component.toUserMessage
import com.gpo.yoin.ui.component.toUserMessageText
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ExperimentalCoroutinesApi

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val repository: YoinRepository,
    private val onPlaylistMutated: () -> Unit = {},
    private val sortStore: LibrarySortStore = LibrarySortStore.InMemory(),
    private val recentsSource: LibraryRecentsSource = LibraryRecentsSource.None,
    /** What was opened from Library, by the id Library lists it under ([recordOpened]). */
    private val openStore: LibraryOpenStore = LibraryOpenStore.InMemory(),
    private val clock: () -> Long = System::currentTimeMillis,
    /** Where the lists are sorted: off the main thread (tests pass their own dispatcher). */
    private val sortDispatcher: CoroutineDispatcher = Dispatchers.Default,
    /** A fresh name order for each sort pass: an ICU collator isn't thread-safe ([libraryNameOrder]). */
    private val nameOrder: () -> Comparator<String> = { libraryNameOrder() },
    /**
     * The fast scroller's alphabet and calendar, fresh for each sort pass like
     * [nameOrder] ([LibraryScrollIndex.icu]). Off device android.icu is a
     * stub: a pass that cannot index keeps the sorter's order, handle only.
     */
    private val scrollIndex: () -> LibraryScrollIndex = { LibraryScrollIndex.icu() },
    /** Albums past which a collection's read stops ([readAlbumBatches]; tests pass a small one). */
    private val albumsReadCeiling: Int = ALBUMS_READ_CEILING,
    /** Playlists being deleted, and deleted ([PlaylistDeletions]; [observePlaylistDeletions]). */
    private val playlistDeletions: StateFlow<PlaylistDeletions.State> = MutableStateFlow(PlaylistDeletions.State()),
    /** The listener's notes and memories, searched beside the service (#Yoin:#18); null = not searched. */
    private val memorySearch: MemorySearchSource? = null,
    /** Resolves pasted Spotify / Apple Music URLs in Library Search; null disables network resolution in tests. */
    private val musicLinkLookup: MusicLinkLookup? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow<LibraryUiState>(LibraryUiState.Loading)
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** One-shot toasts for playlist mutations surfaced from Library tab. */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _searchNavigations = Channel<LibrarySearchNavigation>(Channel.BUFFERED)
    /** One-shot navigations when a pasted music link resolves directly to a detail page. */
    val searchNavigations: Flow<LibrarySearchNavigation> = _searchNavigations.receiveAsFlow()

    val trackLibraryStates: StateFlow<Map<MediaId, LibraryMembership>> = repository.trackLibraryStates
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _workingLibraryTrackIds = MutableStateFlow<Set<MediaId>>(emptySet())
    val workingLibraryTrackIds: StateFlow<Set<MediaId>> = _workingLibraryTrackIds.asStateFlow()
    private data class LibraryOperationKey(val profileId: String, val trackId: MediaId)
    private val libraryOperations = mutableMapOf<LibraryOperationKey, Long>()
    private var libraryOperationToken = 0L
    private var pendingLibraryCheck: Track? = null

    private val searchRequestFlow = MutableStateFlow(
        LibrarySearchRequest("", LibrarySearchScope.CurrentLibrary),
    )

    private var cachedArtists: List<Artist>? = null
    private var cachedAlbums: List<Album>? = null

    /**
     * Where the next batch of [cachedAlbums] starts: the batches so far all
     * came back full, so more may follow ([readRemainingAlbums]). Null once
     * the whole collection is in, and for a list read whole (Spotify's).
     */
    private var albumsNextOffset: Int? = null
    private var albumsReadJob: Job? = null

    /**
     * Albums a background batch brought that All and Albums don't list yet
     * ([holdsAlbumBatches]): in [cachedAlbums], left out of what is sorted
     * ([publishLists]) until [releaseHeldAlbums] lets them in together.
     */
    private var albumsHeldBack: Set<MediaId> = emptySet()

    /** Artists and Songs read again after the library changed ([rereadAfterLibraryChange]). */
    private var libraryRefreshJob: Job? = null
    private var cachedSongs: List<Track>? = null

    /**
     * Where Songs comes a page at a time ([songsFromNewestAlbums]): what reads
     * the next page, set as the first one is read and kept through a failed
     * first read (its next try leaves out an album that fails again); null
     * for a list read whole, and once Songs is forgotten ([forgetSongs]).
     */
    private var songsPager: NewestAlbumSongsPager? = null

    /** What follows [cachedSongs]; [publishSongsMore] keeps the state's copy in step. */
    private var songsMoreState = LibrarySongsMore.None
    private var songsMoreJob: Job? = null
    private var searchMoreJob: Job? = null
    private var cachedPlaylists: List<Playlist>? = null

    // The deletions as last seen: the lists leave out the account's
    // playlists on their way out ([publishLists]).
    private var playlistDeletionState = playlistDeletions.value

    private var cachedFavorites: Starred? = null

    /** A playlist changed somewhere: the cached list still shows until a fresh one replaces it. */
    private var playlistsStale = false

    /** All's lists have each loaded or failed since they were last cleared. */
    private var allSettled = false

    /**
     * By You under Playlists is on: kept through chips and refreshes, dropped
     * with the profile ([observeProfileChanges]), never persisted.
     */
    private var playlistsByYouSelected = false

    /**
     * What the sorted lists are made of. Every change to a cached list, a sort,
     * or the profile's recents goes through here, and [observeSortedLists]
     * alone writes the sorted Artists, Albums, Playlists and All into the
     * state, so the last change always wins.
     */
    private val listInputs = MutableStateFlow(LibraryListInputs(day = localDay()))

    /** [onLibraryShown]'s signal: Recents read again ([observeRecents]). */
    private val libraryShows = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private var lastSorted: SortedLibraryLists? = null
    private var pendingSearchShortcut: PendingSearchShortcut? = null
    private var activeSearchMatchHint: OpenInSearchHint? = null
    private var loadedProfileId: String? = null
    private var searchFocusRequestCounter = 0L
    private var searchHideKeyboardRequestCounter = 0L
    private var searchLinkRewriteCounter = 0L
    private var searchAttemptCounter = 0
    private var libraryDataGeneration = 0L
    private var initialLoadJob: Job? = null
    private var tabLoadJob: Job? = null
    private var reshuffleJob: Job? = null

    /** The pull being answered ([pullRefresh]). */
    private var pullRefreshJob: Job? = null

    /**
     * The pager a pull read Songs with and failed ([rereadSongs]): the next
     * pull reads with it again, and so leaves out an album that fails twice.
     */
    private var songsRefreshPager: NewestAlbumSongsPager? = null
    private var copyResources: Resources? = null

    /** Monotonic id per selectTab load; a stale failure must not revert a newer selection. */
    private var tabLoadGeneration = 0L

    val notedSongIds: StateFlow<Set<String>> = uiState
        .map { state ->
            when (state) {
                is LibraryUiState.Content -> when {
                    state.searchQuery.isNotBlank() ->
                        state.searchResults?.tracks.orEmpty().map(Track::id)
                    state.selectedTab == LibraryTab.Songs ->
                        state.songs.orEmpty().map(Track::id)
                    state.selectedTab == LibraryTab.Favorites ->
                        state.favorites?.tracks.orEmpty().map(Track::id)
                    else -> emptyList()
                }
                else -> emptyList()
            }
        }
        // Only a change in the rows shown asks again (not the foot turning to loading).
        .distinctUntilChanged()
        .flatMapLatest(::observeNotedTracks)
        .map { ids -> ids.mapTo(linkedSetOf(), MediaId::toString) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /**
     * [trackIds]' notes, asked [NOTE_KEYS_PER_QUERY] at a time: a Songs list
     * read a page at a time has no ceiling, and SQLite before 3.32 (Android 11
     * and older) binds at most 999 values to one query.
     */
    private fun observeNotedTracks(trackIds: List<MediaId>): Flow<Set<MediaId>> {
        if (trackIds.isEmpty()) return flowOf(emptySet())
        val chunks = trackIds.chunked(NOTE_KEYS_PER_QUERY)
        if (chunks.size == 1) return repository.observeTracksWithNotes(trackIds)
        return combine(chunks.map(repository::observeTracksWithNotes)) { noted ->
            noted.flatMapTo(HashSet()) { it }
        }
    }

    init {
        observeSortedLists()
        observeRecents()
        loadInitialData()
        observeSearch()
        observeCapabilities()
        observeProviderSearchAvailability()
        observeFavoriteOverrides()
        observeSearchLibraryMembership()
        observeProfileChanges()
        observeLibraryRevision()
        observeLibraryAlbumsRevision()
        observeSpotifyLibrarySynced()
        observePlaylistDeletions()
    }

    /**
     * A playlist deleted on its page leaves Playlists and All at once, and
     * comes back where it was when the service refuses. One the service took
     * leaves the cached list for good, in the same pass, so it never shows
     * again before the read that follows (AppContainer.notifyPlaylistMutation).
     */
    private fun observePlaylistDeletions() {
        viewModelScope.launch {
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

    /** [playlists] without the account's playlists on their way out. */
    private fun visiblePlaylists(playlists: List<Playlist>): List<Playlist> {
        val hidden = playlistDeletionState.pendingFor(repository.currentProfileId())
        return if (hidden.isEmpty()) playlists else playlists.filterNot { it.id in hidden }
    }

    /**
     * The music configuration changed (a profile switch, an account edit):
     * Library loads again from what the account has on hand. Not a forced
     * Spotify sync — that paged the whole library (and threw away the lists
     * the switch had just warmed) before Library could show anything; a
     * stale mirror now shows at once and its sync lands behind it
     * ([observeSpotifyLibrarySynced]).
     */
    fun refresh() = reloadLibrary()

    private fun reloadLibrary() {
        cancelDataLoads()
        libraryDataGeneration += 1
        _uiState.value = LibraryUiState.Loading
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
        val currentProfile = repository.currentProfileId()
        if (pendingSearchShortcut?.profileId != null && pendingSearchShortcut?.profileId != currentProfile) {
            pendingSearchShortcut = null
        }
        activeSearchMatchHint = null
        loadedProfileId = null
        searchAttemptCounter += 1
        searchRequestFlow.value = LibrarySearchRequest(
            "",
            LibrarySearchScope.CurrentLibrary,
            searchAttemptCounter,
        )
        loadInitialData()
    }

    private fun loadInitialData() {
        initialLoadJob?.cancel()
        val generation = libraryDataGeneration
        initialLoadJob = viewModelScope.launch {
            // Cold-start race: the ProfileManager resolves the active profile and
            // builds its MusicSource asynchronously in its own init, so for a beat
            // after launch `activeSource` is null and the very first library load
            // would throw "No profile configured". Wait briefly for the source to
            // arrive before loading. Bounded so a genuinely profile-less install
            // (no source will ever come) still falls through to the error/empty
            // state instead of hanging on the loading spinner forever.
            repository.awaitActiveSource(ACTIVE_SOURCE_WAIT_MS)
            val profileId = repository.currentProfileId()
            try {
                if (isSpotifyProvider()) {
                    repository.refreshSpotifyLibrary()
                }
                // The cold start reads what it always has (the artists, which
                // also tell a dead server from a live one). All's albums and
                // playlists wait for Library to come on screen
                // (ensureSelectedTabLoaded), so the app's launch costs no
                // more requests than before.
                val artists = loadArtistsFlat()
                if (!isDataLoadCurrent(generation, profileId)) return@launch
                cachedArtists = artists
                val capabilities = repository.currentCapabilities()
                val providerId = repository.currentProviderId()
                val sortSettings = sortSettings(providerId, profileId)
                val canSearchSpotifyCatalog = canSearchCatalog(MediaId.PROVIDER_SPOTIFY)
                val consumed = consumePendingSearchShortcut(profileId)
                val pendingScope = consumed.scope
                val pendingQuery = consumed.query
                _uiState.value = LibraryUiState.Content(
                    selectedTab = LibraryTab.All,
                    // null = not loaded yet; the sorted lists arrive through
                    // observeSortedLists, each view lazy-loads on first
                    // selection, and the UI shows a loading indicator instead
                    // of a misleading "No X found" empty state.
                    artists = null,
                    albums = null,
                    songs = null,
                    playlists = null,
                    favorites = null,
                    searchQuery = pendingQuery,
                    searchResults = null,
                    isSearching = pendingQuery.isNotBlank(),
                    searchScope = pendingScope,
                    canSearchSpotifyCatalog = canSearchSpotifyCatalog,
                    canSearchAppleMusicCatalog = canSearchCatalog(MediaId.PROVIDER_APPLE_MUSIC),
                    searchFocusRequestId = consumed.focusRequestId,
                    searchHideKeyboardRequestId = consumed.hideKeyboardRequestId,
                    searchUnresolvedUrl = consumed.unresolvedUrl,
                    availableSearchFilters = searchFiltersFor(capabilities, pendingScope),
                    availableTabs = visibleTabs(capabilities, providerId),
                    canCreatePlaylists = Capability.PLAYLISTS_WRITE in capabilities,
                    canReshuffleSongs = canReshuffleSongs(capabilities, providerId),
                    canAddToLibrary = Capability.LIBRARY_ADD in capabilities,
                    sorts = sortSettings.sorts,
                    sortOptions = sortSettings.options,
                    playlistsByYou = PlaylistsByYou(selected = playlistsByYouSelected)
                ).withLastSorted()
                applySortSettings(sortSettings, capabilities)
                publishLists()
                searchRequestFlow.value = LibrarySearchRequest(
                    query = pendingQuery,
                    scope = pendingScope,
                    immediate = pendingQuery.isNotBlank(),
                )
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
                    val sortSettings = sortSettings(repository.currentProviderId(), profileId)
                    val consumed = consumePendingSearchShortcut(profileId)
                    _uiState.value = LibraryUiState.Content(
                        selectedTab = LibraryTab.All,
                        artists = null,
                        albums = null,
                        songs = null,
                        playlists = null,
                        favorites = null,
                        searchQuery = consumed.query,
                        searchResults = null,
                        isSearching = consumed.query.isNotBlank(),
                        searchScope = consumed.scope,
                        canSearchSpotifyCatalog = canSearchCatalog(MediaId.PROVIDER_SPOTIFY),
                        searchFocusRequestId = consumed.focusRequestId,
                        searchHideKeyboardRequestId = consumed.hideKeyboardRequestId,
                        searchUnresolvedUrl = consumed.unresolvedUrl,
                        availableSearchFilters = searchFiltersFor(capabilities, consumed.scope),
                        availableTabs = visibleTabs(capabilities, repository.currentProviderId()),
                        canCreatePlaylists = Capability.PLAYLISTS_WRITE in capabilities,
                        canReshuffleSongs = canReshuffleSongs(capabilities, repository.currentProviderId()),
                        canAddToLibrary = Capability.LIBRARY_ADD in capabilities,
                        sorts = sortSettings.sorts,
                        sortOptions = sortSettings.options,
                        playlistsByYou = PlaylistsByYou(selected = playlistsByYouSelected)
                    ).withLastSorted()
                    applySortSettings(sortSettings, capabilities)
                    publishLists()
                    if (consumed.query.isNotBlank()) {
                        searchRequestFlow.value = LibrarySearchRequest(
                            query = consumed.query,
                            scope = consumed.scope,
                            immediate = true,
                        )
                    }
                } else if (repository.currentProviderId() == null) {
                    // No source came. An account whose source isn't coming (its
                    // credentials couldn't be read) is said as Home's dot says
                    // it, not as the repository's "No profile configured". That
                    // signal is worked out off the main thread and can land a
                    // beat after the source settled, so the page follows it
                    // rather than reading it once — while it still shows this error.
                    val fallback = e.uiTextOr(UiText.Res(R.string.library_error_load_library))
                    val diagnostics = e.diagnosticReport()
                    var shown: LibraryUiState? = null
                    fun stillShown(): Boolean =
                        isDataLoadCurrent(generation, profileId) && (shown == null || _uiState.value == shown)
                    repository.activeNeedsReconnect
                        .takeWhile { stillShown() }
                        .collect { needsReconnect ->
                            val error = LibraryUiState.Error(
                                if (needsReconnect) UiText.Res(R.string.home_account_reconnect_needed) else fallback,
                                diagnostics,
                            )
                            shown = error
                            _uiState.value = error
                        }
                } else {
                    _uiState.value = LibraryUiState.Error(
                        e.uiTextOr(UiText.Res(R.string.library_error_load_library)),
                        diagnostics = e.diagnosticReport(),
                    )
                }
            }
        }
    }

    private fun observeCapabilities() {
        viewModelScope.launch {
            combine(repository.activeProviderId, repository.capabilities) { providerId, capabilities ->
                providerId to capabilities
            }.distinctUntilChanged().collectLatest { (providerId, capabilities) ->
                val current = _uiState.value as? LibraryUiState.Content
                    ?: return@collectLatest
                val visible = visibleTabs(capabilities, providerId)
                // A chip the service no longer offers falls back to All, the
                // view with no chip on.
                val normalisedSelected = current.selectedTab
                    .takeIf { it == LibraryTab.All || it in visible }
                    ?: LibraryTab.All
                val sortSettings = sortSettings(providerId, repository.currentProfileId(), held = current.sorts)
                _uiState.value = current.copy(
                    availableTabs = visible,
                    selectedTab = normalisedSelected,
                    canCreatePlaylists = Capability.PLAYLISTS_WRITE in capabilities,
                    canReshuffleSongs = canReshuffleSongs(capabilities, providerId),
                    canAddToLibrary = Capability.LIBRARY_ADD in capabilities,
                    sorts = sortSettings.sorts,
                    sortOptions = sortSettings.options
                ).withSearchFilters(capabilities)
                applySortSettings(sortSettings, capabilities)
            }
        }
    }

    /**
     * Playlists disappear from the tab row when the provider doesn't support
     * reading them. Songs can be a saved-library list, the albums' songs
     * ([com.gpo.yoin.data.source.ServiceFeatures.songsFromNewestAlbums]) or a
     * provider's random sample; favorite controls retain their own capability gate.
     * Favorites is left out where the favorites are the library itself
     * ([com.gpo.yoin.data.source.ServiceFeatures.favoritesAreLibrary], Spotify):
     * its liked songs, saved albums and followed artists are the Songs, Albums
     * and Artists tabs.
     */
    private fun visibleTabs(capabilities: Set<Capability>, providerId: String?): List<LibraryTab> {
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

    /**
     * Turns [tab]'s chip on, or every chip off with [LibraryTab.All], and loads
     * that view if it hasn't been.
     */
    fun selectTab(tab: LibraryTab) {
        val current = _uiState.value as? LibraryUiState.Content ?: return
        if (tab != LibraryTab.All && tab !in current.availableTabs) return
        val previousTab = current.selectedTab
        tabLoadJob?.cancel()
        val loadGeneration = ++tabLoadGeneration
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        fun isCurrent(): Boolean = isDataLoadCurrent(generation, profileId) &&
            loadGeneration == tabLoadGeneration
        _uiState.value = current.copy(selectedTab = tab)
        // Another view lays the list out anew anyway: albums held back join it now.
        releaseHeldAlbums()
        tabLoadJob = viewModelScope.launch {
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
                        // The albums' songs start from their first page; the
                        // list then reads on as it scrolls (loadMoreSongs). A
                        // first page that failed keeps its pager, so the chip's
                        // next tap gets past an album that fails again.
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
                            loaded.applySongsOverrides(repository.favoriteOverrides.value)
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
                val content = _uiState.value as? LibraryUiState.Content
                // All with nothing to show and no view to step back to: the
                // page's own error, with Retry.
                val nowhereBack = tab == LibraryTab.All && previousTab == LibraryTab.All
                if (content == null || nowhereBack) {
                    _uiState.value = LibraryUiState.Error(
                        e.uiTextOr(tab.loadFailure()),
                        diagnostics = e.diagnosticReport(),
                    )
                    return@launch
                }
                // One tab failing shouldn't blank the whole library: keep the
                // Content we have and explain via snackbar. The failed tab has
                // nothing to show (its payload is still null, so it would sit
                // on its loading indicator forever), so step back to the tab
                // the user came from — unless they've already moved on, or a
                // NEWER load of this same tab is in flight (a stale failure
                // must not undo its selection).
                if (content.selectedTab == tab && loadGeneration == tabLoadGeneration) {
                    _uiState.value = content.copy(selectedTab = previousTab)
                }
                _messages.tryEmit(
                    e.snackbarOr(tab.loadFailureRes(), "Failed to load ${tab.name}"),
                )
            }
        }
    }

    /**
     * All's lists side by side. Each joins All as soon as it arrives (the
     * artists the cold start read are there at once), so the slowest list
     * never holds the others back. One that fails leaves All without it (a
     * snackbar says so; its chip loads it again); only when none loads does
     * the view fail as a whole.
     */
    private suspend fun loadAll(isCurrent: () -> Boolean) {
        val holdsPlaylists = Capability.PLAYLISTS_READ in repository.currentCapabilities()
        val spotify = isSpotifyProvider()
        publishLists()
        // Spotify: the rows on hand or the synced cache as it is, never a
        // freshness-checked read, so opening Library never sets off a sync
        // (the cold start refreshed the cache when it was due). That holds for
        // stale playlists too: a playlist write marks the whole cache stale,
        // so reading them "fresh" here would sync every list. The chips then
        // reuse these rows; only the Playlists chip, after a playlist write,
        // reads its list fresh, as it always has.
        val spotifyCache = if (spotify && (cachedAlbums == null || cachedPlaylists == null)) {
            attempt { repository.getSpotifyLocalSearchSnapshot() }.getOrNull()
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
                }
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
            playlists?.exceptionOrNull()?.let { LibraryTab.Playlists to it }
        )
        if (listOfNotNull(artists, albums, playlists).none { it.isSuccess }) throw failures.first().second
        allSettled = true
        publishLists()
        failures.firstOrNull()?.let { (kind, error) ->
            _messages.tryEmit(error.snackbarOr(kind.loadFailureRes(), "Failed to load ${kind.name}"))
        }
    }

    /** One of All's lists, loading: kept and shown the moment it arrives, while the others are on their way. */
    private fun <T> CoroutineScope.allPart(
        isCurrent: () -> Boolean,
        load: suspend () -> T,
        keep: (T) -> Unit
    ): Deferred<Result<T>> = async {
        attempt(load).onSuccess { loaded ->
            if (isCurrent()) {
                keep(loaded)
                publishLists()
            }
        }
    }

    /**
     * The first batch of the library's albums ([libraryAlbumsQuery]); a full
     * batch leaves the rest to [readRemainingAlbums]. Library sorts them
     * itself ([LibrarySorter]); the order they come in only decides whether a
     * later batch may join a list on screen at once ([holdsAlbumBatches]).
     */
    private suspend fun loadLibraryAlbums(): AlbumsBatch {
        val query = libraryAlbumsQuery()
            ?: return AlbumsBatch(repository.getAlbumList("newest", size = ALBUMS_READ_WHOLE), nextOffset = null)
        val albums = repository.getAlbumList(query.type, size = query.batch, offset = 0)
        return AlbumsBatch(albums, nextOffset = albums.size.takeIf { it >= query.batch })
    }

    /**
     * How Library reads the service's whole album collection, a batch at a
     * time, and in what order the batches come:
     * - Subsonic: `getAlbumList2` newest by offset, 500 a batch (the API's
     *   ceiling for one request), newest first: Recently added's order.
     * - Apple Music: its library albums (`/v1/me/library/albums`, 100 a page
     *   with the `catalog` relationship, each dated by `dateAdded`) — the
     *   source reads them for any list type but `newest`, which is the
     *   recently-added window, not the library. Apple documents them as
     *   "in alphabetical order", but it is Apple's own: sort names that
     *   aren't the titles, and Chinese and Japanese titles in pages near the
     *   end (on the tablet, 張懸's "A City" came on page 16 of 17), where
     *   Library's collator files them by pinyin among the A's. So no Library
     *   sort is their order (null), and every page after the first waits for
     *   the read to end (owner, R1, 2026-10-11).
     * - Spotify: none. Its list is the synced mirror's newest 200, read whole
     *   (Q10).
     */
    private fun libraryAlbumsQuery(): LibraryAlbumsQuery? = when (repository.currentProviderId()) {
        MediaId.PROVIDER_SPOTIFY -> null
        MediaId.PROVIDER_APPLE_MUSIC -> LibraryAlbumsQuery(APPLE_LIBRARY_ALBUMS, APPLE_ALBUMS_BATCH, arrivesIn = null)
        else -> LibraryAlbumsQuery("newest", SUBSONIC_ALBUMS_BATCH, arrivesIn = LibrarySort.RecentlyAdded)
    }

    /** [batch] becomes Library's albums; a full one goes on to read the rest. */
    private fun keepAlbums(batch: AlbumsBatch) {
        cachedAlbums = batch.albums
        albumsNextOffset = batch.nextOffset
        publishLists()
        readRemainingAlbums()
    }

    /**
     * The albums behind the first batch, one batch after another in the
     * background. Each joins the list as it lands where it falls in past the
     * albums already listed; where it would land among them, on screen, it
     * waits ([holdsAlbumBatches]) and the waiting batches join together when
     * the read ends. All and Albums take them on their item springs, and the sort
     * and the scroller's sections follow. One read at a time; a refresh or
     * another profile cancels it ([cancelDataLoads]). A batch that fails
     * stops it where it is, and Library's next look reads on from there
     * ([ensureSelectedTabLoaded]).
     */
    private fun readRemainingAlbums() {
        if (albumsReadJob?.isActive == true) return
        val from = albumsNextOffset ?: return
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        albumsReadJob = viewModelScope.launch {
            readAlbumBatches(from) { isDataLoadCurrent(generation, profileId) }
            // The read ended, at the collection's end or on a failed batch: what it held joins now.
            if (isDataLoadCurrent(generation, profileId)) releaseHeldAlbums()
        }
    }

    /**
     * Library's albums read again from the first batch, the list on screen
     * kept meanwhile: each batch's new albums join it as [readRemainingAlbums]'
     * do (at once, or held to the end), and nothing leaves until the whole
     * collection is in and replaces it (an album gone from the library leaves
     * then). A batch that fails leaves the list as it is, the held albums in,
     * and [onFailure] hears why. The job ends when the read does.
     */
    private fun rereadAlbums(onFailure: (Throwable) -> Unit = {}): Job {
        albumsReadJob?.cancel()
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        fun isCurrent(): Boolean = isDataLoadCurrent(generation, profileId)
        val job = viewModelScope.launch {
            val first = attempt { loadLibraryAlbums() }.getOrElse { error ->
                Log.w(TAG, "Library albums couldn't be read again; the list stays", error)
                if (isCurrent()) {
                    releaseHeldAlbums()
                    onFailure(error)
                }
                return@launch
            }
            if (!isCurrent()) return@launch
            val fresh = first.albums.toMutableList()
            // With no albums listed yet (a pull after their first read failed), the first batch shows at once.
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
     * Batches from [from] to the end of the collection, each merged into the
     * list as it lands (and added to [fresh], when given). False when a batch
     * failed ([onFailure] hears why), or the data moved on, and the read
     * stopped there.
     *
     * The end is a batch short of full. Two guards stand in for a server that
     * never sends one: a full batch with no album this read hadn't seen yet
     * (a server that ignores `offset` and answers every request with the
     * same albums) ends the read too, and so does [albumsReadCeiling].
     */
    private suspend fun readAlbumBatches(
        from: Int,
        fresh: MutableList<Album>? = null,
        onFailure: (Throwable) -> Unit = {},
        isCurrent: () -> Boolean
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
            val batch = attempt {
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

    /**
     * [batch] joins Library's albums (nothing shown leaves), its new ones
     * held back from the lists when [hold]; [nextOffset] is where reading
     * goes on.
     */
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

    /**
     * Whether a background batch waits instead of joining the list at once:
     * while the view shown lists albums (All, Albums) in another order than
     * the batches come in ([LibraryAlbumsQuery.arrivesIn]), or the batches
     * come in no Library order at all (Apple Music). Joining would land its
     * albums among the ones on screen — under Recents or Recently added each
     * Apple page's newest albums would go to the top, and under Alphabetical
     * a late page's "A City" went into the first row — and shift the grid
     * under the user batch after batch. In the batches' own order a batch
     * falls in past every album already listed, so what is above it holds still.
     * Held albums join together ([releaseHeldAlbums]) when the read ends,
     * Library comes into view, or the view or its sort changes.
     */
    private fun holdsAlbumBatches(query: LibraryAlbumsQuery): Boolean {
        val current = _uiState.value as? LibraryUiState.Content ?: return false
        val view = current.selectedTab
        if (view != LibraryTab.All && view != LibraryTab.Albums) return false
        val arrivesIn = query.arrivesIn ?: return true
        return (current.sorts[view] ?: LibrarySort.Recents) != arrivesIn
    }

    /** [albumsHeldBack] joins All and Albums, in one re-sort. */
    private fun releaseHeldAlbums() {
        if (albumsHeldBack.isEmpty()) return
        albumsHeldBack = emptySet()
        publishLists()
    }

    private suspend fun loadPlaylists(): List<Playlist> = repository.getPlaylists().also { playlistsStale = false }

    /** The cached playlists, unless a change elsewhere made them stale. */
    private fun currentPlaylists(): List<Playlist>? = cachedPlaylists?.takeUnless { playlistsStale }

    /**
     * Library came on screen: loads the view it shows if it hasn't loaded yet.
     * All's albums and playlists wait for this rather than the cold start.
     * Albums whose reading stopped on a failed batch read on from there.
     */
    fun ensureSelectedTabLoaded() {
        val current = _uiState.value as? LibraryUiState.Content ?: return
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
     * A pull on the view shown (iOS's `.refreshable`): what it lists is read
     * again from the service and replaces the rows in place as it arrives. No
     * view goes back to its loading indicator, none loses its place, and the
     * views not shown keep what they hold. All reads its artists, albums and
     * playlists; a chip's view reads its own list. A list that can't be read
     * keeps its rows, and a snackbar says which.
     *
     * Spotify's lists are its synced mirror, so there the pull is the one
     * sync that is waited for ([YoinRepository.refreshSpotifyLibrary],
     * forced), and [observeSpotifyLibrarySynced] takes the fresh mirror in.
     *
     * One pull at a time ([LibraryUiState.Content.isRefreshing] while it
     * runs). A reload, another profile, or a library change that reads the
     * lists itself ends it ([cancelDataLoads]).
     */
    fun pullRefresh() {
        val current = _uiState.value as? LibraryUiState.Content ?: return
        if (pullRefreshJob?.isActive == true) return
        val view = current.selectedTab
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        fun isCurrent(): Boolean = isDataLoadCurrent(generation, profileId)
        _uiState.value = current.copy(isRefreshing = true)
        pullRefreshJob = viewModelScope.launch {
            try {
                val failure = if (isSpotifyProvider()) {
                    attempt { repository.refreshSpotifyLibrary(force = true).getOrThrow() }
                        .exceptionOrNull()
                        ?.let { LibraryTab.All to it }
                } else {
                    // A pull asks the server: not the coalesced reads of the last 20 s (SubsonicReadCache).
                    repository.invalidateReadCache()
                    rereadView(view, ::isCurrent)
                }
                if (failure != null && isCurrent()) {
                    val (kind, error) = failure
                    _messages.tryEmit(error.snackbarOr(kind.loadFailureRes(), "Failed to load ${kind.name}"))
                }
            } finally {
                updateContent { copy(isRefreshing = false) }
            }
        }
    }

    /** [view]'s lists read again for [pullRefresh]; the first that couldn't be, and why. */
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
                    playlists?.let { LibraryTab.Playlists to it.await() }
                )
                // Each of All's lists has answered again: one never read that still fails is left out.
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
        attempt { loadArtistsFlat() }
            .onSuccess { artists ->
                if (isCurrent()) {
                    cachedArtists = artists
                    publishLists()
                }
            }
            .exceptionOrNull()

    /** [rereadAlbums], waited for to the collection's end: what stopped it short, if anything did. */
    private suspend fun rereadAlbumsWhole(): Throwable? {
        var failure: Throwable? = null
        rereadAlbums(onFailure = { failure = it }).join()
        return failure
    }

    private suspend fun rereadPlaylists(isCurrent: () -> Boolean): Throwable? =
        attempt { loadPlaylists() }
            .onSuccess { playlists ->
                if (isCurrent()) {
                    cachedPlaylists = playlists
                    publishLists()
                }
            }
            .exceptionOrNull()

    private suspend fun rereadFavorites(isCurrent: () -> Boolean): Throwable? =
        attempt { repository.getStarred().applyFavoriteOverrides(repository.favoriteOverrides.value) }
            .onSuccess { favorites ->
                if (isCurrent()) {
                    cachedFavorites = favorites
                    updateContent { copy(favorites = favorites) }
                }
            }
            .exceptionOrNull()

    /**
     * Songs read again for [pullRefresh], the rows on screen kept until the
     * new ones arrive. The albums' songs ([songsFromNewestAlbums]) start over
     * from the newest album, so albums added since come first, and read on
     * from there as the list scrolls; a library's own songs are read whole;
     * a random sample is drawn anew.
     */
    private suspend fun rereadSongs(isCurrent: () -> Boolean): Throwable? {
        if (songsFromNewestAlbums()) {
            val pager = songsRefreshPager ?: newestAlbumSongsPager().also { songsRefreshPager = it }
            return attempt { pager.next() }
                .onSuccess { firstPage ->
                    if (songsRefreshPager === pager) songsRefreshPager = null
                    if (!isCurrent()) return@onSuccess
                    // A page the old pager is reading belongs to the list this one replaces.
                    songsMoreJob?.cancel()
                    songsPager = pager
                    cachedSongs = firstPage.applySongsOverrides(repository.favoriteOverrides.value)
                    songsMoreState = pager.moreState()
                    updateContent { copy(songs = cachedSongs, songsMore = songsMoreState) }
                }
                .exceptionOrNull()
        }
        return attempt {
            val songs = if (Capability.LIBRARY_SONGS in repository.currentCapabilities()) {
                readLibrarySongs()
            } else {
                repository.getRandomSongs(size = 50)
            }
            songs.applySongsOverrides(repository.favoriteOverrides.value)
        }
            .onSuccess { songs ->
                if (isCurrent()) {
                    cachedSongs = songs
                    updateContent { copy(songs = songs) }
                }
            }
            .exceptionOrNull()
    }

    /**
     * Reads Songs' next page where Songs comes a page at a time
     * ([songsFromNewestAlbums]): as the list nears its end, or from the retry
     * button at its foot after a read failed. One read at a time and none past
     * the end; a refresh or another profile cancels it ([cancelDataLoads]).
     */
    fun loadMoreSongs() {
        val pager = songsPager ?: return
        if (songsMoreState != LibrarySongsMore.Available && songsMoreState != LibrarySongsMore.Failed) return
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        fun isCurrent(): Boolean = isDataLoadCurrent(generation, profileId) && songsPager === pager
        publishSongsMore(LibrarySongsMore.Loading)
        songsMoreJob = viewModelScope.launch {
            try {
                val more = pager.next().applySongsOverrides(repository.favoriteOverrides.value)
                if (!isCurrent()) return@launch
                cachedSongs = cachedSongs.orEmpty() + more
                songsMoreState = pager.moreState()
                updateContent { copy(songs = cachedSongs, songsMore = songsMoreState) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (!isCurrent()) return@launch
                // The rows stay; the foot's retry reads the same page again.
                publishSongsMore(LibrarySongsMore.Failed)
            }
        }
    }

    private fun publishSongsMore(more: LibrarySongsMore) {
        songsMoreState = more
        updateContent { copy(songsMore = more) }
    }

    /**
     * The service's own library songs, its first [LIBRARY_SONGS_SIZE]. Where
     * Songs lists them by title ([com.gpo.yoin.data.source.ServiceFeatures.songsByTitle],
     * Apple Music) they are sorted here, off the main thread, with the
     * collator Alphabetical uses; the rows a tap plays from are these, so the
     * queue follows the same order.
     */
    private suspend fun readLibrarySongs(): List<Track> {
        val songs = repository.getLibrarySongs(size = LIBRARY_SONGS_SIZE)
        val features = ServiceFeatureCatalog.forProvider(repository.currentProviderId())
        if (!features.songsByTitle) return songs
        val articles = if (features.sortIgnoresArticles) LibraryIgnoredArticles else emptyList()
        return withContext(sortDispatcher) { librarySongsByTitle(songs, nameOrder(), articles) }
    }

    /** Songs as if never read: the next visit starts again from the top. */
    private fun forgetSongs() {
        cachedSongs = null
        songsPager = null
        songsRefreshPager = null
        songsMoreState = LibrarySongsMore.None
    }

    private fun NewestAlbumSongsPager.moreState(): LibrarySongsMore =
        if (reachedEnd) LibrarySongsMore.None else LibrarySongsMore.Available

    /**
     * The service lists no songs of its own: Songs is its albums' songs, newest
     * album first ([com.gpo.yoin.data.source.ServiceFeatures.songsFromNewestAlbums], Subsonic).
     */
    private fun songsFromNewestAlbums(): Boolean =
        ServiceFeatureCatalog.forProvider(repository.currentProviderId()).songsFromNewestAlbums

    /** Albums by when they joined the library, opened through the album page's cache. */
    private fun newestAlbumSongsPager(): NewestAlbumSongsPager = NewestAlbumSongsPager(
        loadAlbums = { offset, size -> repository.getAlbumList("newest", size = size, offset = offset) },
        loadAlbum = { id -> repository.getAlbum(id) }
    )

    /**
     * [id] was opened from Library: Recents moves it up by the id Library
     * lists it under, whatever the page it opens resolves it to (an Apple
     * Music library album opens as its catalog album, and records its visit
     * by that id), and for playlists, whose pages record no visit. A search
     * result counts only from the library's own scope ([fromSearch]): a
     * catalog result isn't in the library, and would only crowd out the
     * records that are.
     */
    fun recordOpened(kind: LibraryOpenKind, id: String, fromSearch: Boolean = false) {
        val searchScope = (_uiState.value as? LibraryUiState.Content)?.searchScope
        if (fromSearch && searchScope != LibrarySearchScope.CurrentLibrary) return
        val mediaId = MediaId.parseOrNull(id) ?: return
        val profileId = repository.currentProfileId() ?: return
        val at = clock()
        viewModelScope.launch {
            try {
                openStore.recordOpened(profileId, mediaId.provider, kind, mediaId.rawId, at)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // Only an order hint: the page opens regardless.
            }
        }
    }

    /** Orders [view] by [sort] and remembers it for this profile. */
    fun selectSort(view: LibraryTab, sort: LibrarySort) {
        val current = _uiState.value as? LibraryUiState.Content ?: return
        if (sort !in current.sortOptions[view].orEmpty() || current.sorts[view] == sort) return
        repository.currentProfileId()?.let { profileId -> sortStore.setSort(profileId, view, sort) }
        val sorts = current.sorts + (view to sort)
        _uiState.value = current.copy(sorts = sorts)
        // Every item moves to its new place anyway: albums held back join in the same move.
        releaseHeldAlbums()
        listInputs.update { it.copy(sorts = sorts) }
    }

    /**
     * Turns Playlists' By You sub-chip on or off. It only turns on while it
     * shows ([PlaylistsByYou.available]); off is always allowed.
     */
    fun selectPlaylistsByYou(selected: Boolean) {
        val current = _uiState.value as? LibraryUiState.Content ?: return
        if (selected && !current.playlistsByYou.available) return
        playlistsByYouSelected = selected
        _uiState.value = current.copy(playlistsByYou = current.playlistsByYou.copy(selected = selected))
    }

    /**
     * Discards the current random sample and draws a fresh one. The Songs tab
     * is a 50-song random mix ([selectTab] only loads when `cachedSongs` is
     * null), so this is the only way to reshuffle — favorite toggles
     * deliberately never re-read it (see [observeFavoriteOverrides]).
     */
    fun reshuffleSongs() {
        val current = _uiState.value as? LibraryUiState.Content ?: return
        if (current.selectedTab != LibraryTab.Songs || !current.canReshuffleSongs) return
        val previousSongs = cachedSongs
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        reshuffleJob?.cancel()
        cachedSongs = null
        updateContent { copy(songs = null) }
        reshuffleJob = viewModelScope.launch {
            try {
                val songs = repository.getRandomSongs(size = 50)
                    .applyFavoriteOverrides(repository.favoriteOverrides.value)
                if (!isDataLoadCurrent(generation, profileId)) return@launch
                cachedSongs = songs
                updateContent { copy(songs = cachedSongs.orEmpty()) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (!isDataLoadCurrent(generation, profileId)) return@launch
                // Keep the sample the user already had rather than stranding
                // the tab on its loading indicator.
                cachedSongs = previousSongs
                updateContent { copy(songs = previousSongs) }
                _messages.tryEmit(
                    e.snackbarOr(R.string.library_error_reshuffle, "Couldn't reshuffle songs"),
                )
            }
        }
    }

    fun showLibraryHome() {
        pendingSearchShortcut = null
        activeSearchMatchHint = null
        searchRequestFlow.value = LibrarySearchRequest("", LibrarySearchScope.CurrentLibrary)
        updateContent {
            copy(
                searchScope = LibrarySearchScope.CurrentLibrary,
                searchQuery = "",
                searchResults = null,
                isSearching = false,
                searchError = null,
                searchFilter = LibrarySearchFilter.All,
                // The shortcut id is a one-shot UI trigger. Leaving it set
                // would reopen Search when Library remounts after Home.
                searchFocusRequestId = 0L,
                searchHideKeyboardRequestId = 0L,
                searchPinnedBest = null,
                searchPinnedRelevantKeys = emptySet(),
                searchUnresolvedUrl = null,
            ).withSearchFilters(repository.currentCapabilities())
        }
    }

    /**
     * Opens Search in [scope], empty or already searching [query] (text shared to "Open in Yoin",
     * docs/open-in-yoin.md). When [targetProfileId] is set and Library hasn't finished switching to that
     * profile yet, queues the shortcut until the post-switch reload lands on [targetProfileId].
     */
    fun openSearchShortcut(
        scope: LibrarySearchScope,
        query: String = "",
        targetProfileId: String? = null,
        matchMetadata: MusicLinkMetadata? = null,
        unresolvedUrl: String? = null,
    ) {
        val safeUnresolvedUrl = unresolvedUrl?.takeIf { query.isBlank() }
        val current = _uiState.value as? LibraryUiState.Content
        val waitingForTargetProfile = targetProfileId != null &&
            (loadedProfileId != targetProfileId || repository.currentProfileId() != targetProfileId)
        if (current == null || waitingForTargetProfile) {
            // Keep the requested scope while the active source resolves or finishes switching;
            // loadInitialData consumes it once the target profile is active.
            pendingSearchShortcut = PendingSearchShortcut(
                targetProfileId,
                scope,
                query,
                matchMetadata,
                safeUnresolvedUrl,
            )
            return
        }
        pendingSearchShortcut = null
        val effectiveScope = normaliseSearchScope(scope)
        activeSearchMatchHint = matchMetadata?.takeIf { query.isNotBlank() }?.let {
            OpenInSearchHint(query, it)
        }
        searchAttemptCounter += 1
        searchRequestFlow.value = LibrarySearchRequest(
            query = query,
            scope = effectiveScope,
            attempt = searchAttemptCounter,
            immediate = query.isNotBlank(),
        )
        _uiState.value = current.copy(
            searchScope = effectiveScope,
            searchQuery = query,
            searchResults = null,
            isSearching = query.isNotBlank(),
            searchError = null,
            searchFilter = LibrarySearchFilter.All,
            searchFocusRequestId = nextSearchFocusRequestId(),
            searchHideKeyboardRequestId = if (query.isNotBlank()) {
                nextSearchHideKeyboardRequestId()
            } else {
                0L
            },
            searchPinnedBest = null,
            searchPinnedRelevantKeys = emptySet(),
            searchUnresolvedUrl = safeUnresolvedUrl,
        ).withSearchFilters(repository.currentCapabilities())
    }

    fun selectSearchScope(scope: LibrarySearchScope) {
        val current = _uiState.value as? LibraryUiState.Content ?: return
        val effectiveScope = normaliseSearchScope(scope)
        if (current.searchScope == effectiveScope) return

        _uiState.value = current.copy(
            searchScope = effectiveScope,
            searchResults = null,
            isSearching = current.searchQuery.isNotBlank(),
            searchError = null,
            searchUnresolvedUrl = null,
        ).withSearchFilters(repository.currentCapabilities())
        searchRequestFlow.value = LibrarySearchRequest(current.searchQuery, effectiveScope)
    }

    /**
     * Lists one result type (or All again). What the search already
     * returned is shown, so nothing is fetched here: a type's list reads more
     * itself as it nears its end ([loadMoreSearchResults]). A type the
     * provider can't search in this scope is ignored.
     */
    fun selectSearchFilter(filter: LibrarySearchFilter) {
        updateContent {
            if (filter == searchFilter || filter !in availableSearchFilters) this else copy(searchFilter = filter)
        }
    }

    fun search(query: String) {
        val scope = (_uiState.value as? LibraryUiState.Content)
            ?.searchScope
            ?.let(::normaliseSearchScope)
            ?: LibrarySearchScope.CurrentLibrary
        if (activeSearchMatchHint?.query != query) activeSearchMatchHint = null
        updateContent {
            if (searchQuery == query) {
                this
            } else {
                copy(
                    searchQuery = query,
                    searchResults = searchResults.takeIf { query.isNotBlank() },
                    isSearching = if (query.isBlank()) false else isSearching,
                    searchError = null,
                    searchLinkRewrite = null,
                    searchPinnedBest = null,
                    searchPinnedRelevantKeys = emptySet(),
                    searchUnresolvedUrl = if (query.isNotBlank()) null else searchUnresolvedUrl,
                )
            }
        }
        val currentRequest = searchRequestFlow.value
        if (currentRequest.query == query && currentRequest.scope == scope) return
        searchRequestFlow.value = LibrarySearchRequest(query, scope)
    }

    /**
     * Runs [query] immediately when the user presses Enter / IME Search, bypassing typing debounce so
     * pasted music links (or text containing a music link) are recognized right away.
     */
    fun submitSearch(query: String) {
        val scope = (_uiState.value as? LibraryUiState.Content)
            ?.searchScope
            ?.let(::normaliseSearchScope)
            ?: LibrarySearchScope.CurrentLibrary
        updateContent {
            if (searchQuery == query && (query.isBlank() || isSearching)) {
                this
            } else {
                copy(
                    searchQuery = query,
                    searchResults = searchResults.takeIf { query.isNotBlank() },
                    isSearching = query.isNotBlank(),
                    searchError = null,
                    searchLinkRewrite = if (searchQuery == query) searchLinkRewrite else null,
                    searchUnresolvedUrl = if (query.isNotBlank()) null else searchUnresolvedUrl,
                )
            }
        }
        searchAttemptCounter += 1
        searchRequestFlow.value = LibrarySearchRequest(
            query = query,
            scope = scope,
            attempt = searchAttemptCounter,
            immediate = true,
        )
    }

    fun clearSearch() {
        val scope = (_uiState.value as? LibraryUiState.Content)
            ?.searchScope
            ?.let(::normaliseSearchScope)
            ?: LibrarySearchScope.CurrentLibrary
        pendingSearchShortcut = null
        activeSearchMatchHint = null
        searchRequestFlow.value = LibrarySearchRequest("", scope)
        searchMoreJob?.cancel()
        updateContent {
            copy(
                searchQuery = "",
                searchResults = null,
                isSearching = false,
                searchError = null,
                searchLinkRewrite = null,
                searchFilter = LibrarySearchFilter.All,
                searchPaging = emptyMap(),
                searchFocusRequestId = 0L,
                searchHideKeyboardRequestId = 0L,
                searchPinnedBest = null,
                searchPinnedRelevantKeys = emptySet(),
                searchUnresolvedUrl = null,
            )
        }
    }

    /**
     * The shown type's next page of results, where the service has more
     * ([SearchResults.more], Spotify's 10 a type): as its list nears the end,
     * or from the retry at its foot after a read failed. One read at a time;
     * a new search drops it.
     */
    fun loadMoreSearchResults() {
        val current = _uiState.value as? LibraryUiState.Content ?: return
        val filter = current.searchFilter
        val type = filter.resultType ?: return
        val results = current.searchResults ?: return
        val more = searchMoreFor(results, filter, current.searchPaging)
        if (more != LibrarySongsMore.Available && more != LibrarySongsMore.Failed) return
        val query = current.searchQuery
        val scope = current.searchScope
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        fun LibraryUiState.Content.answers(): Boolean = searchQuery == query && searchScope == scope
        updateContent { copy(searchPaging = searchPaging + (type to LibrarySongsMore.Loading)) }
        searchMoreJob = viewModelScope.launch {
            try {
                val page = repository.searchMore(query, type, offset = results.countOf(type))
                    .applyFavoriteOverrides(repository.favoriteOverrides.value)
                if (!isDataLoadCurrent(generation, profileId)) return@launch
                updateContent {
                    val shown = searchResults
                    if (!answers() || shown == null) {
                        this
                    } else {
                        copy(searchResults = shown.appending(type, page), searchPaging = searchPaging - type)
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) {
                    // Cancelled by a refresh: the list asks again as it nears its end.
                    updateContent {
                        val stillLoading = searchPaging[type] == LibrarySongsMore.Loading
                        if (stillLoading) copy(searchPaging = searchPaging - type) else this
                    }
                    throw e
                }
                if (!isDataLoadCurrent(generation, profileId)) return@launch
                // The rows stay; the foot's retry reads the same page again.
                updateContent {
                    if (answers()) copy(searchPaging = searchPaging + (type to LibrarySongsMore.Failed)) else this
                }
            }
        }
    }

    /**
     * Re-runs the current query after a failed search. The request pipeline
     * is a [MutableStateFlow], which drops value-equal writes — the bumped
     * `attempt` makes the retried request distinct so it actually re-fires.
     */
    fun retrySearch() {
        val current = _uiState.value as? LibraryUiState.Content ?: return
        if (current.searchQuery.isBlank()) return
        updateContent { copy(isSearching = true, searchError = null) }
        searchAttemptCounter += 1
        searchRequestFlow.value = LibrarySearchRequest(
            query = current.searchQuery,
            scope = normaliseSearchScope(current.searchScope),
            attempt = searchAttemptCounter,
        )
    }

    private fun observeSearch() {
        viewModelScope.launch {
            searchRequestFlow
                .debounce { request -> if (request.immediate) 0L else SEARCH_DEBOUNCE_MS }
                .distinctUntilChanged()
                .collectLatest { request ->
                    val query = request.query
                    if (query.isBlank()) {
                        updateContent {
                            copy(
                                searchResults = null,
                                isSearching = false,
                                searchError = null,
                                searchMemories = MemorySearchMatches.Empty,
                                searchMemoryAttachments = emptyMap(),
                            )
                        }
                        return@collectLatest
                    }

                    val generation = libraryDataGeneration
                    val profileId = repository.currentProfileId()
                    searchMoreJob?.cancel()
                    updateContent {
                        copy(
                            isSearching = true,
                            searchError = null,
                            searchPaging = emptyMap(),
                            searchProfileId = profileId,
                            searchProviderName = when (repository.currentProviderId()) {
                                MediaId.PROVIDER_SPOTIFY -> "Spotify"
                                MediaId.PROVIDER_APPLE_MUSIC -> "Apple Music"
                                else -> null
                            },
                        )
                    }
                    if (handleMusicLinkSearch(query, request, generation, profileId)) {
                        return@collectLatest
                    }
                    // The ledger is local: its hits land before the service answers.
                    val memories = searchMemories(query, profileId)
                    updateContent {
                        copy(
                            searchMemories = if (searchQuery == query) memories else searchMemories,
                        )
                    }
                    try {
                        val rawResults = searchWithScope(query, request.scope)
                            .applyFavoriteOverrides(repository.favoriteOverrides.value)
                        if (!isDataLoadCurrent(generation, profileId)) return@collectLatest
                        val hint = activeSearchMatchHint?.takeIf { it.query == query }
                        var ranking = OpenInMatcher.rankResults(hint?.metadata, rawResults)
                        if (
                            hint != null &&
                            ranking.pinnedBest == null &&
                            (request.scope == LibrarySearchScope.AppleMusicGlobal ||
                                request.scope == LibrarySearchScope.SpotifyGlobal)
                        ) {
                            val titleFallback = OpenInMatcher.titleKeyword(hint.metadata)
                                ?.takeIf { !it.equals(query, ignoreCase = true) }
                            if (titleFallback != null) {
                                val extraTracks = runCatching {
                                    searchWithScope(titleFallback, request.scope)
                                        .applyFavoriteOverrides(repository.favoriteOverrides.value)
                                        .tracks
                                }.getOrElse { e ->
                                    if (e is CancellationException) throw e
                                    emptyList()
                                }
                                if (!isDataLoadCurrent(generation, profileId)) return@collectLatest
                                if (extraTracks.isNotEmpty()) {
                                    val seen = rawResults.tracks.mapTo(HashSet()) { it.id }
                                    val merged = rawResults.copy(
                                        tracks = rawResults.tracks + extraTracks.filter { it.id !in seen },
                                    )
                                    ranking = OpenInMatcher.rankResults(hint.metadata, merged)
                                }
                            }
                        }
                        val results = ranking.results
                        val attachments = memoryAttachments(results.albums, profileId)
                        updateContent {
                            if (
                                searchQuery != query ||
                                searchScope != normaliseSearchScope(request.scope)
                            ) {
                                this
                            } else {
                                copy(
                                    searchResults = results,
                                    isSearching = false,
                                    searchError = null,
                                    searchMemoryAttachments = attachments,
                                    searchPinnedBest = ranking.pinnedBest,
                                    searchPinnedRelevantKeys = ranking.relevantKeys,
                                )
                            }
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        if (!isDataLoadCurrent(generation, profileId)) return@collectLatest
                        _messages.tryEmit(
                            e.snackbarOr(R.string.library_error_search_snackbar, "Search failed"),
                        )
                        // A failure is not "no results": null results plus a
                        // populated searchError drive the retryable error
                        // surface instead of a false "No results found".
                        updateContent {
                            if (
                                searchQuery != query ||
                                searchScope != normaliseSearchScope(request.scope)
                            ) {
                                this
                            } else {
                                copy(
                                    searchResults = null,
                                    isSearching = false,
                                    searchError = e.searchFailure(),
                                )
                            }
                        }
                    }
                }
        }
    }

    /**
     * Recognizes a Spotify or Apple Music URL pasted into Library Search:
     * - URL on the active search service (Spotify in Spotify Search, Apple Music in Apple Music Search):
     *   jumps directly to the album, artist, playlist, or track's album.
     * - Cross-service URL or fallback: extracts readable metadata keywords (or Apple Music URL slug offline)
     *   and re-searches via CAS-guarded query replacement so concurrent typing or clearing is never overwritten.
     */
    private suspend fun handleMusicLinkSearch(
        query: String,
        request: LibrarySearchRequest,
        generation: Long,
        profileId: String?,
    ): Boolean {
        val parsed = YoinMusicLinkParser.parse(query.trim())
            ?: (if (request.immediate) YoinMusicLinkParser.findFirst(query) else null)
            ?: return false
        val resolved = try {
            musicLinkLookup?.resolve(parsed)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: parsed.takeUnless { it.needsRedirectResolution } ?: return false
        if (!isDataLoadCurrent(generation, profileId)) return true

        val effectiveScope = normaliseSearchScope(request.scope)
        val searchProvider = when (effectiveScope) {
            LibrarySearchScope.SpotifyGlobal -> MediaId.PROVIDER_SPOTIFY
            LibrarySearchScope.AppleMusicGlobal -> MediaId.PROVIDER_APPLE_MUSIC
            LibrarySearchScope.CurrentLibrary -> repository.currentProviderId()
        }
        val linkProvider = OpenInRouting.providerOf(resolved.service)

        if (linkProvider != null && searchProvider == linkProvider) {
            val navigation = resolveDirectSearchNavigation(linkProvider, resolved)
            if (!isDataLoadCurrent(generation, profileId)) return true
            if (navigation != null) {
                if (clearSearchIfCurrent(query, effectiveScope)) {
                    _searchNavigations.trySend(navigation)
                }
                return true
            }
        }

        val metadata = try {
            musicLinkLookup?.metadata(resolved)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (!isDataLoadCurrent(generation, profileId)) return true
        val keyword = OpenInMatcher.searchKeyword(metadata) ?: OpenInMatcher.offlineKeywordFromLink(resolved)
        if (keyword == null) {
            return !isSearchQueryCurrent(query, effectiveScope)
        }
        val targetScope = if (effectiveScope == LibrarySearchScope.CurrentLibrary) {
            preferredCatalogScope() ?: effectiveScope
        } else {
            effectiveScope
        }
        activeSearchMatchHint = metadata?.let { OpenInSearchHint(keyword, it) }
        if (!replaceSearchQueryIfCurrent(query, effectiveScope, keyword, targetScope)) return true
        searchRequestFlow.value = LibrarySearchRequest(
            query = keyword,
            scope = targetScope,
            attempt = request.attempt,
            immediate = true,
        )
        return true
    }

    private fun preferredCatalogScope(): LibrarySearchScope? = when {
        canSearchCatalog(MediaId.PROVIDER_SPOTIFY) -> LibrarySearchScope.SpotifyGlobal
        canSearchCatalog(MediaId.PROVIDER_APPLE_MUSIC) -> LibrarySearchScope.AppleMusicGlobal
        else -> null
    }

    private suspend fun resolveDirectSearchNavigation(
        provider: String,
        link: YoinMusicLink,
    ): LibrarySearchNavigation? = when (link.kind) {
        YoinMusicLinkKind.Album -> LibrarySearchNavigation.OpenAlbum(MediaId(provider, link.id))
        YoinMusicLinkKind.Artist -> LibrarySearchNavigation.OpenArtist(MediaId(provider, link.id))
        YoinMusicLinkKind.Playlist -> LibrarySearchNavigation.OpenPlaylist(MediaId(provider, link.id))
        YoinMusicLinkKind.Track -> {
            val track = try {
                repository.getTrack(MediaId(provider, link.id))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            track?.albumId?.let(LibrarySearchNavigation::OpenAlbum)
        }
        YoinMusicLinkKind.ShortLink -> null
    }

    private fun isSearchQueryCurrent(expectedQuery: String, expectedScope: LibrarySearchScope): Boolean {
        val current = _uiState.value as? LibraryUiState.Content ?: return false
        return current.searchQuery == expectedQuery && normaliseSearchScope(current.searchScope) == expectedScope
    }

    private fun replaceSearchQueryIfCurrent(
        expectedQuery: String,
        expectedScope: LibrarySearchScope,
        replacement: String,
        targetScope: LibrarySearchScope = expectedScope,
    ): Boolean {
        while (true) {
            val current = _uiState.value as? LibraryUiState.Content ?: return false
            if (current.searchQuery != expectedQuery || normaliseSearchScope(current.searchScope) != expectedScope) {
                return false
            }
            val rewriteId = searchLinkRewriteCounter + 1L
            val effectiveTargetScope = normaliseSearchScope(targetScope)
            val next = current.copy(
                searchQuery = replacement,
                searchScope = effectiveTargetScope,
                searchError = null,
                searchLinkRewrite = if (expectedQuery == replacement) null else SearchLinkRewrite(rewriteId, expectedQuery, replacement),
                searchHideKeyboardRequestId = nextSearchHideKeyboardRequestId(),
                searchPinnedBest = null,
                searchPinnedRelevantKeys = emptySet(),
            ).withSearchFilters(repository.currentCapabilities())
            if (_uiState.compareAndSet(current, next)) {
                if (expectedQuery != replacement) searchLinkRewriteCounter = rewriteId
                return true
            }
        }
    }

    private fun clearSearchIfCurrent(
        expectedQuery: String,
        expectedScope: LibrarySearchScope,
    ): Boolean {
        while (true) {
            val current = _uiState.value as? LibraryUiState.Content ?: return false
            if (current.searchQuery != expectedQuery || normaliseSearchScope(current.searchScope) != expectedScope) {
                return false
            }
            val next = current.copy(
                searchQuery = "",
                searchResults = null,
                isSearching = false,
                searchError = null,
                searchLinkRewrite = null,
                searchFilter = LibrarySearchFilter.All,
                searchPaging = emptyMap(),
            )
            if (_uiState.compareAndSet(current, next)) {
                searchRequestFlow.value = LibrarySearchRequest("", expectedScope)
                searchMoreJob?.cancel()
                return true
            }
        }
    }

    /** The ledger's hits for [query]; nothing when it can't be read (search goes on without them). */
    private suspend fun searchMemories(query: String, profileId: String?): MemorySearchMatches {
        val source = memorySearch ?: return MemorySearchMatches.Empty
        return try {
            source.search(query, profileId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Memory search failed", e)
            MemorySearchMatches.Empty
        }
    }

    private suspend fun memoryAttachments(albums: List<Album>, profileId: String?): Map<MediaId, MemoryAttachment> {
        val source = memorySearch ?: return emptyMap()
        return try {
            source.attachments(albums, profileId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Memory attachments failed", e)
            emptyMap()
        }
    }

    private suspend fun loadArtistsFlat(): List<Artist> {
        val indices: List<ArtistIndex> = repository.getArtists()
        return indices.flatMap { it.artists }
    }

    /** Hands the cached lists to [observeSortedLists]. */
    private fun publishLists() {
        listInputs.update {
            it.copy(
                generation = libraryDataGeneration,
                artists = cachedArtists,
                albums = cachedAlbums?.let { albums ->
                    if (albumsHeldBack.isEmpty()) albums else albums.filterNot { it.id in albumsHeldBack }
                },
                playlists = cachedPlaylists?.let(::visiblePlaylists),
                allSettled = allSettled
            )
        }
    }

    /**
     * The one writer of the sorted Artists, Albums, Playlists and All. Sorting
     * runs off the main thread; a newer input cancels an older pass. A view
     * whose own inputs didn't change keeps its last result ([sortLists]).
     */
    private fun observeSortedLists() {
        viewModelScope.launch {
            var previous: LibrarySortPass? = null
            listInputs.collectLatest { inputs ->
                val last = previous
                val pass = withContext(sortDispatcher) { sortLists(inputs, last) }
                previous = pass
                if (inputs.generation != libraryDataGeneration) return@collectLatest
                lastSorted = pass.lists
                updateContent { withSorted(pass.lists) }
            }
        }
    }

    /**
     * Sorts and indexes each view anew only when what it is made of changed:
     * its list, its sort, the ignored articles, and — for a view sorted by
     * Recents only — the recents and the day its sections are cut on. So new
     * recents re-sort just the Recents views, and a view in another order is
     * left as it was ([previous]).
     */
    private fun sortLists(inputs: LibraryListInputs, previous: LibrarySortPass?): LibrarySortPass {
        val sorter by lazy { LibrarySorter(nameOrder(), inputs.recents, inputs.ignoredArticles) }
        // Recents' sections are cut at today, this week and this month.
        val indexer by lazy { LibraryScrollIndexer(scrollIndex(), inputs.ignoredArticles, inputs.recents, clock()) }
        fun sortOf(view: LibraryTab) = inputs.sorts[view] ?: LibrarySort.Recents
        fun keyOf(view: LibraryTab, vararg made: Any?): LibraryViewSortKey {
            val sort = sortOf(view)
            val byRecents = sort == LibrarySort.Recents
            return LibraryViewSortKey(
                made = made.toList(),
                sort = sort,
                ignoredArticles = inputs.ignoredArticles,
                recents = inputs.recents.takeIf { byRecents },
                day = inputs.day.takeIf { byRecents }
            )
        }
        fun <T> view(
            key: LibraryViewSortKey,
            last: LibrarySortedView<T>?,
            sort: () -> LibraryIndex.Sorted<T>?
        ): LibrarySortedView<T> = last?.takeIf { it.key == key } ?: LibrarySortedView(key, sort())

        val artists = view(keyOf(LibraryTab.Artists, inputs.artists), previous?.artists) {
            val sort = sortOf(LibraryTab.Artists)
            inputs.artists?.let { list -> indexedOrPlain(sorter.artists(list, sort)) { indexer.artists(it, sort) } }
        }
        val albums = view(keyOf(LibraryTab.Albums, inputs.albums), previous?.albums) {
            val sort = sortOf(LibraryTab.Albums)
            inputs.albums?.let { list -> indexedOrPlain(sorter.albums(list, sort)) { indexer.albums(it, sort) } }
        }
        val playlists = view(keyOf(LibraryTab.Playlists, inputs.playlists), previous?.playlists) {
            val sort = sortOf(LibraryTab.Playlists)
            // No scroller over Playlists: only the same A–Z as the other views.
            inputs.playlists?.let { list ->
                indexedOrPlain(sorter.playlists(list, sort)) { indexer.playlists(it, sort) }
            }
        }
        val allPlaylists = inputs.playlists.takeIf { inputs.allHoldsPlaylists }
        val all = view(
            keyOf(LibraryTab.All, inputs.artists, inputs.albums, allPlaylists, inputs.allSettled),
            previous?.all
        ) {
            val sort = sortOf(LibraryTab.All)
            allOf(sorter, inputs, sort)?.let { list ->
                indexedOrPlain(list) { indexer.all(it, sort, albums = inputs.albums.orEmpty()) }
            }
        }
        val sections = buildMap {
            artists.sorted?.let { put(LibraryTab.Artists, it.sections) }
            albums.sorted?.let { put(LibraryTab.Albums, it.sections) }
            all.sorted?.let { put(LibraryTab.All, it.sections) }
        }
        return LibrarySortPass(
            artists = artists,
            albums = albums,
            playlists = playlists,
            all = all,
            lists = SortedLibraryLists(
                generation = inputs.generation,
                artists = artists.sorted?.items,
                albums = albums.sorted?.items,
                playlists = playlists.sorted?.items,
                all = all.sorted?.items,
                sections = sections,
                playlistsMixed = inputs.playlists?.hasMixedOwnership() == true
            )
        )
    }

    /**
     * [sorted] through [index], or as it is with no sections when the index
     * can't be built (ICU missing data on a device, a stub off device): the
     * lists never wait on the scroller's ticks.
     */
    private fun <T> indexedOrPlain(
        sorted: List<T>,
        index: (List<T>) -> LibraryIndex.Sorted<T>
    ): LibraryIndex.Sorted<T> = try {
        index(sorted)
    } catch (e: RuntimeException) {
        if (e is CancellationException) throw e
        Log.w(TAG, "Library fast-scroller index failed; showing the sorted list without sections", e)
        LibraryIndex.Sorted(sorted, emptyList())
    }

    /**
     * All from whatever has loaded, never songs: a list still on its way, or
     * one that failed, is left out, and one arriving later moves in on the
     * grid's item springs. Null (the loading indicator) only while nothing
     * has loaded; empty (the empty state) only once every list settled.
     */
    private fun allOf(sorter: LibrarySorter, inputs: LibraryListInputs, sort: LibrarySort): List<LibraryItem>? {
        val all = sorter.all(
            artists = inputs.artists.orEmpty(),
            albums = inputs.albums.orEmpty(),
            playlists = if (inputs.allHoldsPlaylists) inputs.playlists.orEmpty() else emptyList(),
            sort = sort
        )
        return all.takeIf { inputs.allSettled || it.isNotEmpty() }
    }

    private fun LibraryUiState.Content.withSorted(sorted: SortedLibraryLists): LibraryUiState.Content = copy(
        artists = sorted.artists,
        albums = sorted.albums,
        playlists = sorted.playlists,
        allItems = sorted.all,
        scrollSections = sorted.sections,
        // The sub-chip follows the list: it goes when the list stops being
        // mixed (and comes back on, as it was, when it mixes again).
        playlistsByYou = PlaylistsByYou(available = sorted.playlistsMixed, selected = playlistsByYouSelected)
    )

    /** A Content built anew starts from the latest sorted lists of this generation. */
    private fun LibraryUiState.Content.withLastSorted(): LibraryUiState.Content =
        lastSorted?.takeIf { it.generation == libraryDataGeneration }?.let { withSorted(it) } ?: this

    /**
     * Library came into view: its tab chosen, the app or Library's own window
     * back in front (a detail page or the background left), or its column
     * widened again (the detail column or Now Playing's panel closed). Only
     * now do Recents take in what was opened and played since
     * ([observeRecents]); a list on screen never re-sorts under the user.
     */
    fun onLibraryShown() {
        // A new day moves Recents' "today" and "this week" even with no new record.
        listInputs.update { it.copy(day = localDay()) }
        libraryShows.tryEmit(Unit)
        // So do the albums a background read held back.
        releaseHeldAlbums()
    }

    private fun localDay(): Long =
        Instant.ofEpochMilli(clock()).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

    /**
     * This profile's Yoin records of what it opened and played, for Recents:
     * the visit and play rows, and what was opened from Library itself. Read
     * once as the profile's lists first sort, then again only each time
     * Library comes into view ([onLibraryShown]; a burst of those reads
     * once). Between reads nothing is watched: a song played elsewhere costs
     * no query and no sort, and a list on screen holds its order.
     */
    private fun observeRecents() {
        viewModelScope.launch {
            combine(repository.currentProfileIdFlow, repository.activeProviderId) { profileId, providerId ->
                profileId to providerId
            }
                .distinctUntilChanged()
                .flatMapLatest { (profileId, providerId) ->
                    if (profileId.isNullOrBlank() || providerId == null) {
                        flowOf(LibraryRecents.None)
                    } else {
                        libraryShows
                            .debounce(RECENTS_SHOW_DEBOUNCE_MS)
                            .onStart { emit(Unit) }
                            .transformLatest {
                                val recents = try {
                                    recentsSource.observe(profileId, providerId).first()
                                        .latestWith(openStore.observe(profileId, providerId).first())
                                } catch (e: Exception) {
                                    if (e is CancellationException) throw e
                                    // Only an order hint: the lists keep the recents they have.
                                    Log.w(TAG, "Library recents couldn't be read", e)
                                    return@transformLatest
                                }
                                emit(recents)
                            }
                    }
                }
                .distinctUntilChanged()
                .collect { recents -> listInputs.update { it.copy(recents = recents) } }
        }
    }

    /**
     * The orders each view offers on [providerId] and the one each shows: the
     * profile's choice when it is still offered, else the default (Recents).
     */
    private fun sortSettings(
        providerId: String?,
        profileId: String?,
        held: Map<LibraryTab, LibrarySort> = emptyMap()
    ): LibrarySortSettings {
        val features = ServiceFeatureCatalog.forProvider(providerId)
        val options = LibraryTab.entries
            .associateWith { view -> librarySortOptions(view, features) }
            .filterValues { it.isNotEmpty() }
        val sorts = options.mapValues { (view, offered) ->
            val chosen = profileId?.let { sortStore.sortFor(it, view) } ?: held[view]
            chosen?.takeIf { it in offered } ?: offered.first()
        }
        val articles = if (features.sortIgnoresArticles) LibraryIgnoredArticles else emptyList()
        return LibrarySortSettings(options = options, sorts = sorts, ignoredArticles = articles)
    }

    private fun applySortSettings(settings: LibrarySortSettings, capabilities: Set<Capability>) {
        listInputs.update {
            it.copy(
                sorts = settings.sorts,
                ignoredArticles = settings.ignoredArticles,
                allHoldsPlaylists = Capability.PLAYLISTS_READ in capabilities
            )
        }
    }

    /** [block]'s value or failure; a cancellation still cancels. */
    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private inline fun updateContent(
        transform: LibraryUiState.Content.() -> LibraryUiState.Content,
    ) {
        val current = _uiState.value as? LibraryUiState.Content ?: return
        _uiState.value = current.transform()
    }

    /** Re-derives the type chips for this scope and drops a selected type they no longer offer. */
    private fun LibraryUiState.Content.withSearchFilters(capabilities: Set<Capability>): LibraryUiState.Content {
        val available = searchFiltersFor(capabilities, searchScope)
        return copy(availableSearchFilters = available, searchFilter = searchFilter.normalisedTo(available))
    }

    private fun observeFavoriteOverrides() {
        viewModelScope.launch {
            var previous: Map<MediaId, Boolean>? = null
            repository.favoriteOverrides.collectLatest { overrides ->
                // The value already there on subscribe changed nothing the
                // first loads didn't read.
                val changed = previous != null && previous != overrides
                previous = overrides
                applyFavoriteOverrides(overrides)
                val current = _uiState.value as? LibraryUiState.Content ?: return@collectLatest
                // The Favorites tab re-reads live: getStarred() returns a
                // stable ordered set, so a newly-favorited track inserts cleanly
                // and an un-favorited one drops. So do Songs and Artists where
                // they are the liked and followed lists (Spotify): a like lands
                // on top, an unlike fades out, a follow or unfollow comes and
                // goes. Any other Songs is NOT re-read: the albums' songs
                // (Subsonic) would lose the pages already read, and a random
                // sample (getRandomSongs does .shuffled().take(50)) would
                // reshuffle on every toggle; their heart icons are already
                // updated in-place by applyFavoriteOverrides above.
                if (changed && favoritesAreLibrary()) {
                    rereadCachedLibrary(overrides)
                }
                if (current.selectedTab == LibraryTab.Favorites) {
                    val generation = libraryDataGeneration
                    val profileId = repository.currentProfileId()
                    try {
                        val favorites = repository.getStarred()
                            .applyFavoriteOverrides(overrides)
                        if (!isDataLoadCurrent(generation, profileId)) return@collectLatest
                        cachedFavorites = favorites
                        updateContent { copy(favorites = cachedFavorites) }
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        // Stale favorites cache remains visible; the override
                        // pass above already updated in-place state.
                    }
                }
            }
        }
    }

    /**
     * The service's favorites are its library
     * ([com.gpo.yoin.data.source.ServiceFeatures.favoritesAreLibrary], Spotify).
     */
    private fun favoritesAreLibrary(): Boolean =
        ServiceFeatureCatalog.forProvider(repository.currentProviderId()).favoritesAreLibrary

    /**
     * Songs is the service's liked list ([favoritesAreLibrary]): a like adds a
     * row and an unlike takes one away, unlike a random sample.
     */
    private fun songsAreLikedSongs(): Boolean =
        favoritesAreLibrary() && Capability.LIBRARY_SONGS in repository.currentCapabilities()

    /**
     * Re-reads the liked Songs and followed Artists a heart or follow just
     * changed, on any tab, from the synced cache only — the write filed its
     * row there before it published the override. No freshness check, so a
     * heart never sets off a library sync, wherever it was tapped (Now
     * Playing, an album, the notification). Only lists already loaded: a
     * first visit loads through [selectTab].
     */
    private suspend fun rereadCachedLibrary(overrides: Map<MediaId, Boolean>) {
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        try {
            val songs = cachedSongs?.takeIf { songsAreLikedSongs() }?.let {
                repository.readCachedLikedSongs(size = LIBRARY_SONGS_SIZE)?.applySongsOverrides(overrides)
            }
            val artists = cachedArtists?.let {
                repository.readCachedFollowedArtists()?.flatMap(ArtistIndex::artists)
            }
            if (!isDataLoadCurrent(generation, profileId)) return
            if (songs != null) {
                cachedSongs = songs
                updateContent { copy(songs = songs) }
            }
            if (artists != null) {
                cachedArtists = artists
                publishLists()
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            // The lists stay; the override pass already took an unlike out.
        }
    }

    private fun observeProviderSearchAvailability() {
        viewModelScope.launch {
            combine(repository.activeProviderId, repository.capabilities) { providerId, capabilities ->
                providerId to capabilities
            }
                .distinctUntilChanged()
                .collectLatest { (providerId, capabilities) ->
                    val canSearchSpotifyCatalog = providerId == MediaId.PROVIDER_SPOTIFY &&
                        Capability.CATALOG_SEARCH in capabilities
                    val canSearchAppleMusicCatalog = providerId == MediaId.PROVIDER_APPLE_MUSIC &&
                        Capability.CATALOG_SEARCH in capabilities
                    val current = _uiState.value as? LibraryUiState.Content
                        ?: return@collectLatest
                    val nextScope = normaliseSearchScope(current.searchScope)
                    val scopeChanged = nextScope != current.searchScope
                    _uiState.value = current.copy(
                        canSearchSpotifyCatalog = canSearchSpotifyCatalog,
                        canSearchAppleMusicCatalog = canSearchAppleMusicCatalog,
                        searchScope = nextScope,
                        searchResults = current.searchResults.takeUnless { scopeChanged },
                        isSearching = if (scopeChanged) false else current.isSearching,
                        searchError = current.searchError.takeUnless { scopeChanged },
                    ).withSearchFilters(capabilities)
                    if (current.searchQuery.isNotBlank() && scopeChanged) {
                        searchRequestFlow.value = LibrarySearchRequest(current.searchQuery, nextScope)
                    }
                }
        }
    }

    private suspend fun searchWithScope(
        query: String,
        scope: LibrarySearchScope,
    ): SearchResults = when (normaliseSearchScope(scope)) {
        LibrarySearchScope.SpotifyGlobal, LibrarySearchScope.AppleMusicGlobal -> repository.search(query)
        LibrarySearchScope.CurrentLibrary -> {
            if (isSpotifyProvider()) {
                searchSpotifySavedLibrary(query)
            } else {
                repository.searchCurrentLibrary(query).withLoadedArtistPortraits()
            }
        }
    }

    /**
     * The artists found without a portrait take the one the loaded Artists
     * list holds under the same id: Apple Music's library search gives its
     * library artists none, while Library › Artists reads them with their
     * catalog artist's. Nothing is asked for; one Library hasn't loaded keeps
     * its type icon.
     */
    private fun SearchResults.withLoadedArtistPortraits(): SearchResults {
        if (artists.none { it.coverArt == null }) return this
        val portraits = cachedArtists.orEmpty()
            .mapNotNull { artist -> artist.coverArt?.let { artist.id to it } }
            .toMap()
        if (portraits.isEmpty()) return this
        return copy(
            artists = artists.map { artist ->
                val portrait = portraits[artist.id]
                if (artist.coverArt == null && portrait != null) artist.copy(coverArt = portrait) else artist
            }
        )
    }

    private suspend fun searchSpotifySavedLibrary(query: String): SearchResults {
        val needle = query.normaliseForSearch()
        val snapshot = repository.getSpotifyLocalSearchSnapshot() ?: return SearchResults()
        val favorites = (cachedFavorites ?: snapshot.starred)
            .applyFavoriteOverrides(repository.favoriteOverrides.value)
        // Every artist the library holds, not only the followed ones the
        // Artists tab lists: the saved albums' and liked songs' artists too.
        val artists = snapshot.artists
            .plus(favorites.artists)
            .distinctBy(Artist::id)
        // The mirror as it is now, not the albums Library loaded: an album
        // removed on its page since then is gone from it.
        val albums = snapshot.albums
            .plus(favorites.albums)
            .distinctBy(Album::id)
        val songs = snapshot.tracks.ifEmpty { favorites.tracks }
        val playlists = visiblePlaylists(cachedPlaylists ?: snapshot.playlists)

        // Every match, not a page: the All list keeps SEARCH_ALL_ROWS_PER_TYPE
        // of each type (shownFor), a type filter shows the rest. The snapshot
        // itself holds at most 200 of each type.
        return SearchResults(
            artists = artists.filter { artist -> artist.matches(needle) },
            albums = albums.filter { album -> album.matches(needle) },
            tracks = songs.filter { track -> track.matches(needle) },
            playlists = playlists.filter { playlist -> playlist.matches(needle) },
        )
    }

    private fun observeSearchLibraryMembership() {
        viewModelScope.launch {
            val requests = Semaphore(3)
            uiState.map { state ->
                (state as? LibraryUiState.Content)
                    ?.takeIf { it.canAddToLibrary }
                    ?.searchResults?.tracks.orEmpty()
            }.distinctUntilChanged().collectLatest { tracks ->
                coroutineScope {
                    tracks.forEach { track ->
                        launch {
                            requests.withPermit {
                                repository.refreshLibraryMembership(track)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun observeProfileChanges() {
        var previousProfileId = repository.currentProfileId()
        viewModelScope.launch {
            repository.currentProfileIdFlow.distinctUntilChanged().collectLatest { profileId ->
                if (profileId != previousProfileId) {
                    previousProfileId = profileId
                    playlistsByYouSelected = false
                    updateWorkingLibraryTrackIds()
                    reloadLibrary()
                }
            }
        }
    }

    /**
     * The library gained something through Yoin (an Apple Music song added,
     * [YoinRepository.libraryRevision]): Library reads it again, its lists
     * staying up when it is on screen ([rereadAfterLibraryChange]).
     *
     * Each profile's count is watched on its own, as
     * [observeLibraryAlbumsRevision] does. Paired with the profile's flow, a
     * switch could hand over the old profile's count with the new profile
     * before the new count arrives, and a new count higher than the old (an
     * account songs were added on earlier in the session) read as an
     * addition: the new account's first load was cancelled and run again.
     * Collected afresh as each profile becomes active, the count's first
     * value is that profile's own, the baseline, and only a rise past it
     * counts.
     */
    private fun observeLibraryRevision() {
        viewModelScope.launch {
            repository.currentProfileIdFlow.distinctUntilChanged().collectLatest { profileId ->
                var seen: Long? = null
                repository.libraryRevision.collectLatest { revision ->
                    val rose = seen?.let { revision > it } == true
                    if (seen == null || rose) seen = revision
                    if (!rose || profileId != repository.currentProfileId()) return@collectLatest
                    rereadForLibraryRevision()
                }
            }
        }
    }

    /**
     * A Spotify sync landed behind the lists on screen: Library opened on the
     * mirror as it was (no spinner, no wait on Spotify's paging) and now
     * takes the fresh lists in place — artists, albums, songs, and here also
     * playlists and favorites, which [rereadAfterLibraryChange] leaves alone.
     * A Library still loading reads the fresh mirror on its own.
     *
     * Watched per profile like [observeLibraryRevision]: the first count is
     * the baseline, only a rise past it counts.
     */
    private fun observeSpotifyLibrarySynced() {
        viewModelScope.launch {
            repository.currentProfileIdFlow.distinctUntilChanged().collectLatest { profileId ->
                var seen: Long? = null
                repository.spotifyLibrarySynced.collectLatest { revision ->
                    val rose = seen?.let { revision > it } == true
                    if (seen == null || rose) seen = revision
                    if (!rose || profileId != repository.currentProfileId()) return@collectLatest
                    val current = _uiState.value as? LibraryUiState.Content ?: return@collectLatest
                    rereadAfterSpotifySync(current)
                }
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
        viewModelScope.launch {
            if (rereadsPlaylists) {
                attempt { loadPlaylists() }.onSuccess { playlists ->
                    if (!isDataLoadCurrent(generation, profileId)) return@onSuccess
                    cachedPlaylists = playlists
                    publishLists()
                }
            }
            if (rereadsFavorites) {
                attempt { repository.getStarred() }.onSuccess { favorites ->
                    if (!isDataLoadCurrent(generation, profileId)) return@onSuccess
                    cachedFavorites = favorites.applyFavoriteOverrides(repository.favoriteOverrides.value)
                    updateContent { copy(favorites = cachedFavorites) }
                }
            }
        }
    }

    /** [observeLibraryRevision]'s reread: the lists on screen stay up, a Library not loaded yet loads. */
    private fun rereadForLibraryRevision() {
        val current = _uiState.value as? LibraryUiState.Content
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

    /**
     * The library gained something (an Apple Music song added: with it maybe
     * its album and artist), with Library on screen. The lists stay as they
     * are — no view goes back to its loading indicator, no grid loses its
     * place — while the ones it can touch are read again, each replacing its
     * list when it arrives: Songs where it is the library's songs, Artists,
     * and Albums ([rereadAlbums]). Playlists are left alone, and so are Songs
     * that are the albums' songs or a random sample. A view not loaded yet
     * loads as usual.
     */
    private fun rereadAfterLibraryChange(current: LibraryUiState.Content) {
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        fun isCurrent(): Boolean = isDataLoadCurrent(generation, profileId)
        publishLists()
        // A read cancelled on its way in (a reshuffle, the Songs foot) leaves its view loading again.
        if (songsMoreState == LibrarySongsMore.Loading) publishSongsMore(LibrarySongsMore.Available)
        if (cachedAlbums != null) rereadAlbums()
        val rereadsSongs = cachedSongs != null && songsPager == null &&
            Capability.LIBRARY_SONGS in repository.currentCapabilities()
        val rereadsArtists = cachedArtists != null
        libraryRefreshJob = viewModelScope.launch {
            coroutineScope {
                if (rereadsArtists) {
                    launch {
                        attempt { loadArtistsFlat() }.onSuccess { artists ->
                            if (!isCurrent()) return@onSuccess
                            cachedArtists = artists
                            publishLists()
                        }
                    }
                }
                if (rereadsSongs) {
                    launch {
                        attempt {
                            readLibrarySongs().applySongsOverrides(repository.favoriteOverrides.value)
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

    /**
     * An album saved to the library or removed from it on its page (Spotify,
     * [YoinRepository.setAlbumSaved]): the albums Library holds are read again
     * from the saved-albums mirror the write already updated — no freshness
     * check, so no sync — and All and Albums take the change on their item
     * springs. A library search on screen runs again against the same mirror.
     *
     * Each profile's count is watched on its own. Paired with the profile's
     * flow, a switch could hand over the old profile's count with the new
     * profile before the new count arrives, and a new count higher than the
     * old would read as a save. Collected afresh as each profile becomes
     * active, the count's first value is that profile's own, the baseline,
     * and only a rise past it counts.
     */
    private fun observeLibraryAlbumsRevision() {
        viewModelScope.launch {
            repository.currentProfileIdFlow.distinctUntilChanged().collectLatest { profileId ->
                var seen: Long? = null
                repository.libraryAlbumsRevision.collectLatest { revision ->
                    val rose = seen?.let { revision > it } == true
                    if (seen == null || rose) seen = revision
                    if (!rose || profileId != repository.currentProfileId()) return@collectLatest
                    rereadSavedAlbums()
                }
            }
        }
    }

    /** [observeLibraryAlbumsRevision]'s read: Spotify's mirror only, never the service. */
    private suspend fun rereadSavedAlbums() {
        if (!isSpotifyProvider()) return
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        val albums = attempt { repository.getSpotifyLocalSearchSnapshot()?.albums }.getOrNull() ?: return
        if (!isDataLoadCurrent(generation, profileId)) return
        // Only a list already loaded: a first visit reads the mirror itself (loadAll).
        if (cachedAlbums != null) {
            cachedAlbums = albums
            publishLists()
        }
        val current = _uiState.value as? LibraryUiState.Content ?: return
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
        searchMoreJob?.cancel()
        albumsReadJob?.cancel()
        libraryRefreshJob?.cancel()
        tabLoadGeneration += 1
    }

    private fun isDataLoadCurrent(generation: Long, profileId: String?): Boolean =
        generation == libraryDataGeneration && profileId == repository.currentProfileId()

    /** Snackbar "Check" on a pending Apple Music add: ask the library again. */
    fun checkPendingLibraryAddition() {
        pendingLibraryCheck?.let { addSongToLibrary(it) }
    }

    fun addSongToLibrary(track: Track) {
        val current = _uiState.value as? LibraryUiState.Content ?: return
        if (!current.canAddToLibrary) return
        val profileId = repository.currentProfileId() ?: return
        val operationKey = LibraryOperationKey(profileId, track.id)
        if (operationKey in libraryOperations) return
        if (trackLibraryStates.value[track.id] == LibraryMembership.Added) return
        updateContent { copy(libraryActionFeedback = libraryActionFeedback - track.id) }
        val operationToken = ++libraryOperationToken
        libraryOperations[operationKey] = operationToken
        updateWorkingLibraryTrackIds()
        viewModelScope.launch {
            try {
                // A Pending result rechecks the accepted addition without
                // posting it again; only confirmed membership earns a check.
                repository.addToLibrary(track)
                    .onSuccess { membership ->
                        if (repository.currentProfileId() != profileId) return@onSuccess
                        when (membership) {
                            LibraryMembership.Added -> {
                                if (pendingLibraryCheck?.id == track.id) pendingLibraryCheck = null
                                val message = shownCopy(
                                    R.string.library_feedback_added,
                                    "Added to library",
                                )
                                showLibraryActionFeedback(track.id, message)
                                _messages.tryEmit(message)
                            }
                            LibraryMembership.Pending -> {
                                pendingLibraryCheck = track
                                val message = shownCopy(
                                    R.string.library_feedback_apple_music_pending,
                                    APPLE_MUSIC_PENDING_ENGLISH,
                                )
                                showLibraryActionFeedback(track.id, message)
                                _messages.tryEmit(message)
                            }
                            else -> Unit
                        }
                    }
                    .onFailure { error ->
                        if (error is CancellationException) throw error
                        if (repository.currentProfileId() != profileId) return@onFailure
                        val message = error.toUserMessage(
                            shownCopy(
                                R.string.library_error_add_song,
                                "Couldn't add this song to the library.",
                            ),
                        )
                        showLibraryActionFeedback(track.id, message, isError = true)
                        _messages.tryEmit(message)
                    }
            } finally {
                if (libraryOperations[operationKey] == operationToken) {
                    libraryOperations.remove(operationKey)
                    updateWorkingLibraryTrackIds()
                }
            }
        }
    }

    private fun updateWorkingLibraryTrackIds() {
        val profileId = repository.currentProfileId()
        _workingLibraryTrackIds.value = libraryOperations.keys
            .filter { it.profileId == profileId }
            .mapTo(linkedSetOf()) { it.trackId }
    }

    private fun showLibraryActionFeedback(id: MediaId, message: String, isError: Boolean = false) {
        updateContent {
            copy(libraryActionFeedback = libraryActionFeedback + (id to LibraryActionFeedback(message, isError)))
        }
    }

    private fun applyFavoriteOverrides(overrides: Map<MediaId, Boolean>) {
        if (overrides.isEmpty()) return

        cachedSongs = cachedSongs?.applySongsOverrides(overrides)
        cachedFavorites = cachedFavorites?.applyFavoriteOverrides(overrides)

        updateContent {
            copy(
                songs = songs?.applySongsOverrides(overrides),
                favorites = favorites?.applyFavoriteOverrides(overrides),
                searchResults = searchResults?.applyFavoriteOverrides(overrides),
            )
        }
    }

    private fun List<Track>.applyFavoriteOverrides(
        overrides: Map<MediaId, Boolean>,
    ): List<Track> = map { track ->
        overrides[track.id]?.let { isStarred -> track.copy(isStarred = isStarred) } ?: track
    }

    /** The Songs tab's [applyFavoriteOverrides]: on a liked list an unliked song also leaves it. */
    private fun List<Track>.applySongsOverrides(overrides: Map<MediaId, Boolean>): List<Track> {
        val applied = applyFavoriteOverrides(overrides)
        return if (songsAreLikedSongs()) applied.filter(Track::isStarred) else applied
    }

    private fun SearchResults.applyFavoriteOverrides(
        overrides: Map<MediaId, Boolean>,
    ): SearchResults = copy(
        tracks = tracks.applyFavoriteOverrides(overrides),
    )

    private fun Starred.applyFavoriteOverrides(
        overrides: Map<MediaId, Boolean>,
    ): Starred = copy(
        tracks = tracks
            .applyFavoriteOverrides(overrides)
            .filter(Track::isStarred),
    )

    fun buildCoverArtUrl(coverArtId: String): String =
        repository.resolveSubsonicCoverUrl(coverArtId, size = 256).orEmpty()

    /**
     * A playlist changed elsewhere. The lists that show playlists (Playlists,
     * All) keep the old ones on screen until the fresh list replaces them;
     * otherwise the next visit reads them again. Spotify's All doesn't read
     * them again: the write marked the synced cache stale, so a fresh read
     * would sync the whole library (see [loadAll]); its rows stay, and the
     * Playlists chip reads the list fresh, as it always has.
     */
    fun invalidatePlaylists() {
        playlistsStale = true
        val current = _uiState.value as? LibraryUiState.Content ?: return
        val rereads = when (current.selectedTab) {
            LibraryTab.Playlists -> true
            LibraryTab.All -> !isSpotifyProvider()
            else -> false
        }
        if (!rereads || cachedPlaylists == null) return
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        viewModelScope.launch {
            runCatching { loadPlaylists() }
                .onSuccess { playlists ->
                    if (!isDataLoadCurrent(generation, profileId)) return@onSuccess
                    cachedPlaylists = playlists
                    publishLists()
                }
                .onFailure { error -> if (error is CancellationException) throw error }
        }
    }

    /**
     * Create an empty playlist on the active source and splice it into the
     * Playlists tab without a full reload.
     */
    fun createPlaylist(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val generation = libraryDataGeneration
        val profileId = repository.currentProfileId()
        viewModelScope.launch {
            repository.createPlaylist(trimmed)
                .onSuccess { created ->
                    if (!isDataLoadCurrent(generation, profileId)) return@onSuccess
                    // Merge the newcomer into the cached list so the Playlists
                    // tab shows it immediately; a full refresh would wipe
                    // unrelated cached tabs.
                    // Placed by the Playlists and All sorts like any other.
                    cachedPlaylists = cachedPlaylists.orEmpty() + created
                    publishLists()
                    onPlaylistMutated()
                    _messages.tryEmit(
                        shownCopy(R.string.library_playlist_created, "Created \"$trimmed\"", trimmed),
                    )
                }
                .onFailure {
                    if (it is CancellationException) throw it
                    if (!isDataLoadCurrent(generation, profileId)) return@onFailure
                    _messages.tryEmit(
                        it.message ?: shownCopy(
                            R.string.library_playlist_create_failed,
                            "Couldn't create \"$trimmed\"",
                            trimmed,
                        ),
                    )
                }
        }
    }

    private fun normaliseSearchScope(scope: LibrarySearchScope): LibrarySearchScope = when (scope) {
        LibrarySearchScope.CurrentLibrary -> scope
        LibrarySearchScope.SpotifyGlobal -> scope.takeIf { canSearchCatalog(MediaId.PROVIDER_SPOTIFY) }
            ?: LibrarySearchScope.CurrentLibrary
        LibrarySearchScope.AppleMusicGlobal -> scope.takeIf { canSearchCatalog(MediaId.PROVIDER_APPLE_MUSIC) }
            ?: LibrarySearchScope.CurrentLibrary
    }

    private fun canSearchCatalog(providerId: String): Boolean =
        repository.currentProviderId() == providerId &&
            Capability.CATALOG_SEARCH in repository.currentCapabilities()

    /** Songs is a random sample: neither a saved list nor the albums' songs ([songsFromNewestAlbums]). */
    private fun canReshuffleSongs(capabilities: Set<Capability>, providerId: String?): Boolean =
        Capability.RANDOM_SONGS in capabilities && Capability.LIBRARY_SONGS !in capabilities &&
            !ServiceFeatureCatalog.forProvider(providerId).songsFromNewestAlbums

    private fun isSpotifyProvider(): Boolean =
        repository.currentProviderId() == MediaId.PROVIDER_SPOTIFY

    private fun hasSpotifyTabCache(tab: LibraryTab): Boolean = when (tab) {
        LibraryTab.All -> !cachedArtists.isNullOrEmpty() || !cachedAlbums.isNullOrEmpty() ||
            !cachedPlaylists.isNullOrEmpty()
        LibraryTab.Artists -> !cachedArtists.isNullOrEmpty()
        LibraryTab.Albums -> !cachedAlbums.isNullOrEmpty()
        LibraryTab.Songs -> !cachedSongs.isNullOrEmpty()
        LibraryTab.Playlists -> !cachedPlaylists.isNullOrEmpty()
        LibraryTab.Favorites -> cachedFavorites != null
    }

    private fun nextSearchFocusRequestId(): Long {
        searchFocusRequestCounter += 1
        return searchFocusRequestCounter
    }

    private fun nextSearchHideKeyboardRequestId(): Long {
        searchHideKeyboardRequestCounter += 1
        return searchHideKeyboardRequestCounter
    }

    private fun consumePendingSearchShortcut(profileId: String?): ConsumedSearchShortcut {
        loadedProfileId = profileId
        val pending = pendingSearchShortcut?.takeIf { it.profileId == null || it.profileId == profileId }
        if (pending != null) pendingSearchShortcut = null
        val scope = pending?.scope?.let(::normaliseSearchScope) ?: LibrarySearchScope.CurrentLibrary
        val query = pending?.query.orEmpty()
        activeSearchMatchHint = pending?.metadata?.takeIf { query.isNotBlank() }?.let {
            OpenInSearchHint(query, it)
        }
        return ConsumedSearchShortcut(
            scope = scope,
            query = query,
            focusRequestId = if (pending != null) nextSearchFocusRequestId() else 0L,
            hideKeyboardRequestId = if (pending != null && query.isNotBlank()) {
                nextSearchHideKeyboardRequestId()
            } else {
                0L
            },
            unresolvedUrl = pending?.unresolvedUrl?.takeIf { query.isBlank() },
        )
    }

    /** [LibraryScreen] supplies this so one-shot snackbar copy can resolve. Tests leave it unset. */
    internal fun updateCopyResources(resources: Resources) {
        copyResources = resources
    }

    private fun shownCopy(id: Int, english: String, vararg args: Any): String {
        val resources = copyResources ?: return english
        return if (args.isEmpty()) resources.getString(id) else resources.getString(id, *args)
    }

    // The shared lines first, in the app's language. Other failures still say their own message, but never an
    // Apple failure: its message is a type name ("Apple Music: AccessDenied").
    private fun Throwable.uiTextOr(fallback: UiText): UiText =
        toUserMessageText() ?: message?.takeUnless { this is AppleMusicApiException }?.let(UiText::Raw) ?: fallback

    private fun Throwable.snackbarOr(id: Int, english: String): String =
        toUserMessageText()?.let { toUserMessage(shownCopy(id, english), copyResources) }
            ?: message?.takeIf { it.isNotBlank() && this !is AppleMusicApiException }
            ?: shownCopy(id, english)

    private fun Throwable.searchFailure(): UiText {
        val resolved = shownCopy(R.string.library_error_search, "Search failed.")
        val message = toUserMessage(resolved)
        return if (message == resolved) {
            UiText.Res(R.string.library_error_search)
        } else {
            UiText.Raw(message)
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            LibraryViewModel(
                repository = container.repository,
                onPlaylistMutated = container::notifyPlaylistMutation,
                sortStore = container.librarySortStore,
                recentsSource = container.libraryRecentsSource,
                openStore = container.libraryOpenStore,
                playlistDeletions = container.playlistDeletions.state,
                memorySearch = MemorySearchSource(
                    dao = container.database.memoryLedgerDao(),
                    profileIds = { container.profileManager.profiles.first().mapTo(HashSet()) { it.id } },
                ),
                musicLinkLookup = container.musicLinkLookup,
            ) as T
    }

    companion object {
        private const val TAG = "LibraryViewModel"
        private const val SEARCH_DEBOUNCE_MS = 300L

        /** Max wait for the active [MusicSource] to resolve on a cold start
         *  before the first library load gives up (see [loadInitialData]). */
        private const val ACTIVE_SOURCE_WAIT_MS = 4_000L
        /** Songs read for a library list (Apple's saved songs, Spotify's likes). */
        private const val LIBRARY_SONGS_SIZE = 500

        /** Library coming into view twice at once (composed, then resumed) reads Recents once. */
        private const val RECENTS_SHOW_DEBOUNCE_MS = 150L

        /** Subsonic's `getAlbumList2` ceiling for one request. */
        private const val SUBSONIC_ALBUMS_BATCH = 500

        /**
         * Apple Music library albums per read: one of the source's 100-album
         * pages, so All shows the first after one request, not five.
         */
        private const val APPLE_ALBUMS_BATCH = 100

        /** Any list type but `newest` reads Apple Music's library albums ([libraryAlbumsQuery]). */
        private const val APPLE_LIBRARY_ALBUMS = "alphabeticalByName"

        /**
         * Albums past which Library stops reading a collection (200 Subsonic
         * batches, 1,000 Apple Music pages), so a server that keeps answering
         * with full batches of albums it never sent before can't keep the
         * read going for good.
         */
        private const val ALBUMS_READ_CEILING = 100_000

        /** A list read whole in one go: Spotify's synced mirror holds at most 200. */
        private const val ALBUMS_READ_WHOLE = 500

        /** Well under SQLite's old 999-value limit, with room for the query's own values. */
        private const val NOTE_KEYS_PER_QUERY = 500
    }
}

private const val APPLE_MUSIC_PENDING_ENGLISH =
    "Waiting for Apple Music" // i18n-allow: LibraryViewModelTest asserts this English

private fun LibraryTab.loadFailureRes(): Int = when (this) {
    LibraryTab.All -> R.string.library_error_load_library
    LibraryTab.Artists -> R.string.library_error_load_tab_artists
    LibraryTab.Albums -> R.string.library_error_load_tab_albums
    LibraryTab.Songs -> R.string.library_error_load_tab_songs
    LibraryTab.Playlists -> R.string.library_error_load_tab_playlists
    LibraryTab.Favorites -> R.string.library_error_load_tab_favorites
}

private fun LibraryTab.loadFailure(): UiText = UiText.Res(loadFailureRes())

/** What [LibraryViewModel]'s sort pass reads; see its `listInputs`. */
private data class LibraryListInputs(
    val generation: Long = 0L,
    val artists: List<Artist>? = null,
    val albums: List<Album>? = null,
    val playlists: List<Playlist>? = null,
    val allSettled: Boolean = false,
    val allHoldsPlaylists: Boolean = false,
    val sorts: Map<LibraryTab, LibrarySort> = emptyMap(),
    val recents: LibraryRecents = LibraryRecents.None,
    val ignoredArticles: List<String> = emptyList(),
    /** The local day Library last came into view on: Recents' sections are cut against it. */
    val day: Long = 0L
)

/**
 * What one view's sort read ([LibraryViewModel]'s `sortLists`): the lists it is
 * made of, its sort and the ignored articles, and the recents and the day only
 * when it is sorted by Recents. Equal keys sort alike, so the last result stands.
 */
private data class LibraryViewSortKey(
    val made: List<Any?>,
    val sort: LibrarySort,
    val ignoredArticles: List<String>,
    val recents: LibraryRecents?,
    val day: Long?
)

/** One view sorted and indexed, null while its list hasn't loaded, under the key it was sorted for. */
private class LibrarySortedView<T>(val key: LibraryViewSortKey, val sorted: LibraryIndex.Sorted<T>?)

/** A sort pass: each view's result, kept for the next pass to reuse, and the lists it publishes. */
private class LibrarySortPass(
    val artists: LibrarySortedView<Artist>,
    val albums: LibrarySortedView<Album>,
    val playlists: LibrarySortedView<Playlist>,
    val all: LibrarySortedView<LibraryItem>,
    val lists: SortedLibraryLists
)

private class SortedLibraryLists(
    val generation: Long,
    val artists: List<Artist>?,
    val albums: List<Album>?,
    val playlists: List<Playlist>?,
    val all: List<LibraryItem>?,
    /** The fast scroller's sections over [artists], [albums] and [all], as listed. */
    val sections: Map<LibraryTab, List<FastScrollSection>>,
    /** The playlists' [hasMixedOwnership]: Playlists shows By You. */
    val playlistsMixed: Boolean
)

/** A batch of Library's albums, and where the next starts: null after the last. */
private class AlbumsBatch(val albums: List<Album>, val nextOffset: Int?)

/**
 * A service's album list Library reads whole, [batch] at a time, the batches
 * coming in [arrivesIn]'s order, or in none of Library's sorts when null
 * ([LibraryViewModel]'s `libraryAlbumsQuery`).
 */
private class LibraryAlbumsQuery(val type: String, val batch: Int, val arrivesIn: LibrarySort?)

private class LibrarySortSettings(
    val options: Map<LibraryTab, List<LibrarySort>>,
    val sorts: Map<LibraryTab, LibrarySort>,
    val ignoredArticles: List<String>
)

private data class LibrarySearchRequest(
    val query: String,
    val scope: LibrarySearchScope,
    /** Bumped by retry or explicit submit so an identical query/scope re-crosses the StateFlow's equality gate. */
    val attempt: Int = 0,
    val immediate: Boolean = false,
)

private class PendingSearchShortcut(
    val profileId: String?,
    val scope: LibrarySearchScope,
    val query: String,
    val metadata: MusicLinkMetadata?,
    val unresolvedUrl: String?,
)

private class ConsumedSearchShortcut(
    val scope: LibrarySearchScope,
    val query: String,
    val focusRequestId: Long,
    val hideKeyboardRequestId: Long,
    val unresolvedUrl: String?,
)

private class OpenInSearchHint(
    val query: String,
    val metadata: MusicLinkMetadata,
)

private fun String.normaliseForSearch(): String = foldForLibrarySearch(trim())

/**
 * [text] as the saved-library search compares it: lower case, with the
 * accents and other diacritics of Latin, Greek and Cyrillic letters dropped
 * (ê, é and ễ read as e; Đ, which has no decomposition, as d), so "thien
 * duong" finds "Thiên Đường". Kana keep their voicing marks and Hangul its
 * syllables: those are letters of their own, not accents.
 */
internal fun foldForLibrarySearch(text: String): String {
    if (text.all { it.code < 0x80 }) return text.lowercase()
    val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
    val folded = StringBuilder(decomposed.length)
    for (char in decomposed) {
        if (char.isSearchDiacritic()) continue
        folded.append(
            when (char) {
                'đ', 'Đ' -> 'd'
                'ø', 'Ø' -> 'o'
                'ł', 'Ł' -> 'l'
                'ħ', 'Ħ' -> 'h'
                else -> char
            }
        )
    }
    return Normalizer.normalize(folded, Normalizer.Form.NFC).lowercase()
}

/** The combining diacritical mark blocks (U+0300…, and their extensions). */
private fun Char.isSearchDiacritic(): Boolean =
    this in '\u0300'..'\u036F' ||
        this in '\u1AB0'..'\u1AFF' ||
        this in '\u1DC0'..'\u1DFF' ||
        this in '\u20D0'..'\u20FF' ||
        this in '\uFE20'..'\uFE2F'

private fun String?.containsSearchToken(token: String): Boolean {
    val value = this ?: return false
    return value.isNotBlank() && foldForLibrarySearch(value).contains(token)
}

// Only the names a result row shows; never hidden genre/year metadata or the
// provider's opaque id, which a single letter matches half the time (a
// Spotify id is 22 random letters and digits).

private fun Artist.matches(token: String): Boolean = name.containsSearchToken(token)

private fun Album.matches(token: String): Boolean =
    name.containsSearchToken(token) ||
        artist.containsSearchToken(token)

private fun Track.matches(token: String): Boolean =
    title.containsSearchToken(token) ||
        artist.containsSearchToken(token) ||
        album.containsSearchToken(token)

private fun Playlist.matches(token: String): Boolean =
    name.containsSearchToken(token) || owner.containsSearchToken(token)
