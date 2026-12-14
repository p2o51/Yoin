package com.gpo.yoin.ui.home

import com.gpo.yoin.data.home.HomeNetworkBlock
import com.gpo.yoin.data.local.ActivityEntityType
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.ui.library.PlaylistDeletions
import com.gpo.yoin.util.runSuspendCatching
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal const val HOME_PLAYLIST_LIMIT = 20
internal const val HOME_RECENTLY_PLAYED_LIMIT = 20
internal const val HOME_ACTIVITY_LIMIT = 40
internal const val RECENTLY_ADDED_WINDOW_MS = 30L * 24 * 60 * 60 * 1000
internal const val RECENTLY_ADDED_TRACK_LIMIT = RecentlyAddedMaxTracks
internal const val RECENTLY_ADDED_ALBUM_LIMIT = RecentlyAddedMaxAlbums

internal data class HeroFootnote(
    val text: String? = null,
    val year: Int? = null,
    val songCount: Int? = null,
    val minutes: Int? = null,
    val version: String? = null,
    val explicit: Boolean = false,
)

/** Narrow data-fetching boundary consumed by [HomeFeedLoader]. */
internal interface HomeFeedDataSource {
    suspend fun readLocalActivities(): List<ActivityEvent>
    suspend fun readCachedGridPools(maxAgeMs: Long?): YoinRepository.HomeGridPoolSnapshot?
    suspend fun fetchAndPersistGridPools(
        playlistsRead: Deferred<Result<List<Playlist>>>,
    ): YoinRepository.HomeGridPoolSnapshot?
    suspend fun loadMemorySignals(): MemorySignals?
    suspend fun loadNotedTrackCards(): Result<NotedCards>
    suspend fun loadRecentlyAdded(): Result<RecentlyAdded>
    suspend fun loadPlaylists(): Result<List<Playlist>>
    suspend fun loadRecentlyPlayed(): Result<List<Album>>
    suspend fun loadSpotifyFeed(): List<ActivityEvent>?
    suspend fun loadHeroFootnote(activities: List<ActivityEvent>): HeroFootnote
    fun isPlaylistDeleted(profileId: String?, id: MediaId): Boolean
    fun buildWidgetGrid(
        pools: YoinRepository.HomeGridPoolSnapshot?,
        memory: Pair<HomeWidgetCard, MediaId?>?,
        note: Pair<HomeWidgetCard, MediaId>?,
        extras: List<Pair<HomeWidgetCard, MediaId?>>,
    ): List<HomeWidgetCard>
    fun repackWidgetGrid(
        current: List<HomeWidgetCard>,
        memory: Pair<HomeWidgetCard, MediaId?>?,
        note: Pair<HomeWidgetCard, MediaId>?,
        extras: List<Pair<HomeWidgetCard, MediaId?>>,
    ): List<HomeWidgetCard>
    fun rediscoverFor(
        signals: MemorySignals?,
        grid: List<HomeWidgetCard>,
        pill: HomeMemoryPill?,
        recentlyAdded: RecentlyAdded,
        fallback: List<HomeRediscoverItem>,
    ): List<HomeRediscoverItem>
    fun recordScopeSignals(scopeKey: String, signals: MemorySignals)
    fun scopeSignals(scopeKey: String): MemorySignals?
}

/** Narrow publishing and scope-tracking sink consumed by [HomeFeedLoader]. */
internal interface HomeFeedSink {
    fun matchesCurrentScope(providerId: String?, profileId: String?): Boolean
    fun contentOf(scopeKey: String): HomeUiState.Content?
    fun publish(
        scopeKey: String,
        providerId: String?,
        profileId: String?,
        content: HomeUiState.Content,
        perfSrc: String?,
    )
    fun onSignalsSettled(scopeKey: String, stamp: Long?, signalTicksBeforeLoad: Int)
    fun onLoadFailedBeforeSignals(scopeKey: String, signalTicksBeforeLoad: Int)
    fun setActiveLoad(loader: HomeFeedLoader)
    fun clearActiveLoadIf(loader: HomeFeedLoader)
}

