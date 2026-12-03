package com.gpo.yoin.data.repository

import com.gpo.yoin.data.cache.DetailCacheStore
import com.gpo.yoin.data.cache.FakeDetailCacheDao
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitException
import com.gpo.yoin.testutil.testAlbum
import com.gpo.yoin.testutil.testArtistDetail
import com.gpo.yoin.testutil.testTrack
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DetailCacheCoordinatorTest {

    @Test
    fun should_serveFreshMemoryHitWithoutRefetching_when_albumLoadedWithinTtl() = runTest {
        var now = 1_000_000L
        val profile = MutableStateFlow<String?>("p1")
        val coordinator = DetailCacheCoordinator(
            activeProfileId = profile,
            detailCacheStore = null,
            repositoryScope = backgroundScope,
            clock = { now },
        )
        val id = MediaId.subsonic("al1")
        val album = testAlbum(id = id, name = "First")
        var fetches = 0

        val first = coordinator.getAlbum(id) {
            fetches++
            album
        }
        now += 5 * 60 * 1_000L
        val second = coordinator.getAlbum(id) {
            fetches++
            album.copy(name = "Second")
        }

        assertEquals("First", first?.name)
        assertEquals("First", second?.name)
        assertEquals(1, fetches)
    }

    @Test
    fun should_fallBackToStaleMemoryCopy_when_networkFailsAfterMemoryTtlExpires() = runTest {
        var now = 1_000_000L
        val profile = MutableStateFlow<String?>("p1")
        val coordinator = DetailCacheCoordinator(
            activeProfileId = profile,
            detailCacheStore = null,
            repositoryScope = backgroundScope,
            clock = { now },
        )
        val id = MediaId.subsonic("ar1")
        val artist = testArtistDetail(id = id, name = "Cached Artist")

        assertEquals(artist, coordinator.getArtist(id) { artist })
        now += 30 * 60 * 1_000L

        val fallback = coordinator.getArtist(id) { throw IOException("offline") }
        assertEquals(artist, fallback)
    }

    @Test
    fun should_rethrowCancellationException_when_fetchIsCancelledInsteadOfServingStaleFallback() = runTest {
        var now = 1_000_000L
        val profile = MutableStateFlow<String?>("p1")
        val coordinator = DetailCacheCoordinator(
            activeProfileId = profile,
            detailCacheStore = null,
            repositoryScope = backgroundScope,
            clock = { now },
        )
        val id = MediaId.subsonic("ar1")
        val artist = testArtistDetail(id = id, name = "Cached Artist")
        coordinator.getArtist(id) { artist }
        now += 30 * 60 * 1_000L

        var caughtCancellation = false
        try {
            coordinator.getArtist(id) { throw CancellationException("cancelled") }
        } catch (_: CancellationException) {
            caughtCancellation = true
        }
        assertTrue(caughtCancellation)
    }

    @Test
    fun should_isolateCacheAcrossProfilesAndClearInMemory_when_switched() = runTest {
        val profile = MutableStateFlow<String?>("p1")
        val coordinator = DetailCacheCoordinator(
            activeProfileId = profile,
            detailCacheStore = null,
            repositoryScope = backgroundScope,
            clock = { 1_000_000L },
        )
        val id = MediaId.subsonic("al1")

        assertEquals("P1 Album", coordinator.getAlbum(id) { testAlbum(id = id, name = "P1 Album") }?.name)
        profile.value = "p2"
        assertEquals("P2 Album", coordinator.getAlbum(id) { testAlbum(id = id, name = "P2 Album") }?.name)

        coordinator.clearInMemory()
        var refetched = false
        coordinator.getAlbum(id) {
            refetched = true
            testAlbum(id = id, name = "P2 Fresh")
        }
        assertTrue(refetched)
    }

    @Test
    fun should_skipWriteBack_when_invalidatedWhileFetchInFlight() = runTest {
        val dao = FakeDetailCacheDao()
        val store = DetailCacheStore(
            dao = dao,
            clock = { 1_000_000L },
            scope = backgroundScope,
            codecDispatcher = StandardTestDispatcher(testScheduler),
        )
        val profile = MutableStateFlow<String?>("p1")
        val coordinator = DetailCacheCoordinator(
            activeProfileId = profile,
            detailCacheStore = store,
            repositoryScope = backgroundScope,
            clock = { 1_000_000L },
        )
        val id = MediaId.subsonic("al1")
        val gate = CompletableDeferred<Unit>()

        val firstLoad = async {
            coordinator.getAlbum(id) {
                gate.await()
                testAlbum(id = id, name = "Pre-Edit")
            }
        }
        runCurrent()

        coordinator.invalidateAlbum(id)
        gate.complete(Unit)
        assertEquals("Pre-Edit", firstLoad.await()?.name)
        runCurrent()

        assertTrue(dao.entityIds.isEmpty())
        assertEquals("Post-Edit", coordinator.getAlbum(id) { testAlbum(id = id, name = "Post-Edit") }?.name)
    }

    @Test
    fun should_pauseBackgroundRevalidation_when_spotifyRateLimits() = runTest {
        var now = 10_000_000L
        val dao = FakeDetailCacheDao()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = DetailCacheStore(
            dao = dao,
            clock = { now - 3 * 60 * 60 * 1_000L },
            scope = backgroundScope,
            codecDispatcher = dispatcher,
        )
        val id1 = MediaId(MediaId.PROVIDER_SPOTIFY, "sp1")
        val id2 = MediaId(MediaId.PROVIDER_SPOTIFY, "sp2")
        store.writeAlbum("p1", id1.toString(), testAlbum(id = id1, name = "Old 1"))
        store.writeAlbum("p1", id2.toString(), testAlbum(id = id2, name = "Old 2"))

        val liveStore = DetailCacheStore(
            dao = dao,
            clock = { now },
            scope = backgroundScope,
            codecDispatcher = dispatcher,
        )
        val coordinator = DetailCacheCoordinator(
            activeProfileId = MutableStateFlow("p1"),
            detailCacheStore = liveStore,
            repositoryScope = backgroundScope,
            clock = { now },
        )
        var secondFetches = 0

        assertEquals(
            "Old 1",
            coordinator.getAlbum(id1) {
                throw SpotifyRateLimitException(retryAfterSeconds = 60, endpoint = "albums/sp1")
            }?.name,
        )
        runCurrent()

        assertEquals("Old 2", coordinator.getAlbum(id2) {
            secondFetches++
            testAlbum(id = id2, name = "New 2")
        }?.name)
        runCurrent()
        assertEquals(0, secondFetches)
    }

    @Test
    fun should_forgetMemoryAndDisk_when_forgetDetailsCalledForActiveProfile() = runTest {
        val dao = FakeDetailCacheDao()
        val store = DetailCacheStore(
            dao = dao,
            clock = { 1_000_000L },
            scope = backgroundScope,
            codecDispatcher = StandardTestDispatcher(testScheduler),
        )
        val coordinator = DetailCacheCoordinator(
            activeProfileId = MutableStateFlow("p1"),
            detailCacheStore = store,
            repositoryScope = backgroundScope,
            clock = { 1_000_000L },
        )
        val id = MediaId.subsonic("al1")
        coordinator.getAlbum(id) { testAlbum(id = id, name = "Before") }
        runCurrent()
        assertEquals("Before", coordinator.getCachedAlbumFor("p1", id)?.name)

        coordinator.forgetDetails("p1")
        assertNull(coordinator.getCachedAlbumFor("p1", id))
        assertEquals("After", coordinator.getAlbum(id) { testAlbum(id = id, name = "After") }?.name)
    }

    @Test
    fun should_refetchAppleMusicAlbum_when_diskCopyLacksLibraryCheckedMarker() = runTest {
        val now = 1_000_000L
        val dao = FakeDetailCacheDao()
        val store = DetailCacheStore(
            dao = dao,
            clock = { now },
            scope = backgroundScope,
            codecDispatcher = StandardTestDispatcher(testScheduler),
        )
        val id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "am1")
        val legacyAlbum = testAlbum(
            id = id,
            name = "Legacy",
            tracks = listOf(testTrack(id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "t1"))),
        )
        store.writeAlbum("p1", id.toString(), legacyAlbum)

        val coordinator = DetailCacheCoordinator(
            activeProfileId = MutableStateFlow("p1"),
            detailCacheStore = store,
            repositoryScope = backgroundScope,
            clock = { now },
        )
        val freshAlbum = legacyAlbum.copy(
            name = "Fresh",
            tracks = listOf(
                testTrack(
                    id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "t1"),
                    extras = mapOf("appleMusicLibraryChecked" to "true"),
                ),
            ),
        )

        val loaded = coordinator.getAlbum(id) { freshAlbum }
        assertEquals("Fresh", loaded?.name)
    }
}
