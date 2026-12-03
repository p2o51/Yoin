package com.gpo.yoin.ui.home

import com.gpo.yoin.data.home.HomeLayoutDocument
import com.gpo.yoin.data.home.HomeLayoutStore
import com.gpo.yoin.data.home.HomeNetworkBlock
import com.gpo.yoin.data.home.HomeSnapshot
import com.gpo.yoin.data.home.HomeSnapshotStore
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.memories.MemoryEntityType
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeSnapshotCoordinatorTest {

    @Test
    fun should_paintSnapshotAndAdoptLayout_when_prefetchCompletesInTime() = runTest {
        val snapshotStore = mockk<HomeSnapshotStore>(relaxed = true)
        val layoutStore = mockk<HomeLayoutStore>(relaxed = true)
        val customPrefs = HomeLayout.Default.toPrefs().reversed()
        coEvery { layoutStore.readDocument("p1") } returns HomeLayoutDocument(customPrefs)
        val feed = sampleContent().toSnapshotFeed()
        coEvery { snapshotStore.read("p1") } returns HomeSnapshot(
            profileId = "p1",
            provider = MediaId.PROVIDER_SUBSONIC,
            savedAt = 1_000L,
            feed = feed,
        )
        var adoptedProfile: String? = null
        var adoptedLayout: HomeLayout? = null
        val cache = HomeProcessCache()
        val coordinator = HomeSnapshotCoordinator(
            scope = backgroundScope,
            snapshotStore = snapshotStore,
            homeLayoutStore = layoutStore,
            currentProviderId = { null },
            resolveCoverUrl = { ref, _ -> "resolved:$ref" },
            adoptLayout = { id, layout ->
                adoptedProfile = id
                adoptedLayout = layout
            },
            cache = cache,
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

        coordinator.prefetch("p1")
        val painted = coordinator.paintableSnapshot(providerId = null, profileId = "p1")

        assertNotNull(painted)
        val (scopeKey, content) = painted!!
        assertEquals("subsonic|p1", scopeKey)
        assertEquals("p1", adoptedProfile)
        assertTrue(adoptedLayout!!.sameSectionsAs(HomeLayout.reconcile(customPrefs)))
        // Direct URL resolves immediately without an active source; source-relative id waits.
        assertEquals(null, content.widgetGrid[0].coverArtUrl)
        assertEquals("https://img.example/pl.jpg", content.widgetGrid[1].coverArtUrl)
        assertTrue(scopeKey in cache.snapshotOnlyScopes)
        assertFalse(coordinator.isSnapshotEndpointFeed(scopeKey))
    }

    @Test
    fun should_dropSnapshot_when_providerDisagreesWithActiveSource() = runTest {
        val snapshotStore = mockk<HomeSnapshotStore>(relaxed = true)
        val layoutStore = mockk<HomeLayoutStore>(relaxed = true)
        coEvery { layoutStore.readDocument("p1") } returns null
        coEvery { snapshotStore.read("p1") } returns HomeSnapshot(
            profileId = "p1",
            provider = MediaId.PROVIDER_SPOTIFY,
            savedAt = 1_000L,
            feed = sampleContent().toSnapshotFeed(),
        )
        var adopted = false
        val coordinator = HomeSnapshotCoordinator(
            scope = backgroundScope,
            snapshotStore = snapshotStore,
            homeLayoutStore = layoutStore,
            currentProviderId = { MediaId.PROVIDER_SUBSONIC },
            resolveCoverUrl = { _, _ -> null },
            adoptLayout = { _, _ -> adopted = true },
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

        val painted = coordinator.paintableSnapshot(providerId = MediaId.PROVIDER_SUBSONIC, profileId = "p1")

        assertNull(painted)
        assertFalse(adopted)
    }

    @Test
    fun should_returnNullAndCancelRead_when_snapshotReadExceedsTimeout() = runTest {
        val snapshotStore = mockk<HomeSnapshotStore>(relaxed = true)
        val layoutStore = mockk<HomeLayoutStore>(relaxed = true)
        var cancelled = false
        coEvery { layoutStore.readDocument("p1") } returns null
        coEvery { snapshotStore.read("p1") } coAnswers {
            try {
                delay(1_000L)
                HomeSnapshot("p1", MediaId.PROVIDER_SUBSONIC, 1_000L, sampleContent().toSnapshotFeed())
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        val coordinator = HomeSnapshotCoordinator(
            scope = backgroundScope,
            snapshotStore = snapshotStore,
            homeLayoutStore = layoutStore,
            currentProviderId = { MediaId.PROVIDER_SUBSONIC },
            resolveCoverUrl = { _, _ -> null },
            adoptLayout = { _, _ -> },
            ioDispatcher = StandardTestDispatcher(testScheduler),
            readWaitMs = 400L,
        )

        val painted = coordinator.paintableSnapshot(providerId = MediaId.PROVIDER_SUBSONIC, profileId = "p1")
        testScheduler.runCurrent()

        assertNull(painted)
        assertTrue(cancelled)
    }

    @Test
    fun should_fallbackToDefaultLayoutAndRethrowCancellation_when_readingLayout() = runTest {
        val layoutStore = mockk<HomeLayoutStore>(relaxed = true)
        coEvery { layoutStore.readDocument("err") } throws IOException("disk error")
        coEvery { layoutStore.readDocument("cancel") } throws CancellationException("cancelled")
        val coordinator = HomeSnapshotCoordinator(
            scope = backgroundScope,
            snapshotStore = null,
            homeLayoutStore = layoutStore,
            currentProviderId = { null },
            resolveCoverUrl = { _, _ -> null },
            adoptLayout = { _, _ -> },
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

        assertEquals(HomeLayout.Default, coordinator.readLayoutOrDefault("err"))

        var caughtCancellation = false
        try {
            coordinator.readLayoutOrDefault("cancel")
        } catch (_: CancellationException) {
            caughtCancellation = true
        }
        assertTrue(caughtCancellation)
    }

    @Test
    fun should_resolveDeferredSourceRelativeCoversAndKeepInstanceWhenUnchanged_when_sourceArrives() = runTest {
        var activeProvider: String? = null
        val coordinator = HomeSnapshotCoordinator(
            scope = backgroundScope,
            snapshotStore = null,
            homeLayoutStore = mockk(relaxed = true),
            currentProviderId = { activeProvider },
            resolveCoverUrl = { ref, size ->
                when (ref) {
                    is CoverRef.SourceRelative -> "https://subsonic.example/cover/${ref.coverArtId}?size=$size"
                    is CoverRef.Url -> ref.url
                }
            },
            adoptLayout = { _, _ -> },
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        val unresolved = sampleContent().copy(
            widgetGrid = sampleContent().widgetGrid.mapIndexed { index, card ->
                if (index == 0) card.copy(coverArtUrl = null) else card
            },
        )

        activeProvider = MediaId.PROVIDER_SUBSONIC
        val resolved = coordinator.resolveSnapshotCovers(unresolved, MediaId.PROVIDER_SUBSONIC)
        assertEquals(
            "https://subsonic.example/cover/al-1?size=$HOME_COVER_SIZE",
            resolved.widgetGrid[0].coverArtUrl,
        )
        assertEquals("https://img.example/pl.jpg", resolved.widgetGrid[1].coverArtUrl)

        val secondPass = coordinator.resolveSnapshotCovers(resolved, MediaId.PROVIDER_SUBSONIC)
        assertSame(resolved, secondPass)
    }

    @Test
    fun should_skipDiskWriteWhileSnapshotOnlyAndPassUnreadBlocksOnceFresh_when_persisting() = runTest {
        val snapshotStore = mockk<HomeSnapshotStore>(relaxed = true)
        every { snapshotStore.save(any(), any(), any(), any()) } returns Unit
        val cache = HomeProcessCache()
        val coordinator = HomeSnapshotCoordinator(
            scope = backgroundScope,
            snapshotStore = snapshotStore,
            homeLayoutStore = mockk(relaxed = true),
            currentProviderId = { MediaId.PROVIDER_SUBSONIC },
            resolveCoverUrl = { _, _ -> null },
            adoptLayout = { _, _ -> },
            cache = cache,
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        val scopeKey = homeScopeKey(MediaId.PROVIDER_SUBSONIC, "p1")
        val content = sampleContent()

        coordinator.markSnapshotPainted(scopeKey, activitiesFromRemote = true)
        assertTrue(coordinator.isSnapshotEndpointFeed(scopeKey))
        coordinator.persistSnapshot(scopeKey, MediaId.PROVIDER_SUBSONIC, "p1", content)
        assertEquals(content, coordinator.cachedContent(scopeKey))
        verify(exactly = 0) { snapshotStore.save(any(), any(), any(), any()) }

        coordinator.markFresh(scopeKey)
        coordinator.initUnreadFromNothing(scopeKey, endpointActivities = false)
        assertTrue(coordinator.markNetworkBlockFilled(scopeKey, HomeNetworkBlock.Playlists))
        assertFalse(coordinator.markNetworkBlockFilled(scopeKey, HomeNetworkBlock.Playlists))

        val expectedUnread = HomeNetworkBlock.unreadFromNothing(endpointActivities = false) - HomeNetworkBlock.Playlists
        coordinator.persistSnapshot(scopeKey, MediaId.PROVIDER_SUBSONIC, "p1", content)
        verify(exactly = 1) {
            snapshotStore.save("p1", MediaId.PROVIDER_SUBSONIC, expectedUnread, any())
        }
    }

    @Test
    fun should_cancelInFlightPrefetch_when_cancelPrefetchCalled() = runTest {
        val gate = CompletableDeferred<Unit>()
        var cancelled = false
        val snapshotStore = mockk<HomeSnapshotStore>(relaxed = true)
        val layoutStore = mockk<HomeLayoutStore>(relaxed = true)
        coEvery { layoutStore.readDocument("p1") } returns null
        coEvery { snapshotStore.read("p1") } coAnswers {
            try {
                gate.await()
                null
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        val coordinator = HomeSnapshotCoordinator(
            scope = backgroundScope,
            snapshotStore = snapshotStore,
            homeLayoutStore = layoutStore,
            currentProviderId = { null },
            resolveCoverUrl = { _, _ -> null },
            adoptLayout = { _, _ -> },
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

        coordinator.prefetch("p1")
        testScheduler.runCurrent()
        coordinator.cancelPrefetch("p1")
        testScheduler.runCurrent()

        assertTrue(cancelled)
    }

    @Test
    fun should_clearAllTrackedEntries_when_processCacheCleared() {
        val cache = HomeProcessCache()
        cache.content["subsonic|p1"] = sampleContent()
        cache.layout["p1"] = HomeLayout.Default
        cache.snapshotOnlyScopes += "subsonic|p1"
        cache.snapshotEndpointFeeds += "spotify|p2"
        cache.unreadBlocks["subsonic|p1"] = setOf(HomeNetworkBlock.Playlists)

        cache.clear()

        assertTrue(cache.content.isEmpty())
        assertTrue(cache.layout.isEmpty())
        assertTrue(cache.snapshotOnlyScopes.isEmpty())
        assertTrue(cache.snapshotEndpointFeeds.isEmpty())
        assertTrue(cache.unreadBlocks.isEmpty())
    }

    private fun sampleContent(): HomeUiState.Content = HomeUiState.Content(
        activities = listOf(
            ActivityEvent(
                entityType = "ARTIST",
                actionType = "VISITED",
                entityId = "ar-1",
                title = "Artist",
                subtitle = "Artist",
            ),
        ),
        widgetGrid = listOf(
            HomeWidgetCard(
                stableId = "grid-album:subsonic:al-1",
                entityType = MemoryEntityType.ALBUM,
                title = "Album 1",
                subtitle = "Artist",
                coverArtUrl = "https://subsonic.example/cover/al-1",
                target = HomeWidgetTarget.AlbumDetail("subsonic:al-1"),
                coverKey = "al-1",
            ),
            HomeWidgetCard(
                stableId = "grid-playlist:subsonic:pl-1",
                entityType = MemoryEntityType.PLAYLIST,
                title = "Playlist 1",
                subtitle = "",
                coverArtUrl = "https://img.example/pl.jpg",
                target = HomeWidgetTarget.PlaylistDetail("subsonic:pl-1"),
                coverKey = "https://img.example/pl.jpg",
            ),
        ),
    )
}