/**
 * Tiered Home feed loading state machine for a single scope.
 *
 * Publishes the fast local tier (activity log, cached grid pools of any age, noted-track wide
 * cards) first, then atomically splices slower reads (memory signals, rotated pools, Recently
 * Added, Recently Played, Your Playlists, hero footnote, and Spotify's recently-played feed) in
 * whatever order they finish. Blocks arriving before the local tier collect in an off-screen
 * [draft] and publish together once the local tier is ready. Failed network blocks retain any
 * content already displayed.
 */
internal class HomeFeedLoader(
    private val scopeKey: String,
    private val providerId: String?,
    private val profileId: String?,
    private val signalTicksBeforeLoad: Int,
    private val dataSource: HomeFeedDataSource,
    private val snapshotState: HomeSnapshotState,
    private val sink: HomeFeedSink,
    private val seed: HomeUiState.Content? = null,
) {
    private val spotify = providerId == MediaId.PROVIDER_SPOTIFY && !profileId.isNullOrBlank()

    private var draft: HomeUiState.Content? = when {
        seed != null -> seed
        sink.contentOf(scopeKey) == null -> HomeUiState.Content(activities = emptyList(), ownerProfileId = profileId)
        else -> null
    }

    init {
        if (draft != null && seed == null) {
            snapshotState.initUnreadFromNothing(scopeKey, endpointActivities = spotify)
        }
    }

    /** Count of network reads in this load that failed while retaining existing content. */
    var failedBlocks = 0
        private set

    private var localTierIn = false
    private var pools: YoinRepository.HomeGridPoolSnapshot? = null
    private var poolsRead = false
    private var notedTrack: Pair<HomeWidgetCard, MediaId>? = null
    private var notedExtras: List<Pair<HomeWidgetCard, MediaId>> = emptyList()
    private var notedTrackRead = false

    private var localActivities: List<ActivityEvent>? = null
    private var remoteFeedIn = !spotify
    private var remoteFeed: List<ActivityEvent>? = null
    private var footnotePending = false

    private var signals: MemorySignals? = null
    private var signalsBuilt = false
    private var signalsPublished = false

    /** Non-null while this load has not yet published its memory signals to screen. */
    val signalsPending: String? get() = scopeKey.takeUnless { signalsPublished }

    /** Non-null while Spotify's recently-played endpoint has not yet settled for this load. */
    val remoteFeedPending: String? get() = scopeKey.takeUnless { remoteFeedIn }

    suspend fun run() {
        sink.setActiveLoad(this)
        var failed = false
        try {
            coroutineScope {
                val playlistsRead = async(start = CoroutineStart.LAZY) { dataSource.loadPlaylists() }
                launch { spliceSignals(dataSource.loadMemorySignals()) }
                launch { spliceRecentlyAdded(dataSource.loadRecentlyAdded()) }
                launch { splicePlaylists(playlistsRead.await()) }
                launch { spliceRecentlyPlayed(dataSource.loadRecentlyPlayed()) }
                if (spotify) launch { spliceRemoteFeed(dataSource.loadSpotifyFeed()) }
                // Launched last so immediately ready peers ride into the local-tier publish.
                launch { loadLocalTier(scope = this, playlistsRead = playlistsRead) }
            }
            // Sourceless loads never open mid-flight; publish once all reads finish.
            draft?.let { pending ->
                if (sink.matchesCurrentScope(providerId, profileId)) {
                    draft = null
                    snapshotState.markFresh(scopeKey)
                    publish(pending, perfSrc = "disk")
                    settleSignals()
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (e: Exception) {
            failed = true
            val pending = draft
            val shouldPublishSeed = seed != null && pending != null && pending !== seed
            if (shouldPublishSeed && sink.matchesCurrentScope(providerId, profileId)) {
                draft = null
                publish(pending, perfSrc = null)
            }
            throw e
        } finally {
            sink.clearActiveLoadIf(this)
            if (failed && !signalsPublished) {
                sink.onLoadFailedBeforeSignals(scopeKey, signalTicksBeforeLoad)
            }
        }
    }

    private suspend fun loadLocalTier(scope: CoroutineScope, playlistsRead: Deferred<Result<List<Playlist>>>) {
        val activities = dataSource.readLocalActivities()
        val fresh = runSuspendCatching { dataSource.readCachedGridPools(maxAgeMs = GRID_POOLS_TTL_MS) }
        val persisted = if (fresh.getOrNull() != null) {
            fresh
        } else {
            runSuspendCatching { dataSource.readCachedGridPools(maxAgeMs = null) }
        }
        pools = persisted.getOrNull()
        poolsRead = persisted.isSuccess
        val note = dataSource.loadNotedTrackCards()
        notedTrack = note.getOrNull()?.primary
        notedExtras = note.getOrNull()?.extras.orEmpty()
        notedTrackRead = note.isSuccess
        localActivities = activities
        localTierIn = true
        if (fresh.isSuccess && fresh.getOrNull() == null) {
            scope.launch { spliceRotatedPools(dataSource.fetchAndPersistGridPools(playlistsRead)) }
        }
        spliceActivities(scope) { latest ->
            val grid = gridWith(latest, memory = latest.memoryCard())
            latest.copy(
                widgetGrid = grid,
                rediscover = dataSource.rediscoverFor(
                    signals = dataSource.scopeSignals(scopeKey),
                    grid = grid,
                    pill = latest.memoryPill,
                    recentlyAdded = latest.recentlyAdded(),
                    fallback = latest.rediscover,
                ),
            )
        }
    }

    private fun spliceSignals(built: MemorySignals?) {
        signals = built
        signalsBuilt = true
        if (built != null) dataSource.recordScopeSignals(scopeKey, built)
        splice(fresh = built != null) { latest ->
            val pill = built?.pill ?: latest.memoryPill
            val memory = if (built != null) built.memoryCard else latest.memoryCard()
            val memoryExtras = if (built != null) built.extraMemoryCards else latest.widgetGrid.extraMemoryCards()
            val grid = gridWith(latest, memory, memoryExtras)
            latest.copy(
                widgetGrid = grid,
                memoryPill = pill,
                awaitingLaunchMemory = false,
                rediscover = dataSource.rediscoverFor(
                    signals = built,
                    grid = grid,
                    pill = pill,
                    recentlyAdded = latest.recentlyAdded(),
                    fallback = latest.rediscover,
                ),
                albumMemoryMarks = built?.albumMarks ?: latest.albumMemoryMarks,
            )
        }
    }

    private fun spliceRotatedPools(rotated: YoinRepository.HomeGridPoolSnapshot?) {
        if (rotated == null) return
        pools = rotated
        poolsRead = true
        splice { latest ->
            latest.copy(
                widgetGrid = dataSource.buildWidgetGrid(
                    rotated,
                    memory = latest.memoryCard(),
                    note = latest.notedTrackCard(),
                    extras = latest.widgetGrid.extraSignalCards(),
                ),
            )
        }
    }

    private fun spliceRecentlyAdded(read: Result<RecentlyAdded>) {
        val added = read.getOrNull() ?: return failed()
        splice(filled = HomeNetworkBlock.RecentlyAdded) { latest ->
            latest.copy(
                recentlyAddedTracks = added.tracks,
                recentlyAddedAlbums = added.albums,
                rediscover = dataSource.rediscoverFor(
                    signals = dataSource.scopeSignals(scopeKey),
                    grid = latest.widgetGrid,
                    pill = latest.memoryPill,
                    recentlyAdded = added,
                    fallback = latest.rediscover,
                ),
            )
        }
    }

    private fun splicePlaylists(read: Result<List<Playlist>>) {
        val playlists = read.getOrNull()
            ?.filterNot { playlist -> dataSource.isPlaylistDeleted(profileId, playlist.id) }
            ?: return failed()
        splice(filled = HomeNetworkBlock.Playlists) { latest ->
            latest.copy(playlists = playlists.distinctBy { it.id }.take(HOME_PLAYLIST_LIMIT))
        }
    }

    // Kept whole: the feed leaves out what Activities pictures, at the width it knows (HomeEditorialContent, YOI-53).
    private fun spliceRecentlyPlayed(read: Result<List<Album>>) {
        val albums = read.getOrNull()?.distinctBy { it.id } ?: return failed()
        splice(filled = HomeNetworkBlock.RecentlyPlayed) { latest -> latest.copy(recentlyPlayed = albums) }
    }

    private fun failed() {
        failedBlocks++
    }

    private suspend fun spliceRemoteFeed(feed: List<ActivityEvent>?) {
        if (feed == null) failed()
        remoteFeed = feed
        remoteFeedIn = true
        coroutineScope {
            spliceActivities(scope = this, fresh = feed != null, filled = HomeNetworkBlock.Activities) { it }
        }
    }

    private fun spliceActivities(
        scope: CoroutineScope,
        fresh: Boolean = true,
        filled: HomeNetworkBlock? = null,
        also: (HomeUiState.Content) -> HomeUiState.Content,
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
                ),
            )
        }
        val activities = heroToResolve ?: return
        footnotePending = spotify && !remoteFeedIn
        if (footnotePending) return
        scope.launch {
            val footnote = dataSource.loadHeroFootnote(activities)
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
                        activityHeroExplicit = footnote.explicit,
                    )
                }
            }
        }
    }

    private fun activitiesFor(latest: HomeUiState.Content): Pair<List<ActivityEvent>, Boolean> {
        val endpoint = remoteFeed
        val local = localActivities
        val feedUpIsSnapshots = snapshotState.isSnapshotEndpointFeed(scopeKey)
        return when {
            spotify && !endpoint.isNullOrEmpty() -> {
                snapshotState.clearSnapshotEndpointFeed(scopeKey)
                endpoint to true
            }
            spotify && latest.activitiesFromRemote &&
                (!remoteFeedIn || (endpoint == null && !feedUpIsSnapshots)) -> latest.activities to true
            else -> {
                if (local != null) snapshotState.clearSnapshotEndpointFeed(scopeKey)
                (local ?: latest.activities) to false
            }
        }
    }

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
            dataSource.buildWidgetGrid(pools, memory = memory, note = note, extras = extras)
        } else {
            dataSource.repackWidgetGrid(latest.widgetGrid, memory = memory, note = note, extras = extras)
        }
    }

    /**
     * Atomically applies [transform] to this scope's in-flight [draft] or published content.
     * Synchronous from read to publish so concurrent splices compose without losing updates.
     */
    private fun splice(
        fresh: Boolean = true,
        filled: HomeNetworkBlock? = null,
        transform: (HomeUiState.Content) -> HomeUiState.Content,
    ) {
        if (!sink.matchesCurrentScope(providerId, profileId)) return
        if (fresh) snapshotState.markFresh(scopeKey)
        val pending = draft
        if (pending != null) {
            if (filled != null) snapshotState.markNetworkBlockFilled(scopeKey, filled)
            draft = transform(pending)
            openIfReady()
            return
        }
        val latest = sink.contentOf(scopeKey) ?: return
        val nowRead = filled != null && snapshotState.markNetworkBlockFilled(scopeKey, filled)
        val next = transform(latest)
        if (next != latest) {
            publish(next, perfSrc = null)
        } else if (nowRead) {
            snapshotState.persistSnapshot(scopeKey, providerId, profileId, latest)
        }
        settleSignals()
    }

    /** Opens [draft] once the local tier is ready, waiting for Spotify's endpoint if local is empty. */
    private fun openIfReady() {
        val pending = draft ?: return
        if (!localTierIn || providerId == null) return
        val localTierEmpty = localActivities.isNullOrEmpty() && pools.isNullOrEmpty()
        if (!remoteFeedIn && localTierEmpty) return
        draft = null
        snapshotState.markFresh(scopeKey)
        publish(pending, perfSrc = "disk")
        settleSignals()
    }

    private fun publish(content: HomeUiState.Content, perfSrc: String?) {
        sink.publish(scopeKey, providerId, profileId, content, perfSrc)
    }

    private fun settleSignals() {
        if (!signalsBuilt || signalsPublished || draft != null) return
        signalsPublished = true
        sink.onSignalsSettled(scopeKey, signals?.stamp, signalTicksBeforeLoad)
    }
}

