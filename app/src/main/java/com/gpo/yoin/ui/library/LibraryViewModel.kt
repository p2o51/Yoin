package com.gpo.yoin.ui.library

import android.content.res.Resources
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.data.library.LibrarySnapshotStore
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.repository.LibraryRecentsSource
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.search.MemorySearchSource
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.toUserMessage
import com.gpo.yoin.ui.component.toUserMessageText
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Coordinates the Library screen by composing six focused collaborators:
 * - [LibrarySortPipeline]: off-main-thread memoized sorting, fast-scroll indexing, and Recents.
 * - [LibraryTabDataLoader]: per-tab caches, initial loading, and album/song pagination.
 * - [LibraryRevisionObservers]: reactive revision/sync/favorite/deletion observers and pull-refresh.
 * - [LibrarySearchCoordinator]: debounced/latest-wins search, music-link resolution, and memories.
 * - [LibraryMutationCoordinator]: library additions, favorite overrides, and playlist mutations.
 * - [LibraryCopyResolver]: locale-aware error and snackbar copy formatting.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val repository: YoinRepository,
    private val onPlaylistMutated: () -> Unit = {},
    private val sortStore: LibrarySortStore = LibrarySortStore.InMemory(),
    private val recentsSource: LibraryRecentsSource = LibraryRecentsSource.None,
    private val openStore: LibraryOpenStore = LibraryOpenStore.InMemory(),
    private val pinStore: LibraryPinStore = LibraryPinStore.InMemory(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val sortDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val nameOrder: () -> Comparator<String> = { libraryNameOrder() },
    private val scrollIndex: () -> LibraryScrollIndex = { LibraryScrollIndex.icu() },
    private val albumsReadCeiling: Int = LibraryTabDataLoader.ALBUMS_READ_CEILING,
    private val playlistDeletions: StateFlow<PlaylistDeletions.State> = MutableStateFlow(PlaylistDeletions.State()),
    private val memorySearch: MemorySearchSource? = null,
    private val musicLinkLookup: MusicLinkLookup? = null,
    private val searchAccounts: LibrarySearchAccounts? = null,
    /** Offers the choice of the Open in Yoin card for a link typed into search; see [LibrarySearchCoordinator]. */
    private val offerLink: LibraryLinkOffer? = null,
    /** The listener's Blends, listed as playlists; null while Labs' Blend is off. */
    private val blends: Flow<List<BlendSummary>?> = flowOf(null),
    private val configurationRevision: StateFlow<Long> = MutableStateFlow(0L),
    /** What each account's library held last time; null in previews and tests. */
    private val snapshots: LibrarySnapshotStore? = null,
) : ViewModel() {

    /** The configuration what Library shows was read under. */
    private var loadedConfiguration = configurationRevision.value

    private val _uiState = MutableStateFlow<LibraryUiState>(libraryBeforeLists(repository.currentProfileId()))
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** One-shot toasts for playlist and library mutations surfaced from the Library tab. */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val trackLibraryStates: StateFlow<Map<MediaId, LibraryMembership>> = repository.trackLibraryStates
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val copyResolver = LibraryCopyResolver()

    private val sortPipeline: LibrarySortPipeline = LibrarySortPipeline(
        scope = viewModelScope,
        sortStore = sortStore,
        recentsSource = recentsSource,
        openStore = openStore,
        pinStore = pinStore,
        clock = clock,
        sortDispatcher = sortDispatcher,
        nameOrder = nameOrder,
        scrollIndex = scrollIndex,
        currentProfileId = repository::currentProfileId,
        currentProfileIdFlow = repository.currentProfileIdFlow,
        activeProviderIdFlow = repository.activeProviderId,
        currentDataGeneration = { tabDataLoader.libraryDataGeneration },
        onSorted = { sorted -> updateContent { tabDataLoader.withSorted(this, sorted) } },
    )

    private val tabDataLoader: LibraryTabDataLoader = LibraryTabDataLoader(
        scope = viewModelScope,
        repository = repository,
        uiState = _uiState,
        messages = _messages,
        copyResolver = copyResolver,
        sortPipeline = sortPipeline,
        albumsReadCeiling = albumsReadCeiling,
        visiblePlaylists = { revisionObservers.visiblePlaylists(it) },
        onCancelRefresh = { clearSongsPager -> revisionObservers.cancelRefresh(clearSongsPager) },
        onResetSearchForReload = { searchCoordinator.resetForReload() },
        onCancelSearchPaging = { searchCoordinator.cancelSearchPaging() },
        consumePendingSearchShortcut = { searchCoordinator.consumePendingShortcut() },
        dispatchInitialSearch = { shortcut -> searchCoordinator.dispatchInitialSearch(shortcut) },
        canSearchCatalog = { providerId -> searchCoordinator.canSearchCatalog(providerId) },
        snapshots = snapshots,
    )

    private val revisionObservers: LibraryRevisionObservers = LibraryRevisionObservers(
        scope = viewModelScope,
        repository = repository,
        uiState = _uiState,
        messages = _messages,
        copyResolver = copyResolver,
        playlistDeletions = playlistDeletions,
        tabDataLoader = tabDataLoader,
        retrySearch = { searchCoordinator.retrySearch() },
        onApplyFavoriteOverrides = { overrides, songsAreLikedSongs ->
            mutationCoordinator.applyFavoriteOverrides(
                overrides = overrides,
                songsAreLikedSongs = songsAreLikedSongs,
                updateCaches = tabDataLoader::applyFavoriteOverridesToCaches,
            )
        },
        onProfileChanged = {
            loadedConfiguration = configurationRevision.value
            mutationCoordinator.onProfileChanged()
        },
    )

    private val searchCoordinator: LibrarySearchCoordinator = LibrarySearchCoordinator(
        scope = viewModelScope,
        repository = repository,
        uiState = _uiState,
        messages = _messages,
        copyResolver = copyResolver,
        memorySearch = memorySearch,
        musicLinkLookup = musicLinkLookup,
        currentDataGeneration = { tabDataLoader.libraryDataGeneration },
        isDataLoadCurrent = tabDataLoader::isDataLoadCurrent,
        cachedArtists = { tabDataLoader.cachedArtists },
        cachedFavorites = { tabDataLoader.cachedFavorites },
        cachedPlaylists = { tabDataLoader.cachedPlaylists },
        visiblePlaylists = revisionObservers::visiblePlaylists,
        searchAccounts = searchAccounts,
        offerLink = offerLink,
    )

    private val mutationCoordinator: LibraryMutationCoordinator = LibraryMutationCoordinator(
        scope = viewModelScope,
        repository = repository,
        uiState = _uiState,
        trackLibraryStates = trackLibraryStates,
        messages = _messages,
        copyResolver = copyResolver,
        onPlaylistMutated = onPlaylistMutated,
        currentDataGeneration = { tabDataLoader.libraryDataGeneration },
        isDataLoadCurrent = tabDataLoader::isDataLoadCurrent,
        isSpotifyProvider = tabDataLoader::isSpotifyProvider,
        markPlaylistsStale = tabDataLoader::markPlaylistsStale,
        hasCachedPlaylists = tabDataLoader::hasCachedPlaylists,
        loadPlaylists = tabDataLoader::loadPlaylists,
        onPlaylistsLoaded = tabDataLoader::onPlaylistsLoaded,
        onPlaylistCreated = tabDataLoader::onPlaylistCreated,
    )

    /** One-shot navigations when a pasted music link resolves directly to a detail page. */
    val searchNavigations: Flow<LibrarySearchNavigation> = searchCoordinator.searchNavigations

    val workingLibraryTrackIds: StateFlow<Set<MediaId>> = mutationCoordinator.workingLibraryTrackIds

    val notedSongIds: StateFlow<Set<String>> = uiState
        .map { state ->
            when {
                state !is LibraryUiState.Content -> emptyList()
                state.searchQuery.isNotBlank() ->
                    state.searchResults?.tracks.orEmpty().map(Track::id)
                state.selectedTab == LibraryTab.Songs ->
                    state.songs.orEmpty().map(Track::id)
                state.selectedTab == LibraryTab.Favorites ->
                    state.favorites?.tracks.orEmpty().map(Track::id)
                else -> emptyList()
            }
        }
        .distinctUntilChanged()
        .flatMapLatest(::observeNotedTracks)
        .map { ids -> ids.mapTo(linkedSetOf(), MediaId::toString) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    init {
        sortPipeline.start()
        viewModelScope.launch { blends.collect(sortPipeline::updateBlends) }
        tabDataLoader.loadInitialData()
        observeCapabilities()
        searchCoordinator.start()
        revisionObservers.start()
    }

    /** Reloads Library from the active account's current data. */
    fun refresh() {
        loadedConfiguration = configurationRevision.value
        tabDataLoader.reloadLibrary()
    }

    /**
     * The account in use changed or its credentials did ([AppContainer.musicConfigurationRevision]). Reloads, unless
     * what Library shows was read since: a shell that is only made again brings its last [revision] back, and a
     * switch has had its reload from the account's change already.
     */
    fun onConfigurationChanged(revision: Long) {
        if (revision > loadedConfiguration) refresh()
    }

    /** Selects [tab] and loads its list if not yet cached. */
    fun selectTab(tab: LibraryTab) = tabDataLoader.selectTab(tab)

    /** Ensures the selected tab is loaded and resumes any paused background album batching. */
    fun ensureSelectedTabLoaded() = tabDataLoader.ensureSelectedTabLoaded()

    /** Re-reads the visible view in place in response to a pull-to-refresh gesture. */
    fun pullRefresh() = revisionObservers.pullRefresh()

    /** Loads the next page of newest-album songs when available. */
    fun loadMoreSongs() = tabDataLoader.loadMoreSongs()

    /** Records an item opened from Library so Recents promotes it under its Library ID. */
    fun recordOpened(kind: LibraryOpenKind, id: String, fromSearch: Boolean = false) {
        val searchScope = (_uiState.value as? LibraryUiState.Content)?.searchScope
        sortPipeline.recordOpened(kind, id, fromSearch, searchScope)
    }

    /** Records a Blend opened from Library, as [recordOpened] does a playlist. */
    fun recordBlendOpened(blendId: String) = sortPipeline.recordBlendOpened(blendId)

    /** Orders [view] by [sort] and persists the selection for the active profile. */
    fun selectSort(view: LibraryTab, sort: LibrarySort) {
        val current = _uiState.value as? LibraryUiState.Content ?: return
        sortPipeline.selectSort(view, sort, current.sorts, current.sortOptions) { sorts ->
            _uiState.value = current.copy(sorts = sorts)
        }
    }

    /** Toggles the Playlists "By You" sub-chip when mixed ownership is available. */
    fun selectPlaylistsByYou(selected: Boolean) = tabDataLoader.selectPlaylistsByYou(selected)

    /** Discards the current random songs sample and loads a new one. */
    fun reshuffleSongs() = tabDataLoader.reshuffleSongs()

    /** Library became visible: its lists stand in full order, and Recents are read again. */
    fun onLibraryShown() = sortPipeline.onLibraryShown()

    fun showLibraryHome() = searchCoordinator.showLibraryHome()

    fun openSearchShortcut(
        scope: LibrarySearchScope,
        query: String = "",
        targetProfileId: String? = null,
        matchMetadata: MusicLinkMetadata? = null,
        unresolvedUrl: String? = null,
    ) = searchCoordinator.openSearchShortcut(
        scope = scope,
        query = query,
        targetProfileId = targetProfileId,
        matchMetadata = matchMetadata,
        unresolvedUrl = unresolvedUrl,
    )

    fun selectSearchScope(scope: LibrarySearchScope) = searchCoordinator.selectSearchScope(scope)

    fun selectSearchFilter(filter: LibrarySearchFilter) = searchCoordinator.selectSearchFilter(filter)

    /** Search looks in [profileId]'s account, the app staying on the one in use (YOI-146); null: the one in use. */
    fun selectSearchAccount(profileId: String?) = searchCoordinator.selectSearchAccount(profileId)

    /** The search is over and a switch to its account is starting: drop the pick without searching again. */
    fun forgetSearchAccount() = searchCoordinator.forgetSearchAccount()

    fun search(query: String) = searchCoordinator.search(query)

    fun submitSearch(query: String) = searchCoordinator.submitSearch(query)

    fun clearSearch() = searchCoordinator.clearSearch()

    fun loadMoreSearchResults() = searchCoordinator.loadMoreSearchResults()

    fun retrySearch() = searchCoordinator.retrySearch()

    /** Re-checks membership for a pending Apple Music library addition. */
    fun checkPendingLibraryAddition() = mutationCoordinator.checkPendingLibraryAddition()

    fun addSongToLibrary(track: Track) = mutationCoordinator.addSongToLibrary(track)

    fun buildCoverArtUrl(coverArtId: String): String =
        repository.resolveSubsonicCoverUrl(coverArtId, size = 256).orEmpty()

    /** Marks cached playlists stale and re-reads them in place when currently visible. */
    fun invalidatePlaylists() = mutationCoordinator.invalidatePlaylists()

    /** Creates an empty playlist on the active source and splices it into the cached list. */
    fun createPlaylist(name: String) = mutationCoordinator.createPlaylist(name)

    /** Supplied by [LibraryScreen] so one-shot snackbar copy resolves in the app's locale. */
    internal fun updateCopyResources(resources: Resources) {
        copyResolver.update(resources)
    }

    /**
     * Queries track notes in [NOTE_KEYS_PER_QUERY] chunks so unbounded paged Songs lists never
     * exceed SQLite's bind-parameter limit.
     */
    private fun observeNotedTracks(trackIds: List<MediaId>): Flow<Set<MediaId>> {
        if (trackIds.isEmpty()) return flowOf(emptySet())
        val chunks = trackIds.chunked(NOTE_KEYS_PER_QUERY)
        if (chunks.size == 1) return repository.observeTracksWithNotes(trackIds)
        return combine(chunks.map(repository::observeTracksWithNotes)) { noted ->
            noted.flatMapTo(HashSet()) { it }
        }
    }

    private fun observeCapabilities() {
        viewModelScope.launch {
            combine(repository.activeProviderId, repository.capabilities) { providerId, capabilities ->
                providerId to capabilities
            }.distinctUntilChanged().collectLatest { (providerId, capabilities) ->
                // Before the account is up there is nothing to offer yet, not a service that offers nothing.
                val up = (_uiState.value as? LibraryUiState.Content)?.accountReady == true
                if (providerId != null || up) tabDataLoader.applyAccount(providerId, capabilities)
            }
        }
    }

    private inline fun updateContent(
        transform: LibraryUiState.Content.() -> LibraryUiState.Content,
    ) {
        val current = _uiState.value as? LibraryUiState.Content ?: return
        _uiState.value = current.transform()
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
                pinStore = container.libraryPinStore,
                playlistDeletions = container.playlistDeletions.state,
                memorySearch = MemorySearchSource(
                    dao = container.database.memoryLedgerDao(),
                    profileIds = { container.profileManager.profiles.first().mapTo(HashSet()) { it.id } },
                ),
                musicLinkLookup = container.musicLinkLookup,
                searchAccounts = ContainerLibrarySearchAccounts(container),
                offerLink = LibraryLinkOffer(container.openInCoordinator::offerPasted),
                blends = container.blendLabsStore.enabled.flatMapLatest { on ->
                    if (on) container.blendRepository.observeBlends() else flowOf(null)
                },
                configurationRevision = container.musicConfigurationRevision,
                snapshots = container.librarySnapshotStore,
            ) as T
    }

    companion object {
        /** Stays well under SQLite's 999 bind-parameter limit while leaving headroom for query predicates. */
        private const val NOTE_KEYS_PER_QUERY = 500
    }
}

internal class LibraryCopyResolver {
    private var resources: Resources? = null

    fun update(resources: Resources) {
        this.resources = resources
    }

    fun shown(id: Int, english: String, vararg args: Any): String {
        val res = resources ?: return english
        return if (args.isEmpty()) res.getString(id) else res.getString(id, *args)
    }

    fun uiTextOr(error: Throwable, fallback: UiText): UiText =
        error.toUserMessageText()
            ?: error.message?.takeUnless { error is AppleMusicApiException }?.let(UiText::Raw)
            ?: fallback

    fun snackbarOr(error: Throwable, id: Int, english: String): String =
        error.toUserMessageText()?.let { error.toUserMessage(shown(id, english), resources) }
            ?: error.message?.takeIf { it.isNotBlank() && error !is AppleMusicApiException }
            ?: shown(id, english)

    /** The failure's own line, else [id]'s; unlike [snackbarOr], never the exception's raw message. */
    fun failureOr(error: Throwable, id: Int, english: String): String =
        error.toUserMessage(shown(id, english), resources)

    fun searchFailure(error: Throwable): UiText =
        error.toUserMessageText() ?: UiText.Res(R.string.library_error_search)
}
