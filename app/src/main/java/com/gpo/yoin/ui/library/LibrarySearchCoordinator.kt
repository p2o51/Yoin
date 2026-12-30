package com.gpo.yoin.ui.library

import android.util.Log
import com.gpo.yoin.R
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInMatcher
import com.gpo.yoin.data.openin.OpenInRouting
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.search.MemorySearchSource
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.spotify.SpotifyLibrarySyncCoordinator
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.search.MemoryAttachment
import com.gpo.yoin.shared.search.MemorySearchMatches
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Coordinates Library search execution, debounce/latest-wins cancellation, scoped catalog and
 * saved-library matching, pasted music-link resolution, local memory search, and result paging.
 *
 * Every query update writes to [searchRequestFlow], where `debounce` + `collectLatest` guarantees
 * that newer typing, scope changes, or explicit submissions cancel any in-flight search. Explicit
 * retries and IME submissions bump `attempt` so identical `(query, scope)` pairs re-fire across
 * `StateFlow` equality checks.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
internal class LibrarySearchCoordinator(
    private val scope: CoroutineScope,
    private val repository: YoinRepository,
    private val uiState: MutableStateFlow<LibraryUiState>,
    private val messages: MutableSharedFlow<String>,
    private val copyResolver: LibraryCopyResolver,
    private val memorySearch: MemorySearchSource?,
    private val musicLinkLookup: MusicLinkLookup?,
    private val currentDataGeneration: () -> Long,
    private val isDataLoadCurrent: (generation: Long, profileId: String?) -> Boolean,
    private val cachedArtists: () -> List<Artist>?,
    private val cachedFavorites: () -> Starred?,
    private val cachedPlaylists: () -> List<Playlist>?,
    private val visiblePlaylists: (List<Playlist>) -> List<Playlist>,
    // Another account's search (YOI-146); null where none can be read (tests, previews).
    private val searchAccounts: LibrarySearchAccounts? = null,
    // A link search can't open itself; null where nothing offers it (tests, previews).
    private val offerLink: LibraryLinkOffer? = null,
    private val debounceMs: Long = SEARCH_DEBOUNCE_MS,
) {
    private val _searchNavigations = Channel<LibrarySearchNavigation>(Channel.BUFFERED)
    val searchNavigations: Flow<LibrarySearchNavigation> = _searchNavigations.receiveAsFlow()

    private val searchRequestFlow = MutableStateFlow(
        LibrarySearchRequest("", LibrarySearchScope.CurrentLibrary),
    )

    private var searchMoreJob: Job? = null
    private var pendingSearchShortcut: QueuedSearchShortcut? = null
    private var activeSearchMatchHint: OpenInSearchHint? = null
    private var loadedProfileId: String? = null
    private var searchFocusRequestCounter = 0L
    private var searchHideKeyboardRequestCounter = 0L
    private var searchLinkRewriteCounter = 0L
    private var searchAttemptCounter = 0
    private var searchAccountJob: Job? = null

    /** Another account the search looks in (YOI-146), or null for the account in use. */
    private fun searchAccount(): LibrarySearchAccount? = (uiState.value as? LibraryUiState.Content)?.searchAccount

    /** What the searched account's service can do: the picked account's, else the one in use's. */
    private fun searchCapabilities() = searchAccount()?.capabilities ?: repository.currentCapabilities()

    /** A request for [query] in [scope], in the account searched now. */
    private fun searchRequest(
        query: String,
        scope: LibrarySearchScope,
        attempt: Int = 0,
        immediate: Boolean = false,
    ) = LibrarySearchRequest(query, scope, attempt, immediate, accountId = searchAccount()?.id)

    fun start() {
        observeSearch()
        observeProviderSearchAvailability()
        observeSearchLibraryMembership()
    }

    fun resetForReload() {
        searchMoreJob?.cancel()
        val currentProfile = repository.currentProfileId()
        if (pendingSearchShortcut?.profileId != null && pendingSearchShortcut?.profileId != currentProfile) {
            pendingSearchShortcut = null
        }
        activeSearchMatchHint = null
        loadedProfileId = null
        searchAccountJob?.cancel()
        updateContent { copy(searchAccount = null) }
        searchAttemptCounter += 1
        searchRequestFlow.value = LibrarySearchRequest(
            "",
            LibrarySearchScope.CurrentLibrary,
            searchAttemptCounter,
        )
    }

    fun cancelSearchPaging() {
        searchMoreJob?.cancel()
    }

    fun consumePendingShortcut(): PendingSearchShortcut {
        val profileId = repository.currentProfileId()
        loadedProfileId = profileId
        val pending = pendingSearchShortcut?.takeIf { it.profileId == null || it.profileId == profileId }
        if (pending != null) pendingSearchShortcut = null
        val scope = pending?.scope?.let(::normaliseSearchScope) ?: LibrarySearchScope.CurrentLibrary
        val query = pending?.query.orEmpty()
        activeSearchMatchHint = pending?.metadata?.takeIf { query.isNotBlank() }?.let {
            OpenInSearchHint(query, it)
        }
        return PendingSearchShortcut(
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

    fun dispatchInitialSearch(shortcut: PendingSearchShortcut) {
        searchRequestFlow.value = searchRequest(
            query = shortcut.query,
            scope = shortcut.scope,
            immediate = shortcut.query.isNotBlank(),
        )
    }

    fun showLibraryHome() {
        pendingSearchShortcut = null
        activeSearchMatchHint = null
        searchAccountJob?.cancel()
        searchRequestFlow.value = LibrarySearchRequest("", LibrarySearchScope.CurrentLibrary)
        updateContent {
            copy(
                searchAccount = null,
                searchScope = LibrarySearchScope.CurrentLibrary,
                searchQuery = "",
                searchResults = null,
                isSearching = false,
                searchError = null,
                searchFilter = LibrarySearchFilter.All,
                // Reset one-shot focus trigger so remounting Library does not reopen Search.
                searchFocusRequestId = 0L,
                searchHideKeyboardRequestId = 0L,
                searchPinnedBest = null,
                searchPinnedRelevantKeys = emptySet(),
                searchUnresolvedUrl = null,
            ).withSearchFilters(searchCapabilities())
        }
    }

    /**
     * Opens Search in [scope], empty or already searching [query]. When [targetProfileId] is set
     * and Library has not finished switching to that profile yet, or the account isn't up at all
     * ([LibraryUiState.Content.accountReady]), holds the request until [consumePendingShortcut] applies it.
     */
    fun openSearchShortcut(
        scope: LibrarySearchScope,
        query: String = "",
        targetProfileId: String? = null,
        matchMetadata: MusicLinkMetadata? = null,
        unresolvedUrl: String? = null,
    ) {
        val safeUnresolvedUrl = unresolvedUrl?.takeIf { query.isBlank() }
        val current = uiState.value as? LibraryUiState.Content
        val waitingForTargetProfile = targetProfileId != null &&
            (loadedProfileId != targetProfileId || repository.currentProfileId() != targetProfileId)
        if (current?.accountReady != true || waitingForTargetProfile) {
            pendingSearchShortcut = QueuedSearchShortcut(
                profileId = targetProfileId,
                scope = scope,
                query = query,
                metadata = matchMetadata,
                unresolvedUrl = safeUnresolvedUrl,
            )
            return
        }
        pendingSearchShortcut = null
        val effectiveScope = normaliseSearchScope(scope)
        activeSearchMatchHint = matchMetadata?.takeIf { query.isNotBlank() }?.let {
            OpenInSearchHint(query, it)
        }
        searchAttemptCounter += 1
        searchRequestFlow.value = searchRequest(
            query = query,
            scope = effectiveScope,
            attempt = searchAttemptCounter,
            immediate = query.isNotBlank(),
        )
        uiState.value = current.copy(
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
        ).withSearchFilters(searchCapabilities())
    }

    fun selectSearchScope(scope: LibrarySearchScope) {
        val current = uiState.value as? LibraryUiState.Content ?: return
        val effectiveScope = normaliseSearchScope(scope)
        if (current.searchScope == effectiveScope) return

        uiState.value = current.copy(
            searchScope = effectiveScope,
            searchResults = null,
            isSearching = current.searchQuery.isNotBlank(),
            searchError = null,
            searchUnresolvedUrl = null,
        ).withSearchFilters(searchCapabilities())
        searchRequestFlow.value = searchRequest(current.searchQuery, effectiveScope, attempt = nextSearchAttempt())
    }

    /** Narrows displayed search results to [filter] when offered in the active scope. */
    fun selectSearchFilter(filter: LibrarySearchFilter) {
        updateContent {
            if (filter == searchFilter || filter !in availableSearchFilters) this else copy(searchFilter = filter)
        }
    }

    fun search(query: String) {
        val scope = (uiState.value as? LibraryUiState.Content)
            ?.searchScope
            ?.let(::normaliseSearchScope)
            ?: LibrarySearchScope.CurrentLibrary
        if (activeSearchMatchHint?.query != query) activeSearchMatchHint = null
        val before = uiState.value as? LibraryUiState.Content
        val typed = before != null && before.searchQuery != query
        // Typed back to the words the rows on show answer: nothing to wait for.
        val answered = before?.searchResults != null && before.searchResultsQuery == query
        updateContent {
            if (searchQuery == query) {
                this
            } else {
                copy(
                    searchQuery = query,
                    searchResults = searchResults.takeIf { query.isNotBlank() },
                    // A new search starts from an empty page, not from the last one's notes.
                    searchMemories = if (query.isBlank()) MemorySearchMatches.Empty else searchMemories,
                    searchMemoriesQuery = if (query.isBlank()) "" else searchMemoriesQuery,
                    isSearching = query.isNotBlank() && !answered,
                    searchError = null,
                    searchLinkRewrite = null,
                    searchUnresolvedUrl = if (query.isNotBlank()) null else searchUnresolvedUrl,
                )
            }
        }
        val currentRequest = searchRequestFlow.value
        if (!typed && currentRequest.query == query && currentRequest.scope == scope) return
        // Unanswered words are asked again even if they were the last ones asked: cleared and retyped, or edited
        // and restored after a failure, before the typing pause is over.
        searchRequestFlow.value = searchRequest(query, scope, attempt = if (answered) 0 else nextSearchAttempt())
    }

    /**
     * Runs [query] immediately on IME Search / Enter, bypassing typing debounce so pasted links
     * or text containing a music link are recognized right away.
     */
    fun submitSearch(query: String) {
        val scope = (uiState.value as? LibraryUiState.Content)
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
        searchRequestFlow.value = searchRequest(
            query = query,
            scope = scope,
            attempt = searchAttemptCounter,
            immediate = true,
        )
    }

    fun clearSearch() {
        val scope = (uiState.value as? LibraryUiState.Content)
            ?.searchScope
            ?.let(::normaliseSearchScope)
            ?: LibrarySearchScope.CurrentLibrary
        pendingSearchShortcut = null
        activeSearchMatchHint = null
        searchAccountJob?.cancel()
        searchRequestFlow.value = LibrarySearchRequest("", scope)
        searchMoreJob?.cancel()
        updateContent {
            copy(
                searchAccount = null,
                searchQuery = "",
                searchResults = null,
                isSearching = false,
                searchError = null,
                searchLinkRewrite = null,
                searchFilter = LibrarySearchFilter.All,
                searchPaging = emptyMap(),
                searchMemories = MemorySearchMatches.Empty,
                searchMemoriesQuery = "",
                searchFocusRequestId = 0L,
                searchHideKeyboardRequestId = 0L,
                searchPinnedBest = null,
                searchPinnedRelevantKeys = emptySet(),
                searchUnresolvedUrl = null,
            )
        }
    }

    /**
     * Loads the next page for the active typed search filter when the provider reports more
     * results. Only one paging read runs at a time; starting a new search cancels it.
     */
    fun loadMoreSearchResults() {
        val current = uiState.value as? LibraryUiState.Content ?: return
        // The rows on show are another query's, or being read again: their next page would join the wrong ones.
        if (current.isSearching || current.searchResultsQuery != current.searchQuery) return
        val filter = current.searchFilter
        val type = filter.resultType ?: return
        val results = current.searchResults ?: return
        val more = searchMoreFor(results, filter, current.searchPaging)
        if (more != LibrarySongsMore.Available && more != LibrarySongsMore.Failed) return
        val query = current.searchQuery
        val scope = current.searchScope
        val generation = currentDataGeneration()
        val profileId = repository.currentProfileId()
        val account = current.searchAccount
        fun LibraryUiState.Content.answers(): Boolean =
            searchQuery == query && searchScope == scope && searchAccount?.id == account?.id
        updateContent { copy(searchPaging = searchPaging + (type to LibrarySongsMore.Loading)) }
        searchMoreJob = this.scope.launch {
            try {
                val page = if (account != null) {
                    checkNotNull(searchAccounts).searchMore(account, query, type, offset = results.countOf(type))
                } else {
                    repository.searchMore(query, type, offset = results.countOf(type))
                        .applyFavoriteOverrides(repository.favoriteOverrides.value)
                }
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
                    updateContent {
                        val stillLoading = searchPaging[type] == LibrarySongsMore.Loading
                        if (stillLoading) copy(searchPaging = searchPaging - type) else this
                    }
                    throw e
                }
                if (!isDataLoadCurrent(generation, profileId)) return@launch
                updateContent {
                    if (answers()) copy(searchPaging = searchPaging + (type to LibrarySongsMore.Failed)) else this
                }
            }
        }
    }

    /** Re-runs the current non-blank query after a failed search or underlying library update. */
    fun retrySearch() {
        val current = uiState.value as? LibraryUiState.Content ?: return
        if (current.searchQuery.isBlank()) return
        updateContent { copy(isSearching = true, searchError = null) }
        searchAttemptCounter += 1
        searchRequestFlow.value = searchRequest(
            query = current.searchQuery,
            scope = normaliseSearchScope(current.searchScope),
            attempt = searchAttemptCounter,
        )
    }

    fun canSearchCatalog(providerId: String): Boolean {
        val account = searchAccount()
        if (account != null) return account.providerId == providerId && Capability.CATALOG_SEARCH in account.capabilities
        return repository.currentProviderId() == providerId &&
            Capability.CATALOG_SEARCH in repository.currentCapabilities()
    }

    /**
     * Searches [profileId]'s account from now on, the app staying on the account in use (YOI-146); the account in
     * use (or null) searches that one again. The query, if any, runs again there. An account whose source can't be
     * read stays unpicked, with the search's failure line.
     */
    fun selectSearchAccount(profileId: String?) {
        val target = profileId?.takeIf { it != repository.currentProfileId() }
        searchAccountJob?.cancel()
        if (target == null) {
            if (searchAccount() != null) applySearchAccount(null)
            return
        }
        if (searchAccount()?.id == target) return
        val accounts = searchAccounts ?: return
        searchAccountJob = scope.launch {
            val account = runSuspendCatching { accounts.describe(target) }.getOrNull()
            if (account == null) {
                messages.tryEmit(copyResolver.shown(R.string.library_error_search_snackbar, "Search failed"))
                return@launch
            }
            applySearchAccount(account)
        }
    }

    /** Leaves the picked account without searching again: the search is over (a switch to it is starting). */
    fun forgetSearchAccount() {
        searchAccountJob?.cancel()
        updateContent { if (searchAccount == null) this else copy(searchAccount = null) }
    }

    private fun applySearchAccount(account: LibrarySearchAccount?) {
        val current = uiState.value as? LibraryUiState.Content ?: return
        searchMoreJob?.cancel()
        uiState.value = current.copy(searchAccount = account)
        // Scope and chips follow the account searched now (its service's catalog, its playlists).
        updateContent {
            copy(
                searchScope = normaliseSearchScope(searchScope),
                searchResults = null,
                isSearching = searchQuery.isNotBlank(),
                searchError = null,
                searchPaging = emptyMap(),
                searchPinnedBest = null,
                searchPinnedRelevantKeys = emptySet(),
                searchMemoryAttachments = emptyMap(),
            ).withSearchFilters(searchCapabilities())
        }
        val shown = uiState.value as? LibraryUiState.Content ?: return
        searchAttemptCounter += 1
        searchRequestFlow.value = searchRequest(
            query = shown.searchQuery,
            scope = shown.searchScope,
            attempt = searchAttemptCounter,
            immediate = true,
        )
    }

    fun normaliseSearchScope(scope: LibrarySearchScope): LibrarySearchScope = when (scope) {
        LibrarySearchScope.CurrentLibrary -> scope
        LibrarySearchScope.SpotifyGlobal -> scope.takeIf { canSearchCatalog(MediaId.PROVIDER_SPOTIFY) }
            ?: LibrarySearchScope.CurrentLibrary
        LibrarySearchScope.AppleMusicGlobal -> scope.takeIf { canSearchCatalog(MediaId.PROVIDER_APPLE_MUSIC) }
            ?: LibrarySearchScope.CurrentLibrary
    }

    private fun observeSearch() {
        scope.launch {
            searchRequestFlow
                .debounce { request -> if (request.immediate) 0L else debounceMs }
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
                                searchMemoriesQuery = "",
                                searchMemoryAttachments = emptyMap(),
                            )
                        }
                        return@collectLatest
                    }

                    awaitAccount()
                    val generation = currentDataGeneration()
                    val profileId = repository.currentProfileId()
                    // The account searched: another one picked on the surface's avatar, else the one in use.
                    val account = searchAccount()?.takeIf { it.id == request.accountId }
                    if (request.accountId != null && account == null) return@collectLatest
                    val searchedProfileId = account?.id ?: profileId
                    searchMoreJob?.cancel()
                    updateContent {
                        copy(
                            isSearching = true,
                            searchError = null,
                            searchPaging = emptyMap(),
                            searchProfileId = searchedProfileId,
                        )
                    }
                    if (handleMusicLinkSearch(query, request, generation, profileId)) {
                        return@collectLatest
                    }
                    // Local ledger hits publish before the remote search finishes.
                    val memories = searchMemories(query, searchedProfileId)
                    updateContent { if (searchQuery == query) withMemories(memories) else this }
                    runSuspendCatching {
                        if (account != null) {
                            searchAccountWithScope(account, query, request.scope)
                        } else {
                            searchWithScope(query, request.scope)
                                .applyFavoriteOverrides(repository.favoriteOverrides.value)
                        }
                    }.onSuccess { rawResults ->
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
                                val extraTracks = runSuspendCatching {
                                    if (account != null) {
                                        searchAccountWithScope(account, titleFallback, request.scope).tracks
                                    } else {
                                        searchWithScope(titleFallback, request.scope)
                                            .applyFavoriteOverrides(repository.favoriteOverrides.value)
                                            .tracks
                                    }
                                }.getOrElse { emptyList() }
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
                        val attachments = memoryAttachments(results.albums, searchedProfileId)
                        updateContent {
                            if (
                                searchQuery != query ||
                                searchScope != normaliseSearchScope(request.scope) ||
                                searchAccount?.id != request.accountId
                            ) {
                                this
                            } else {
                                copy(
                                    searchResults = results,
                                    searchResultsQuery = query,
                                    searchResultsMemories = null,
                                    isSearching = false,
                                    searchError = null,
                                    searchMemoryAttachments = attachments,
                                    searchPinnedBest = ranking.pinnedBest,
                                    searchPinnedRelevantKeys = ranking.relevantKeys,
                                )
                            }
                        }
                        // The words of another service's song or album found nothing: the link itself is offered, once.
                        val link = hint?.link
                        if (link != null && results.isEmpty && memories.isEmpty) {
                            activeSearchMatchHint = OpenInSearchHint(query, hint.metadata)
                            offerMusicLink(link, query, normaliseSearchScope(request.scope))
                        }
                    }.onFailure { error ->
                        if (!isDataLoadCurrent(generation, profileId)) return@collectLatest
                        messages.tryEmit(
                            copyResolver.snackbarOr(error, R.string.library_error_search_snackbar, "Search failed"),
                        )
                        // Null results paired with searchError distinguish failure from zero matches.
                        updateContent {
                            if (
                                searchQuery != query ||
                                searchScope != normaliseSearchScope(request.scope) ||
                                searchAccount?.id != request.accountId
                            ) {
                                this
                            } else {
                                copy(
                                    searchResults = null,
                                    isSearching = false,
                                    searchError = copyResolver.searchFailure(error),
                                )
                            }
                        }
                    }
                }
        }
    }

    /** Typed before the account is up: it is asked once it is, or once it is plain that none is coming. */
    private suspend fun awaitAccount() {
        uiState.first { state ->
            state !is LibraryUiState.Content || state.accountReady || state.listsFailure != null
        }
    }

    /**
     * Recognizes a pasted Spotify or Apple Music URL:
     * - Same-service URLs navigate directly to the album, artist, playlist, or track's album.
     * - Another service's song or album rewrites the query via CAS to extracted keywords (or offline
     *   URL slugs) and triggers an immediate search; what that can't find is offered then.
     * - Any other link (a playlist, an artist, one with no words, one its own service can't open) is
     *   offered as the Open in Yoin card offers a copied one ([offerLink]), or searched by its words
     *   where it can't be (its service is turned off).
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
        val effectiveScope = normaliseSearchScope(request.scope)
        val resolved = runSuspendCatching { musicLinkLookup?.resolve(parsed) }.getOrNull()
            ?: parsed.takeUnless { it.needsRedirectResolution }
            ?: return offerMusicLink(parsed, query, effectiveScope)
        if (!isDataLoadCurrent(generation, profileId)) return true

        val searchProvider = when (effectiveScope) {
            LibrarySearchScope.SpotifyGlobal -> MediaId.PROVIDER_SPOTIFY
            LibrarySearchScope.AppleMusicGlobal -> MediaId.PROVIDER_APPLE_MUSIC
            LibrarySearchScope.CurrentLibrary -> searchAccount()?.providerId ?: repository.currentProviderId()
        }
        val linkProvider = OpenInRouting.providerOf(resolved.service)

        val ownService = linkProvider != null && searchProvider == linkProvider
        if (linkProvider != null && ownService) {
            val navigation = resolveDirectSearchNavigation(linkProvider, resolved)
            if (!isDataLoadCurrent(generation, profileId)) return true
            if (navigation != null) {
                if (clearSearchIfCurrent(query, effectiveScope)) {
                    _searchNavigations.trySend(navigation)
                }
                return true
            }
        }

        val searched = !ownService && (resolved.kind == YoinMusicLinkKind.Track || resolved.kind == YoinMusicLinkKind.Album)
        if (!searched && offerMusicLink(resolved, query, effectiveScope)) return true
        val metadata = runSuspendCatching { musicLinkLookup?.metadata(resolved) }.getOrNull()
        if (!isDataLoadCurrent(generation, profileId)) return true
        val keyword = OpenInMatcher.searchKeyword(metadata) ?: OpenInMatcher.offlineKeywordFromLink(resolved)
        if (keyword == null) {
            return offerMusicLink(resolved, query, effectiveScope) || !isSearchQueryCurrent(query, effectiveScope)
        }
        val targetScope = if (effectiveScope == LibrarySearchScope.CurrentLibrary) {
            preferredCatalogScope() ?: effectiveScope
        } else {
            effectiveScope
        }
        activeSearchMatchHint = OpenInSearchHint(keyword, metadata, link = resolved)
        if (!replaceSearchQueryIfCurrent(query, effectiveScope, keyword, targetScope)) return true
        searchRequestFlow.value = searchRequest(
            query = keyword,
            scope = targetScope,
            attempt = request.attempt,
            immediate = true,
        )
        return true
    }

    /**
     * Offers [link], which [query] is or was made of, and waits for the choice on what [query] has found (for the link
     * itself: an empty page), the keyboard out of its way; false when it isn't offered.
     */
    private suspend fun offerMusicLink(link: YoinMusicLink, query: String, scope: LibrarySearchScope): Boolean {
        val offer = offerLink ?: return false
        if (!isSearchQueryCurrent(query, scope)) return true
        if (!offer.offer(link, query, searchAccount()?.id)) return false
        updateContent {
            if (searchQuery != query) return@updateContent this
            copy(
                searchResults = searchResults.takeIf { searchResultsQuery == query },
                isSearching = false,
                searchError = null,
                searchMemories = MemorySearchMatches.Empty,
                searchMemoriesQuery = query,
                searchHideKeyboardRequestId = nextSearchHideKeyboardRequestId(),
            )
        }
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
            val track = runSuspendCatching { repository.getTrack(MediaId(provider, link.id)) }.getOrNull()
            track?.albumId?.let { albumId -> LibrarySearchNavigation.OpenAlbum(albumId, focusTrackId = track.id) }
        }
        YoinMusicLinkKind.ShortLink -> null
    }

    private fun isSearchQueryCurrent(expectedQuery: String, expectedScope: LibrarySearchScope): Boolean {
        val current = uiState.value as? LibraryUiState.Content ?: return false
        return current.searchQuery == expectedQuery && normaliseSearchScope(current.searchScope) == expectedScope
    }

    private fun replaceSearchQueryIfCurrent(
        expectedQuery: String,
        expectedScope: LibrarySearchScope,
        replacement: String,
        targetScope: LibrarySearchScope = expectedScope,
    ): Boolean {
        while (true) {
            val current = uiState.value as? LibraryUiState.Content ?: return false
            if (current.searchQuery != expectedQuery || normaliseSearchScope(current.searchScope) != expectedScope) {
                return false
            }
            val rewriteId = searchLinkRewriteCounter + 1L
            val effectiveTargetScope = normaliseSearchScope(targetScope)
            val next = current.copy(
                searchQuery = replacement,
                searchScope = effectiveTargetScope,
                searchError = null,
                searchLinkRewrite = if (expectedQuery == replacement) {
                    null
                } else {
                    SearchLinkRewrite(rewriteId, expectedQuery, replacement)
                },
                searchHideKeyboardRequestId = nextSearchHideKeyboardRequestId(),
                searchPinnedBest = null,
                searchPinnedRelevantKeys = emptySet(),
            ).withSearchFilters(searchCapabilities())
            if (uiState.compareAndSet(current, next)) {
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
            val current = uiState.value as? LibraryUiState.Content ?: return false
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
            if (uiState.compareAndSet(current, next)) {
                searchRequestFlow.value = searchRequest("", expectedScope)
                searchMoreJob?.cancel()
                return true
            }
        }
    }

    private suspend fun searchMemories(query: String, profileId: String?): MemorySearchMatches {
        val source = memorySearch ?: return MemorySearchMatches.Empty
        return runSuspendCatching { source.search(query, profileId) }.getOrElse { error ->
            Log.w(TAG, "Memory search failed", error)
            MemorySearchMatches.Empty
        }
    }

    private suspend fun memoryAttachments(albums: List<Album>, profileId: String?): Map<MediaId, MemoryAttachment> {
        val source = memorySearch ?: return emptyMap()
        return runSuspendCatching { source.attachments(albums, profileId) }.getOrElse { error ->
            Log.w(TAG, "Memory attachments failed", error)
            emptyMap()
        }
    }

    private suspend fun searchWithScope(
        query: String,
        scope: LibrarySearchScope,
    ): SearchResults = when (normaliseSearchScope(scope)) {
        LibrarySearchScope.SpotifyGlobal, LibrarySearchScope.AppleMusicGlobal -> repository.search(query)
        LibrarySearchScope.CurrentLibrary -> {
            if (repository.currentProviderId() == MediaId.PROVIDER_SPOTIFY) {
                searchSpotifySavedLibrary(query)
            } else {
                repository.searchCurrentLibrary(query).withLoadedArtistPortraits()
            }
        }
    }

    /** Backfills missing search artist portraits from the already-loaded Artists list without extra calls. */
    private fun SearchResults.withLoadedArtistPortraits(): SearchResults {
        if (artists.none { it.coverArt == null }) return this
        val portraits = cachedArtists().orEmpty()
            .mapNotNull { artist -> artist.coverArt?.let { artist.id to it } }
            .toMap()
        if (portraits.isEmpty()) return this
        return copy(
            artists = artists.map { artist ->
                val portrait = portraits[artist.id]
                if (artist.coverArt == null && portrait != null) artist.copy(coverArt = portrait) else artist
            },
        )
    }

    /**
     * [account]'s results (YOI-146): its service's catalog, or its own library — a Spotify account's as synced to
     * this device (nothing where it never was), any other's through its borrowed source.
     */
    private suspend fun searchAccountWithScope(
        account: LibrarySearchAccount,
        query: String,
        scope: LibrarySearchScope,
    ): SearchResults {
        val accounts = checkNotNull(searchAccounts)
        return when (normaliseSearchScope(scope)) {
            LibrarySearchScope.SpotifyGlobal, LibrarySearchScope.AppleMusicGlobal ->
                accounts.search(account, query, catalog = true)
            LibrarySearchScope.CurrentLibrary -> if (account.providerId == MediaId.PROVIDER_SPOTIFY) {
                val snapshot = accounts.spotifySnapshot(account.id) ?: return SearchResults()
                snapshot.matching(query, favorites = snapshot.starred, playlists = snapshot.playlists)
            } else {
                accounts.search(account, query, catalog = false)
            }
        }
    }

    private suspend fun searchSpotifySavedLibrary(query: String): SearchResults {
        val snapshot = repository.getSpotifyLocalSearchSnapshot() ?: return SearchResults()
        val favorites = (cachedFavorites() ?: snapshot.starred)
            .applyFavoriteOverrides(repository.favoriteOverrides.value)
        return snapshot.matching(query, favorites, visiblePlaylists(cachedPlaylists() ?: snapshot.playlists))
    }

    /** What of a synced Spotify library — with [favorites] and [playlists] — holds [query]. */
    private fun SpotifyLibrarySyncCoordinator.SpotifyLocalSearchSnapshot.matching(
        query: String,
        favorites: Starred,
        playlists: List<Playlist>,
    ): SearchResults {
        val needle = query.normaliseForSearch()
        val snapshot = this
        val artists = snapshot.artists
            .plus(favorites.artists)
            .distinctBy(Artist::id)
        val albums = snapshot.albums
            .plus(favorites.albums)
            .distinctBy(Album::id)
        val songs = snapshot.tracks.ifEmpty { favorites.tracks }

        return SearchResults(
            artists = artists.filter { artist -> artist.matchesSearchToken(needle) },
            albums = albums.filter { album -> album.matchesSearchToken(needle) },
            tracks = songs.filter { track -> track.matchesSearchToken(needle) },
            playlists = playlists.filter { playlist -> playlist.matchesSearchToken(needle) },
        )
    }

    private fun observeProviderSearchAvailability() {
        scope.launch {
            combine(repository.activeProviderId, repository.capabilities) { providerId, capabilities ->
                providerId to capabilities
            }
                .distinctUntilChanged()
                .collectLatest { (providerId, capabilities) ->
                    val canSearchSpotifyCatalog = providerId == MediaId.PROVIDER_SPOTIFY &&
                        Capability.CATALOG_SEARCH in capabilities
                    val canSearchAppleMusicCatalog = providerId == MediaId.PROVIDER_APPLE_MUSIC &&
                        Capability.CATALOG_SEARCH in capabilities
                    val current = uiState.value as? LibraryUiState.Content
                        ?: return@collectLatest
                    val nextScope = normaliseSearchScope(current.searchScope)
                    val scopeChanged = nextScope != current.searchScope
                    uiState.value = current.copy(
                        canSearchSpotifyCatalog = canSearchSpotifyCatalog,
                        canSearchAppleMusicCatalog = canSearchAppleMusicCatalog,
                        searchScope = nextScope,
                        searchResults = current.searchResults.takeUnless { scopeChanged },
                        isSearching = if (scopeChanged) current.searchQuery.isNotBlank() else current.isSearching,
                        searchError = current.searchError.takeUnless { scopeChanged },
                    ).withSearchFilters(capabilities)
                    if (current.searchQuery.isNotBlank() && scopeChanged) {
                        searchRequestFlow.value =
                            searchRequest(current.searchQuery, nextScope, attempt = nextSearchAttempt())
                    }
                }
        }
    }

    private fun observeSearchLibraryMembership() {
        scope.launch {
            val requests = Semaphore(3)
            uiState.map { state ->
                (state as? LibraryUiState.Content)
                    // Another account's results add to nothing here (YOI-146).
                    ?.takeIf { it.canAddToLibrary && it.searchAccount == null }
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

    /** A number no request had: the same words and scope are searched again. */
    private fun nextSearchAttempt(): Int {
        searchAttemptCounter += 1
        return searchAttemptCounter
    }

    private fun nextSearchFocusRequestId(): Long {
        searchFocusRequestCounter += 1
        return searchFocusRequestCounter
    }

    private fun nextSearchHideKeyboardRequestId(): Long {
        searchHideKeyboardRequestCounter += 1
        return searchHideKeyboardRequestCounter
    }

    private inline fun updateContent(
        transform: LibraryUiState.Content.() -> LibraryUiState.Content,
    ) {
        val current = uiState.value as? LibraryUiState.Content ?: return
        uiState.value = current.transform()
    }

    companion object {
        private const val TAG = "LibrarySearchCoordinator"
        internal const val SEARCH_DEBOUNCE_MS = 300L
    }
}

/** Offers a link typed into search as [query], on the account searched (null: the one in use); false if it can't be. */
fun interface LibraryLinkOffer {
    suspend fun offer(link: YoinMusicLink, query: String, profileId: String?): Boolean
}

internal data class PendingSearchShortcut(
    val scope: LibrarySearchScope,
    val query: String,
    val focusRequestId: Long,
    val hideKeyboardRequestId: Long = 0L,
    val unresolvedUrl: String? = null,
)

private class QueuedSearchShortcut(
    val profileId: String?,
    val scope: LibrarySearchScope,
    val query: String,
    val metadata: MusicLinkMetadata?,
    val unresolvedUrl: String?,
)

private class OpenInSearchHint(
    val query: String,
    val metadata: MusicLinkMetadata?,
    /** The link [query] was made of, until it has been offered; null for words from elsewhere. */
    val link: YoinMusicLink? = null,
)

private data class LibrarySearchRequest(
    val query: String,
    val scope: LibrarySearchScope,
    /** Bumped by retry or explicit submit so identical query/scope pairs re-fire across StateFlow. */
    val attempt: Int = 0,
    val immediate: Boolean = false,
    /** The other account searched ([LibraryUiState.Content.searchAccount]); null: the account in use. */
    val accountId: String? = null,
)

/** [memories] answer the typed query; another query's rows still on show keep their own beside them. */
private fun LibraryUiState.Content.withMemories(memories: MemorySearchMatches): LibraryUiState.Content = copy(
    searchMemories = memories,
    searchMemoriesQuery = searchQuery,
    searchResultsMemories = when {
        searchResults == null || searchResultsQuery == searchQuery -> null
        else -> searchResultsMemories ?: searchMemories
    },
)

/** Re-derives the available search filter chips for this scope and normalizes the active filter. */
internal fun LibraryUiState.Content.withSearchFilters(capabilities: Set<Capability>): LibraryUiState.Content {
    val available = searchFiltersFor(capabilities, searchScope)
    return copy(availableSearchFilters = available, searchFilter = searchFilter.normalisedTo(available))
}