/** Repository-backed [HomeFeedDataSource] wiring [YoinRepository], grid builder, and rediscover engine. */
internal class RepositoryHomeFeedDataSource(
    private val repository: YoinRepository,
    private val gridBuilder: HomeWidgetGridBuilder,
    private val rediscoverEngine: HomeRediscoverEngine,
    private val nowMillis: () -> Long,
    private val playlistDeleted: (profileId: String?, id: MediaId) -> Boolean,
) : HomeFeedDataSource {
    override suspend fun readLocalActivities(): List<ActivityEvent> =
        repository.getRecentActivities(limit = HOME_ACTIVITY_LIMIT).first()

    override suspend fun readCachedGridPools(maxAgeMs: Long?): YoinRepository.HomeGridPoolSnapshot? =
        repository.getCachedHomeGridPools(maxAgeMs = maxAgeMs)

    override suspend fun fetchAndPersistGridPools(
        playlistsRead: Deferred<Result<List<Playlist>>>,
    ): YoinRepository.HomeGridPoolSnapshot? = gridBuilder.fetchAndPersistGridPools(playlistsRead)

    override suspend fun loadMemorySignals(): MemorySignals? = rediscoverEngine.loadMemorySignals()

    override suspend fun loadNotedTrackCards(): Result<NotedCards> = rediscoverEngine.loadNotedTrackCards()

    override suspend fun loadRecentlyAdded(): Result<RecentlyAdded> = loadRecentlyAdded(repository, nowMillis)

    override suspend fun loadPlaylists(): Result<List<Playlist>> = runSuspendCatching { repository.getPlaylists() }

    override suspend fun loadRecentlyPlayed(): Result<List<Album>> =
        runSuspendCatching { repository.getRecentlyPlayedAlbums(HOME_RECENTLY_PLAYED_LIMIT) }

    override suspend fun loadSpotifyFeed(): List<ActivityEvent>? =
        runSuspendCatching { repository.getSpotifyRecentActivities(limit = HOME_ACTIVITY_LIMIT) }.getOrNull()

    override suspend fun loadHeroFootnote(activities: List<ActivityEvent>): HeroFootnote =
        loadActivityHeroFootnote(repository, activities)

    override fun isPlaylistDeleted(profileId: String?, id: MediaId): Boolean = playlistDeleted(profileId, id)

    override fun buildWidgetGrid(
        pools: YoinRepository.HomeGridPoolSnapshot?,
        memory: Pair<HomeWidgetCard, MediaId?>?,
        note: Pair<HomeWidgetCard, MediaId>?,
        extras: List<Pair<HomeWidgetCard, MediaId?>>,
    ): List<HomeWidgetCard> = gridBuilder.buildWidgetGrid(pools, memory = memory, note = note, extras = extras)

    override fun repackWidgetGrid(
        current: List<HomeWidgetCard>,
        memory: Pair<HomeWidgetCard, MediaId?>?,
        note: Pair<HomeWidgetCard, MediaId>?,
        extras: List<Pair<HomeWidgetCard, MediaId?>>,
    ): List<HomeWidgetCard> = gridBuilder.repackWidgetGrid(current, memory = memory, note = note, extras = extras)

    override fun rediscoverFor(
        signals: MemorySignals?,
        grid: List<HomeWidgetCard>,
        pill: HomeMemoryPill?,
        recentlyAdded: RecentlyAdded,
        fallback: List<HomeRediscoverItem>,
    ): List<HomeRediscoverItem> = rediscoverEngine.rediscoverFor(signals, grid, pill, recentlyAdded, fallback)

    override fun recordScopeSignals(scopeKey: String, signals: MemorySignals) {
        rediscoverEngine.recordScopeSignals(scopeKey, signals)
    }

    override fun scopeSignals(scopeKey: String): MemorySignals? = rediscoverEngine.signalsForScope(scopeKey)
}

