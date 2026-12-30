package com.gpo.yoin.ui.library

import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Owns Library's six reactive observers (favorite overrides, profile switches, library revisions,
 * saved-album revisions, Spotify mirror syncs, and pending playlist deletions) along with in-place
 * pull-to-refresh and background rereads.
 *
 * Per-profile revision flows (`libraryRevision`, `libraryAlbumsRevision`, `spotifyLibrarySynced`)
 * re-subscribe per active profile so each profile establishes its own baseline count before firing
 * a reread.
 */
internal class LibraryRevisionObservers(
    private val scope: CoroutineScope,
    private val repository: YoinRepository,
    private val uiState: MutableStateFlow<LibraryUiState>,
    private val messages: MutableSharedFlow<String>,
    private val copyResolver: LibraryCopyResolver,
    private val playlistDeletions: StateFlow<PlaylistDeletions.State>,
    private val tabDataLoader: LibraryTabDataLoader,
    private val retrySearch: () -> Unit,
    private val onApplyFavoriteOverrides: (Map<MediaId, Boolean>, Boolean) -> Unit,
    private val onProfileChanged: () -> Unit,
) {
    private var pullRefreshJob: Job? = null
    private var libraryRefreshJob: Job? = null
    private var songsRefreshPager: NewestAlbumSongsPager? = null
    private var playlistDeletionState = playlistDeletions.value

    fun start() {
        observeFavoriteOverrides()
        observeProfileChanges()
        observeLibraryRevision()
        observeLibraryAlbumsRevision()
        observeSpotifyLibrarySynced()
        observePlaylistDeletions()
    }

    fun cancelRefresh(clearSongsPager: Boolean = false) {
        pullRefreshJob?.cancel()
        libraryRefreshJob?.cancel()
        if (clearSongsPager) songsRefreshPager = null
    }

    fun visiblePlaylists(playlists: List<Playlist>): List<Playlist> {
        val hidden = playlistDeletionState.pendingFor(repository.currentProfileId())
        return if (hidden.isEmpty()) playlists else playlists.filterNot { it.id in hidden }
    }

    /**
     * Re-reads the active view in place without clearing visible rows. On Spotify, forces a mirror
     * sync and lets [observeSpotifyLibrarySynced] absorb the updated data.
     */
    fun pullRefresh() {
        val current = uiState.value as? LibraryUiState.Content ?: return
        if (!current.accountReady || pullRefreshJob?.isActive == true) return
        val view = current.selectedTab
        val generation = tabDataLoader.libraryDataGeneration
        val profileId = repository.currentProfileId()
        fun isCurrent(): Boolean = tabDataLoader.isDataLoadCurrent(generation, profileId)
        uiState.value = current.copy(isRefreshing = true)
        pullRefreshJob = scope.launch {
            try {
                val failure = if (tabDataLoader.isSpotifyProvider()) {
                    runSuspendCatching { repository.refreshSpotifyLibrary(force = true).getOrThrow() }
                        .exceptionOrNull()
                        ?.let { LibraryTab.All to it }
                } else {
                    repository.invalidateReadCache()
                    rereadView(view, ::isCurrent)
                }
                if (isCurrent()) tabDataLoader.listInFull()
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
                    tabDataLoader.markAllSettled()
                }
                answers.firstNotNullOfOrNull { (kind, error) -> error?.let { kind to it } }
            }
            LibraryTab.Artists -> rereadArtists(isCurrent)?.let { view to it }
            LibraryTab.Albums -> rereadAlbumsWhole()?.let { view to it }
            LibraryTab.Songs -> rereadSongs(isCurrent)?.let { view to it }
            LibraryTab.Playlists -> rereadPlaylists(isCurrent)?.let { view to it }
            LibraryTab.Favorites -> rereadFavorites(isCurrent)?.let { view to it }
            LibraryTab.Blends -> null
        }

    private suspend fun rereadArtists(isCurrent: () -> Boolean): Throwable? =
        runSuspendCatching { tabDataLoader.loadArtistsFlat() }
            .onSuccess { artists ->
                if (isCurrent()) tabDataLoader.updateCachedArtists(artists)
            }
            .exceptionOrNull()

    private suspend fun rereadAlbumsWhole(): Throwable? {
        var failure: Throwable? = null
        tabDataLoader.rereadAlbums(onFailure = { failure = it }).join()
        return failure
    }

    private suspend fun rereadPlaylists(isCurrent: () -> Boolean): Throwable? =
        runSuspendCatching { tabDataLoader.loadPlaylists() }
            .onSuccess { playlists ->
                if (isCurrent()) tabDataLoader.onPlaylistsLoaded(playlists)
            }
            .exceptionOrNull()

    private suspend fun rereadFavorites(isCurrent: () -> Boolean): Throwable? =
        runSuspendCatching { repository.getStarred().applyFavoriteOverrides(repository.favoriteOverrides.value) }
            .onSuccess { favorites ->
                if (isCurrent()) tabDataLoader.updateCachedFavorites(favorites)
            }
            .exceptionOrNull()

    private suspend fun rereadSongs(isCurrent: () -> Boolean): Throwable? {
        if (tabDataLoader.songsFromNewestAlbums()) {
            val pager = songsRefreshPager ?: tabDataLoader.newestAlbumSongsPager().also { songsRefreshPager = it }
            return runSuspendCatching { pager.next() }
                .onSuccess { firstPage ->
                    if (songsRefreshPager === pager) songsRefreshPager = null
                    if (!isCurrent()) return@onSuccess
                    val tracks = firstPage.applySongsOverrides(
                        repository.favoriteOverrides.value,
                        tabDataLoader.songsAreLikedSongs(),
                    )
                    tabDataLoader.applyRefreshedSongsPage(pager, tracks)
                }
                .exceptionOrNull()
        }
        return runSuspendCatching {
            val songs = if (Capability.LIBRARY_SONGS in repository.currentCapabilities()) {
                tabDataLoader.readLibrarySongs()
            } else {
                repository.getRandomSongs(size = 50)
            }
            songs.applySongsOverrides(repository.favoriteOverrides.value, tabDataLoader.songsAreLikedSongs())
        }
            .onSuccess { songs ->
                if (isCurrent()) tabDataLoader.updateCachedSongs(songs)
            }
            .exceptionOrNull()
    }

    private fun observeFavoriteOverrides() {
        scope.launch {
            var previous: Map<MediaId, Boolean>? = null
            repository.favoriteOverrides.collectLatest { overrides ->
                val changed = previous != null && previous != overrides
                previous = overrides
                onApplyFavoriteOverrides(overrides, tabDataLoader.songsAreLikedSongs())
                val current = uiState.value as? LibraryUiState.Content ?: return@collectLatest
                if (changed && tabDataLoader.favoritesAreLibrary()) {
                    rereadCachedLibrary(overrides)
                }
                if (current.selectedTab == LibraryTab.Favorites) {
                    val generation = tabDataLoader.libraryDataGeneration
                    val profileId = repository.currentProfileId()
                    runSuspendCatching {
                        repository.getStarred().applyFavoriteOverrides(overrides)
                    }.onSuccess { favorites ->
                        if (!tabDataLoader.isDataLoadCurrent(generation, profileId)) return@onSuccess
                        tabDataLoader.updateCachedFavorites(favorites)
                    }
                }
            }
        }
    }

    /** Re-reads cached liked Songs and followed Artists on favorites-are-library providers (Spotify). */
    private suspend fun rereadCachedLibrary(overrides: Map<MediaId, Boolean>) {
        val generation = tabDataLoader.libraryDataGeneration
        val profileId = repository.currentProfileId()
        runSuspendCatching {
            val songs = tabDataLoader.cachedSongs?.takeIf { tabDataLoader.songsAreLikedSongs() }?.let {
                repository.readCachedLikedSongs(size = LibraryTabDataLoader.LIBRARY_SONGS_SIZE)
                    ?.applySongsOverrides(overrides, tabDataLoader.songsAreLikedSongs())
            }
            val artists = tabDataLoader.cachedArtists?.let {
                repository.readCachedFollowedArtists()?.flatMap(ArtistIndex::artists)
            }
            songs to artists
        }.onSuccess { (songs, artists) ->
            if (!tabDataLoader.isDataLoadCurrent(generation, profileId)) return
            if (songs != null) tabDataLoader.updateCachedSongs(songs)
            if (artists != null) tabDataLoader.updateCachedArtists(artists)
        }
    }

    private fun observeProfileChanges() {
        var previousProfileId = repository.currentProfileId()
        scope.launch {
            repository.currentProfileIdFlow.distinctUntilChanged().collectLatest { profileId ->
                if (profileId != previousProfileId) {
                    previousProfileId = profileId
                    tabDataLoader.resetPlaylistsByYou()
                    onProfileChanged()
                    tabDataLoader.reloadLibrary()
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
        // The first sync is what the load itself is waiting for: it reads the mirror next.
        if (current.accountReady) rereadAfterSpotifySync(current)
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
                if (gone.isNotEmpty()) tabDataLoader.removeDeletedPlaylists(gone)
                if (gone.isEmpty() && hiddenBefore == state.pendingFor(profileId)) return@collect
                tabDataLoader.publishLists()
            }
        }
    }

    private fun rereadAfterSpotifySync(current: LibraryUiState.Content) {
        val generation = tabDataLoader.bumpDataGeneration()
        val profileId = repository.currentProfileId()
        val rereadsPlaylists = tabDataLoader.cachedPlaylists != null
        val rereadsFavorites = tabDataLoader.cachedFavorites != null
        rereadAfterLibraryChange(current)
        if (!rereadsPlaylists && !rereadsFavorites) return
        scope.launch {
            if (rereadsPlaylists) {
                runSuspendCatching { tabDataLoader.loadPlaylists() }.onSuccess { playlists ->
                    if (!tabDataLoader.isDataLoadCurrent(generation, profileId)) return@onSuccess
                    tabDataLoader.onPlaylistsLoaded(playlists)
                }
            }
            if (rereadsFavorites) {
                runSuspendCatching { repository.getStarred() }.onSuccess { favorites ->
                    if (!tabDataLoader.isDataLoadCurrent(generation, profileId)) return@onSuccess
                    tabDataLoader.updateCachedFavorites(
                        favorites.applyFavoriteOverrides(repository.favoriteOverrides.value),
                    )
                }
            }
        }
    }

    private fun rereadForLibraryRevision() {
        val current = uiState.value as? LibraryUiState.Content
        tabDataLoader.bumpDataGeneration()
        if (current?.accountReady != true) {
            tabDataLoader.reloadFromColdState()
        } else {
            rereadAfterLibraryChange(current)
        }
    }

    private fun rereadAfterLibraryChange(current: LibraryUiState.Content) {
        val generation = tabDataLoader.libraryDataGeneration
        val profileId = repository.currentProfileId()
        fun isCurrent(): Boolean = tabDataLoader.isDataLoadCurrent(generation, profileId)
        tabDataLoader.publishLists()
        tabDataLoader.resetLoadingSongsMore()
        if (tabDataLoader.cachedAlbums != null) tabDataLoader.rereadAlbums()
        val rereadsSongs = tabDataLoader.cachedSongs != null && !tabDataLoader.hasActiveSongsPager &&
            Capability.LIBRARY_SONGS in repository.currentCapabilities()
        val rereadsArtists = tabDataLoader.cachedArtists != null
        libraryRefreshJob = scope.launch {
            coroutineScope {
                if (rereadsArtists) {
                    launch {
                        runSuspendCatching { tabDataLoader.loadArtistsFlat() }.onSuccess { artists ->
                            if (!isCurrent()) return@onSuccess
                            tabDataLoader.updateCachedArtists(artists)
                        }
                    }
                }
                if (rereadsSongs) {
                    launch {
                        runSuspendCatching {
                            tabDataLoader.readLibrarySongs().applySongsOverrides(
                                repository.favoriteOverrides.value,
                                tabDataLoader.songsAreLikedSongs(),
                            )
                        }.onSuccess { songs ->
                            if (!isCurrent()) return@onSuccess
                            tabDataLoader.updateCachedSongs(songs)
                        }
                    }
                }
            }
        }
        tabDataLoader.ensureSelectedTabLoaded()
        if (current.searchQuery.isNotBlank() &&
            (current.searchScope == LibrarySearchScope.CurrentLibrary || current.isSearching)
        ) {
            retrySearch()
        }
    }

    private suspend fun rereadSavedAlbums() {
        if (!tabDataLoader.isSpotifyProvider()) return
        val generation = tabDataLoader.libraryDataGeneration
        val profileId = repository.currentProfileId()
        val albums = runSuspendCatching { repository.getSpotifyLocalSearchSnapshot()?.albums }.getOrNull() ?: return
        if (!tabDataLoader.isDataLoadCurrent(generation, profileId)) return
        if (tabDataLoader.cachedAlbums != null) tabDataLoader.updateCachedAlbums(albums)
        val current = uiState.value as? LibraryUiState.Content ?: return
        if (current.searchQuery.isNotBlank() && current.searchScope == LibrarySearchScope.CurrentLibrary) {
            retrySearch()
        }
    }

    private inline fun updateContent(
        transform: LibraryUiState.Content.() -> LibraryUiState.Content,
    ) {
        val current = uiState.value as? LibraryUiState.Content ?: return
        uiState.value = current.transform()
    }
}
