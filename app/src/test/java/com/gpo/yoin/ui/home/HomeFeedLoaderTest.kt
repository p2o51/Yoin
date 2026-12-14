package com.gpo.yoin.ui.home

import app.cash.turbine.test
import com.gpo.yoin.data.home.HomeNetworkBlock
import com.gpo.yoin.data.local.ActivityActionType
import com.gpo.yoin.data.local.ActivityEntityType
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.repository.YoinRepository
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeFeedLoaderTest {

    @Test
    fun should_releaseSnapshotAfterMemoryRead_when_networkIsStillPending() = runTest {
        val signals = CompletableDeferred<MemorySignals?>()
        val playlists = CompletableDeferred<Result<List<Playlist>>>()
        val sink = FakeFeedSink(
            initialContent = HomeUiState.Content(activities = emptyList(), awaitingLaunchMemory = true),
        )
        val loader = HomeFeedLoader(
            scopeKey = "subsonic|p1",
            providerId = MediaId.PROVIDER_SUBSONIC,
            profileId = "p1",
            signalTicksBeforeLoad = 0,
            dataSource = FakeFeedDataSource(memorySignals = { signals.await() }, playlists = { playlists.await() }),
            snapshotState = FakeSnapshotState(),
            sink = sink,
        )
        val job = launch { loader.run() }
        runCurrent()
        assertTrue(sink.currentContent!!.awaitingLaunchMemory)

        // Even a failed memory read must let the existing snapshot through.
        signals.complete(null)
        runCurrent()
        assertFalse(sink.currentContent!!.awaitingLaunchMemory)
        assertTrue(job.isActive)
        playlists.complete(Result.success(emptyList()))
        job.join()
    }

    @Test
    fun should_publishLocalTierFirstThenSpliceRemoteBlocksIncrementally_when_coldLoadRuns() = runTest {
        val playlistsGate = CompletableDeferred<Result<List<Playlist>>>()
        val recentlyAddedGate = CompletableDeferred<Result<RecentlyAdded>>()
        val recentlyPlayedGate = CompletableDeferred<Result<List<Album>>>()
        val signalsGate = CompletableDeferred<MemorySignals?>()
        val localActivity = albumActivity("al-hero")

        val dataSource = FakeFeedDataSource(
            localActivities = { listOf(localActivity) },
            cachedPools = { YoinRepository.HomeGridPoolSnapshot(emptyList(), emptyList(), emptyList(), cachedAt = 1L) },
            playlists = { playlistsGate.await() },
            recentlyAdded = { recentlyAddedGate.await() },
            recentlyPlayed = { recentlyPlayedGate.await() },
            memorySignals = { signalsGate.await() },
            heroFootnote = { HeroFootnote(year = 2024, songCount = 10, minutes = 42) },
        )
        val snapshotState = FakeSnapshotState()
        val sink = FakeFeedSink()
        val loader = HomeFeedLoader(
            scopeKey = "subsonic|p1",
            providerId = MediaId.PROVIDER_SUBSONIC,
            profileId = "p1",
            signalTicksBeforeLoad = 0,
            dataSource = dataSource,
            snapshotState = snapshotState,
            sink = sink,
        )

        sink.publishedEvents.test {
            val job = launch { loader.run() }
            runCurrent()

            // First publish is the local tier ("disk"), followed by hero footnote splice.
            val diskPublish = awaitItem()
            assertEquals("disk", diskPublish.second)
            assertEquals(listOf("al-hero"), diskPublish.first.activities.map { it.entityId })
            val footnotePublish = awaitItem()
            assertEquals(2024, footnotePublish.first.activityHeroYear)
            assertEquals(10, footnotePublish.first.activityHeroSongCount)

            // Remote blocks splice atomically in whatever order they arrive.
            playlistsGate.complete(Result.success(listOf(playlist("pl-1"))))
            runCurrent()
            val withPlaylists = awaitItem().first
            assertEquals(listOf("pl-1"), withPlaylists.playlists.map { it.id.rawId })
            assertEquals(2024, withPlaylists.activityHeroYear)

            recentlyAddedGate.complete(Result.success(RecentlyAdded(albums = listOf(album("al-added")))))
            runCurrent()
            assertEquals(listOf("al-added"), awaitItem().first.recentlyAddedAlbums.map { it.id.rawId })

            // Recently Played arrives whole: the feed leaves out the Activities album hero at the width it knows
            // (HomeEditorialContent's notShownIn, YOI-53).
            recentlyPlayedGate.complete(Result.success(listOf(album("al-hero"), album("al-played"))))
            runCurrent()
            assertEquals(listOf("al-hero", "al-played"), awaitItem().first.recentlyPlayed.map { it.id.rawId })

            signalsGate.complete(
                MemorySignals(
                    pill = buildHomeMemoryPill(emptyList(), 3, "subsonic|p1"),
                    memoryCard = null,
                    stamp = 99L,
                ),
            )
            runCurrent()
            assertEquals(3, awaitItem().first.memoryPill?.noteCount)
            job.join()

            assertEquals(0, loader.failedBlocks)
            assertEquals(listOf(99L), sink.settledStamps)
            assertNull(sink.activeLoader)
            assertTrue(
                snapshotState.filledBlocks.containsAll(
                    listOf(
                        HomeNetworkBlock.Playlists,
                        HomeNetworkBlock.RecentlyAdded,
                        HomeNetworkBlock.RecentlyPlayed,
                    ),
                ),
            )
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_keepExistingContentAndCountFailures_when_remoteBlocksPartiallyFail() = runTest {
        val existing = HomeUiState.Content(
            activities = listOf(albumActivity("al-1")),
            playlists = listOf(playlist("pl-kept")),
            recentlyAddedAlbums = listOf(album("al-kept")),
            recentlyPlayed = listOf(album("al-old-played")),
        )
        val dataSource = FakeFeedDataSource(
            localActivities = { existing.activities },
            cachedPools = { YoinRepository.HomeGridPoolSnapshot(emptyList(), emptyList(), emptyList(), cachedAt = 1L) },
            playlists = { Result.failure(IOException("playlists down")) },
            recentlyAdded = { Result.failure(IOException("starred down")) },
            recentlyPlayed = { Result.success(listOf(album("al-fresh-played"))) },
        )
        val sink = FakeFeedSink(initialContent = existing)
        val loader = HomeFeedLoader(
            scopeKey = "subsonic|p1",
            providerId = MediaId.PROVIDER_SUBSONIC,
            profileId = "p1",
            signalTicksBeforeLoad = 0,
            dataSource = dataSource,
            snapshotState = FakeSnapshotState(),
            sink = sink,
        )

        loader.run()

        assertEquals(2, loader.failedBlocks)
        val finalContent = sink.currentContent!!
        assertEquals(listOf("pl-kept"), finalContent.playlists.map { it.id.rawId })
        assertEquals(listOf("al-kept"), finalContent.recentlyAddedAlbums.map { it.id.rawId })
        assertEquals(listOf("al-fresh-played"), finalContent.recentlyPlayed.map { it.id.rawId })
    }

    @Test
    fun should_waitForSpotifyRemoteFeedBeforeOpeningEmptyLocalDraft_when_localTierEmpty() = runTest {
        val spotifyFeedGate = CompletableDeferred<List<ActivityEvent>?>()
        val dataSource = FakeFeedDataSource(
            localActivities = { emptyList() },
            cachedPools = { null },
            spotifyFeed = { spotifyFeedGate.await() },
            heroFootnote = { HeroFootnote(year = 2023) },
        )
        val sink = FakeFeedSink()
        val loader = HomeFeedLoader(
            scopeKey = "spotify|p1",
            providerId = MediaId.PROVIDER_SPOTIFY,
            profileId = "p1",
            signalTicksBeforeLoad = 0,
            dataSource = dataSource,
            snapshotState = FakeSnapshotState(),
            sink = sink,
        )

        val job = launch { loader.run() }
        runCurrent()
        // Local tier is empty and Spotify remote feed hasn't answered yet -> draft stays closed.
        assertNull(sink.currentContent)
        assertEquals("spotify|p1", loader.remoteFeedPending)

        spotifyFeedGate.complete(listOf(albumActivity("sp-hero", provider = MediaId.PROVIDER_SPOTIFY)))
        runCurrent()
        job.join()

        val published = sink.currentContent!!
        assertTrue(published.activitiesFromRemote)
        assertEquals(listOf("sp-hero"), published.activities.map { it.entityId })
        assertEquals(2023, published.activityHeroYear)
        assertNull(loader.remoteFeedPending)
    }

    @Test
    fun should_fallBackToLocalActivitiesFromSnapshotEndpoint_when_spotifyRemoteFeedFails() = runTest {
        val snapshotContent = HomeUiState.Content(
            activities = listOf(albumActivity("snap-remote", provider = MediaId.PROVIDER_SPOTIFY)),
            activitiesFromRemote = true,
        )
        val localFallback = listOf(albumActivity("local-play", provider = MediaId.PROVIDER_SPOTIFY))
        val snapshotState = FakeSnapshotState(snapshotEndpointFeed = true)
        val sink = FakeFeedSink(initialContent = snapshotContent)
        val loader = HomeFeedLoader(
            scopeKey = "spotify|p1",
            providerId = MediaId.PROVIDER_SPOTIFY,
            profileId = "p1",
            signalTicksBeforeLoad = 0,
            dataSource = FakeFeedDataSource(
                localActivities = { localFallback },
                spotifyFeed = { null },
            ),
            snapshotState = snapshotState,
            sink = sink,
        )

        loader.run()

        assertEquals(1, loader.failedBlocks)
        assertFalse(sink.currentContent!!.activitiesFromRemote)
        assertEquals(listOf("local-play"), sink.currentContent!!.activities.map { it.entityId })
        assertFalse(snapshotState.snapshotEndpointFeed)
    }

    @Test
    fun should_replaySignalsOnFailureAndPropagateCancellation_when_loadInterrupted() = runTest {
        // 1) Local tier throws after playlists already spliced into the sourceless seed.
        val localGate = CompletableDeferred<List<ActivityEvent>>()
        val seed = HomeUiState.Content(activities = listOf(albumActivity("seed")))
        val sink = FakeFeedSink(initialContent = seed)
        val failingLoader = HomeFeedLoader(
            scopeKey = "subsonic|p1",
            providerId = MediaId.PROVIDER_SUBSONIC,
            profileId = "p1",
            signalTicksBeforeLoad = 5,
            dataSource = FakeFeedDataSource(
                localActivities = { localGate.await() },
                playlists = { Result.success(listOf(playlist("pl-landed"))) },
            ),
            snapshotState = FakeSnapshotState(),
            sink = sink,
            seed = seed,
        )
        var caughtIo = false
        val failingJob = launch {
            try {
                failingLoader.run()
            } catch (_: IOException) {
                caughtIo = true
            }
        }
        runCurrent()
        localGate.completeExceptionally(IOException("room failed"))
        failingJob.join()

        assertTrue(caughtIo)
        assertEquals(listOf("pl-landed"), sink.currentContent!!.playlists.map { it.id.rawId })
        assertEquals(listOf(5), sink.failedSignalReplays)
        assertNull(sink.activeLoader)

        // 2) Cancellation propagates cleanly and clears activeLoad without triggering failure replay.
        val cancelGate = CompletableDeferred<List<ActivityEvent>>()
        val cancelSink = FakeFeedSink()
        val cancellingLoader = HomeFeedLoader(
            scopeKey = "subsonic|p1",
            providerId = MediaId.PROVIDER_SUBSONIC,
            profileId = "p1",
            signalTicksBeforeLoad = 7,
            dataSource = FakeFeedDataSource(localActivities = { cancelGate.await() }),
            snapshotState = FakeSnapshotState(),
            sink = cancelSink,
        )
        var caughtCancel = false
        val cancelJob = launch {
            try {
                cancellingLoader.run()
            } catch (_: CancellationException) {
                caughtCancel = true
            }
        }
        runCurrent()
        cancelJob.cancel()
        cancelJob.join()

        assertTrue(caughtCancel)
        assertNull(cancelSink.activeLoader)
        assertTrue(cancelSink.failedSignalReplays.isEmpty())
    }

    @Test
    fun should_publishStalePoolsThenSpliceRotatedPools_when_freshPoolsExpired() = runTest {
        val stalePools = YoinRepository.HomeGridPoolSnapshot(
            albums = listOf(album("stale")),
            tracks = emptyList(),
            playlists = emptyList(),
            cachedAt = 1L,
        )
        val freshPools = YoinRepository.HomeGridPoolSnapshot(
            albums = listOf(album("fresh")),
            tracks = emptyList(),
            playlists = emptyList(),
            cachedAt = 2L,
        )
        val rotationGate = CompletableDeferred<YoinRepository.HomeGridPoolSnapshot?>()
        val dataSource = FakeFeedDataSource(
            localActivities = { listOf(albumActivity("al-1")) },
            cachedPools = { maxAgeMs -> if (maxAgeMs != null) null else stalePools },
            rotatePools = { rotationGate.await() },
        )
        val sink = FakeFeedSink()
        val loader = HomeFeedLoader(
            scopeKey = "subsonic|p1",
            providerId = MediaId.PROVIDER_SUBSONIC,
            profileId = "p1",
            signalTicksBeforeLoad = 0,
            dataSource = dataSource,
            snapshotState = FakeSnapshotState(),
            sink = sink,
        )

        val job = launch { loader.run() }
        runCurrent()
        assertEquals(listOf("grid-album:subsonic:stale"), sink.currentContent!!.widgetGrid.map { it.stableId })

        rotationGate.complete(freshPools)
        runCurrent()
        job.join()
        assertEquals(listOf("grid-album:subsonic:fresh"), sink.currentContent!!.widgetGrid.map { it.stableId })
    }

    @Test
    fun should_parseIso8601FormatsAndPreserveSpotifyEndpointOwnershipOnLocalMerge_when_helpersInvoked() = runTest {
        assertNotNull(parseAddedAtMillis("2026-10-01T12:00:00Z"))
        assertNotNull(parseAddedAtMillis("2026-10-01T21:00:00+09:00"))
        assertNotNull(parseAddedAtMillis("2026-10-01T12:00:00"))
        assertNotNull(parseAddedAtMillis("2026-10-01"))
        assertNull(parseAddedAtMillis(""))
        assertNull(parseAddedAtMillis("not-a-date"))

        // When Spotify's remote endpoint owns Activities, local activity emissions must not clobber it.
        val remoteContent = HomeUiState.Content(
            activities = listOf(albumActivity("remote", provider = MediaId.PROVIDER_SPOTIFY)),
            activitiesFromRemote = true,
        )
        var updated: HomeUiState.Content? = null
        mergeLocalActivitiesUpdate(
            localActivities = listOf(albumActivity("local", provider = MediaId.PROVIDER_SPOTIFY)),
            providerId = MediaId.PROVIDER_SPOTIFY,
            profileId = "p1",
            scopeKey = "spotify|p1",
            currentContentForScope = { remoteContent },
            matchesCurrentScope = { _, _ -> true },
            endpointFeedOwns = { _, content -> content.activitiesFromRemote },
            loadHeroFootnote = { HeroFootnote() },
            onLocalActivitiesApplied = {},
            onContentUpdated = { _, _, _, next -> updated = next },
        )
        assertNull(updated)
    }

    private class FakeFeedDataSource(
        private val localActivities: suspend () -> List<ActivityEvent> = { emptyList() },
        private val cachedPools: suspend (Long?) -> YoinRepository.HomeGridPoolSnapshot? = { null },
        private val rotatePools: suspend (
            Deferred<Result<List<Playlist>>>,
        ) -> YoinRepository.HomeGridPoolSnapshot? = { null },
        private val memorySignals: suspend () -> MemorySignals? = { null },
        private val notedCards: suspend () -> Result<NotedCards> = { Result.success(NotedCards(null, emptyList())) },
        private val recentlyAdded: suspend () -> Result<RecentlyAdded> = { Result.success(RecentlyAdded()) },
        private val playlists: suspend () -> Result<List<Playlist>> = { Result.success(emptyList()) },
        private val recentlyPlayed: suspend () -> Result<List<Album>> = { Result.success(emptyList()) },
        private val spotifyFeed: suspend () -> List<ActivityEvent>? = { null },
        private val heroFootnote: suspend (List<ActivityEvent>) -> HeroFootnote = { HeroFootnote() },
    ) : HomeFeedDataSource {
        private val signalsByScope = mutableMapOf<String, MemorySignals>()

        override suspend fun readLocalActivities() = localActivities()
        override suspend fun readCachedGridPools(maxAgeMs: Long?) = cachedPools(maxAgeMs)
        override suspend fun fetchAndPersistGridPools(playlistsRead: Deferred<Result<List<Playlist>>>) =
            rotatePools(playlistsRead)
        override suspend fun loadMemorySignals() = memorySignals()
        override suspend fun loadNotedTrackCards() = notedCards()
        override suspend fun loadRecentlyAdded() = recentlyAdded()
        override suspend fun loadPlaylists() = playlists()
        override suspend fun loadRecentlyPlayed() = recentlyPlayed()
        override suspend fun loadSpotifyFeed() = spotifyFeed()
        override suspend fun loadHeroFootnote(activities: List<ActivityEvent>) = heroFootnote(activities)
        override fun isPlaylistDeleted(profileId: String?, id: MediaId) = false
        override fun buildWidgetGrid(
            pools: YoinRepository.HomeGridPoolSnapshot?,
            memory: Pair<HomeWidgetCard, MediaId?>?,
            note: Pair<HomeWidgetCard, MediaId>?,
            extras: List<Pair<HomeWidgetCard, MediaId?>>,
        ): List<HomeWidgetCard> = pools?.albums.orEmpty().map { album ->
            HomeWidgetCard(
                stableId = "grid-album:${album.id}",
                entityType = com.gpo.yoin.ui.memories.MemoryEntityType.ALBUM,
                title = album.name,
                subtitle = "",
                coverArtUrl = null,
                target = HomeWidgetTarget.AlbumDetail(album.id.toString()),
            )
        }
        override fun repackWidgetGrid(
            current: List<HomeWidgetCard>,
            memory: Pair<HomeWidgetCard, MediaId?>?,
            note: Pair<HomeWidgetCard, MediaId>?,
            extras: List<Pair<HomeWidgetCard, MediaId?>>,
        ) = current
        override fun rediscoverFor(
            signals: MemorySignals?,
            grid: List<HomeWidgetCard>,
            pill: HomeMemoryPill?,
            recentlyAdded: RecentlyAdded,
            fallback: List<HomeRediscoverItem>,
        ) = fallback
        override fun recordScopeSignals(scopeKey: String, signals: MemorySignals) {
            signalsByScope[scopeKey] = signals
        }
        override fun scopeSignals(scopeKey: String) = signalsByScope[scopeKey]
    }

    private class FakeSnapshotState(var snapshotEndpointFeed: Boolean = false) : HomeSnapshotState {
        val filledBlocks = mutableSetOf<HomeNetworkBlock>()
        private val unread = mutableSetOf<HomeNetworkBlock>()

        override fun initUnreadFromNothing(scopeKey: String, endpointActivities: Boolean) {
            unread.clear()
            unread += HomeNetworkBlock.unreadFromNothing(endpointActivities)
        }
        override fun markFresh(scopeKey: String) = Unit
        override fun markNetworkBlockFilled(scopeKey: String, block: HomeNetworkBlock): Boolean {
            filledBlocks += block
            return unread.remove(block)
        }
        override fun isSnapshotEndpointFeed(scopeKey: String) = snapshotEndpointFeed
        override fun clearSnapshotEndpointFeed(scopeKey: String) {
            snapshotEndpointFeed = false
        }
        override fun persistSnapshot(
            scopeKey: String,
            providerId: String?,
            profileId: String?,
            content: HomeUiState.Content,
        ) = Unit
    }

    private class FakeFeedSink(initialContent: HomeUiState.Content? = null) : HomeFeedSink {
        var currentContent: HomeUiState.Content? = initialContent
        var activeLoader: HomeFeedLoader? = null
        val settledStamps = mutableListOf<Long?>()
        val failedSignalReplays = mutableListOf<Int>()
        val publishedEvents = MutableSharedFlow<Pair<HomeUiState.Content, String?>>(extraBufferCapacity = 32)

        override fun matchesCurrentScope(providerId: String?, profileId: String?) = true
        override fun contentOf(scopeKey: String) = currentContent
        override fun publish(
            scopeKey: String,
            providerId: String?,
            profileId: String?,
            content: HomeUiState.Content,
            perfSrc: String?,
        ) {
            currentContent = content
            publishedEvents.tryEmit(content to perfSrc)
        }
        override fun onSignalsSettled(scopeKey: String, stamp: Long?, signalTicksBeforeLoad: Int) {
            settledStamps += stamp
        }
        override fun onLoadFailedBeforeSignals(scopeKey: String, signalTicksBeforeLoad: Int) {
            failedSignalReplays += signalTicksBeforeLoad
        }
        override fun setActiveLoad(loader: HomeFeedLoader) {
            activeLoader = loader
        }
        override fun clearActiveLoadIf(loader: HomeFeedLoader) {
            if (activeLoader === loader) activeLoader = null
        }
    }

    private fun albumActivity(rawId: String, provider: String = MediaId.PROVIDER_SUBSONIC) = ActivityEvent(
        id = rawId.hashCode().toLong(),
        entityType = ActivityEntityType.ALBUM.name,
        actionType = ActivityActionType.PLAYED.name,
        entityId = rawId,
        provider = provider,
        title = "Album $rawId",
        subtitle = "Artist",
        albumId = rawId,
    )

    private fun album(rawId: String) = Album(
        id = MediaId.subsonic(rawId),
        name = "Album $rawId",
        artist = "Artist",
        artistId = null,
        coverArt = null,
        songCount = 10,
        durationSec = 2400,
        year = 2024,
        genre = null,
    )

    private fun playlist(rawId: String) = Playlist(
        id = MediaId.subsonic(rawId),
        name = "Playlist $rawId",
        owner = "me",
        coverArt = null,
        songCount = 5,
        durationSec = 600,
    )
}