/** Loads starred/saved tracks and albums added within [RECENTLY_ADDED_WINDOW_MS] of [nowMillis]. */
internal suspend fun loadRecentlyAdded(
    repository: YoinRepository,
    nowMillis: () -> Long,
): Result<RecentlyAdded> = runSuspendCatching {
    val cutoff = nowMillis() - RECENTLY_ADDED_WINDOW_MS
    val starred = repository.getStarred()
    val tracks = starred.tracks
        .withinRecentlyAddedWindow(cutoff, RECENTLY_ADDED_TRACK_LIMIT, key = { it.id }) { it.addedAt }
    val albums = starred.albums
        .withinRecentlyAddedWindow(cutoff, RECENTLY_ADDED_ALBUM_LIMIT, key = { it.id }) { it.addedAt }
    RecentlyAdded(tracks = tracks, albums = albums)
}

/** Resolves year, song count, duration, version, and explicitness for the Activities hero album. */
internal suspend fun loadActivityHeroFootnote(
    repository: YoinRepository,
    activities: List<ActivityEvent>,
): HeroFootnote {
    val hero = selectHomeHeroActivity(activities) ?: return HeroFootnote()
    if (hero.entityType != ActivityEntityType.ALBUM.name) return HeroFootnote()
    val album = runSuspendCatching {
        repository.getAlbum(MediaId(hero.provider, MediaId.storedRawId(hero.provider, hero.entityId)))
    }.getOrNull() ?: return HeroFootnote()
    return HeroFootnote(
        year = album.year,
        songCount = album.songCount?.takeIf { count -> count > 0 },
        minutes = album.durationSec?.takeIf { seconds -> seconds > 60 }?.let { it / 60 },
        version = album.version,
        explicit = album.isExplicit,
    )
}

