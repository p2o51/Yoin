package com.gpo.yoin.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.home.HomeLayoutStore
import com.gpo.yoin.data.home.HomeSnapshotStore
import com.gpo.yoin.data.memory.AlbumMemoryCandidate
import com.gpo.yoin.data.memory.RediscoverSongSource
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.perf.YoinPerf
import com.gpo.yoin.shared.home.HomePersistAction
import com.gpo.yoin.shared.home.homePersistAction
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.StagedRevealLatch
import com.gpo.yoin.ui.library.PlaylistDeletions
import com.gpo.yoin.ui.memories.ResolvedMemoryTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Unidirectional data-flow orchestrator for the Home screen.
 *
 * Delegates tiered loading ([HomeFeedLoader]), disk snapshot caching ([HomeSnapshotCoordinator]),
 * Spotify portrait backfill ([HomeActivityPortraitFiller]), Jump Back In grid building
 * ([HomeWidgetGridBuilder]), and memory/Rediscover signals ([HomeRediscoverEngine]) to focused
 * collaborators while owning UI state publication, edit-mode freezing, and account-switch holds.
 */
class HomeViewModel(
    private val repository: YoinRepository,
    /** Active profile id exposed so the shell exits edit mode on account switch. */
    val activeProfileId: StateFlow<String?>,
    private val homeLayoutStore: HomeLayoutStore,
    private val homeEditHintStore: HomeEditHintStore = HomeEditHintStore.InMemory(),
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val rediscoverSongs: RediscoverSongSource = RediscoverSongSource.None,
    private val memoryTitle: suspend (AlbumMemoryCandidate) -> ResolvedMemoryTitle? = { null },
    private val configurationRevision: StateFlow<Long> = MutableStateFlow(0L),
    private val switchingState: StateFlow<ProfileManager.SwitchState> =
        MutableStateFlow(ProfileManager.SwitchState.Idle),
    private val snapshotStore: HomeSnapshotStore? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val jbiMemoryTurn: StateFlow<Long> = MutableStateFlow(0L),
    private val jbiHiddenStore: JbiHiddenStore = JbiHiddenStore.InMemory(),
    private val playlistRenames: Flow<YoinRepository.PlaylistRename> = emptyFlow(),
    private val playlistDeletions: StateFlow<PlaylistDeletions.State> = MutableStateFlow(PlaylistDeletions.State()),
) : ViewModel() {

    private val playlistMutations = HomePlaylistMutationTracker(playlistDeletions.value.lastSeq)
    private val perfTracker = HomePerfTracker()

    /** Home's first reveal has played: here, because Home itself is gone while Library shows. */
    val revealLatch = StagedRevealLatch()

    private val _uiState = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    // Account-switch Loading holds suppress motion pressure so avatar/card transitions stay smooth.
    private val _loadingReportsPressure = MutableStateFlow(true)
    val loadingReportsPressure: StateFlow<Boolean> = _loadingReportsPressure.asStateFlow()

    private var published: HomeUiState = HomeUiState.Loading
    private var publishedProfileId: String? = null
    private var switchTarget: String? = null

    // While edit mode is active, content updates queue in [frozenState] so the feed stays still.
    private var editing = false
    private var frozenState: HomeUiState? = null
    private var frozenProfileId: String? = null

    private var contentScopeKey: String? = null
    private val refreshRequests = MutableStateFlow(0)
    private var loadedScope: HomeScope? = null
    private var loadedSource: Any? = null
    private var activeLoad: HomeFeedLoader? = null
    private val layoutReadFor = MutableStateFlow<String?>(null)

    /** Resolves a source-relative cover id to a URL, refreshing whenever the active source changes. */
    val coverArtUrlBuilder: StateFlow<(String) -> String> = repository.activeProviderId
        .map { newCoverArtUrlBuilder() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, newCoverArtUrlBuilder())

    private val _homeLayout = MutableStateFlow(HomeLayout.Default)

    /** Active profile's Home section order and visibility, reconciled against the current catalog. */
    val homeLayout: StateFlow<HomeLayout> = _homeLayout.asStateFlow()

    private val seenSectionIds = MutableStateFlow(homeEditHintStore.seenSectionIds())

    /** Sections appended hidden to a customized layout that have not yet been shown in edit mode. */
    val unseenNewSections: StateFlow<Set<HomeSection>> =
        combine(homeLayout, seenSectionIds) { layout, seen -> unseenNewSectionsOf(layout, seen) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    private val snapshotCoordinator = HomeSnapshotCoordinator(
        scope = viewModelScope,
        snapshotStore = snapshotStore,
        homeLayoutStore = homeLayoutStore,
        currentProviderId = repository::currentProviderId,
        resolveCoverUrl = { ref, size -> repository.resolveCoverUrl(ref, size = size) },
        adoptLayout = ::adoptLayout,
        cache = processCache,
        ioDispatcher = ioDispatcher,
    )

    private val portraitFiller = HomeActivityPortraitFiller(
        fillPortraits = repository::fillSpotifyActivityArtistPortraits,
        matchesCurrentScope = ::matchesCurrentScope,
        contentOf = ::contentOf,
        isSnapshotEndpointFeed = snapshotCoordinator::isSnapshotEndpointFeed,
        onContentUpdated = ::keepAndEmit,
    )

    private val gridBuilder = HomeWidgetGridBuilder(
        repository = repository,
        activeProfileId = { activeProfileId.value },
        jbiHiddenStore = jbiHiddenStore,
        nowMillis = nowMillis,
        renamedPlaylistName = playlistMutations::renamedName,
        isPlaylistDeleted = playlistMutations::isDeleted,
    )

    private val rediscoverEngine = HomeRediscoverEngine(
        scope = viewModelScope,
        repository = repository,
        activeProfileId = { activeProfileId.value },
        nowMillis = nowMillis,
        rediscoverSongs = rediscoverSongs,
        memoryTitle = memoryTitle,
        jbiMemoryTurn = { jbiMemoryTurn.value },
        jbiHiddenStore = jbiHiddenStore,
        matchesCurrentScope = ::matchesCurrentScope,
    )

    private val feedDataSource = RepositoryHomeFeedDataSource(
        repository = repository,
        gridBuilder = gridBuilder,
        rediscoverEngine = rediscoverEngine,
        nowMillis = nowMillis,
        playlistDeleted = playlistMutations::isDeleted,
    )

    private val feedSink = object : HomeFeedSink {
        override fun matchesCurrentScope(providerId: String?, profileId: String?) =
            this@HomeViewModel.matchesCurrentScope(providerId, profileId)

        override fun contentOf(scopeKey: String) = this@HomeViewModel.contentOf(scopeKey)

        override fun publish(
            scopeKey: String,
            providerId: String?,
            profileId: String?,
            content: HomeUiState.Content,
            perfSrc: String?,
        ) {
            keep(scopeKey, providerId, profileId, content)
            emit(content, profileId, perfSrc = perfSrc)
            contentScopeKey = scopeKey
        }

        override fun onSignalsSettled(scopeKey: String, stamp: Long?, signalTicksBeforeLoad: Int) =
            rediscoverEngine.onSignalsSettled(scopeKey, stamp, signalTicksBeforeLoad)

        override fun onLoadFailedBeforeSignals(scopeKey: String, signalTicksBeforeLoad: Int) =
            rediscoverEngine.onLoadFailedBeforeSignals(scopeKey, signalTicksBeforeLoad)

        override fun setActiveLoad(loader: HomeFeedLoader) {
            activeLoad = loader
        }

        override fun clearActiveLoadIf(loader: HomeFeedLoader) {
            if (activeLoad === loader) activeLoad = null
        }
    }

    init {
        observeHomeLayout()
        perfTracker.markInitialLoading()
        activeProfileId.value?.takeIf(String::isNotBlank)?.let(snapshotCoordinator::prefetch)
        observeScope()
        observeConfigurationRevision()
        observeSwitching()
        observeRecentHistory()
        observeMemorySignals()
        observeRediscoverRemovals()
        observePlaylistRenames()
        observePlaylistDeletions()
    }

    /** Reports the artist MediaId strings currently rendered in the Activities bento. */
    fun onActivityArtistsShown(artistIds: List<String>) = portraitFiller.onActivityArtistsShown(artistIds)

    /** Reports whether the Home feed is currently on screen, unobstructed, and idle. */
    fun onFeedAtRestChanged(atRest: Boolean) = portraitFiller.onFeedAtRestChanged(atRest)

    /** Persists [layout] for the active profile, preserving retained keys and clearing catalog defaults. */
    fun setHomeLayout(layout: HomeLayout) {
        val profileId = activeProfileId.value?.takeIf { it.isNotBlank() } ?: return
        val current = homeLayout.value
        val withRetained = if (layout.retained.isEmpty()) layout.copy(retained = current.retained) else layout
        val next = if (withRetained.retainedDocument == null && current.retainedDocument != null) {
            withRetained.copy(retainedDocument = current.retainedDocument)
        } else {
            withRetained
        }
        viewModelScope.launch {
            when (val action = homePersistAction(next)) {
                HomePersistAction.Clear -> homeLayoutStore.clearLayout(profileId)
                is HomePersistAction.Write -> homeLayoutStore.setDocument(profileId, action.document)
            }
        }
    }

    /** Freezes feed updates while editing; unfreezing flushes the latest queued state. */
    fun setEditing(editing: Boolean) {
        if (this.editing == editing) return
        this.editing = editing
        if (!editing) {
            frozenState?.let { state ->
                published = state
                publishedProfileId = frozenProfileId
                show()
            }
            frozenState = null
        }
    }

    /** Snapshots one-time edit-session hints, increments the session count, and marks new sections seen. */
    fun onEditSessionStarted(): HomeEditSessionHints {
        val hints = HomeEditSessionHints(
            showHeaderHint = showEditHeaderHint(homeEditHintStore.editSessionCount()),
            newBadges = unseenNewSectionsOf(homeLayout.value, seenSectionIds.value),
        )
        homeEditHintStore.recordEditSession()
        if (hints.newBadges.isNotEmpty()) {
            homeEditHintStore.markSectionsSeen(hints.newBadges.map { it.id })
            seenSectionIds.value = homeEditHintStore.seenSectionIds()
        }
        return hints
    }

    /** Invalidates the coalesced read cache and triggers a fresh reload of the active scope. */
    fun refresh() {
        repository.invalidateReadCache()
        refreshRequests.update { it + 1 }
    }

    fun buildCoverArtUrl(coverArtId: String): String =
        repository.resolveSubsonicCoverUrl(coverArtId, size = 320).orEmpty()

    /** Hides [card] from Jump Back In for [span] across both live and edit-queued content. */
    fun hideJbiCard(card: HomeWidgetCard, span: JbiHideSpan) {
        val providerId = repository.currentProviderId() ?: return
        val profileId = activeProfileId.value?.takeIf { it.isNotBlank() } ?: return
        val scopeKey = homeScopeKey(providerId, profileId)
        if (contentScopeKey != scopeKey) return
        val key = gridBuilder.hideCard(scopeKey, card, span)
        fun HomeUiState.withoutIt(): HomeUiState =
            (this as? HomeUiState.Content)?.let { content ->
                content.copy(widgetGrid = content.widgetGrid.filterNot { it.jbiHideKey() == key })
            } ?: this
        frozenState = frozenState?.withoutIt()
        published = published.withoutIt()
        show()
        currentContent()?.let { content -> keep(scopeKey, providerId, profileId, content) }
    }

    private fun observePlaylistDeletions() = viewModelScope.launch {
        playlistMutations.observeDeletions(playlistDeletions, ::matchesCurrentScope, ::contentOf, ::keepAndEmit)
    }

    private fun observePlaylistRenames() = viewModelScope.launch {
        playlistMutations.observeRenames(playlistRenames, ::matchesCurrentScope, ::contentOf, ::keepAndEmit)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeHomeLayout() = viewModelScope.launch {
        activeProfileId
            .flatMapLatest { profileId ->
                if (profileId.isNullOrBlank()) {
                    flowOf(profileId to HomeLayout.Default)
                } else {
                    homeLayoutStore.documentFlow(profileId)
                        .map { document -> profileId to HomeLayout.fromDocument(document) }
                }
            }
            .collect { (profileId, layout) ->
                _homeLayout.value = layout
                layoutReadFor.value = profileId
                if (!profileId.isNullOrBlank()) snapshotCoordinator.recordLayout(profileId, layout)
            }
    }

    private fun observeSwitching() = viewModelScope.launch {
        switchingState.collect { state ->
            when (state) {
                is ProfileManager.SwitchState.Switching -> snapshotCoordinator.prefetch(state.profileId)
                is ProfileManager.SwitchState.Error ->
                    if (state.profileId != activeProfileId.value) snapshotCoordinator.cancelPrefetch(state.profileId)
                ProfileManager.SwitchState.Idle -> Unit
            }
            switchTarget = when (state) {
                is ProfileManager.SwitchState.Switching -> state.profileId
                is ProfileManager.SwitchState.Error -> null
                ProfileManager.SwitchState.Idle -> switchTarget?.takeIf { it == activeProfileId.value }
            }
            show()
        }
    }

    private fun observeScope() {
        val scopes = combine(activeProfileId, repository.activeProviderId) { profileId, providerId ->
            HomeScope(providerId = providerId, profileId = profileId)
        }.distinctUntilChanged()
        viewModelScope.launch {
            var previous: HomeScope? = null
            combine(scopes, refreshRequests) { scope, _ -> scope }
                .collectLatest { scope ->
                    val handOver = previous?.handsOverTo(scope) == true
                    previous = scope
                    if (handOver) delay(ACTIVE_SOURCE_WAIT_MS)
                    loadScope(scope)
                    portraitFiller.fill(scope)
                }
        }
    }

    private fun observeConfigurationRevision() = viewModelScope.launch {
        configurationRevision.drop(1).collect {
            val scope = HomeScope(providerId = repository.currentProviderId(), profileId = activeProfileId.value)
            if (scope == loadedScope && repository.activeSourceIdentity() !== loadedSource) {
                refreshRequests.update { it + 1 }
            }
        }
    }

    @OptIn(FlowPreview::class)
    private fun observeRecentHistory() = viewModelScope.launch {
        repository.getRecentActivities(limit = HOME_ACTIVITY_LIMIT)
            .debounce(RECENT_HISTORY_DEBOUNCE_MS)
            .collectLatest { localActivities ->
                val providerId = repository.currentProviderId()
                val profileId = activeProfileId.value
                mergeLocalActivitiesUpdate(
                    localActivities = localActivities,
                    providerId = providerId,
                    profileId = profileId,
                    scopeKey = homeScopeKey(providerId, profileId),
                    currentContentForScope = ::contentOf,
                    matchesCurrentScope = ::matchesCurrentScope,
                    endpointFeedOwns = ::endpointFeedOwns,
                    loadHeroFootnote = { activities -> loadActivityHeroFootnote(repository, activities) },
                    onLocalActivitiesApplied = { key ->
                        snapshotCoordinator.clearSnapshotEndpointFeed(key)
                        snapshotCoordinator.markFresh(key)
                    },
                    onContentUpdated = ::keepAndEmit,
                )
            }
    }

    private fun observeMemorySignals() = viewModelScope.launch {
        rediscoverEngine.observeMemorySignals(
            debounceMs = RECENT_HISTORY_DEBOUNCE_MS,
            jbiMemoryTurnFlow = jbiMemoryTurn,
            currentContentForScope = ::contentOf,
            activeLoadSignalsPending = { activeLoad?.signalsPending },
            repackGrid = gridBuilder::repackWidgetGrid,
            onFreshSignals = snapshotCoordinator::markFresh,
            onContentUpdated = ::keepAndEmit,
        )
    }

    private fun observeRediscoverRemovals() = viewModelScope.launch {
        rediscoverEngine.observeRediscoverRemovals(
            currentContentForScope = ::contentOf,
            onContentUpdated = ::keepAndEmit,
        )
    }

    private suspend fun loadScope(scope: HomeScope) {
        val providerId = scope.providerId
        val profileId = scope.profileId
        val scopeKey = homeScopeKey(providerId, profileId)
        loadedScope = scope
        loadedSource = repository.activeSourceIdentity()
        val signalTicksBeforeLoad = rediscoverEngine.currentSignalTickCount()
        val perf = YoinPerf.begin("home.refresh")
        var buildsOnSourceless = false
        try {
            if (contentOf(scopeKey) == null) {
                val hasSourceless = !profileId.isNullOrBlank() && contentOf(homeScopeKey(null, profileId)) != null
                when (
                    val initial = snapshotCoordinator.prepareInitialPaint(
                        scopeKey,
                        providerId,
                        profileId,
                        layoutReadFor,
                        hasSourceless,
                    )
                ) {
                    is HomeInitialPaint.MemoryCache -> {
                        emit(initial.content, profileId, perfSrc = "mem")
                        contentScopeKey = scopeKey
                    }
                    is HomeInitialPaint.Snapshot -> {
                        val snapshot = initial.content
                        emit(
                            snapshot.copy(awaitingLaunchMemory = snapshot.memoryCard() != null),
                            profileId,
                            perfSrc = "snapshot",
                        )
                        contentScopeKey = initial.scopeKey
                    }
                    HomeInitialPaint.SourcelessSeed -> {
                        contentScopeKey = scopeKey
                        buildsOnSourceless = true
                    }
                    HomeInitialPaint.Loading -> {
                        emit(HomeUiState.Loading, profileId)
                        contentScopeKey = scopeKey
                    }
                }
            }
            if (providerId != null) {
                contentOf(scopeKey)?.let { shown ->
                    val resolved = snapshotCoordinator.resolveSnapshotCovers(shown, providerId)
                    if (resolved !== shown) emit(resolved, profileId)
                }
            }
            if (providerId == null && !profileId.isNullOrBlank()) {
                awaitSourcelessOrThrow(repository, ACTIVE_SOURCE_WAIT_MS) {
                    currentContent() != null && contentOf(scopeKey) == null
                }
            }
            val load = HomeFeedLoader(
                scopeKey = scopeKey,
                providerId = providerId,
                profileId = profileId,
                signalTicksBeforeLoad = signalTicksBeforeLoad,
                dataSource = feedDataSource,
                snapshotState = snapshotCoordinator,
                sink = feedSink,
                seed = if (buildsOnSourceless) contentOf(scopeKey) else null,
            )
            load.run()
            if (perf != null) {
                val result = if (matchesCurrentScope(providerId, profileId)) "ok" else "superseded"
                YoinPerf.end(perf, "provider" to providerId, "result" to result, "failed" to load.failedBlocks)
            }
        } catch (cancellation: CancellationException) {
            if (perf != null) YoinPerf.end(perf, "provider" to providerId, "result" to "superseded")
            throw cancellation
        } catch (e: Exception) {
            if (perf != null) {
                YoinPerf.end(perf, "provider" to providerId, "result" to "error", "err" to e.javaClass.simpleName)
            }
            if (!matchesCurrentScope(providerId, profileId)) return
            if (contentOf(scopeKey) == null && e !is NoActiveSourceException) {
                val detail = e.message
                emit(
                    HomeUiState.Error(
                        message = detail ?: "Failed to load home content", // i18n-allow: diagnostic/test field; UI renders messageText
                        messageText = detail?.let(UiText::Raw) ?: UiText.Res(R.string.home_error_load_failed),
                    ),
                    profileId,
                )
            }
        }
    }

    private fun keepAndEmit(scopeKey: String, providerId: String?, profileId: String?, content: HomeUiState.Content) {
        keep(scopeKey, providerId, profileId, content)
        emit(content, profileId)
    }

    private fun emit(state: HomeUiState, profileId: String?, perfSrc: String? = null) {
        perfTracker.markState(previous = frozenState ?: published, next = state, src = perfSrc)
        val owned = if (state is HomeUiState.Content && state.ownerProfileId != profileId) {
            state.copy(ownerProfileId = profileId)
        } else {
            state
        }
        if (editing) {
            frozenState = owned
            frozenProfileId = profileId
        } else {
            published = owned
            publishedProfileId = profileId
            show()
        }
    }

    private fun show() {
        val target = switchTarget
        if (target != null && published !is HomeUiState.Loading && publishedProfileId == target) {
            switchTarget = null
        }
        _loadingReportsPressure.value = switchTarget == null && published is HomeUiState.Loading
        _uiState.value = if (switchTarget != null) HomeUiState.Loading else published
    }

    private fun currentContent(): HomeUiState.Content? = (frozenState ?: published) as? HomeUiState.Content

    private fun contentOf(scopeKey: String): HomeUiState.Content? =
        currentContent()?.takeIf { contentScopeKey == scopeKey }

    private fun adoptLayout(profileId: String, layout: HomeLayout) {
        if (layoutReadFor.value == profileId) return
        _homeLayout.value = layout
        layoutReadFor.value = profileId
        snapshotCoordinator.recordLayout(profileId, layout)
    }

    private fun keep(scopeKey: String, providerId: String?, profileId: String?, content: HomeUiState.Content) =
        snapshotCoordinator.persistSnapshot(scopeKey, providerId, profileId, content)

    private fun endpointFeedOwns(scopeKey: String, content: HomeUiState.Content): Boolean =
        content.activitiesFromRemote &&
            repository.currentProviderId() == MediaId.PROVIDER_SPOTIFY &&
            (!snapshotCoordinator.isSnapshotEndpointFeed(scopeKey) || activeLoad?.remoteFeedPending == scopeKey)

    private fun newCoverArtUrlBuilder(): (String) -> String = { coverArtId -> buildCoverArtUrl(coverArtId) }

    private fun matchesCurrentScope(providerId: String?, profileId: String?): Boolean =
        repository.currentProviderId() == providerId && activeProfileId.value == profileId

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            HomeViewModel(
                repository = container.repository,
                activeProfileId = container.profileManager.activeProfileId,
                homeLayoutStore = container.homeLayoutStore,
                homeEditHintStore = container.homeEditHintStore,
                rediscoverSongs = RoomRediscoverSongSource(container.database.playHistoryDao()),
                memoryTitle = { candidate -> container.albumMemoryTitleResolver.resolve(candidate) },
                configurationRevision = container.musicConfigurationRevision,
                switchingState = container.profileManager.switchingState,
                snapshotStore = container.homeSnapshotStore,
                jbiHiddenStore = container.jbiHiddenStore,
                jbiMemoryTurn = container.jbiMemoryTurn.turn,
                playlistRenames = container.repository.playlistRenames,
                playlistDeletions = container.playlistDeletions.state,
            ) as T
    }

    companion object {
        private const val RECENT_HISTORY_DEBOUNCE_MS = 1_000L
        private const val ACTIVE_SOURCE_WAIT_MS = 4_000L
        private val processCache = HomeProcessCache()

        /** Clears the process-wide Home feed and snapshot provenance caches between unit tests. */
        internal fun clearHomeContentCacheForTest() {
            processCache.clear()
        }
    }
}

private fun unseenNewSectionsOf(layout: HomeLayout, seenIds: Set<String>): Set<HomeSection> =
    layout.newSections.filterTo(LinkedHashSet()) { it.id !in seenIds }
