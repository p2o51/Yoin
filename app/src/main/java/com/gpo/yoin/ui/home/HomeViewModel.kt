package com.gpo.yoin.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.data.home.HomeLayoutStore
import com.gpo.yoin.shared.home.HomePersistAction
import com.gpo.yoin.shared.home.homePersistAction
import com.gpo.yoin.data.home.HomeNetworkBlock
import com.gpo.yoin.data.home.HomeSnapshot
import com.gpo.yoin.data.home.HomeSnapshotStore
import com.gpo.yoin.data.local.ActivityEntityType
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.data.local.SongMemoryAggregate
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.memory.AlbumMemoryCandidate
import com.gpo.yoin.data.memory.AlbumMemoryTitleSource
import com.gpo.yoin.data.memory.REDISCOVER_AWAY_MS
import com.gpo.yoin.data.memory.RediscoverPick
import com.gpo.yoin.data.memory.RediscoverSongPick
import com.gpo.yoin.data.memory.RediscoverSongSource
import com.gpo.yoin.data.memory.memoryEligible
import com.gpo.yoin.data.memory.selectRediscover
import com.gpo.yoin.data.memory.mixRediscoverShelf
import com.gpo.yoin.data.memory.selectRediscoverNotes
import com.gpo.yoin.data.memory.selectRediscoverShelf
import com.gpo.yoin.data.memory.selectRediscoverSongs
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.data.source.spotify.SpotifyPortraitPassEnd
import com.gpo.yoin.perf.YoinPerf
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.library.PlaylistDeletions
import com.gpo.yoin.ui.memories.MemoryEntityType
import com.gpo.yoin.ui.memories.MemoryScoreKind
import com.gpo.yoin.ui.memories.ResolvedMemoryTitle
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class HomeViewModel(
    private val repository: YoinRepository,
    // Public so the shell can exit edit mode on profile switch: the edit
    // draft belongs to the old profile and must never be persisted into the
    // new one.
    val activeProfileId: StateFlow<String?>,
    private val homeLayoutStore: HomeLayoutStore,
    private val homeEditHintStore: HomeEditHintStore = HomeEditHintStore.InMemory(),
    // Rediscover's clock (the 90-day rule, plays observed since subscription).
    private val nowMillis: () -> Long = System::currentTimeMillis,
    // Rediscover's songs (rated / noted tracks with their Yoin history). The
    // Factory reads Room directly until YoinRepository grows a twin.
    private val rediscoverSongs: RediscoverSongSource = RediscoverSongSource.None,
    // The memory card's title: the shared resolver Memories and the album page
    // use too (user > AI > album name). Null = the album name.
    private val memoryTitle: suspend (AlbumMemoryCandidate) -> ResolvedMemoryTitle? = { null },
    // AppContainer.musicConfigurationRevision: ticks on a switch, on deleting
    // the active profile, on editing any account's credentials. Home reloads
    // on its scope (see [observeScope]); only an edit that rebuilt the active
    // account's source is left to this.
    private val configurationRevision: StateFlow<Long> = MutableStateFlow(0L),
    // ProfileManager.switchingState: from a switch's start until the new
    // account's first feed, Home shows Loading (owner Q14b, see [observeSwitching]).
    private val switchingState: StateFlow<ProfileManager.SwitchState> =
        MutableStateFlow(ProfileManager.SwitchState.Idle),
    // Each account's last feed on disk (P2 PR3, owner Q14a): painted when
    // nothing of a scope is up yet, then replaced by the fresh load. Null =
    // none (previews, tests).
    private val snapshotStore: HomeSnapshotStore? = null,
    // Where a snapshot and its account's layout are read ([readSnapshot]).
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    // Whose turn Jump Back In's memory 1×2s are (AppContainer.jbiMemoryTurn): the next each app start or
    // return after half an hour away; a new turn rebuilds the memory cards in their same slots.
    private val jbiMemoryTurn: StateFlow<Long> = MutableStateFlow(0L),
    // Jump Back In cards hidden for a while from edit mode (HomeJbiHidden.kt).
    private val jbiHiddenStore: JbiHiddenStore = JbiHiddenStore.InMemory(),
    // YoinRepository.playlistRenames: a playlist renamed on its page reaches
    // the Activities, Jump Back In and Your Playlists ([observePlaylistRenames]).
    private val playlistRenames: Flow<YoinRepository.PlaylistRename> = emptyFlow(),
    // PlaylistDeletions.state: a playlist the service deleted leaves the
    // Activities, Jump Back In and Your Playlists ([observePlaylistDeletions]).
    private val playlistDeletions: StateFlow<PlaylistDeletions.State> = MutableStateFlow(PlaylistDeletions.State()),
) : ViewModel() {

    // The names playlists were renamed to while Home was up, by account and
    // MediaId string ([renameKey]): Jump Back In's pools a load still holds
    // were read before. Two accounts on one provider can share a raw id.
    private val renamedPlaylists = mutableMapOf<String, String>()

    private fun renameKey(profileId: String?, id: MediaId): String = "${profileId.orEmpty()}|$id"

    // The playlists deleted while Home was up, by [renameKey]: Jump Back In's
    // pools a load still holds were read before.
    private val deletedPlaylists = mutableSetOf<String>()
    private var deletionsSeen = playlistDeletions.value.lastSeq

    private val _uiState = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    // An account switch holds Loading through the incoming feed's first paint,
    // including after ProfileManager has committed. That hold must not change
    // the app's motion tier while the account card and avatar are in flight.
    private val _loadingReportsPressure = MutableStateFlow(true)
    val loadingReportsPressure: StateFlow<Boolean> = _loadingReportsPressure.asStateFlow()

    // What Home has published, and whose it is (the profile id): [uiState]
    // shows it unless an account switch holds Loading over it ([show]).
    private var published: HomeUiState = HomeUiState.Loading
    private var publishedProfileId: String? = null

    // The account a switch is going to. Set at the switch's start, cleared
    // when a feed (or its error) of that account is published, or when the
    // switch fails — the outgoing account's feed then comes back as it was.
    private var switchTarget: String? = null

    // Edit-mode freeze: while Home is being edited, content updates queue in
    // [frozenState] instead of reshaping the feed under the user's hands.
    // Every publish goes through [emit] and every splice reads
    // [currentContent], so splices made while frozen build on each other.
    private var editing = false
    private var frozenState: HomeUiState? = null
    private var frozenProfileId: String? = null

    // Debug-only: `home.content` marks the first Content only. Declared before
    // init, which can publish a cached Content synchronously.
    private var perfContentMarked = false

    // Which provider|profile the Content in [_uiState] belongs to. The live
    // observers only splice into content of the CURRENT scope: right after a
    // profile switch the screen may still hold the old profile's feed (until
    // refresh repaints), and a tick must never graft one profile onto another.
    private var contentScopeKey: String? = null

    // Bumped by [refresh]: a reload of the current scope goes through the same
    // single loader as a scope change, so the two can't race each other.
    private val refreshRequests = MutableStateFlow(0)

    // Per provider|profile, the memory-signal stamp the published content's
    // signals were read at (recorded on publish, not on build: a build whose
    // load then fails never reached the screen). A stamp tick equal to it
    // brings nothing new (the first tick replays the load's own stamp).
    private val signalStamps = mutableMapOf<String, Long>()

    // The memory-signal ticks seen so far, the last one's provider|profile
    // and stamp, and a nudge that replays it: a load that publishes signals
    // older than a tick which came in while it was out replays that tick
    // (see [replaySignalTickMissedByLoad]).
    private var signalTickCount = 0
    private var lastSignalTick: Pair<String, Long>? = null
    private val signalTickReplays = MutableStateFlow(0)

    // The scope the latest load ran for, and the active source it started
    // with: a revision tick that finds the same scope on a rebuilt source is
    // an edit of the active account's credentials (see [observeConfigurationRevision]).
    private var loadedScope: HomeScope? = null
    private var loadedSource: Any? = null

    // The load in flight: while its memory signals are still being built, a
    // signal tick of its scope leaves the build to it (one candidate build,
    // not two racing); the load replays a tick it then misses.
    private var activeLoad: HomeLoad? = null

    // Per provider|profile, the memory signals behind the Rediscover up now
    // (the latest a load or a tick spliced in): a block that lands later and
    // re-derives Rediscover picks from these.
    private val scopeSignals = mutableMapOf<String, MemorySignals>()

    // Albums and songs played since this VM started, per provider|profile:
    // Rediscover drops them (and the songs of those albums), so a build that
    // began before the play can't put a removed card back.
    private val playedRediscoverRawIds = mutableMapOf<String, MutableSet<String>>()
    private val playedRediscoverSongRawIds = mutableMapOf<String, MutableSet<String>>()

    // Snapshot reads in flight or done, per profile id, each taken by the
    // first load of that profile that has nothing up ([paintableSnapshot]).
    // Started early — the active profile's as this VM is created, a switch's
    // target as the switch begins — so the read is usually in by then. Each
    // carries the account's layout, read beside it ([readSnapshot]).
    private val snapshotReads = mutableMapOf<String, Deferred<SnapshotRead?>>()

    // The profile whose layout [homeLayout] holds, once its first read is in
    // (set right after the layout, see [observeHomeLayout] and [adoptLayout]):
    // a feed paints in its own account's layout, not the default (or the
    // outgoing account's) it would rearrange from a beat later.
    private val layoutReadFor = MutableStateFlow<String?>(null)

    // Owner Q16: the artists the Activities bento pictures (MediaId strings,
    // as the feed reports them) and whether the feed rests — on screen,
    // nothing over it, its list still. Spotify portraits are asked for only
    // while it does ([fillActivityPortraits]); until the feed says so, it
    // doesn't.
    private val shownActivityArtists = MutableStateFlow<List<String>>(emptyList())
    private val feedAtRest = MutableStateFlow(false)

    /**
     * Turns a source-relative cover id into the feed's URL (the activities and
     * the shelves resolve theirs as they compose). A new instance for each
     * active source, so covers resolved while there was none — a snapshot
     * painted on a cold start — are asked for again once it is in.
     */
    val coverArtUrlBuilder: StateFlow<(String) -> String> = repository.activeProviderId
        .map { newCoverArtUrlBuilder() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, newCoverArtUrlBuilder())

    private val _homeLayout = MutableStateFlow(HomeLayout.Default)

    /**
     * The active profile's home layout (which sections show, in what order),
     * reconciled against the live section catalog. Orthogonal to [uiState]:
     * content loads the same regardless of layout, and the feed renders from
     * this. Falls back to [HomeLayout.Default] when no profile is active or the
     * profile hasn't customized. See [observeHomeLayout].
     */
    val homeLayout: StateFlow<HomeLayout> = _homeLayout.asStateFlow()

    // SharedPreferences isn't observable: [onEditSessionStarted] re-reads the
    // store into this after marking, which re-emits [unseenNewSections].
    private val seenSectionIds = MutableStateFlow(homeEditHintStore.seenSectionIds())

    /**
     * Sections appended hidden to this profile's customized layout that the
     * user hasn't met in the edit tray yet (drives the "Edit Home" badge).
     */
    val unseenNewSections: StateFlow<Set<HomeSection>> =
        combine(homeLayout, seenSectionIds) { layout, seen -> unseenNewSectionsOf(layout, seen) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    init {
        observeHomeLayout()
        // The constructor's Loading is what a cold start shows until the first Content.
        if (YoinPerf.enabled) YoinPerf.mark("home.loading", "ms_since_process_start" to YoinPerf.sinceProcessStart())
        // Off the main thread, ahead of the source: the profile id is restored
        // synchronously, the source a beat later.
        activeProfileId.value?.takeIf(String::isNotBlank)?.let(::readSnapshot)
        observeScope()
        observeConfigurationRevision()
        observeSwitching()
        observeRecentHistory()
        observeMemorySignals()
        observeRediscoverRemovals()
        observePlaylistRenames()
        observePlaylistDeletions()
    }

    /**
     * A playlist the service deleted (PlaylistDeletions): the feed up drops
     * it wherever it shows it (an Activities row, a Jump Back In card, Your
     * Playlists), without reading Home again. The rows on disk went too
     * (YoinRepository.deletePlaylist). One still on its way out stays: a
     * refusal must not cost Home anything.
     */
    private fun observePlaylistDeletions() {
        viewModelScope.launch {
            playlistDeletions.collect { state ->
                val gone = state.doneAfter(deletionsSeen)
                deletionsSeen = state.lastSeq
                for (key in gone) {
                    deletedPlaylists += renameKey(key.profileId, key.id)
                    val providerId = key.id.provider
                    if (!matchesCurrentScope(providerId, key.profileId)) continue
                    val scopeKey = homeScopeKey(providerId, key.profileId)
                    val latest = contentOf(scopeKey) ?: continue
                    val next = latest.withoutPlaylist(key.id)
                    if (next == latest) continue
                    keep(scopeKey, providerId, key.profileId, next)
                    emit(next, key.profileId)
                }
            }
        }
    }

    /**
     * A playlist renamed on its page: the feed up takes the new name where it
     * shows that playlist (an Activities row, a Jump Back In card, Your
     * Playlists), without reading Home again. The rows on disk took it too
     * (YoinRepository.renamePlaylist).
     */
    private fun observePlaylistRenames() {
        viewModelScope.launch {
            playlistRenames.collect { rename ->
                renamedPlaylists[renameKey(rename.profileId, rename.id)] = rename.name
                val providerId = rename.id.provider
                val profileId = rename.profileId
                if (!matchesCurrentScope(providerId, profileId)) return@collect
                val scopeKey = homeScopeKey(providerId, profileId)
                val latest = contentOf(scopeKey) ?: return@collect
                val next = latest.withPlaylistName(rename.id, rename.name)
                if (next == latest) return@collect
                keep(scopeKey, providerId, profileId, next)
                emit(next, profileId)
            }
        }
    }

    /** The feed reports the artists (MediaId strings) its Activities picture now. */
    fun onActivityArtistsShown(artistIds: List<String>) {
        shownActivityArtists.value = artistIds
    }

    /**
     * The feed came to rest (Home resumed, nothing over it, its list still)
     * or left it: scrolled, covered, gone to the background or off screen.
     */
    fun onFeedAtRestChanged(atRest: Boolean) {
        feedAtRest.value = atRest
    }

    /**
     * Persist a new home layout for the active profile (no-op with no profile).
     * A layout that arrives without retained ids (or kept document keys) keeps the current ones, and one
     * equal to the catalog defaults clears the row ([homePersistAction]) — back to "never customized",
     * so new sections follow their defaults again. The store skips a write that
     * matches the stored row.
     */
    fun setHomeLayout(layout: HomeLayout) {
        val profileId = activeProfileId.value?.takeIf { it.isNotBlank() } ?: return
        val current = homeLayout.value
        val withRetained = if (layout.retained.isEmpty()) layout.copy(retained = current.retained) else layout
        // The stored document's keys this build doesn't read ride along the same way.
        val next = if (withRetained.retainedDocument == null && current.retainedDocument != null) {
            withRetained.copy(retainedDocument = current.retainedDocument)
        } else {
            withRetained
        }
        viewModelScope.launch {
            // Either default (the phone's, or the two-column one a large screen shows) is "never customized".
            when (val action = homePersistAction(next)) {
                HomePersistAction.Clear -> homeLayoutStore.clearLayout(profileId)
                is HomePersistAction.Write -> homeLayoutStore.setDocument(profileId, action.document)
            }
        }
    }

    /**
     * Keep [homeLayout] on the active profile's persisted layout — and only
     * then mark whose it is ([layoutReadFor]). A snapshot brings its
     * account's layout along ([paintableSnapshot]), read off the main thread
     * beside it: this observed flow reaches the main thread in several hops,
     * too late for a cold start's paint.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeHomeLayout() {
        viewModelScope.launch {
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
                    if (!profileId.isNullOrBlank()) homeLayoutCache[profileId] = layout
                }
        }
    }

    /** Freeze the feed while Home is in edit mode; unfreezing publishes the latest queued state. */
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

    /**
     * Called once when an edit session starts: snapshots this session's hints,
     * then records the session and marks its "New" sections seen. Writes no
     * home layout.
     */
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

    /**
     * Publish [state], [profileId]'s feed (or its Loading / error). [perfSrc]
     * labels a Content for the debug-only `home.content` mark: mem | disk | snapshot.
     */
    private fun emit(state: HomeUiState, profileId: String?, perfSrc: String? = null) {
        markPerf(state, perfSrc)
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

    /**
     * Put [published] on screen — or Loading while an account switch holds
     * it: from the switch's start until the switched-to account's own feed
     * (or its error) is published, which ends the hold.
     */
    private fun show() {
        val target = switchTarget
        if (target != null && published !is HomeUiState.Loading && publishedProfileId == target) {
            switchTarget = null
        }
        _loadingReportsPressure.value = switchTarget == null && published is HomeUiState.Loading
        _uiState.value = if (switchTarget != null) HomeUiState.Loading else published
    }

    /**
     * Q14b: switching accounts takes Home to Loading at once — the outgoing
     * account's feed doesn't sit there for the ping (up to 8 s)
     * as if nothing happened — and the incoming account's first feed ends
     * it ([show]). Display only: loads stay on [observeScope]'s one trigger,
     * so the hand-over hold there is untouched. A failed switch restores the
     * outgoing source unchanged (no scope move, no reload): the hold just
     * lifts and its feed is back as it was.
     */
    private fun observeSwitching() {
        viewModelScope.launch {
            switchingState.collect { state ->
                // The incoming account's snapshot reads during the ping and
                // warm-up, ready to paint the moment the switch commits; a
                // switch that fails lets it go.
                when (state) {
                    is ProfileManager.SwitchState.Switching -> readSnapshot(state.profileId)
                    is ProfileManager.SwitchState.Error ->
                        if (state.profileId != activeProfileId.value) snapshotReads.remove(state.profileId)?.cancel()
                    ProfileManager.SwitchState.Idle -> Unit
                }
                switchTarget = when (state) {
                    is ProfileManager.SwitchState.Switching -> state.profileId
                    is ProfileManager.SwitchState.Error -> null
                    // Committed (setActive comes before Idle): hold on until
                    // the new account's feed is up. A switch that never
                    // landed holds nothing.
                    ProfileManager.SwitchState.Idle -> switchTarget?.takeIf { it == activeProfileId.value }
                }
                show()
            }
        }
    }

    /** The newest content, queued or published. */
    private fun currentContent(): HomeUiState.Content? = (frozenState ?: published) as? HomeUiState.Content

    /** Reload the current scope (Retry, an edit of the active account's credentials). */
    fun refresh() {
        // Retry asks the server, not the coalesced reads of the last 20 s (SubsonicReadCache).
        repository.invalidateReadCache()
        refreshRequests.update { it + 1 }
    }

    /**
     * The ONE trigger for loading Home: the active profile and its provider,
     * plus [refresh] requests. The two halves settle in either order — on a
     * cold start the profile id is restored synchronously while ProfileManager
     * builds the source asynchronously; a switch swaps the source before
     * setActive; deleting the active profile nulls the source, moves the id,
     * then builds the next source. collectLatest cancels a load whose scope
     * has moved on, so none of these orders publishes the wrong account, and
     * each settled scope publishes one load.
     */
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
                    if (handOver) {
                        // A switch between providers: the new account's source
                        // is in, setActive is next, and for that beat the new
                        // provider sits on the outgoing profile — no account's
                        // scope. Keep what's up (no Loading, no pre-paint read)
                        // until the profile follows and cancels this; bounded.
                        delay(ACTIVE_SOURCE_WAIT_MS)
                    }
                    loadScope(scope)
                    // The load is done: the Activities artists' portraits.
                    fillActivityPortraits(scope)
                }
        }
    }

    /**
     * A switch or a delete moves the scope too, and [observeScope] reloads
     * for it; editing another account's credentials leaves the active source
     * alone. Only a tick that finds the scope Home last loaded on a rebuilt
     * source — the active account's credentials were edited — reloads here.
     * The revision this VM starts at is already reflected by its first load.
     */
    private fun observeConfigurationRevision() {
        viewModelScope.launch {
            configurationRevision.drop(1).collect {
                val scope = HomeScope(providerId = repository.currentProviderId(), profileId = activeProfileId.value)
                // A new source: its read cache is fresh (and may hold prime()'s reads), so no invalidation.
                if (scope == loadedScope && repository.activeSourceIdentity() !== loadedSource) {
                    refreshRequests.update { it + 1 }
                }
            }
        }
    }

    /**
     * Owner Q16: Spotify's recently-played names artists without images; the
     * repository fills what the device has before the feed goes up, and
     * here, once [scope]'s load is done, Spotify is asked for the rest — the
     * artists the bento pictures in this process's endpoint feed, while the
     * feed rests (on screen, uncovered, still, for
     * [ACTIVITY_PORTRAIT_SETTLE_MS]), one request at a time, each waiting
     * for the feed to rest again (and that long) when it has stopped resting,
     * stopping at the rate limit. Each portrait splices in as it lands
     * ([splicePortrait]). Runs until the scope moves or reloads
     * (collectLatest cancels it); newly pictured artists (a row preset, a
     * wider window) are asked for as they come. Only a service whose
     * Activities name artists without portraits does this
     * ([ServiceFeatures.activityArtistPortraits]: Spotify; Subsonic and
     * Apple Music build theirs from local records, with covers).
     *
     * The same artists are asked for again only after a pass a failed read
     * or a closed rate-limit gate stopped: at the feed's next rest once
     * [ACTIVITY_PORTRAIT_RETRY_DELAYS_MS] has passed — longer after each
     * such pass in a row. A pass stopped by a closed gate asks nothing on
     * its retry while it stays closed; one stopped by a 429 is never retried.
     */
    @OptIn(FlowPreview::class)
    private suspend fun fillActivityPortraits(scope: HomeScope) {
        if (!ServiceFeatureCatalog.forProvider(scope.providerId).activityArtistPortraits) return
        if (scope.profileId.isNullOrBlank()) return
        val scopeKey = homeScopeKey(scope.providerId, scope.profileId)
        // Ticks when a stopped pass's wait is over: the same artists, at the
        // next rest, then count as new.
        val retries = MutableStateFlow(0)
        var stoppedPasses = 0
        coroutineScope {
            var retryWait: Job? = null
            combine(shownActivityArtists, feedAtRest, retries) { shown, atRest, retry ->
                if (atRest) shown to retry else null
            }
                .debounce(ACTIVITY_PORTRAIT_SETTLE_MS)
                .filterNotNull()
                .map { (shown, retry) -> portraitCandidates(scope, scopeKey, shown) to retry }
                .filter { (artistIds, _) -> artistIds.isNotEmpty() }
                .distinctUntilChanged()
                .collect { (artistIds, _) ->
                    retryWait?.cancel()
                    val end = try {
                        repository.fillSpotifyActivityArtistPortraits(
                            artistIds = artistIds,
                            awaitTurn = ::awaitFeedAtRest,
                            onPortrait = { artistId, url -> splicePortrait(scope, scopeKey, artistId, url) }
                        )
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Exception) {
                        // Not the feed's failure: the cards keep their stand-ins.
                        SpotifyPortraitPassEnd.Error
                    }
                    if (end.retryable) {
                        val wait = ACTIVITY_PORTRAIT_RETRY_DELAYS_MS.let { delays ->
                            delays[stoppedPasses.coerceAtMost(delays.lastIndex)]
                        }
                        stoppedPasses++
                        retryWait = launch {
                            delay(wait)
                            retries.update { it + 1 }
                        }
                    } else {
                        stoppedPasses = 0
                    }
                }
        }
    }

    /**
     * A portrait request's turn: now while the feed rests; otherwise once it
     * has rested again for [ACTIVITY_PORTRAIT_SETTLE_MS] — back from a
     * scroll, a page over Home, the background — so a request never rides a
     * return animation or another screen's reads.
     */
    @OptIn(FlowPreview::class)
    private suspend fun awaitFeedAtRest() {
        if (feedAtRest.value) return
        feedAtRest.debounce(ACTIVITY_PORTRAIT_SETTLE_MS).first { atRest -> atRest }
    }

    /**
     * The raw ids of [shown] that are artists of [scopeKey]'s Activities as
     * this process's endpoint read them — not a snapshot's (an earlier
     * process's) nor the activity log a failed read fell back to.
     */
    private fun portraitCandidates(scope: HomeScope, scopeKey: String, shown: List<String>): List<String> {
        if (!matchesCurrentScope(scope.providerId, scope.profileId)) return emptyList()
        val content = contentOf(scopeKey) ?: return emptyList()
        if (!content.activitiesFromRemote || scopeKey in snapshotEndpointFeeds) return emptyList()
        val inFeed = content.activities.mapNotNullTo(HashSet()) { event -> event.spotifyArtistRawId() }
        return shown.mapNotNull { id -> MediaId.parseOrNull(id)?.takeIf { it.provider == MediaId.PROVIDER_SPOTIFY } }
            .map(MediaId::rawId)
            .filter { rawId -> rawId in inFeed }
            .distinct()
    }

    /** [artistId]'s portrait just came in: onto [scopeKey]'s Activities, if they are still the endpoint's. */
    private fun splicePortrait(scope: HomeScope, scopeKey: String, artistId: String, url: String) {
        if (!matchesCurrentScope(scope.providerId, scope.profileId)) return
        val latest = contentOf(scopeKey)?.takeIf { it.activitiesFromRemote } ?: return
        if (latest.activities.none { it.spotifyArtistRawId() == artistId && it.coverArtId != url }) return
        val next = latest.copy(
            activities = latest.activities.map { event ->
                if (event.spotifyArtistRawId() == artistId) event.copy(coverArtId = url) else event
            }
        )
        keep(scopeKey, scope.providerId, scope.profileId, next)
        emit(next, scope.profileId)
    }

    /**
     * Load [scope] and publish it. Loading shows only when there is nothing
     * of this scope to show: its content stays up through a same-scope reload,
     * the in-memory cache paints at once, and else the account's snapshot
     * does ([paintableSnapshot]), or the account's feed read without its
     * source ([sourcelessFeedUp]). Then [HomeLoad] puts the local tier up and
     * splices every slower block into it as it lands — onto the snapshot too,
     * so it is replaced block by block, a block whose read fails keeping what
     * the snapshot showed.
     */
    private suspend fun loadScope(scope: HomeScope) {
        val providerId = scope.providerId
        val profileId = scope.profileId
        val scopeKey = homeScopeKey(providerId, profileId)
        loadedScope = scope
        loadedSource = repository.activeSourceIdentity()
        val signalTicksBeforeLoad = signalTickCount
        val perf = YoinPerf.begin("home.refresh")
        // The load builds on the feed read without a source, off screen (see the branch below).
        var buildsOnSourceless = false
        try {
            if (contentOf(scopeKey) == null) {
                val cachedHomeContent = homeContentCache[scopeKey]
                val snapshot = if (cachedHomeContent == null) paintableSnapshot(providerId, profileId) else null
                when {
                    cachedHomeContent != null -> {
                        awaitOwnLayout(profileId)
                        emit(cachedHomeContent, profileId, perfSrc = "mem")
                        contentScopeKey = scopeKey
                        // This process's own feed is newer than any snapshot.
                        profileId?.let(snapshotReads::remove)?.cancel()
                    }
                    snapshot != null -> {
                        val (snapshotScopeKey, feed) = snapshot
                        // Nothing read yet: not written back as it is, and an
                        // endpoint feed in it only holds until this process's
                        // own endpoint read answers.
                        snapshotOnlyScopes += snapshotScopeKey
                        // Every block holds what the snapshot read.
                        unreadBlocks -= snapshotScopeKey
                        if (feed.activitiesFromRemote) {
                            snapshotEndpointFeeds += snapshotScopeKey
                        } else {
                            snapshotEndpointFeeds -= snapshotScopeKey
                        }
                        emit(feed, profileId, perfSrc = "snapshot")
                        // Its own provider's scope: painted before the source
                        // is up, it is this scope's once a source of that
                        // provider arrives, and no other's.
                        contentScopeKey = snapshotScopeKey
                    }
                    sourcelessFeedUp(providerId, profileId) -> {
                        // The account's feed read without its source is up
                        // (its credentials couldn't be read and no snapshot
                        // was there to keep: a restore onto a new phone), and
                        // the source has come (Reconnect, the credentials
                        // entered again). It stays up as a snapshot would —
                        // the header stays, no Loading between — and the load
                        // builds on it off screen until its local tier is in,
                        // then puts that up with every block that beat it, in
                        // one go: blocks spliced in ahead of Activities would
                        // be laid out under its empty card and slide down
                        // through the bento as it grows (QA FC-2). Later
                        // blocks splice in place. It names no provider, so
                        // nothing of it is written back until a block lands.
                        snapshotOnlyScopes += scopeKey
                        snapshotEndpointFeeds -= scopeKey
                        // Its network blocks were never read: none could be
                        // (nor Spotify's endpoint, which a load without a
                        // source never asks).
                        val unreadSourceless = unreadBlocks[homeScopeKey(null, profileId)]
                            ?: HomeNetworkBlock.unreadFromNothing(endpointActivities = false)
                        unreadBlocks[scopeKey] = if (providerId == MediaId.PROVIDER_SPOTIFY) {
                            unreadSourceless + HomeNetworkBlock.Activities
                        } else {
                            unreadSourceless
                        }
                        contentScopeKey = scopeKey
                        buildsOnSourceless = true
                    }
                    else -> {
                        emit(HomeUiState.Loading, profileId)
                        contentScopeKey = scopeKey
                    }
                }
            }
            if (providerId != null) resolveSnapshotCovers(scopeKey, providerId, profileId)
            if (providerId == null && !profileId.isNullOrBlank()) {
                // A profile whose source isn't built yet (cold start, the next
                // profile after a delete): hold what's up rather than publish a
                // feed read from no source. The source's arrival moves the
                // scope and cancels this hold — so the wait isn't for the
                // source (a second waiter would race that into a second load)
                // but for ProfileManager settling without one (unreadable
                // credentials): then, or at the bound, the load below runs
                // without a source, as before.
                val noSourceComing = repository.activeProviderId
                    .combine(repository.activeSourceSettled) { provider, settled -> provider == null && settled }
                val settledWithoutSource = withTimeoutOrNull(ACTIVE_SOURCE_WAIT_MS) {
                    noSourceComing.first { sourceless -> sourceless }
                } != null
                // Unless a feed is up already — the account's snapshot: a
                // feed read from no source is next to empty and would replace
                // it, then give way to the snapshot again once the source is
                // in. It stays until the source moves the scope (cancelling
                // this) and the load of that scope replaces it. Should
                // ProfileManager settle without one, none is coming: the
                // snapshot still stays, and the load ends as a failed one
                // (below) rather than wait for ever. No Retry shows then —
                // there is no Error page over a feed — so the way out is the
                // account itself: the header avatar's dot and the card's
                // Reconnect (ProfileManager.activeNeedsReconnect, owner
                // 2026-10-11) try its source once more, then open its page to
                // re-enter its credentials. A source built either way moves
                // the scope, and that load replaces the snapshot block by block
                // (with no snapshot, the feed read without a source, likewise).
                if (sourcelessLoadWouldReplace(scopeKey)) {
                    if (!settledWithoutSource) noSourceComing.first { sourceless -> sourceless }
                    throw NoActiveSourceException()
                }
            }
            // Its covers resolved above, now that the source is in.
            val seed = if (buildsOnSourceless) contentOf(scopeKey) else null
            val load = HomeLoad(scopeKey, providerId, profileId, signalTicksBeforeLoad, seed = seed)
            load.run()
            if (perf != null) {
                val result = if (matchesCurrentScope(providerId, profileId)) "ok" else "superseded"
                // A block whose read failed doesn't fail the load (it keeps what is up).
                YoinPerf.end(perf, "provider" to providerId, "result" to result, "failed" to load.failedBlocks)
            }
        } catch (cancellation: CancellationException) {
            // The scope moved on (or a refresh restarted it) mid-load.
            if (perf != null) YoinPerf.end(perf, "provider" to providerId, "result" to "superseded")
            throw cancellation
        } catch (e: Exception) {
            if (perf != null) {
                YoinPerf.end(perf, "provider" to providerId, "result" to "error", "err" to e.javaClass.simpleName)
            }
            if (!matchesCurrentScope(providerId, profileId)) return
            // Content of this scope already up (cached, the local tier, or the
            // feed a same-scope reload started from) stays rather than an
            // error — and so does the account's snapshot with no source coming.
            if (contentOf(scopeKey) == null && e !is NoActiveSourceException) {
                val detail = e.message
                emit(
                    HomeUiState.Error(
                        message = detail ?: "Failed to load home content",
                        messageText = if (detail != null) {
                            UiText.Raw(detail)
                        } else {
                            UiText.Res(R.string.home_error_load_failed)
                        },
                    ),
                    profileId
                )
            }
        }
    }

    /** The content up (or queued while editing) when it belongs to [scopeKey]. */
    private fun contentOf(scopeKey: String): HomeUiState.Content? =
        currentContent()?.takeIf { contentScopeKey == scopeKey }

    /**
     * Whether the feed up is [profileId]'s read without a source, now that a
     * source of [providerId] has come for it: what that load splices into.
     */
    private fun sourcelessFeedUp(providerId: String?, profileId: String?): Boolean = providerId != null &&
        !profileId.isNullOrBlank() &&
        contentOf(homeScopeKey(null, profileId)) != null

    /**
     * Whether a sourceless load of [scopeKey] would put its feed over another
     * one up (or queued while editing) — a snapshot painted ahead of the
     * source, whose scope is its provider's. A load onto [scopeKey]'s own
     * content (a reload of a sourceless feed) splices into it instead.
     */
    private fun sourcelessLoadWouldReplace(scopeKey: String): Boolean =
        currentContent() != null && contentOf(scopeKey) == null

    /** [scopeKey]'s content was just published on signals read at [stamp] (null: built without them). */
    private fun recordSignalStamp(scopeKey: String, stamp: Long?) {
        if (stamp != null) signalStamps[scopeKey] = stamp else signalStamps.remove(scopeKey)
    }

    /**
     * A load just published [scopeKey]'s content on signals read at
     * [publishedStamp], as it began. A memory-signal tick that came in while
     * they were built was left to the load ([HomeLoad.signalsPending]) or
     * dropped (Loading had nothing to splice into), and Room won't tick the
     * same stamp again — so a tick of this scope since [ticksBeforeLoad] with
     * another stamp is replayed.
     */
    private fun replaySignalTickMissedByLoad(scopeKey: String, publishedStamp: Long?, ticksBeforeLoad: Int) {
        if (signalTickCount == ticksBeforeLoad) return
        val (tickScopeKey, tickStamp) = lastSignalTick ?: return
        if (tickScopeKey == scopeKey && tickStamp != publishedStamp) signalTickReplays.update { it + 1 }
    }

    /**
     * Debug-only Home marks (docs/perf/yoinperf-logging.md), on publish:
     * `home.loading` when the feed falls back to Loading (a refresh with
     * nothing cached to paint), and `home.content` once, for the first
     * Content this VM publishes.
     */
    private fun markPerf(next: HomeUiState, src: String?) {
        if (!YoinPerf.enabled) return
        if (next is HomeUiState.Loading) {
            if ((frozenState ?: published) !is HomeUiState.Loading) {
                YoinPerf.mark("home.loading", "ms_since_process_start" to YoinPerf.sinceProcessStart())
            }
            return
        }
        val content = next as? HomeUiState.Content ?: return
        if (perfContentMarked) return
        perfContentMarked = true
        val sections = listOf(
            content.activities.isNotEmpty(),
            content.widgetGrid.isNotEmpty(),
            content.recentlyAddedTracks.isNotEmpty() || content.recentlyAddedAlbums.isNotEmpty(),
            content.rediscover.isNotEmpty(),
            content.recentlyPlayed.isNotEmpty(),
            content.playlists.isNotEmpty()
        ).count { it }
        YoinPerf.mark(
            "home.content",
            "ms_since_process_start" to YoinPerf.sinceProcessStart(),
            "sections" to sections,
            "src" to src
        )
    }

    fun buildCoverArtUrl(coverArtId: String): String =
        repository.resolveSubsonicCoverUrl(coverArtId, size = 320).orEmpty()

    private fun newCoverArtUrlBuilder(): (String) -> String = { coverArtId -> buildCoverArtUrl(coverArtId) }

    // ── Snapshot (P2 PR3) ────────────────────────────────────────────────

    /**
     * Start reading [profileId]'s snapshot, and the account's layout beside
     * it, unless a read is already out or in. Off the main thread from start
     * to end: its answer reaches the main thread in one hop, so a cold
     * start's first frames, busy there, can't run [paintableSnapshot]'s wait
     * out on a read that was in long before (the layout used to come through
     * Room's observed flow and the main thread, and often lost that race).
     */
    private fun readSnapshot(profileId: String) {
        val store = snapshotStore ?: return
        if (profileId in snapshotReads) return
        snapshotReads[profileId] = viewModelScope.async(ioDispatcher) {
            try {
                coroutineScope {
                    val layout = async { readLayoutOrDefault(profileId) }
                    val snapshot = store.read(profileId)
                    if (snapshot == null) {
                        layout.cancel()
                        null
                    } else {
                        SnapshotRead(snapshot, layout.await())
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                null
            }
        }
    }

    /** [profileId]'s layout read once; one that can't be read is the default, as [observeHomeLayout] would show. */
    private suspend fun readLayoutOrDefault(profileId: String): HomeLayout = try {
        HomeLayout.fromDocument(homeLayoutStore.readDocument(profileId))
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        HomeLayout.Default
    }

    /**
     * [profileId]'s snapshot as a feed to paint, with the scope it belongs to
     * (its provider's), or null: no snapshot, one of another provider than
     * [providerId] — the account's source disagrees, so it isn't this
     * account's feed — or a read that, with the account's layout, isn't in
     * within [SNAPSHOT_READ_WAIT_MS] (the load goes ahead with Loading). It
     * paints in that layout, put up first ([adoptLayout]): drawn in the
     * default's sections, it would rearrange as soon as the account's own
     * lands. With no source yet ([providerId] null) it paints on its own word
     * and is checked when the source arrives: then only a source of its
     * provider finds it up as this scope's content.
     */
    private suspend fun paintableSnapshot(providerId: String?, profileId: String?): Pair<String, HomeUiState.Content>? {
        val id = profileId?.takeIf(String::isNotBlank) ?: return null
        readSnapshot(id)
        val read = snapshotReads[id] ?: return null
        val found = withTimeoutOrNull(SNAPSHOT_READ_WAIT_MS) { read.await() }
        // Taken (a scope change cancelling this wait leaves it to the next load).
        snapshotReads.remove(id)
        if (!read.isCompleted) read.cancel()
        val paintable = found?.takeIf { providerId == null || it.snapshot.provider == providerId }
        if (YoinPerf.enabled) {
            val result = when {
                paintable != null -> "paint"
                found != null -> "provider"
                read.isCancelled -> "late"
                else -> "none"
            }
            YoinPerf.mark("home.snapshot.paint", "result" to result)
        }
        if (paintable == null) return null
        val snapshot = paintable.snapshot
        adoptLayout(id, paintable.layout)
        val content = snapshot.feed.toHomeContent { key -> snapshotCoverUrl(key, snapshot.provider) }
        return homeScopeKey(snapshot.provider, id) to content
    }

    /**
     * Put [profileId]'s [layout] up ahead of a feed of that account — unless
     * Home already holds that account's own, observed ([observeHomeLayout]),
     * which is at least as new.
     */
    private fun adoptLayout(profileId: String, layout: HomeLayout) {
        if (layoutReadFor.value == profileId) return
        _homeLayout.value = layout
        layoutReadFor.value = profileId
        homeLayoutCache[profileId] = layout
    }

    /**
     * Before [profileId]'s feed from this process's cache paints (an account
     * switched back to): put that account's own layout up first. Painted in
     * the outgoing account's sections, the feed would rearrange as soon as
     * its own landed — sections springing through each other. This process
     * has usually seen it ([homeLayoutCache]); else its first read is waited
     * for, as long as a snapshot's read at most.
     */
    private suspend fun awaitOwnLayout(profileId: String?) {
        val id = profileId?.takeIf(String::isNotBlank) ?: return
        if (layoutReadFor.value == id) return
        val seen = homeLayoutCache[id]
        if (seen != null) {
            adoptLayout(id, seen)
            return
        }
        withTimeoutOrNull(SNAPSHOT_READ_WAIT_MS) { layoutReadFor.first { layoutProfileId -> layoutProfileId == id } }
    }

    /**
     * The covers of [scopeKey]'s feed that couldn't resolve when it went up —
     * a snapshot painted before the account's source — resolved now that the
     * source is in. The cards' covers reveal over their type icons; the
     * activities and shelves follow [coverArtUrlBuilder]. Not a fresh feed,
     * so nothing is written back.
     */
    private fun resolveSnapshotCovers(scopeKey: String, providerId: String, profileId: String?) {
        val shown = contentOf(scopeKey) ?: return
        val resolved = shown.withResolvedCovers { key -> snapshotCoverUrl(key, providerId) }
        if (resolved !== shown) emit(resolved, profileId)
    }

    /**
     * A snapshot cover [key] as a URL: through the active source when it is
     * of the snapshot's [provider]; until then a URL key is its own URL (every
     * source serves one as itself) and a source-relative id waits (null).
     */
    private fun snapshotCoverUrl(key: String, provider: String): String? {
        val ref = CoverRef.fromStorageKey(key) ?: return null
        if (repository.currentProviderId() == provider) return repository.resolveCoverUrl(ref, size = HOME_COVER_SIZE)
        return (ref as? CoverRef.Url)?.url
    }

    /**
     * Content of [scopeKey] just went up: kept in memory for this process,
     * and queued as [profileId]'s snapshot (written in the background,
     * conflated and capped by the store) — once something this process read
     * is in it ([snapshotOnlyScopes]): the snapshot as painted, or with a
     * played card taken off at most, is what is on disk already. A feed read
     * without a source names no provider, so it isn't written. Its network
     * blocks no read has filled yet ([unreadBlocks]) keep what the file has.
     */
    private fun keep(scopeKey: String, providerId: String?, profileId: String?, content: HomeUiState.Content) {
        homeContentCache[scopeKey] = content
        val store = snapshotStore ?: return
        if (scopeKey in snapshotOnlyScopes) return
        if (providerId == null || profileId.isNullOrBlank()) return
        store.save(profileId, providerId, unread = unreadBlocks[scopeKey].orEmpty()) { content.toSnapshotFeed() }
    }

    /** A block read by this process just went into [scopeKey]'s content: from now on it is written back ([keep]). */
    private fun markFresh(scopeKey: String) {
        snapshotOnlyScopes -= scopeKey
    }

    /**
     * Whether [content]'s Activities are Spotify's endpoint feed, which a
     * local activity-log write leaves alone: this process's own (kept through
     * a failed reload too, see [HomeLoad.activitiesFor]), or [scopeKey]'s
     * snapshot's only while a load of that scope still waits on the endpoint.
     */
    private fun endpointFeedOwns(scopeKey: String, content: HomeUiState.Content): Boolean =
        content.activitiesFromRemote &&
            repository.currentProviderId() == MediaId.PROVIDER_SPOTIFY &&
            (scopeKey !in snapshotEndpointFeeds || activeLoad?.remoteFeedPending == scopeKey)

    /** A cover resolved for a card, with the storage key it came from (what a snapshot keeps). */
    private fun cardCover(ref: CoverRef?, subsonicFallback: MediaId? = null): Pair<String?, String?> {
        val fallback = subsonicFallback
            ?.takeIf { id -> id.provider == MediaId.PROVIDER_SUBSONIC }
            ?.let { id -> CoverRef.SourceRelative(id.rawId) }
        repository.resolveCoverUrl(ref, size = HOME_COVER_SIZE)?.let { url -> return url to CoverRef.toStorageKey(ref) }
        fallback?.let { cover ->
            repository.resolveCoverUrl(cover, size = HOME_COVER_SIZE)?.let { url ->
                return url to CoverRef.toStorageKey(cover)
            }
        }
        return null to CoverRef.toStorageKey(ref ?: fallback)
    }

    /**
     * One load of a scope, published in tiers (P2 PR2) rather than all at
     * once behind its slowest read. The local tier — the activity log, the
     * grid from its persisted pools of any age, the noted track — goes up
     * first; the memory signals, the pools' rotation, Recently Added, Recently
     * Played, Your Playlists, the hero's footnote and Spotify's
     * recently-played feed each splice into that same Content as they land.
     * A splice owns its own fields and re-derives what reads them (the grid,
     * Rediscover, Recently Played's dedupe), so blocks may land in any order.
     * Until the local tier is in they collect in a draft it publishes; onto
     * this scope's content already up (the in-memory cache, a same-scope
     * reload) they go straight. A block whose read fails keeps what is up.
     * Every section loads whatever the layout shows (see [homeLayout]).
     *
     * Profile scoping is the repository's job here: every read and write
     * reached from a load resolves the active profile itself, so there is no
     * profile id to thread through. Grid pools, activities, notes, ratings
     * and play history key off profileId+provider from the same
     * `activeProfileId` StateFlow this ViewModel watches; the Spotify library
     * reads key off the active source's own profile id, which is that same
     * profile's. Each splice checks the scope is still this one.
     */
    private inner class HomeLoad(
        private val scopeKey: String,
        private val providerId: String?,
        private val profileId: String?,
        private val signalTicksBeforeLoad: Int,
        // The account's feed read without a source, up as this scope's: the
        // draft starts from it (it stays on screen meanwhile) instead of empty.
        private val seed: HomeUiState.Content? = null
    ) {
        private val spotify = providerId == MediaId.PROVIDER_SPOTIFY && !profileId.isNullOrBlank()

        // The feed being built while nothing of this scope is up — or only
        // the feed read without a source ([seed]); null once the local tier
        // has opened it (from the start on a same-scope reload or a cache paint).
        private var draft: HomeUiState.Content? = when {
            seed != null -> seed
            contentOf(scopeKey) == null -> HomeUiState.Content(activities = emptyList(), ownerProfileId = profileId)
            else -> null
        }

        init {
            // Built from nothing: each network block is unread until its read
            // lands — on Spotify, Activities too, until its endpoint answers.
            if (draft != null && seed == null) {
                unreadBlocks[scopeKey] = HomeNetworkBlock.unreadFromNothing(endpointActivities = spotify)
            }
        }

        /** This load's network reads that failed (Recently Added, Recently Played, Your Playlists, Spotify's feed). */
        var failedBlocks = 0
            private set

        private var localTierIn = false

        // What the grid is built from once the local tier is in: the
        // persisted pools (then their rotation) and the noted-track 1×2. A
        // read that failed ([poolsRead] / [notedTrackRead] false) keeps what
        // is up: the covers, re-packed around the wide cards, or the note card.
        private var pools: YoinRepository.HomeGridPoolSnapshot? = null
        private var poolsRead = false
        private var notedTrack: Pair<HomeWidgetCard, MediaId>? = null
        // The notes after it, for the longer shelves (jbiSignalLimit).
        private var notedExtras: List<Pair<HomeWidgetCard, MediaId>> = emptyList()
        private var notedTrackRead = false

        // The activity log as read, and Spotify's endpoint feed: in (answered
        // or failed), and its events (null: the read failed).
        private var localActivities: List<ActivityEvent>? = null
        private var remoteFeedIn = !spotify
        private var remoteFeed: List<ActivityEvent>? = null

        // Recently Played as read, before the Activities dedupe.
        private var recentlyPlayedRead: List<Album>? = null

        // A hero up without its footnote, left for Spotify's endpoint: its
        // hero is the endpoint's once that answers, so the local tier's isn't
        // resolved ahead of it (on a cold detail cache, a Spotify request).
        private var footnotePending = false

        // This load's memory signals: built, then published (stamp recorded).
        private var signals: MemorySignals? = null
        private var signalsBuilt = false
        private var signalsPublished = false

        /** This load's scope while its signals aren't on screen yet ([observeMemorySignals] waits for them). */
        val signalsPending: String? get() = scopeKey.takeUnless { signalsPublished }

        /** This load's scope while Spotify's endpoint hasn't answered it yet ([endpointFeedOwns]). */
        val remoteFeedPending: String? get() = scopeKey.takeUnless { remoteFeedIn }

        suspend fun run() {
            activeLoad = this
            var failed = false
            try {
                coroutineScope {
                    // One library playlist read feeds the shelf and, when due,
                    // the pools' rotation.
                    val playlistsRead = async(start = CoroutineStart.LAZY) {
                        guardedListResult { repository.getPlaylists() }
                    }
                    launch { spliceSignals(loadMemorySignals()) }
                    launch { spliceRecentlyAdded(loadRecentlyAdded()) }
                    launch { splicePlaylists(playlistsRead.await()) }
                    launch {
                        spliceRecentlyPlayed(
                            guardedListResult { repository.getRecentlyPlayedAlbums(HOME_RECENTLY_PLAYED_LIMIT) }
                        )
                    }
                    if (spotify) launch { spliceRemoteFeed(loadSpotifyFeed()) }
                    // Launched last: whatever above lands at once rides up
                    // with the local tier instead of right behind it.
                    launch { loadLocalTier(scope = this, playlistsRead = playlistsRead) }
                }
                // Without a source there is no local tier to put up first: a
                // sourceless load publishes once, with every read in.
                draft?.let { pending ->
                    if (matchesCurrentScope(providerId, profileId)) {
                        draft = null
                        markFresh(scopeKey)
                        publish(pending, perfSrc = "disk")
                        settleSignals()
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (e: Exception) {
                failed = true
                // Built on the feed up: the blocks that landed before the
                // local tier failed go up rather than with the load.
                val pending = draft
                if (seed != null && pending != null && pending !== seed && matchesCurrentScope(providerId, profileId)) {
                    draft = null
                    publish(pending, perfSrc = null)
                }
                throw e
            } finally {
                if (activeLoad === this) activeLoad = null
                // Failed before its signals went up: a tick it held back
                // ([signalsPending]) is replayed onto the feed that stays.
                if (failed && !signalsPublished) {
                    replaySignalTickMissedByLoad(scopeKey, signalStamps[scopeKey], signalTicksBeforeLoad)
                }
            }
        }

        private suspend fun loadLocalTier(scope: CoroutineScope, playlistsRead: Deferred<Result<List<Playlist>>>) {
            // The one read a load can't do without: a throw fails it, as before.
            val activities = repository.getRecentActivities(limit = HOME_ACTIVITY_LIMIT).first()
            // Pools of any age go up now; expired ones rotate right behind —
            // the shelf's one network moment per [GRID_POOLS_TTL_MS]. A failed
            // read can't tell fresh pools from none: no rotation on it, the
            // next load reads again.
            val fresh = guardedResult { repository.getCachedHomeGridPools(maxAgeMs = GRID_POOLS_TTL_MS) }
            val persisted = if (fresh.getOrNull() != null) {
                fresh
            } else {
                guardedResult { repository.getCachedHomeGridPools(maxAgeMs = null) }
            }
            pools = persisted.getOrNull()
            poolsRead = persisted.isSuccess
            val note = loadNotedTrackCards()
            notedTrack = note.getOrNull()?.primary
            notedExtras = note.getOrNull()?.extras.orEmpty()
            notedTrackRead = note.isSuccess
            localActivities = activities
            localTierIn = true
            if (fresh.isSuccess && fresh.getOrNull() == null) {
                scope.launch { spliceRotatedPools(fetchAndPersistGridPools(playlistsRead)) }
            }
            spliceActivities(scope) { latest ->
                val grid = gridWith(latest, memory = latest.memoryCard())
                latest.copy(
                    widgetGrid = grid,
                    // The noted song it may now show leaves the shelf.
                    rediscover = rediscoverFor(
                        signals = scopeSignals[scopeKey],
                        grid = grid,
                        pill = latest.memoryPill,
                        recentlyAdded = latest.recentlyAdded(),
                        fallback = latest.rediscover
                    )
                )
            }
        }

        private fun spliceSignals(built: MemorySignals?) {
            signals = built
            signalsBuilt = true
            if (built != null) scopeSignals[scopeKey] = built
            splice(fresh = built != null) { latest ->
                // Unscoped / failed: keep the pill, memory 1×2 and cover marks up.
                val pill = built?.pill ?: latest.memoryPill
                val memory = if (built != null) built.memoryCard else latest.memoryCard()
                val memoryExtras = if (built != null) built.extraMemoryCards else latest.widgetGrid.extraMemoryCards()
                val grid = gridWith(latest, memory, memoryExtras)
                latest.copy(
                    widgetGrid = grid,
                    memoryPill = pill,
                    rediscover = rediscoverFor(built, grid, pill, latest.recentlyAdded(), fallback = latest.rediscover),
                    albumMemoryMarks = built?.albumMarks ?: latest.albumMemoryMarks
                )
            }
        }

        /** [rotated]: the next batch; null when none came (offline): the shelf stays as it is. */
        private fun spliceRotatedPools(rotated: YoinRepository.HomeGridPoolSnapshot?) {
            if (rotated == null) return
            pools = rotated
            poolsRead = true
            // The wide cards up stay as they are, so Rediscover's dedupe stands.
            splice { latest ->
                latest.copy(
                    widgetGrid = buildWidgetGrid(
                        rotated,
                        memory = latest.memoryCard(),
                        note = latest.notedTrackCard(),
                        extras = latest.widgetGrid.extraSignalCards(),
                    )
                )
            }
        }

        private fun spliceRecentlyAdded(read: Result<RecentlyAdded>) {
            val added = read.getOrNull() ?: return failed()
            splice(filled = HomeNetworkBlock.RecentlyAdded) { latest ->
                latest.copy(
                    recentlyAddedTracks = added.tracks,
                    recentlyAddedAlbums = added.albums,
                    rediscover = rediscoverFor(
                        signals = scopeSignals[scopeKey],
                        grid = latest.widgetGrid,
                        pill = latest.memoryPill,
                        recentlyAdded = added,
                        fallback = latest.rediscover
                    )
                )
            }
        }

        private fun splicePlaylists(read: Result<List<Playlist>>) {
            // A read out before a deletion landed still lists that playlist.
            val playlists = read.getOrNull()
                ?.filterNot { playlist -> renameKey(profileId, playlist.id) in deletedPlaylists }
                ?: return failed()
            splice(filled = HomeNetworkBlock.Playlists) { latest ->
                latest.copy(playlists = playlists.distinctBy { it.id }.take(HOME_PLAYLIST_LIMIT))
            }
        }

        private fun spliceRecentlyPlayed(read: Result<List<Album>>) {
            val albums = read.getOrNull()?.distinctBy { it.id } ?: return failed()
            recentlyPlayedRead = albums
            splice(filled = HomeNetworkBlock.RecentlyPlayed) { latest ->
                latest.copy(recentlyPlayed = albums.notShownIn(latest.activities))
            }
        }

        /** A network read of this load failed: what is up stays (debug: counted in `home.refresh`). */
        private fun failed() {
            failedBlocks++
        }

        private suspend fun spliceRemoteFeed(feed: List<ActivityEvent>?) {
            if (feed == null) failed()
            remoteFeed = feed
            remoteFeedIn = true
            // Answered or failed, Activities are this load's now: the
            // endpoint's, or the activity log a failed read hands them to.
            coroutineScope {
                spliceActivities(scope = this, fresh = feed != null, filled = HomeNetworkBlock.Activities) { it }
            }
        }

        /**
         * Spotify's Activities: the recently-played endpoint, falling back to
         * the activity log when it fails (user-read-recently-played not
         * granted) or has no plays. Null = the read failed.
         */
        private suspend fun loadSpotifyFeed(): List<ActivityEvent>? = try {
            repository.getSpotifyRecentActivities(limit = HOME_ACTIVITY_LIMIT)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        }

        /**
         * Splice the Activities this load now has (see [activitiesFor]) and
         * what [also] derives from them; [fresh]: a read just landed (not a
         * failed endpoint read); [filled] as [splice]'s. A new hero drops the
         * footnote of the old one and resolves its own — on a cold detail
         * cache a network read — then splices it in if that hero is still up.
         * On Spotify that waits for the endpoint's answer ([footnotePending]).
         */
        private fun spliceActivities(
            scope: CoroutineScope,
            fresh: Boolean = true,
            filled: HomeNetworkBlock? = null,
            also: (HomeUiState.Content) -> HomeUiState.Content
        ) {
            var heroToResolve: List<ActivityEvent>? = null
            splice(fresh, filled) { latest ->
                val (activities, fromRemote) = activitiesFor(latest)
                val heroChanged = !sameHero(activities, latest.activities)
                if (heroChanged || footnotePending) heroToResolve = activities
                also(
                    latest.copy(
                        activities = activities,
                        activitiesFromRemote = fromRemote,
                        activityHeroFootnote = latest.activityHeroFootnote.takeUnless { heroChanged },
                        activityHeroYear = latest.activityHeroYear.takeUnless { heroChanged },
                        activityHeroSongCount = latest.activityHeroSongCount.takeUnless { heroChanged },
                        activityHeroMinutes = latest.activityHeroMinutes.takeUnless { heroChanged },
                        activityHeroVersion = latest.activityHeroVersion.takeUnless { heroChanged },
                        activityHeroExplicit = latest.activityHeroExplicit && !heroChanged,
                        recentlyPlayed = recentlyPlayedRead?.notShownIn(activities) ?: latest.recentlyPlayed
                    )
                )
            }
            val activities = heroToResolve ?: return
            footnotePending = spotify && !remoteFeedIn
            if (footnotePending) return
            scope.launch {
                val footnote = loadActivityHeroFootnote(activities)
                // Its hero's, not a block of the feed: onto a snapshot alone
                // it doesn't make that snapshot new.
                splice(fresh = false) { latest ->
                    if (!sameHero(latest.activities, activities)) {
                        latest
                    } else {
                        latest.copy(
                            activityHeroFootnote = footnote.text,
                            activityHeroYear = footnote.year,
                            activityHeroSongCount = footnote.songCount,
                            activityHeroMinutes = footnote.minutes,
                            activityHeroVersion = footnote.version,
                            activityHeroExplicit = footnote.explicit
                        )
                    }
                }
            }
        }

        /**
         * Whose Activities go up: Spotify's endpoint feed once it has plays —
         * and, while it hasn't answered or when it fails, the endpoint feed
         * already up stays (a local write never clobbers it). The snapshot's
         * endpoint feed only holds while the read is out: it is an earlier
         * process's, maybe days old, so a failed read hands it to the
         * activity log like a cold start without a snapshot. Otherwise the
         * activity log, as read (until then, what's up). Activities read by
         * this load are no longer the snapshot's ([snapshotEndpointFeeds]).
         */
        private fun activitiesFor(latest: HomeUiState.Content): Pair<List<ActivityEvent>, Boolean> {
            val endpoint = remoteFeed
            val local = localActivities
            val feedUpIsSnapshots = scopeKey in snapshotEndpointFeeds
            return when {
                spotify && !endpoint.isNullOrEmpty() -> {
                    snapshotEndpointFeeds -= scopeKey
                    endpoint to true
                }
                spotify && latest.activitiesFromRemote &&
                    (!remoteFeedIn || (endpoint == null && !feedUpIsSnapshots)) -> latest.activities to true

                else -> {
                    if (local != null) snapshotEndpointFeeds -= scopeKey
                    (local ?: latest.activities) to false
                }
            }
        }

        /**
         * The grid with [memory] as its memory 1×2: rebuilt from the pools
         * once the local tier has read them; before that (a splice onto
         * content already up), or when they couldn't be read, the cards up
         * are re-packed around it.
         */
        private fun gridWith(
            latest: HomeUiState.Content,
            memory: Pair<HomeWidgetCard, MediaId?>?,
            memoryExtras: List<Pair<HomeWidgetCard, MediaId?>> = latest.widgetGrid.extraMemoryCards(),
        ): List<HomeWidgetCard> {
            val noteRead = localTierIn && notedTrackRead
            val note = if (noteRead) notedTrack else latest.notedTrackCard()
            val noteExtras = if (noteRead) notedExtras else latest.widgetGrid.extraNoteCards()
            val extras = interleaveSignals(memoryExtras, noteExtras)
            return if (localTierIn && poolsRead) {
                buildWidgetGrid(pools, memory = memory, note = note, extras = extras)
            } else {
                repackWidgetGrid(latest.widgetGrid, memory = memory, note = note, extras = extras)
            }
        }

        /**
         * Apply [transform] to this scope's newest content — the draft until
         * the local tier opens it to the screen. Synchronous from read to
         * publish, so splices landing together build on each other. [fresh]:
         * it carries a block this load just read, so a snapshot it lands on
         * is written back from now on ([markFresh]); a failed read's splice
         * doesn't. [filled]: the network block it brings, read now — no longer
         * one the content lacks ([unreadBlocks]); written so even when it
         * changes nothing up (read empty over a feed built empty), or the
         * write already queued would fill it from the file.
         */
        private fun splice(
            fresh: Boolean = true,
            filled: HomeNetworkBlock? = null,
            transform: (HomeUiState.Content) -> HomeUiState.Content
        ) {
            if (!matchesCurrentScope(providerId, profileId)) return
            if (fresh) markFresh(scopeKey)
            val pending = draft
            if (pending != null) {
                if (filled != null) markFilled(filled)
                draft = transform(pending)
                openIfReady()
                return
            }
            val latest = contentOf(scopeKey) ?: return
            val nowRead = filled != null && markFilled(filled)
            val next = transform(latest)
            if (next != latest) {
                publish(next, perfSrc = null)
            } else if (nowRead) {
                keep(scopeKey, providerId, profileId, latest)
            }
            settleSignals()
        }

        /**
         * Publish the draft once the local tier is in (a sourceless load: at
         * its end, see [run]). Spotify's Activities are its endpoint's: an
         * empty local tier (no activity log, no pools) waits for that answer
         * rather than flash an empty feed.
         */
        private fun openIfReady() {
            val pending = draft ?: return
            if (!localTierIn || providerId == null) return
            val localTierEmpty = localActivities.isNullOrEmpty() && pools.isNullOrEmpty()
            if (!remoteFeedIn && localTierEmpty) return
            draft = null
            // Built from this load's reads alone.
            markFresh(scopeKey)
            publish(pending, perfSrc = "disk")
            settleSignals()
        }

        /** [block] is read now; whether it was one [scopeKey]'s content lacked ([unreadBlocks]). */
        private fun markFilled(block: HomeNetworkBlock): Boolean {
            val unread = unreadBlocks[scopeKey] ?: return false
            if (block !in unread) return false
            unreadBlocks[scopeKey] = unread - block
            return true
        }

        private fun publish(content: HomeUiState.Content, perfSrc: String?) {
            keep(scopeKey, providerId, profileId, content)
            emit(content, profileId, perfSrc = perfSrc)
            contentScopeKey = scopeKey
        }

        /** This load's signals just reached the screen: record their stamp, replay a tick they missed. */
        private fun settleSignals() {
            if (!signalsBuilt || signalsPublished || draft != null) return
            signalsPublished = true
            val stamp = signals?.stamp
            recordSignalStamp(scopeKey, stamp)
            replaySignalTickMissedByLoad(scopeKey, stamp, signalTicksBeforeLoad)
        }
    }

    /**
     * Albums the Activities bento doesn't already show as an album card
     * ([homeActivityAlbumCards]). Not every event's album: a song played from
     * Songs or a playlist names its album too, but the bento never shows a
     * song, and a playlist's card shows the playlist (QA L12-B6).
     */
    private fun List<Album>.notShownIn(activities: List<ActivityEvent>): List<Album> {
        val shown = homeActivityAlbumCards(activities)
        return filterNot { album -> album.id.rawId in shown }
    }

    /**
     * Library items added within the last 30 days, newest first (a week until
     * owner 2026-10-05 — the taller tablet section ran short). Provider-agnostic:
     * reads the unified starred/saved library ([YoinRepository.getStarred]) once
     * and keeps both tracks and albums whose `addedAt` parses to within the
     * window (tracks feed the 2×2 grid, albums the scrolling shelf — Figma
     * 622:777). A failed read is a failure (the shelf up stays), not an empty
     * shelf; cooperative cancellation is rethrown.
     */
    private suspend fun loadRecentlyAdded(): Result<RecentlyAdded> = guardedResult {
        val cutoff = System.currentTimeMillis() - RECENTLY_ADDED_WINDOW_MS
        val starred = repository.getStarred()
        val tracks = starred.tracks
            .withinRecentlyAddedWindow(cutoff, RECENTLY_ADDED_TRACK_LIMIT, key = { it.id }) { it.addedAt }
        val albums = starred.albums
            .withinRecentlyAddedWindow(cutoff, RECENTLY_ADDED_ALBUM_LIMIT, key = { it.id }) { it.addedAt }
        RecentlyAdded(tracks = tracks, albums = albums)
    }

    @OptIn(FlowPreview::class)
    private fun observeRecentHistory() {
        viewModelScope.launch {
            // Room re-emits on every activity_events insert — i.e. every track
            // change and every detail-page visit. Debounce coalesces those
            // bursts so a rapid skip-through doesn't rebuild per song.
            repository.getRecentActivities(limit = HOME_ACTIVITY_LIMIT)
                .debounce(RECENT_HISTORY_DEBOUNCE_MS)
                .collectLatest { localActivities ->
                    val providerId = repository.currentProviderId()
                    val profileId = activeProfileId.value
                    val scopeKey = homeScopeKey(providerId, profileId)
                    if (contentScopeKey != scopeKey) return@collectLatest
                    val currentContent = currentContent() ?: return@collectLatest
                    // The recently-played endpoint owns the Spotify feed ONLY when
                    // the activities actually came from it; on the local fallback
                    // (scope missing / no recent plays) the feed must keep
                    // live-updating from local writes like every other provider.
                    // Otherwise a local activity-event write must not clobber the
                    // endpoint feed — a snapshot's only while the endpoint read
                    // is out ([endpointFeedOwns]).
                    val keepEndpointFeed = endpointFeedOwns(scopeKey, currentContent)
                    val effectiveActivities =
                        if (keepEndpointFeed) currentContent.activities else localActivities
                    // Only re-resolve the hero footnote when the hero actually
                    // changed — resolving per emission is wasted work, and a
                    // transient getAlbum failure would wipe a good footnote.
                    val newHero = selectHomeHeroActivity(effectiveActivities)
                    val oldHero = selectHomeHeroActivity(currentContent.activities)
                    val heroUnchanged = newHero?.entityType == oldHero?.entityType &&
                        newHero?.entityId == oldHero?.entityId
                    val footnote = if (heroUnchanged) {
                        null
                    } else {
                        loadActivityHeroFootnote(effectiveActivities)
                    }
                    // Apply to the LATEST content, owning only the activity
                    // fields: a snapshot write would revert a pill / grid
                    // update that landed while the footnote loaded.
                    if (!matchesCurrentScope(providerId, profileId) || contentScopeKey != scopeKey) {
                        return@collectLatest
                    }
                    val latest = currentContent() ?: return@collectLatest
                    // The endpoint's feed landed while the footnote loaded: it owns Activities now.
                    if (!keepEndpointFeed && endpointFeedOwns(scopeKey, latest)) return@collectLatest
                    val nextContent = if (footnote == null) {
                        latest.copy(
                            activities = effectiveActivities,
                            activitiesFromRemote = keepEndpointFeed,
                        )
                    } else {
                        latest.copy(
                            activities = effectiveActivities,
                            activitiesFromRemote = keepEndpointFeed,
                            activityHeroFootnote = footnote.text,
                            activityHeroYear = footnote.year,
                            activityHeroSongCount = footnote.songCount,
                            activityHeroMinutes = footnote.minutes,
                            activityHeroVersion = footnote.version,
                            activityHeroExplicit = footnote.explicit,
                        )
                    }
                    if (!keepEndpointFeed) {
                        // The activity log as read now: a block of this
                        // process's, no longer a snapshot's endpoint feed.
                        snapshotEndpointFeeds -= scopeKey
                        markFresh(scopeKey)
                    }
                    // Nothing moved (the endpoint feed kept, or the log as up):
                    // no publish, and nothing to write back.
                    if (nextContent == latest) return@collectLatest
                    keep(scopeKey, providerId, profileId, nextContent)
                    emit(nextContent, profileId)
                }
        }
    }

    /**
     * Keep the widget grid's two memory-flavoured cards and the header's
     * Memories pill live. Note / track rating / album review writes create NO
     * activity event (they go straight to their Room tables from Now Playing
     * and the detail pages), so Home listens to the tables' change stamps
     * directly and splices refreshed wide cards into the current grid — plain
     * recommendation cards stay as loaded; only a full refresh re-rolls those.
     */
    @OptIn(FlowPreview::class)
    private fun observeMemorySignals() {
        viewModelScope.launch {
            // A replay re-sends the latest tick ([replaySignalTickMissedByLoad]).
            var builtTurn = jbiMemoryTurn.value
            combine(
                repository.observeMemorySignalStamp().debounce(RECENT_HISTORY_DEBOUNCE_MS),
                signalTickReplays,
                jbiMemoryTurn,
            ) { stamp, _, _ -> stamp }
                .collectLatest { stamp ->
                    // A new turn (the app came back after a while) deals the memory cards again.
                    val newTurn = jbiMemoryTurn.value != builtTurn
                    // The tick belongs to the scope it started in; if that
                    // moves while it builds, it is dropped, never "kept".
                    val providerId = repository.currentProviderId()
                    val profileId = activeProfileId.value
                    val scopeKey = homeScopeKey(providerId, profileId)
                    signalTickCount++
                    lastSignalTick = scopeKey to stamp
                    if (contentScopeKey != scopeKey) return@collectLatest
                    val currentContent = currentContent() ?: return@collectLatest
                    // A load of this scope is still building its signals (the
                    // local tier is up without them): it publishes them and
                    // replays this tick if they come out older.
                    if (activeLoad?.signalsPending == scopeKey) return@collectLatest
                    // Nothing moved since the last build read this stamp — the
                    // first tick replays the one the load itself just built on.
                    if (!newTurn && signalStamps[scopeKey] == stamp) return@collectLatest
                    // Live splices keep the grid's memory album while it still
                    // qualifies — writing on it shouldn't reshuffle the grid;
                    // a new turn is exactly when it should change.
                    val shownMemoryAlbum = currentContent.widgetGrid
                        .firstOrNull { it.target is HomeWidgetTarget.MemoryFocus }
                        ?.let(::memoryCardAlbumId)
                        ?.takeUnless { newTurn }
                    builtTurn = jbiMemoryTurn.value
                    val signals = loadMemorySignals(preferJbiRawAlbumId = shownMemoryAlbum?.rawId)
                    val refreshedGrid = refreshWidgetGridSignalCards(currentContent.widgetGrid, signals)
                    if (!matchesCurrentScope(providerId, profileId) || contentScopeKey != scopeKey) {
                        return@collectLatest
                    }
                    val latest = currentContent() ?: return@collectLatest
                    // Unscoped / failed build: keep what's on screen rather
                    // than flashing an empty pill.
                    val refreshedPill = signals?.pill ?: latest.memoryPill
                    // A refresh that landed meanwhile already rebuilt the grid
                    // with fresh signal cards; don't splice an older grid over it.
                    val nextGrid = if (latest.widgetGrid == currentContent.widgetGrid) refreshedGrid else latest.widgetGrid
                    // Picked against the grid and pill being published, so its
                    // dedupe always matches what's on screen.
                    val refreshedRediscover = rediscoverFor(
                        signals = signals,
                        grid = nextGrid,
                        pill = refreshedPill,
                        recentlyAdded = RecentlyAdded(latest.recentlyAddedTracks, latest.recentlyAddedAlbums),
                        fallback = latest.rediscover,
                    )
                    // The covers' memory marks follow the build; a failed one keeps them.
                    val refreshedMarks = signals?.albumMarks ?: latest.albumMemoryMarks
                    // What's up now reflects this build's stamp, spliced in or already equal.
                    signals?.stamp?.let { built -> signalStamps[scopeKey] = built }
                    signals?.let { built -> scopeSignals[scopeKey] = built }
                    // Read now: a snapshot it lands on is written back from here.
                    if (signals != null) markFresh(scopeKey)
                    if (
                        nextGrid == latest.widgetGrid &&
                        refreshedPill == latest.memoryPill &&
                        refreshedRediscover == latest.rediscover &&
                        refreshedMarks == latest.albumMemoryMarks
                    ) {
                        return@collectLatest
                    }
                    val nextContent = latest.copy(
                        widgetGrid = nextGrid,
                        memoryPill = refreshedPill,
                        rediscover = refreshedRediscover,
                        albumMemoryMarks = refreshedMarks,
                    )
                    keep(scopeKey, providerId, profileId, nextContent)
                    emit(nextContent, profileId)
                }
        }
    }

    /**
     * Take a Rediscover card off the shelf once it plays: an album card when
     * any of its tracks plays, a song card when the song or its album does.
     * Watches the newest play_history row on its own (folding it into the
     * memory stamp would rebuild every candidate on each track change) and
     * only acts on plays from subscription on: the row that exists already
     * may be months old, and for a returning user its card can rightly be on
     * the shelf. Goes through [emit], so a removal queues while Home is being
     * edited.
     */
    private fun observeRediscoverRemovals() {
        viewModelScope.launch {
            val observedSince = nowMillis()
            repository.observeMostRecentPlay()
                .filterNotNull()
                .filter { play -> play.playedAt >= observedSince }
                .collect { play ->
                    val scopeKey = homeScopeKey(play.provider, play.profileId)
                    val rawAlbumId = play.albumId.takeIf(String::isNotBlank)
                        ?.let { albumId -> MediaId.storedRawId(play.provider, albumId) }
                    val rawSongId = play.songId.takeIf(String::isNotBlank)
                        ?.let { songId -> MediaId.storedRawId(play.provider, songId) }
                    rawAlbumId?.let { playedRediscoverRawIds.getOrPut(scopeKey) { mutableSetOf() } += it }
                    rawSongId?.let { playedRediscoverSongRawIds.getOrPut(scopeKey) { mutableSetOf() } += it }
                    if (contentScopeKey != scopeKey) return@collect
                    val latest = currentContent() ?: return@collect
                    val played = { item: HomeRediscoverItem ->
                        item.playedBy(setOfNotNull(rawAlbumId), setOfNotNull(rawSongId))
                    }
                    if (latest.rediscover.none(played)) return@collect
                    val nextContent = latest.copy(rediscover = latest.rediscover.filterNot(played))
                    keep(scopeKey, play.provider, play.profileId, nextContent)
                    emit(nextContent, play.profileId)
                }
        }
    }

    /**
     * Rediscover for the content about to publish: album and song cards on
     * one shelf ([selectRediscoverShelf]). Dedupes against what that content
     * shows — the grid's memory 1×2 and the pill's latest album, the grid's
     * noted-track 1×2 song, and every album and track [recentlyAdded] loaded
     * (the shelf seats 12–20 of them by width; the ViewModel can't tell which,
     * so all of them) — and drops what played this session (a played album
     * takes its songs along). A null [signals] (unscoped / failed build) keeps
     * [fallback], minus anything played since or now in Recently Added.
     */
    private fun rediscoverFor(
        signals: MemorySignals?,
        grid: List<HomeWidgetCard>,
        pill: HomeMemoryPill?,
        recentlyAdded: RecentlyAdded,
        fallback: List<HomeRediscoverItem>,
    ): List<HomeRediscoverItem> {
        val scopeKey = homeScopeKey(repository.currentProviderId(), activeProfileId.value)
        val playedAlbums = playedRediscoverRawIds[scopeKey].orEmpty()
        val playedSongs = playedRediscoverSongRawIds[scopeKey].orEmpty()
        val addedAlbums = recentlyAdded.albums.mapTo(HashSet()) { album -> album.id.rawId }
        val addedTracks = recentlyAdded.tracks.mapTo(HashSet()) { track -> track.id.rawId }
        if (signals == null) {
            return fallback.filterNot { item ->
                item.playedBy(playedAlbums, playedSongs) || item.shownIn(addedAlbums, addedTracks)
            }
        }
        val exclude = buildSet {
            grid.firstOrNull { it.target is HomeWidgetTarget.MemoryFocus }
                ?.let(::memoryCardAlbumId)
                ?.let { add(it.rawId) }
            pill?.latest?.albumId?.rawId?.let(::add)
            addAll(addedAlbums)
            addAll(playedAlbums)
        }
        val notedSong = grid.firstNotNullOfOrNull { card ->
            (card.target as? HomeWidgetTarget.PlaySong)?.song?.id?.rawId?.takeIf { card.expanded }
        }
        val now = nowMillis()
        val albums = selectRediscover(signals.pool, now, exclude, limit = Int.MAX_VALUE)
        val songs = selectRediscoverSongs(
            songs = signals.songs,
            nowMillis = now,
            excludeRawSongIds = playedSongs + addedTracks + listOfNotNull(notedSong),
            // A song card wears its album's cover and name: one whose album
            // Recently Added shows is that album twice on the page.
            excludeRawAlbumIds = playedAlbums + addedAlbums,
        )
        // Albums written about but never played here (Spotoolfy imports above all) take about a third (D11, D14).
        val notes = selectRediscoverNotes(signals.pool, now, exclude)
        return mixRediscoverShelf(selectRediscoverShelf(albums, songs), notes).mapNotNull { entry ->
            when (entry) {
                is RediscoverPick -> toRediscoverItem(entry)
                is RediscoverSongPick -> toRediscoverSongItem(entry)
            }
        }
    }

    /** A Rediscover song pick as a card, its track rebuilt from play history so a tap can play it. */
    private fun toRediscoverSongItem(pick: RediscoverSongPick): HomeRediscoverItem? {
        val song = pick.song
        if (song.songId.isBlank() || song.provider.isBlank()) return null
        val track = song.toTrack()
        val (coverArtUrl, coverKey) = cardCover(track.coverArt, subsonicFallback = track.albumId)
        return HomeRediscoverItem(
            // MediaId never holds a blank id: an album-less song stands in for itself.
            albumId = track.albumId ?: track.id,
            albumName = song.album,
            artistName = song.artist.takeIf(String::isNotBlank),
            coverArtUrl = coverArtUrl,
            score = pick.score,
            scoreText = pick.score?.let(::rediscoverScoreText),
            // Your own track rating: the solid sticker.
            scoreKind = if (pick.score == null) MemoryScoreKind.NONE else MemoryScoreKind.ALBUM_RATING,
            lastPlayedAt = pick.lastPlayedAt,
            firstPlayedAt = song.firstPlayedAt,
            playCount = song.playCount,
            noteCount = song.noteCount,
            song = track,
            // One line of the note as words (mention names, no marks), like the JBI note card's comment.
            noteSnippet = rediscoverNoteSnippet(song.latestNote),
            coverKey = coverKey,
        )
    }

    /**
     * Recompute just the memory-album and noted-track 1×2 cards and re-pack
     * them with the existing compact cards. A null [signals] (unscoped /
     * failed build) keeps the memory card already on screen.
     */
    private suspend fun refreshWidgetGridSignalCards(
        current: List<HomeWidgetCard>,
        signals: MemorySignals?,
    ): List<HomeWidgetCard> {
        val memory = if (signals != null) signals.memoryCard else current.memoryCard()
        val memoryExtras = if (signals != null) signals.extraMemoryCards else current.extraMemoryCards()
        val notes = loadNotedTrackCards().getOrNull()
        val note = if (notes != null) notes.primary else current.notedTrackCard()
        val noteExtras = notes?.extras ?: current.extraNoteCards()
        return repackWidgetGrid(
            current,
            memory = memory,
            note = note,
            extras = interleaveSignals(memoryExtras, noteExtras),
        )
    }

    /**
     * [current]'s compact cards behind the wide [memory] and [note] cards (and
     * the [extras] the longer shelves take), deduping any compact the wide
     * cards now cover, within the cover budget. Hidden cards stay out.
     */
    private fun repackWidgetGrid(
        current: List<HomeWidgetCard>,
        memory: Pair<HomeWidgetCard, MediaId?>?,
        note: Pair<HomeWidgetCard, MediaId>?,
        extras: List<Pair<HomeWidgetCard, MediaId?>> = emptyList(),
    ): List<HomeWidgetCard> {
        val hidden = jbiHiddenKeys()
        val wideCards = (listOfNotNull(memory?.first, note?.first) + extras.map { it.first })
            .filterNot { it.jbiHideKey() in hidden }
        if (wideCards.isEmpty() && current.none { it.expanded } && hidden.isEmpty()) return current
        val coveredIds = buildSet {
            memory?.second?.let { add(it.toString()) }
            note?.second?.let { add(it.toString()) }
            extras.forEach { (_, id) -> id?.let { add(it.toString()) } }
        }
        val compacts = current
            .filterNot { it.expanded }
            .filterNot { it.jbiHideKey() in hidden }
            .filterNot { card ->
                when (val target = card.target) {
                    is HomeWidgetTarget.AlbumDetail -> target.albumId in coveredIds
                    is HomeWidgetTarget.PlaySong -> target.song.id.toString() in coveredIds
                    else -> false
                }
            }
        return wideCards + compacts.take(GRID_MAX_COMPACTS)
    }

    /** The grid's memory 1×2s after its first (the longer shelves' extras), with their albums. */
    private fun List<HomeWidgetCard>.extraMemoryCards(): List<Pair<HomeWidgetCard, MediaId?>> =
        filter { it.target is HomeWidgetTarget.MemoryFocus }.drop(1).map { card -> card to memoryCardAlbumId(card) }

    /** The grid's noted-track 1×2s after its first, with their tracks. */
    private fun List<HomeWidgetCard>.extraNoteCards(): List<Pair<HomeWidgetCard, MediaId>> =
        mapNotNull { card ->
            (card.target as? HomeWidgetTarget.PlaySong)?.song?.id?.takeIf { card.expanded }?.let { card to it }
        }.drop(1)

    /** Every wide card past the grid's memory and note 1×2s, in the grid's order. */
    private fun List<HomeWidgetCard>.extraSignalCards(): List<Pair<HomeWidgetCard, MediaId?>> =
        interleaveSignals(extraMemoryCards(), extraNoteCards())

    /** The extra wide cards in rank order: a memory, a note, a memory… */
    private fun interleaveSignals(
        memories: List<Pair<HomeWidgetCard, MediaId?>>,
        notes: List<Pair<HomeWidgetCard, MediaId>>,
    ): List<Pair<HomeWidgetCard, MediaId?>> = buildList {
        for (i in 0 until maxOf(memories.size, notes.size)) {
            memories.getOrNull(i)?.let(::add)
            notes.getOrNull(i)?.let(::add)
        }
    }

    /** The active account's hidden Jump Back In cards ([JbiHiddenStore]); none while unscoped. */
    private fun jbiHiddenKeys(): Set<String> {
        val providerId = repository.currentProviderId() ?: return emptySet()
        val profileId = activeProfileId.value?.takeIf { it.isNotBlank() } ?: return emptySet()
        return jbiHiddenStore.hidden(homeScopeKey(providerId, profileId), nowMillis())
    }

    /**
     * Hide [card] from Jump Back In for [span] (edit mode's bubble): off the
     * shelf at once — edit mode or not, and in the feed queued behind the
     * edit — and out of every shelf built until then. The next card in line
     * steps up; a memory or note 1×2 makes way for the next one.
     */
    fun hideJbiCard(card: HomeWidgetCard, span: JbiHideSpan) {
        val providerId = repository.currentProviderId() ?: return
        val profileId = activeProfileId.value?.takeIf { it.isNotBlank() } ?: return
        val scopeKey = homeScopeKey(providerId, profileId)
        if (contentScopeKey != scopeKey) return
        val key = card.jbiHideKey()
        jbiHiddenStore.hide(scopeKey, key, nowMillis() + span.millis)
        fun HomeUiState.withoutIt(): HomeUiState =
            (this as? HomeUiState.Content)?.let { content ->
                content.copy(widgetGrid = content.widgetGrid.filterNot { it.jbiHideKey() == key })
            } ?: this
        frozenState = frozenState?.withoutIt()
        published = published.withoutIt()
        show()
        currentContent()?.let { content -> keep(scopeKey, providerId, profileId, content) }
    }

    /** The grid's memory 1×2 with its album, as on screen. */
    private fun List<HomeWidgetCard>.memoryCard(): Pair<HomeWidgetCard, MediaId?>? =
        firstOrNull { it.target is HomeWidgetTarget.MemoryFocus }?.let { card -> card to memoryCardAlbumId(card) }

    private fun HomeUiState.Content.memoryCard(): Pair<HomeWidgetCard, MediaId?>? = widgetGrid.memoryCard()

    /** The grid's noted-track 1×2 with its track, as on screen. */
    private fun List<HomeWidgetCard>.notedTrackCard(): Pair<HomeWidgetCard, MediaId>? = firstNotNullOfOrNull { card ->
        (card.target as? HomeWidgetTarget.PlaySong)?.song?.id?.takeIf { card.expanded }?.let { card to it }
    }

    private fun HomeUiState.Content.notedTrackCard(): Pair<HomeWidgetCard, MediaId>? = widgetGrid.notedTrackCard()

    private fun HomeUiState.Content.recentlyAdded(): RecentlyAdded =
        RecentlyAdded(tracks = recentlyAddedTracks, albums = recentlyAddedAlbums)

    /** Whether [a] and [b] crown the same hero (the bento's album / playlist slot). */
    private fun sameHero(a: List<ActivityEvent>, b: List<ActivityEvent>): Boolean {
        val heroA = selectHomeHeroActivity(a)
        val heroB = selectHomeHeroActivity(b)
        return heroA?.entityType == heroB?.entityType && heroA?.entityId == heroB?.entityId
    }

    // ── Widget grid (Jump Back In × memories) ────────────────────────────
    //
    // The grid reads the persisted candidate pools: fresh pools (within
    // [GRID_POOLS_TTL_MS]) compose with zero network; older ones still go up
    // with the local tier while one re-fetch rotates them — the shelf's
    // rotation moment ([HomeLoad]). The memory / noted signal cards are
    // always resolved live regardless of pool age.

    /**
     * One network fan-out builds the next batch of recommendation pools,
     * pre-shuffled into their final order and persisted — so every open until
     * the TTL expires reads the same shelf straight from disk. When a read
     * fails and none brings anything (offline, server down, no source yet —
     * Apple Music's starred tracks "succeed" empty without a request) there is
     * no new batch: the persisted pools stay as they are and the shelf shows
     * them, whatever their age, instead of an empty batch wiping them.
     */
    private suspend fun fetchAndPersistGridPools(
        // The load's one library playlist read, shared with Your Playlists.
        playlistsRead: Deferred<Result<List<Playlist>>>
    ): YoinRepository.HomeGridPoolSnapshot? =
        coroutineScope {
            val albumsDeferred = async {
                guardedListResult { repository.getAlbumList("random", size = GRID_ALBUM_REQUEST_SIZE) }
            }
            val tracksDeferred = async { guardedListResult { loadGridTracks() } }
            val albums = albumsDeferred.await()
            val tracks = tracksDeferred.await()
            val playlists = playlistsRead.await()
            val reads = listOf(albums, tracks, playlists)
            // No new batch: the persisted pools stay, and so does the shelf
            // built from them (the local tier put them up).
            if (reads.any { it.isFailure } && reads.none { it.getOrNull().orEmpty().isNotEmpty() }) {
                return@coroutineScope null
            }
            val snapshot = YoinRepository.HomeGridPoolSnapshot(
                albums = albums.getOrDefault(emptyList())
                    .distinctBy { album -> album.id }
                    .shuffled()
                    .take(GRID_POOL_ALBUMS),
                // loadGridTracks is already random/shuffled at the source.
                tracks = tracks.getOrDefault(emptyList())
                    .distinctBy { track -> track.id }
                    .take(GRID_POOL_TRACKS),
                // Artless playlists only make the cut when there aren't
                // enough with artwork (see buildWidgetGrid).
                playlists = playlists.getOrDefault(emptyList())
                    .distinctBy { playlist -> playlist.id }
                    .shuffled()
                    .sortedBy { playlist -> playlist.coverArt == null }
                    .take(GRID_POOL_PLAYLISTS),
                cachedAt = System.currentTimeMillis(),
            )
            // Persist failure must not cost the grid — worst case the next
            // open re-fetches instead of reading disk.
            try {
                repository.replaceHomeGridPools(
                    albums = snapshot.albums,
                    tracks = snapshot.tracks,
                    playlists = snapshot.playlists,
                )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
            }
            snapshot
        }

    /**
     * Assemble the 3×4 = 12-cell home widget grid from prepared pools. The
     * design composition: one noted track (1×2) + two plain tracks + three
     * playlists + four albums, of which one carries a rating/review (1×2) —
     * 2+2+3+3+2 = 12 cells. Deterministic given the pools (no shuffling here):
     * the shelf only changes when the pools rotate or a memory signal moves.
     * Leftover candidates top the grid back up toward 12 cells when a signal
     * is missing.
     */
    private fun buildWidgetGrid(
        // Null: none persisted yet — the wide cards alone.
        pools: YoinRepository.HomeGridPoolSnapshot?,
        memory: Pair<HomeWidgetCard, MediaId?>?,
        note: Pair<HomeWidgetCard, MediaId>?,
        // The wide cards after those two, for the longer shelves (jbiSignalLimit).
        extras: List<Pair<HomeWidgetCard, MediaId?>> = emptyList(),
    ): List<HomeWidgetCard> {
        val hidden = jbiHiddenKeys()
        val wideIds = buildSet {
            memory?.second?.let(::add)
            note?.second?.let(::add)
            extras.forEach { (_, id) -> id?.let(::add) }
        }
        // Covers first: an artless item (an Apple Music library playlist with
        // no artwork) reads as a grey hole in the shelf, so it only fills in
        // behind the ones with art — inside each pool here, and across the
        // whole shelf below (so a spare album with art beats an artless
        // playlist). Stable sorts: the persisted shuffle order holds within
        // each group, and the 2+2+3+3+2 recipe is unchanged whenever there is
        // enough art to fill it.
        val albumPool = pools?.albums.orEmpty()
            .filterNot { album -> album.id in wideIds }
            .map { album -> album.toWidgetCard() }
            .filterNot { card -> card.jbiHideKey() in hidden }
            .sortedBy { card -> card.coverArtUrl == null }
        val trackPool = pools?.tracks.orEmpty()
            .filterNot { track -> track.id in wideIds }
            .map { track -> track.toWidgetCard() }
            .filterNot { card -> card.jbiHideKey() in hidden }
            .sortedBy { card -> card.coverArtUrl == null }
        val playlistPool = pools?.playlists.orEmpty()
            .filterNot { playlist -> renameKey(activeProfileId.value, playlist.id) in deletedPlaylists }
            .map { playlist -> playlist.toWidgetCard() }
            .filterNot { card -> card.jbiHideKey() in hidden }
            .sortedBy { card -> card.coverArtUrl == null }

        val wideCards = (listOfNotNull(memory?.first, note?.first) + extras.map { it.first })
            .filterNot { card -> card.jbiHideKey() in hidden }
        val primary = interleaveCards(
            albumPool.take(3),
            trackPool.take(2),
            playlistPool.take(3),
        )
        val extras = interleaveCards(
            albumPool.drop(3),
            trackPool.drop(2),
            playlistPool.drop(3),
        )
        return wideCards + (primary + extras)
            .sortedBy { card -> card.coverArtUrl == null }
            .take(GRID_MAX_COMPACTS)
    }

    /**
     * ONE memory-candidate build per load / signal tick, shared by the header
     * pill (latest memory + notes count), the grid's memory 1×2 and
     * Rediscover. The build includes ineligible albums for Rediscover; the
     * pill and the 1×2 read only its eligible subset, which is exactly the
     * Memory pool. Null = unscoped, failed, or the scope moved mid-build —
     * callers keep what they already show instead of flashing an empty pill.
     */
    private suspend fun loadMemorySignals(preferJbiRawAlbumId: String? = null): MemorySignals? {
        val providerId = repository.currentProviderId() ?: return null
        val profileId = activeProfileId.value?.takeIf { it.isNotBlank() } ?: return null
        // Read BEFORE the build: a write landing mid-build moves the stamp past
        // this one, so [observeMemorySignals] still rebuilds for it — on its
        // tick, or on the load's replay of a tick that came in before the
        // publish ([replaySignalTickMissedByLoad]). Recorded only once content
        // built on it is published ([recordSignalStamp]).
        val stamp = guardedOrNull { repository.observeMemorySignalStamp().firstOrNull() }
        val pool = try {
            repository.getAlbumMemoryCandidates(limit = MEMORY_CANDIDATE_LIMIT, includeIneligible = true)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            return null
        }
        val candidates = pool.memoryEligible(MEMORY_CANDIDATE_LIMIT)
        val noteCount = guardedOrNull { repository.countNotes() } ?: return null
        // Songs are Rediscover's alone: a failed read keeps the ones behind
        // the shelf up (none on a first build).
        val songs = guardedListResult {
            rediscoverSongs.load(
                provider = providerId,
                profileId = profileId,
                playedBefore = nowMillis() - REDISCOVER_AWAY_MS,
                limit = REDISCOVER_SONG_QUERY_LIMIT,
            )
        }.getOrElse { scopeSignals[homeScopeKey(providerId, profileId)]?.songs.orEmpty() }
        if (!matchesCurrentScope(providerId, profileId)) return null
        val pill = buildHomeMemoryPill(candidates, noteCount, scope = homeScopeKey(providerId, profileId))
            .withMemoryTitle(candidates)
        // Jump Back In's memory 1×2s: the first as before, then a few more for
        // the longer shelves — none of them an album hidden from it for now.
        val hidden = jbiHiddenStore.hidden(homeScopeKey(providerId, profileId), nowMillis())
        val memoryPicks = pickJbiMemoryCandidates(
            candidates = candidates.filterNot { candidate ->
                val albumId = MediaId(candidate.provider, MediaId.storedRawId(candidate.provider, candidate.albumId))
                jbiAlbumHideKey(albumId.toString()) in hidden
            },
            avoidRawAlbumId = pill.latest?.albumId?.rawId,
            preferRawAlbumId = preferJbiRawAlbumId,
            count = 1 + JBI_EXTRA_MEMORY_CARDS,
            turn = jbiMemoryTurn.value,
            recentlyPlayedBefore = nowMillis() - JBI_RECENT_PLAY_MS,
        ).map { candidate -> toMemoryCard(candidate) }
        return MemorySignals(
            pill = pill,
            memoryCard = memoryPicks.firstOrNull(),
            extraMemoryCards = memoryPicks.drop(1),
            pool = pool,
            songs = songs,
            stamp = stamp,
        )
    }

    /** The album a memory 1×2 points at, recovered from its stable id. */
    private fun memoryCardAlbumId(card: HomeWidgetCard): MediaId? = memoryCardAlbum(card.stableId)

    /**
     * The bubble's latest memory with its Memory title, resolved as the card's
     * is (cache-only on the AI side); the bare album name doesn't count.
     */
    private suspend fun HomeMemoryPill.withMemoryTitle(candidates: List<AlbumMemoryCandidate>): HomeMemoryPill {
        suspend fun HomeMemoryPill.Latest.titled(): HomeMemoryPill.Latest {
            val candidate = candidates.firstOrNull { it.sessionId == sessionId } ?: return this
            val resolved = guardedOrNull { memoryTitle(candidate) }
                ?.takeIf { it.source != AlbumMemoryTitleSource.ALBUM }
                ?: return this
            return copy(memoryTitle = resolved.text)
        }
        // The idle reminder's memories read their titles the same way (cache only).
        return copy(latest = latest?.titled(), recall = recall.map { it.titled() })
    }

    /**
     * The rated/reviewed album 1×2 for [candidate] (see [pickJbiMemoryCandidate]).
     * Returns the card plus the album's [MediaId] so the plain-album pool can
     * exclude it. Tapping pushes into the Memories deck stopped on this album.
     */
    private suspend fun toMemoryCard(candidate: AlbumMemoryCandidate): Pair<HomeWidgetCard, MediaId> {
        val rawAlbumId = MediaId.storedRawId(candidate.provider, candidate.albumId)
        val albumId = MediaId(candidate.provider, rawAlbumId)
        val hasReview = candidate.hasAlbumReview
        // Home shows the album's Memory title, not the review text (v2.2 stamp card); resolved the way
        // Memories and the album page resolve it, so one album never reads two titles (owner F6, 2026-10-05).
        // Cache-only on the AI side: Home never triggers a Gemini request.
        val resolvedTitle = guardedOrNull { memoryTitle(candidate) }
        // The album's own score wins over the track average, as on the album page.
        val manualRating = candidate.albumRating?.takeIf { it > 0f }
        val rating = manualRating ?: candidate.averageSongRating
        // A notes-only memory (owner 2026-11-20: no score needed to take a turn) shows no score, not "N/A",
        // and its note count where the score's basis would be.
        val score = rating?.let(::formatMemoryScore)
        val notesOnly = rating == null && !hasReview && candidate.noteCount > 0
        val (basisDate, trackBasis) = memoryCardBasis(
            hasReview = hasReview,
            hasManualRating = manualRating != null,
            ratedTrackCount = candidate.ratedTrackCount,
            totalTracks = candidate.totalTracks,
            lastTouchedAt = candidate.lastPlayedAt ?: candidate.firstPlayedAt,
        )
        val basis = when {
            basisDate != null -> formatMemoryDate(basisDate)
            trackBasis -> "Based on ${candidate.ratedTrackCount}/${candidate.totalTracks} tracks"
            else -> null
        }
        val (subtitle, subtitleText) = albumSubtitle(candidate.artistName)
        val card = HomeWidgetCard(
            stableId = "$MEMORY_CARD_PREFIX${candidate.provider}:$rawAlbumId",
            entityType = MemoryEntityType.ALBUM,
            title = candidate.albumName,
            subtitle = subtitle,
            subtitleText = subtitleText,
            coverArtUrl = candidate.coverArtUrl,
            coverKey = candidate.coverArtKey,
            ratingText = score,
            ratingUnavailable = false,
            ratingBasis = basis,
            ratingBasisText = when {
                trackBasis -> UiText.Res(
                    R.string.home_widget_basis_tracks,
                    listOf(candidate.ratedTrackCount, candidate.totalTracks),
                )
                // A notes-only memory: what it holds, where a score would be.
                notesOnly -> UiText.Plural(R.plurals.home_rediscover_notes, candidate.noteCount, listOf(candidate.noteCount))
                else -> null
            },
            ratingBasisDateMillis = basisDate.takeUnless { notesOnly },
            // Only a written title (the user's or the AI's): the bare album name is already the card's title.
            comment = resolvedTitle?.takeIf { it.source != AlbumMemoryTitleSource.ALBUM }?.text,
            commentIsHeadline = true,
            commentSerif = resolvedTitle?.isSerif ?: false,
            expanded = true,
            target = HomeWidgetTarget.MemoryFocus(candidate.sessionId, MediaId(candidate.provider, rawAlbumId)),
        )
        return card to albumId
    }

    /** Jump Back In's noted-track 1×2s: the newest first, then the ones the longer shelves take. */
    private data class NotedCards(
        val primary: Pair<HomeWidgetCard, MediaId>?,
        val extras: List<Pair<HomeWidgetCard, MediaId>>,
    )

    /**
     * The noted-track 1×2s: the most recently touched song notes, one per
     * song and none of a song hidden from Jump Back In for now, enriched
     * best-effort with the track's rating and last-play metadata (cover,
     * duration) so the card can play the song on tap. The first is the
     * default shelf's; up to [JBI_EXTRA_NOTE_CARDS] more follow. Success with
     * no primary: no note; a failed note read is a failure (the cards up stay).
     */
    private suspend fun loadNotedTrackCards(): Result<NotedCards> {
        val notes = guardedListResult { repository.getRecentSongNotes(limit = JBI_NOTE_READ_LIMIT) }
            .getOrElse { return Result.failure(it) }
        val hidden = jbiHiddenKeys()
        val picked = notes
            .distinctBy { note -> note.provider to note.trackId }
            .filterNot { note -> jbiSongHideKey(MediaId(note.provider, note.trackId)) in hidden }
            .take(1 + JBI_EXTRA_NOTE_CARDS)
        val cards = picked.map { note -> notedTrackCard(note) }
        return Result.success(NotedCards(primary = cards.firstOrNull(), extras = cards.drop(1)))
    }

    private suspend fun notedTrackCard(note: SongNote): Pair<HomeWidgetCard, MediaId> {
        val trackId = MediaId(note.provider, note.trackId)
        val rating = guardedOrNull { repository.getRating(trackId).first()?.rating }
        val recentPlay = guardedOrNull { repository.getMostRecentPlay(trackId) }
        // No play in Yoin (noted from a list, or the play row has no cover):
        // the song's album cover from disk, so the card isn't a bare note
        // glyph. This runs in the local tier, so no network here: a miss
        // fetches the album in the background and the next Home load has it.
        val coverRef = CoverRef.fromStorageKey(recentPlay?.coverArtId)
            ?: guardedOrNull { repository.coverForTrack(trackId) }
                .also { found -> if (found == null) warmTrackCover(trackId) }
        val song = Track(
            id = trackId,
            title = note.title,
            artist = note.artist.takeIf { it.isNotBlank() },
            artistId = null,
            album = recentPlay?.album?.takeIf { it.isNotBlank() },
            albumId = recentPlay?.albumId?.takeIf { it.isNotBlank() }
                ?.let { MediaId(note.provider, it) },
            coverArt = coverRef,
            durationSec = recentPlay?.durationMs?.takeIf { it > 0L }?.let { (it / 1000L).toInt() },
            trackNumber = null,
            year = null,
            genre = null,
            userRating = null,
        )
        val score = formatMemoryScore(rating)
        val (subtitle, subtitleText) = singleSubtitle(note.artist)
        // Subsonic serves a song's own id as cover art too: the last stand-in.
        val (coverArtUrl, coverKey) = cardCover(coverRef, subsonicFallback = trackId)
        val card = HomeWidgetCard(
            stableId = "grid-note:${note.id}",
            entityType = MemoryEntityType.SONG,
            title = note.title,
            subtitle = subtitle,
            subtitleText = subtitleText,
            coverArtUrl = coverArtUrl,
            coverKey = coverKey,
            ratingText = score,
            ratingUnavailable = score == "N/A",
            ratingBasis = formatMemoryDate(note.updatedAt),
            ratingBasisDateMillis = note.updatedAt,
            comment = NoteMarkup.plainText(note.content),
            expanded = true,
            target = HomeWidgetTarget.PlaySong(song),
        )
        return card to trackId
    }

    /** Reads a noted song's album off the network once, so its cover is on disk for the next Home load. */
    private fun warmTrackCover(trackId: MediaId) {
        viewModelScope.launch {
            runCatching { repository.coverForTrack(trackId, allowNetwork = true) }
        }
    }

    private suspend fun loadGridTracks(): List<Track> =
        if (Capability.RANDOM_SONGS in repository.currentCapabilities()) {
            repository.getRandomSongs(size = GRID_TRACK_REQUEST_SIZE)
        } else {
            // No random-songs endpoint (Spotify) — sample the saved library.
            repository.getStarred().tracks.shuffled()
        }

    private fun Album.toWidgetCard(): HomeWidgetCard {
        val (subtitle, subtitleText) = albumSubtitle(artist)
        val (coverArtUrl, coverKey) = cardCover(coverArt, subsonicFallback = id)
        return HomeWidgetCard(
            stableId = "grid-album:$id",
            entityType = MemoryEntityType.ALBUM,
            title = name,
            subtitle = subtitle,
            subtitleText = subtitleText,
            coverArtUrl = coverArtUrl,
            target = HomeWidgetTarget.AlbumDetail(id.toString()),
            coverKey = coverKey,
            version = version,
            explicit = isExplicit,
        )
    }

    private fun Track.toWidgetCard(): HomeWidgetCard {
        val (subtitle, subtitleText) = singleSubtitle(artist)
        val (coverArtUrl, coverKey) = cardCover(coverArt, subsonicFallback = albumId)
        return HomeWidgetCard(
            stableId = "grid-song:$id",
            entityType = MemoryEntityType.SONG,
            title = title.orEmpty(),
            subtitle = subtitle,
            subtitleText = subtitleText,
            coverArtUrl = coverArtUrl,
            target = HomeWidgetTarget.PlaySong(this),
            coverKey = coverKey,
            explicit = isExplicit,
        )
    }

    private fun Playlist.toWidgetCard(): HomeWidgetCard {
        val (subtitle, subtitleText) = playlistSubtitle(owner)
        val (coverArtUrl, coverKey) = cardCover(coverArt)
        return HomeWidgetCard(
            stableId = "grid-playlist:$id",
            entityType = MemoryEntityType.PLAYLIST,
            title = renamedPlaylists[renameKey(activeProfileId.value, id)] ?: name,
            subtitle = subtitle,
            subtitleText = subtitleText,
            coverArtUrl = coverArtUrl,
            target = HomeWidgetTarget.PlaylistDetail(id.toString()),
            coverKey = coverKey,
        )
    }

    /**
     * Round-robin across the pools so the compact covers mix types instead of
     * clumping (album, track, playlist, album, …), matching the Figma spread.
     */
    private fun interleaveCards(vararg groups: List<HomeWidgetCard>): List<HomeWidgetCard> {
        val iterators = groups.map { it.iterator() }
        val result = mutableListOf<HomeWidgetCard>()
        var appended = true
        while (appended) {
            appended = false
            for (iterator in iterators) {
                if (iterator.hasNext()) {
                    result += iterator.next()
                    appended = true
                }
            }
        }
        return result
    }

    /**
     * Year, song count and minutes for the hero bento slot — the same entry
     * [selectHomeHeroActivity] crowns for the UI (first album/playlist).
     * Albums only: playlist metadata isn't disk-cached, so a playlist hero
     * just skips the line. Resolved through the detail cache
     * ([YoinRepository.getAlbum] is LRU + disk backed), so this is usually a
     * local read; any failure just drops the line.
     */
    private suspend fun loadActivityHeroFootnote(activities: List<ActivityEvent>): HeroFootnote {
        val hero = selectHomeHeroActivity(activities) ?: return HeroFootnote()
        if (hero.entityType != ActivityEntityType.ALBUM.name) return HeroFootnote()
        val album = try {
            repository.getAlbum(MediaId(hero.provider, MediaId.storedRawId(hero.provider, hero.entityId)))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        } ?: return HeroFootnote()
        val year = album.year
        val songs = album.songCount?.takeIf { count -> count > 0 }
        val minutes = album.durationSec?.takeIf { seconds -> seconds > 60 }?.let { it / 60 }
        return HeroFootnote(
            year = year,
            songCount = songs,
            minutes = minutes,
            version = album.version,
            explicit = album.isExplicit,
        )
    }

    private data class HeroFootnote(
        val text: String? = null,
        val year: Int? = null,
        val songCount: Int? = null,
        val minutes: Int? = null,
        val version: String? = null,
        val explicit: Boolean = false,
    )

    private fun albumSubtitle(artist: String?): Pair<String, UiText> {
        val name = artist?.takeIf { it.isNotBlank() }
        return if (name != null) {
            name to UiText.Raw(name)
        } else {
            "" to UiText.Raw("")
        }
    }

    private fun singleSubtitle(artist: String?): Pair<String, UiText> {
        val name = artist?.takeIf { it.isNotBlank() }
        return if (name != null) {
            name to UiText.Raw(name)
        } else {
            "" to UiText.Raw("")
        }
    }

    /** "Playlist" here is a provider placeholder owner, matched as data, not as UI copy. */
    private fun playlistSubtitle(owner: String?): Pair<String, UiText> {
        val name = owner?.takeIf { it.isNotBlank() && it != "Playlist" }
        return if (name != null) {
            name to UiText.Raw(name)
        } else {
            "" to UiText.Raw("")
        }
    }

    /**
     * A list read that tells a failure apart from an empty result: a section
     * whose read fails keeps what it shows, an empty one empties (the grid
     * pools' rotation, Home's shelves, the noted track, Rediscover's songs).
     */
    private suspend fun <T> guardedListResult(block: suspend () -> List<T>): Result<List<T>> = guardedResult(block)

    private suspend fun <T> guardedResult(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (e: Exception) {
        Result.failure(e)
    }

    private suspend fun <T> guardedOrNull(block: suspend () -> T?): T? = try {
        block()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        null
    }

    // Null is unrated ("N/A"); a 0.0 track average is a score.
    private fun formatMemoryScore(rating: Float?): String =
        if (rating != null) {
            String.format(Locale.US, "%.1f", rating)
        } else {
            "N/A"
        }

    private fun formatMemoryDate(epochMillis: Long): String =
        Instant.ofEpochMilli(epochMillis)
            .atZone(ZoneId.systemDefault())
            .format(MemoryDateFormatter)

    private fun matchesCurrentScope(
        providerId: String?,
        profileId: String?,
    ): Boolean = repository.currentProviderId() == providerId &&
        activeProfileId.value == profileId

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            HomeViewModel(
                repository = container.repository,
                activeProfileId = container.profileManager.activeProfileId,
                homeLayoutStore = container.homeLayoutStore,
                homeEditHintStore = container.homeEditHintStore,
                rediscoverSongs = RediscoverSongSource.of(container.database.playHistoryDao()),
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

    private companion object {
        // The widget grid: at most two wide signal cards (so at most two
        // cards ever do the extra review/note lookups) plus up to 28 covers.
        // A phone shows the first 12 cells at the default row preset
        // (trimToPhoneShelf: the 3 × 4 shelf, unchanged) and 14 covers at XL
        // (6 rows); a tablet template seats as many as its phone-sized
        // columns take — 10 columns × 3 rows at XL (D1 row presets) less the
        // two signal cards is the deepest, 26 covers (HomeRowPresets.kt).
        private const val GRID_MAX_COMPACTS = 28

        // A memory played this recently sits out its turn (it's on the Recently Played shelf anyway).
        private const val JBI_RECENT_PLAY_MS = 2 * 60 * 60 * 1000L

        // Wide cards past the memory and the note 1×2 (owner 2026-10-13: a
        // shelf pulled longer keeps its memories and notes coming): the
        // phone's XL seats one more, a tablet's XL rows one or two
        // (jbiSignalLimit, jbiGrowSignals). Each costs a Room read or two.
        private const val JBI_EXTRA_MEMORY_CARDS = 2
        private const val JBI_EXTRA_NOTE_CARDS = 2

        // Recent notes read to find that many songs (a song keeps several).
        private const val JBI_NOTE_READ_LIMIT = 12

        /** Your Playlists shelf: enough to scroll on a tablet, not the whole library. */
        private const val HOME_PLAYLIST_LIMIT = 20

        /** Recently Played shelf. */
        private const val HOME_RECENTLY_PLAYED_LIMIT = 20

        // Recent activities the feed keeps (unique entities, songs included —
        // the bento drops songs). The widest unit bento seats 13 plus a hero,
        // so 20 often ran it on its degrade path once songs were filtered out.
        private const val HOME_ACTIVITY_LIMIT = 40
        private const val GRID_ALBUM_REQUEST_SIZE = 24
        private const val GRID_TRACK_REQUEST_SIZE = 16
        // Same pool as the Memories deck (its ensureCandidates uses 48), so
        // what the pill shows is what the deck holds. The builder scans 48
        // seeds either way; only the final take() differs.
        private const val MEMORY_CANDIDATE_LIMIT = 48

        // Rediscover songs read per build, already in shelf order: room for
        // the shelf after the songs whose album is on it drop out.
        private const val REDISCOVER_SONG_QUERY_LIMIT = 64

        // Persisted pool sizes (enough for GRID_MAX_COMPACTS covers even when
        // dedup bites and a library is short on playlists) and the rotation
        // cadence: the shelf re-rolls at most every 6 hours, otherwise it
        // reads from disk with zero network.
        private const val GRID_POOL_ALBUMS = 14
        private const val GRID_POOL_TRACKS = 10
        private const val GRID_POOL_PLAYLISTS = 10
        private const val GRID_POOLS_TTL_MS = 6L * 60L * 60L * 1000L

        // "Recently Added" home shelf: library items added within the last 30 days.
        // Loaded deep enough for the widest feed (4 × 2 tracks, 20 albums); the
        // section takes what its width seats (HomeFeedDensity), so a phone still
        // shows the newest 4 tracks and 12 albums.
        private const val RECENTLY_ADDED_WINDOW_MS = 30L * 24 * 60 * 60 * 1000
        private const val RECENTLY_ADDED_TRACK_LIMIT = RecentlyAddedMaxTracks
        private const val RECENTLY_ADDED_ALBUM_LIMIT = RecentlyAddedMaxAlbums

        // Coalesces activity-event bursts (track skips, detail visits) before
        // rebuilding the live activities feed.
        private const val RECENT_HISTORY_DEBOUNCE_MS = 1_000L

        // How long a profile without its source yet holds the feed (Library
        // waits as long) before loading without one.
        private const val ACTIVE_SOURCE_WAIT_MS = 4_000L

        // How long the feed rests — loaded, its list still — before Spotify
        // is asked for its Activities artists' portraits (Q16): past the
        // first reveal, and never mid-fling.
        private const val ACTIVITY_PORTRAIT_SETTLE_MS = 1_500L

        // How long after a portrait pass that a failed read or a closed rate
        // limit gate stopped the same artists may be asked for again: 1 min,
        // then 5, then every 30 while passes keep stopping.
        private val ACTIVITY_PORTRAIT_RETRY_DELAYS_MS = longArrayOf(60_000L, 5L * 60_000L, 30L * 60_000L)

        // How long a load with nothing up waits for its snapshot's read (a
        // small file and the account's layout row, read off the main thread
        // since the VM or the switch began; usually in by then) before going
        // ahead with Loading — counted from when the load starts waiting,
        // not from when the read began.
        private const val SNAPSHOT_READ_WAIT_MS = 400L

        // The pixel size Home resolves its cards' covers at (grid, Rediscover,
        // the pill's memory), a snapshot's included.
        private const val HOME_COVER_SIZE = 480
        private val MemoryDateFormatter: DateTimeFormatter =
            DateTimeFormatter.ofPattern("MMM d", Locale.US)
        private val homeContentCache = mutableMapOf<String, HomeUiState.Content>()

        // Each account's home layout as last read in this process, per
        // profile id: a feed painted from [homeContentCache] goes up in its
        // own account's layout at once ([awaitOwnLayout]).
        private val homeLayoutCache = mutableMapOf<String, HomeLayout>()

        // What a scope's content up, or in [homeContentCache], still has of
        // its snapshot — with the cache, as long as the process (a ViewModel
        // made after the last one's Activity finished paints the cache).
        // Scopes whose content is only their snapshot: nothing this process
        // read has gone into it yet. [keep] writes none of them back — it
        // would store the feed already on disk as new — until a block read
        // now lands in it ([markFresh]).
        private val snapshotOnlyScopes = mutableSetOf<String>()

        // Scopes whose Activities are their snapshot's Spotify endpoint feed
        // (an earlier process's recently-played): it holds the place while
        // this process's endpoint read is out, never past a failed one — then
        // the activity log takes over, live, as on a cold start without a
        // snapshot ([HomeLoad.activitiesFor], [endpointFeedOwns]).
        private val snapshotEndpointFeeds = mutableSetOf<String>()

        // Per scope, the network blocks of its content up (or in
        // [homeContentCache]) that no read has filled: a load that started
        // with nothing up — no snapshot painted, no cache — builds its feed
        // from nothing, and until each block's read lands (or when it fails)
        // that block is empty for want of a read, not empty (on Spotify,
        // Activities until its endpoint answers: the activity log up meanwhile
        // isn't what the file's endpoint feed was). [keep] writes them as the
        // file on disk has them: a slow network, a server down or refused
        // credentials never shrink the snapshot to the local tier.
        private val unreadBlocks = mutableMapOf<String, Set<HomeNetworkBlock>>()

        private fun homeScopeKey(providerId: String?, profileId: String?): String =
            "${providerId.orEmpty()}|${profileId.orEmpty()}"
    }
}

/**
 * Parse a library "added at" / "starred at" ISO-8601 string to epoch millis,
 * tolerating the shapes seen across providers: an instant with `Z` (Spotify
 * `added_at`), an offset date-time, a zone-less date-time (legacy Subsonic
 * `starred`, read as UTC), and date-only. Unparseable / blank → null, so the
 * item is dropped from the shelf.
 */
private fun parseAddedAtMillis(addedAt: String?): Long? {
    if (addedAt.isNullOrBlank()) return null
    return runCatching { Instant.parse(addedAt).toEpochMilli() }
        .recoverCatching { OffsetDateTime.parse(addedAt).toInstant().toEpochMilli() }
        .recoverCatching {
            LocalDateTime.parse(addedAt).toInstant(ZoneOffset.UTC).toEpochMilli()
        }
        .recoverCatching {
            LocalDate.parse(addedAt).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        .getOrNull()
}

/** No pools persisted, or an empty batch. */
private fun YoinRepository.HomeGridPoolSnapshot?.isNullOrEmpty(): Boolean =
    this == null || (albums.isEmpty() && tracks.isEmpty() && playlists.isEmpty())

/** This event's raw artist id when it is a Spotify artist's, else null. */
private fun ActivityEvent.spotifyArtistRawId(): String? =
    if (provider == MediaId.PROVIDER_SPOTIFY && entityType == ActivityEntityType.ARTIST.name) {
        MediaId.storedRawId(MediaId.PROVIDER_SPOTIFY, entityId)
    } else {
        null
    }

/** A snapshot as read for painting, with its account's layout read beside it. */
private class SnapshotRead(val snapshot: HomeSnapshot, val layout: HomeLayout)

/** What Home's content belongs to: the active profile and its source's provider (null until built). */
private data class HomeScope(val providerId: String?, val profileId: String?) {
    /**
     * [next] is the first half of a switch between providers: the incoming
     * source on the outgoing profile (ProfileManager.switchTo sets the source,
     * then setActive).
     */
    fun handsOverTo(next: HomeScope): Boolean = profileId != null && next.profileId == profileId &&
        providerId != null && next.providerId != null && next.providerId != providerId
}

/**
 * A Home load that found no source and none coming (ProfileManager settled
 * without one: unreadable credentials) with the account's snapshot up: it
 * fails, keeping the snapshot, instead of waiting for ever. No Error page and
 * so no Retry: a source built from re-entered credentials moves the scope,
 * and that load takes over.
 */
private class NoActiveSourceException : IllegalStateException("No source for the active account")

/**
 * The shared memory read: header pill + the grid's memory 1×2 (card, album
 * id), plus the whole candidate build (ineligible albums included) and the
 * rated / noted songs that Rediscover picks from. The build also gives the
 * album covers their memory marks.
 */
private data class MemorySignals(
    val pill: HomeMemoryPill,
    val memoryCard: Pair<HomeWidgetCard, MediaId?>?,
    // Jump Back In's further memory 1×2s, for its longer shelves (jbiSignalLimit).
    val extraMemoryCards: List<Pair<HomeWidgetCard, MediaId?>> = emptyList(),
    val pool: List<AlbumMemoryCandidate> = emptyList(),
    val songs: List<SongMemoryAggregate> = emptyList(),
    // The memory-signal stamp read before the build (null: unread).
    val stamp: Long? = null,
) {
    /** Every album of [pool] the user kept something on, by raw id (HomeAlbumMemoryMark.kt). */
    val albumMarks: Map<String, HomeAlbumMemoryMark> = homeAlbumMemoryMarks(pool)
}

/** Whether [this] card played: an album card's album, a song card's song or its album. Raw ids. */
private fun HomeRediscoverItem.playedBy(playedAlbums: Set<String>, playedSongs: Set<String>): Boolean {
    val track = song ?: return albumId.rawId in playedAlbums
    return track.id.rawId in playedSongs || track.albumId?.rawId?.let { it in playedAlbums } == true
}

/**
 * Whether Recently Added shows [this] card already: an album card's album, a
 * song card's song or its album (the card wears that album's cover). Raw ids.
 */
private fun HomeRediscoverItem.shownIn(albums: Set<String>, tracks: Set<String>): Boolean {
    val track = song ?: return albumId.rawId in albums
    return track.id.rawId in tracks || track.albumId?.rawId?.let { it in albums } == true
}

/** The history's track, enough to play it alone (the noted-track 1×2 rebuilds its song the same way). */
private fun SongMemoryAggregate.toTrack(): Track = Track(
    id = MediaId(provider, MediaId.storedRawId(provider, songId)),
    title = title,
    artist = artist.takeIf(String::isNotBlank),
    artistId = null,
    album = album.takeIf(String::isNotBlank),
    albumId = albumId.takeIf(String::isNotBlank)?.let { MediaId(provider, MediaId.storedRawId(provider, it)) },
    coverArt = CoverRef.fromStorageKey(coverArtId),
    durationSec = durationMs.takeIf { it > 0L }?.let { (it / 1000L).toInt() },
    trackNumber = null,
    year = null,
    genre = null,
    userRating = null,
)

/** A Rediscover pick as a card; null when the album has no usable raw id. */
private fun toRediscoverItem(pick: RediscoverPick): HomeRediscoverItem? {
    val candidate = pick.candidate
    val rawAlbumId = MediaId.storedRawId(candidate.provider, candidate.albumId)
    if (rawAlbumId.isBlank() || candidate.provider.isBlank()) return null
    return HomeRediscoverItem(
        albumId = MediaId(candidate.provider, rawAlbumId),
        albumName = candidate.albumName,
        artistName = candidate.artistName?.takeIf { it.isNotBlank() },
        coverArtUrl = candidate.coverArtUrl,
        coverKey = candidate.coverArtKey,
        score = pick.score,
        scoreText = pick.score?.let(::rediscoverScoreText),
        // rediscoverScore's own order: a set album rating wins.
        scoreKind = when {
            pick.score == null -> MemoryScoreKind.NONE
            (candidate.albumRating ?: 0f) > 0f -> MemoryScoreKind.ALBUM_RATING
            else -> MemoryScoreKind.AVERAGE_TRACK_RATING
        },
        lastPlayedAt = pick.lastPlayedAt,
        firstPlayedAt = candidate.firstPlayedFromHistoryAt,
        playCount = candidate.playCountFromHistory,
        hasReview = candidate.hasAlbumReview,
        noteCount = candidate.noteCount,
        ratedTrackCount = candidate.ratedTrackCount,
        fromNotes = pick.fromNotes,
    )
}

/**
 * What the memory 1×2's line under the score rests on: a date (the record's
 * last touch) or the "Based on rated/total tracks" count. A reviewed or
 * hand-scored album is the user's own record and dates itself; only an
 * auto-averaged score shows its track basis, as on the album page.
 */
internal fun memoryCardBasis(
    hasReview: Boolean,
    hasManualRating: Boolean,
    ratedTrackCount: Int,
    totalTracks: Int,
    lastTouchedAt: Long?,
): Pair<Long?, Boolean> {
    val basisDate = if (hasReview || hasManualRating) lastTouchedAt else null
    val trackBasis = !hasReview && !hasManualRating && ratedTrackCount > 0 && totalTracks > 0
    return basisDate to trackBasis
}

/**
 * The memories Jump Back In's 1×2s show, in their fixed slots: every memory in [candidates] takes a turn —
 * scored or not (owner 2026-11-20) — the next ones each new [turn] (AppContainer.jbiMemoryTurn), the same
 * within one. The order is a deck shuffled anew each round, so every memory comes up once a round and no
 * round runs like the last. Never the header's latest memory ([avoidRawAlbumId]) nor an album played
 * since [recentlyPlayedBefore] while others remain; the album already shown ([preferRawAlbumId]) stays
 * first while it is a memory, so writing on it doesn't reshuffle the grid.
 */
internal fun pickJbiMemoryCandidates(
    candidates: List<AlbumMemoryCandidate>,
    avoidRawAlbumId: String?,
    preferRawAlbumId: String? = null,
    count: Int = 1,
    turn: Long = 0L,
    recentlyPlayedBefore: Long? = null,
): List<AlbumMemoryCandidate> {
    fun AlbumMemoryCandidate.rawAlbumId(): String = MediaId.storedRawId(provider, albumId)
    val all = candidates.distinctBy { it.rawAlbumId() }.sortedBy { it.rawAlbumId() }
    if (all.isEmpty() || count <= 0) return emptyList()
    val fresh = all.filterNot { candidate ->
        candidate.rawAlbumId() == avoidRawAlbumId ||
            (recentlyPlayedBefore != null && (candidate.lastPlayedAt ?: Long.MIN_VALUE) >= recentlyPlayedBefore)
    }
    val pool = fresh.ifEmpty { all.filterNot { it.rawAlbumId() == avoidRawAlbumId }.ifEmpty { all } }
    val deck = jbiDeck(pool, turn)
    val start = Math.floorMod(turn, pool.size.toLong()).toInt()
    val dealt = List(minOf(count, pool.size)) { i -> deck[(start + i) % deck.size] }
    val kept = preferRawAlbumId?.let { id -> all.firstOrNull { it.rawAlbumId() == id } } ?: return dealt
    return (listOf(kept) + dealt.filterNot { it.rawAlbumId() == preferRawAlbumId }).take(count)
}

/** [pickJbiMemoryCandidates]' first: the main 1×2's memory. */
internal fun pickJbiMemoryCandidate(
    candidates: List<AlbumMemoryCandidate>,
    avoidRawAlbumId: String?,
    preferRawAlbumId: String? = null,
    turn: Long = 0L,
    recentlyPlayedBefore: Long? = null,
): AlbumMemoryCandidate? =
    pickJbiMemoryCandidates(candidates, avoidRawAlbumId, preferRawAlbumId, 1, turn, recentlyPlayedBefore).firstOrNull()

/**
 * [pool] (in a stable order) shuffled for the round [turn] falls in: the same on every device and every
 * refresh of that round (a seeded Fisher–Yates over the albums' ids, never their hash codes' iteration
 * order), a new order each round.
 */
private fun jbiDeck(pool: List<AlbumMemoryCandidate>, turn: Long): List<AlbumMemoryCandidate> {
    val round = Math.floorDiv(turn, pool.size.toLong())
    var seed = round * 6364136223846793005L + 1442695040888963407L
    pool.forEach { candidate -> candidate.albumId.forEach { c -> seed = seed * 31 + c.code } }
    val deck = pool.toMutableList()
    for (i in deck.lastIndex downTo 1) {
        seed = seed * 6364136223846793005L + 1442695040888963407L
        val j = Math.floorMod(seed ushr 33, (i + 1).toLong()).toInt()
        val tmp = deck[i]
        deck[i] = deck[j]
        deck[j] = tmp
    }
    return deck
}

/**
 * [layout]'s new sections whose ids aren't in [seenIds], in layout order: the ones appended hidden to a
 * customized layout, and the ones off for everyone until turned on (回响 / Echoes: off even in a never-customized
 * layout) while still hidden.
 */
internal fun unseenNewSectionsOf(layout: HomeLayout, seenIds: Set<String>): Set<HomeSection> =
    layout.sections.map { it.section }.filterTo(LinkedHashSet()) { section ->
        section.id !in seenIds &&
            (section in layout.newSections || (!section.defaultEnabled && section in layout.hiddenSections))
    }

/** Recently-added library split by kind for the two halves of the shelf. */
private data class RecentlyAdded(
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
)

/**
 * Keep only items whose [addedAt] parses to at-or-after [cutoffMillis], newest
 * first, deduped by [key], capped at [limit]. Shared by the recently-added
 * track and album lists so both apply the same window / ordering. Dedup guards
 * the album shelf's keyed `LazyRow` against a provider that lists the same id
 * twice (some Subsonic servers repeat starred entries across folders).
 */
private inline fun <T> List<T>.withinRecentlyAddedWindow(
    cutoffMillis: Long,
    limit: Int,
    key: (T) -> Any,
    addedAt: (T) -> String?,
): List<T> = mapNotNull { item -> parseAddedAtMillis(addedAt(item))?.let { millis -> millis to item } }
    .filter { (addedMs, _) -> addedMs >= cutoffMillis }
    .sortedByDescending { (addedMs, _) -> addedMs }
    .map { (_, item) -> item }
    .distinctBy(key)
    .take(limit)

/**
 * [id] renamed to [name] wherever this feed shows it: its Activities rows (a
 * row keeps the name the playlist had when it was played), its Jump Back In
 * cards and Your Playlists. The same content when none shows it.
 */
internal fun HomeUiState.Content.withPlaylistName(id: MediaId, name: String): HomeUiState.Content {
    val target = HomeWidgetTarget.PlaylistDetail(id.toString())
    fun ActivityEvent.isIt(): Boolean = entityType == ActivityEntityType.PLAYLIST.name &&
        provider == id.provider &&
        MediaId.storedRawId(provider, entityId) == id.rawId
    if (activities.none { it.isIt() && it.title != name } &&
        widgetGrid.none { it.target == target && it.title != name } &&
        playlists.none { it.id == id && it.name != name }
    ) {
        return this
    }
    return copy(
        activities = activities.map { if (it.isIt()) it.copy(title = name) else it },
        widgetGrid = widgetGrid.map { if (it.target == target) it.copy(title = name) else it },
        playlists = playlists.map { if (it.id == id) it.copy(name = name) else it },
    )
}

/**
 * This feed without [id], which its service deleted: its Activities rows, its
 * Jump Back In cards and its place in Your Playlists. The same content when
 * none shows it.
 */
internal fun HomeUiState.Content.withoutPlaylist(id: MediaId): HomeUiState.Content {
    val target = HomeWidgetTarget.PlaylistDetail(id.toString())
    fun ActivityEvent.isIt(): Boolean = entityType == ActivityEntityType.PLAYLIST.name &&
        provider == id.provider &&
        MediaId.storedRawId(provider, entityId) == id.rawId
    if (activities.none { it.isIt() } && widgetGrid.none { it.target == target } && playlists.none { it.id == id }) {
        return this
    }
    return copy(
        activities = activities.filterNot { it.isIt() },
        widgetGrid = widgetGrid.filterNot { it.target == target },
        playlists = playlists.filterNot { it.id == id },
    )
}

/** A Rediscover song card's note line: the note's plain-text projection (no Markdown, mentions as names). */
internal fun rediscoverNoteSnippet(note: String?): String? =
    note?.takeIf(String::isNotBlank)?.let(NoteMarkup::plainText)?.takeIf(String::isNotBlank)