/**
 * Drops the albums [activities]' bento can picture as album cards when it seats up to [bentoEntries] entries
 * ([homeActivityAlbumCards]). Pure.
 */
internal fun List<Album>.notShownIn(
    activities: List<ActivityEvent>,
    bentoEntries: Int = ActivityBentoUnitsXlEntries,
): List<Album> {
    val shown = homeActivityAlbumCards(activities, bentoEntries)
    return filterNot { album -> album.id.rawId in shown }
}

/** Returns whether [a] and [b] select the same hero entity for the Activities bento slot. */
internal fun sameHero(a: List<ActivityEvent>, b: List<ActivityEvent>): Boolean {
    val heroA = selectHomeHeroActivity(a)
    val heroB = selectHomeHeroActivity(b)
    return heroA?.entityType == heroB?.entityType && heroA?.entityId == heroB?.entityId
}

/**
 * Parses an ISO-8601 `addedAt` / `starred` timestamp to epoch millis across provider formats
 * (instant, offset date-time, zone-less UTC date-time, or date-only). Returns null if unparseable.
 */
internal fun parseAddedAtMillis(addedAt: String?): Long? {
    if (addedAt.isNullOrBlank()) return null
    return runCatching { Instant.parse(addedAt).toEpochMilli() }
        .recoverCatching { OffsetDateTime.parse(addedAt).toInstant().toEpochMilli() }
        .recoverCatching { LocalDateTime.parse(addedAt).toInstant(ZoneOffset.UTC).toEpochMilli() }
        .recoverCatching { LocalDate.parse(addedAt).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }
        .getOrNull()
}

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
 * Merges a live local activity-log emission into the active scope's feed, preserving Spotify's
 * endpoint feed while it owns Activities and re-resolving hero metadata only when the hero changes.
 */
internal suspend fun mergeLocalActivitiesUpdate(
    localActivities: List<ActivityEvent>,
    providerId: String?,
    profileId: String?,
    scopeKey: String,
    currentContentForScope: (String) -> HomeUiState.Content?,
    matchesCurrentScope: (String?, String?) -> Boolean,
    endpointFeedOwns: (String, HomeUiState.Content) -> Boolean,
    loadHeroFootnote: suspend (List<ActivityEvent>) -> HeroFootnote,
    onLocalActivitiesApplied: (String) -> Unit,
    onContentUpdated: (String, String?, String?, HomeUiState.Content) -> Unit,
) {
    val currentContent = currentContentForScope(scopeKey) ?: return
    val keepEndpointFeed = endpointFeedOwns(scopeKey, currentContent)
    val effectiveActivities = if (keepEndpointFeed) currentContent.activities else localActivities
    val footnote = if (sameHero(effectiveActivities, currentContent.activities)) {
        null
    } else {
        loadHeroFootnote(effectiveActivities)
    }
    if (!matchesCurrentScope(providerId, profileId)) return
    val latest = currentContentForScope(scopeKey) ?: return
    if (!keepEndpointFeed && endpointFeedOwns(scopeKey, latest)) return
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
    if (!keepEndpointFeed) onLocalActivitiesApplied(scopeKey)
    if (nextContent == latest) return
    onContentUpdated(scopeKey, providerId, profileId, nextContent)
}

/** Renames playlist [id] to [name] across Activities, Jump Back In, and Your Playlists in place. */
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

/** Removes deleted playlist [id] from Activities, Jump Back In, and Your Playlists in place. */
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

internal class NoActiveSourceException : IllegalStateException("No source for the active account")

/**
 * Waits up to [waitMs] for [repository] to settle without a source when a profile is active with
 * no provider yet. If another feed (such as the account's disk snapshot) is already displayed,
 * waits until settlement and throws [NoActiveSourceException] rather than overwriting it.
 */
internal suspend fun awaitSourcelessOrThrow(
    repository: YoinRepository,
    waitMs: Long,
    wouldReplaceDisplayedFeed: () -> Boolean,
) {
    val noSourceComing = repository.activeProviderId
        .combine(repository.activeSourceSettled) { provider, settled -> provider == null && settled }
    val settledWithoutSource = withTimeoutOrNull(waitMs) { noSourceComing.first { it } } != null
    if (wouldReplaceDisplayedFeed()) {
        if (!settledWithoutSource) noSourceComing.first { it }
        throw NoActiveSourceException()
    }
}

/** Tracks in-session playlist renames and deletions across Jump Back In pools and live Home feeds. */
internal class HomePlaylistMutationTracker(initialDeletionSeq: Long) {
    private val renamed = mutableMapOf<String, String>()
    private val deleted = mutableSetOf<String>()
    private var deletionsSeen = initialDeletionSeq

    fun renamedName(profileId: String?, id: MediaId): String? = renamed[playlistScopeKey(profileId, id)]

    fun isDeleted(profileId: String?, id: MediaId): Boolean = playlistScopeKey(profileId, id) in deleted

    suspend fun observeRenames(
        playlistRenames: Flow<YoinRepository.PlaylistRename>,
        matchesCurrentScope: (String?, String?) -> Boolean,
        contentOf: (String) -> HomeUiState.Content?,
        onUpdated: (String, String?, String?, HomeUiState.Content) -> Unit,
    ) {
        playlistRenames.collect { rename ->
            renamed[playlistScopeKey(rename.profileId, rename.id)] = rename.name
            val providerId = rename.id.provider
            if (!matchesCurrentScope(providerId, rename.profileId)) return@collect
            val scopeKey = homeScopeKey(providerId, rename.profileId)
            val latest = contentOf(scopeKey) ?: return@collect
            val next = latest.withPlaylistName(rename.id, rename.name)
            if (next != latest) onUpdated(scopeKey, providerId, rename.profileId, next)
        }
    }

    suspend fun observeDeletions(
        playlistDeletions: StateFlow<PlaylistDeletions.State>,
        matchesCurrentScope: (String?, String?) -> Boolean,
        contentOf: (String) -> HomeUiState.Content?,
        onUpdated: (String, String?, String?, HomeUiState.Content) -> Unit,
    ) {
        playlistDeletions.collect { state ->
            val gone = state.doneAfter(deletionsSeen)
            deletionsSeen = state.lastSeq
            for (key in gone) {
                deleted += playlistScopeKey(key.profileId, key.id)
                val providerId = key.id.provider
                if (!matchesCurrentScope(providerId, key.profileId)) continue
                val scopeKey = homeScopeKey(providerId, key.profileId)
                val latest = contentOf(scopeKey) ?: continue
                val next = latest.withoutPlaylist(key.id)
                if (next != latest) onUpdated(scopeKey, providerId, key.profileId, next)
            }
        }
    }
}
