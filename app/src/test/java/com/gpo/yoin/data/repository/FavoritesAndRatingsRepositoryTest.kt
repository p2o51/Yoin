package com.gpo.yoin.data.repository

import app.cash.turbine.test
import com.gpo.yoin.data.local.LocalRating
import com.gpo.yoin.data.local.LocalRatingDao
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.testAlbum
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FavoritesAndRatingsRepositoryTest {

    private val database = mockk<YoinDatabase>(relaxed = true)
    private val localRatingDao = mockk<LocalRatingDao>(relaxed = true)
    private val invalidatedAlbums = mutableListOf<MediaId>()
    private val invalidatedArtists = mutableListOf<MediaId>()
    private var now = 10_000L

    private fun TestScope.repository(
        source: MusicSource,
        profileId: String? = "p1",
    ): FavoritesAndRatingsRepository {
        every { database.localRatingDao() } returns localRatingDao
        return FavoritesAndRatingsRepository(
            activeSource = MutableStateFlow(source),
            activeProfileId = MutableStateFlow(profileId),
            database = database,
            repositoryScope = backgroundScope,
            clock = { now },
            onInvalidateAlbumDetail = { invalidatedAlbums += it },
            onInvalidateArtistDetail = { invalidatedArtists += it },
        )
    }

    @Test
    fun should_publishOptimisticOverrideAndRollback_when_artistFollowFails() = runTest {
        val source = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC)
        val gate = CompletableDeferred<Result<Unit>>()
        source.fakeWriteActions.onSetArtistFollowed = { _, _ -> gate.await() }
        val repo = repository(source)
        val artistId = MediaId.subsonic("ar1")

        repo.favoriteOverrides.test {
            assertEquals(emptyMap<MediaId, Boolean>(), awaitItem())

            val op = async { repo.setArtistFollowed(artistId, followed = true) }
            runCurrent()
            assertEquals(mapOf(artistId to true), awaitItem())

            gate.complete(Result.failure(IOException("network down")))
            assertTrue(op.await().isFailure)
            assertEquals(emptyMap<MediaId, Boolean>(), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertTrue(invalidatedArtists.isEmpty())
    }

    @Test
    fun should_showInFlightSavedStateAndRollback_when_setAlbumSavedFails() = runTest {
        val source = FakeMusicSource(
            id = MediaId.PROVIDER_SPOTIFY,
            capabilities = setOf(Capability.ALBUM_SAVE, Capability.FAVORITES),
        )
        val gate = CompletableDeferred<Result<Unit>>()
        source.fakeWriteActions.pendingAlbumSave = gate
        val repo = repository(source)
        val album = testAlbum(id = MediaId.spotify("al1"))

        repo.observeAlbumSaved(album.id).test {
            assertEquals(AlbumSavedState.Unknown, awaitItem())

            val op = async { repo.setAlbumSaved(album, saved = true) }
            runCurrent()
            assertEquals(AlbumSavedState.Saved, awaitItem())

            gate.complete(Result.failure(IOException("offline")))
            assertTrue(op.await().isFailure)
            assertEquals(AlbumSavedState.Unknown, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_recordSavedOverlayAndBumpAlbumRevision_when_setAlbumSavedSucceeds() = runTest {
        val source = FakeMusicSource(
            id = MediaId.PROVIDER_SPOTIFY,
            capabilities = setOf(Capability.ALBUM_SAVE, Capability.FAVORITES),
        )
        source.fakeWriteActions.setAlbumSavedResult = Result.success(Unit)
        val repo = repository(source)
        val album = testAlbum(id = MediaId.spotify("al1"))

        repo.libraryAlbumsRevision.test {
            assertEquals(0L, awaitItem())

            assertTrue(repo.setAlbumSaved(album, saved = true).isSuccess)
            assertEquals(1L, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }

        repo.observeAlbumSaved(album.id).test {
            assertEquals(AlbumSavedState.Saved, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_readTheAlbumAnewNextTime_when_itsHeartIsWritten() = runTest {
        val source = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC, capabilities = setOf(Capability.ALBUM_FAVORITE))
        val album = testAlbum(id = MediaId.subsonic("al1"))

        assertTrue(repository(source).setAlbumFavorite(album, favorite = true).isSuccess)

        assertEquals(listOf(album.id to true), source.fakeWriteActions.albumFavorites)
        assertEquals(listOf(album.id), invalidatedAlbums)
    }

    @Test
    fun should_writeNothing_when_theServiceHasNoFavoriteAlbums() = runTest {
        val source = FakeMusicSource(id = MediaId.PROVIDER_PLEX, capabilities = setOf(Capability.SEARCH))
        val album = testAlbum(id = MediaId(MediaId.PROVIDER_PLEX, "al1"))

        assertTrue(repository(source).setAlbumFavorite(album, favorite = true).isFailure)

        assertTrue(source.fakeWriteActions.albumFavorites.isEmpty())
        assertTrue(invalidatedAlbums.isEmpty())
    }

    @Test
    fun should_storeLocalRatingAndMarkSynced_when_serverPushSucceeds() = runTest {
        val source = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC)
        source.fakeWriteActions.setRatingResult = Result.success(Unit)
        val repo = repository(source)
        val trackId = MediaId.subsonic("t1")

        repo.setRating(trackId, 9f).join()

        assertEquals(trackId, source.fakeWriteActions.lastRatedTrackId)
        assertEquals(5, source.fakeWriteActions.lastServerRating)
        // Plex takes the score itself, not the stars made of it.
        assertEquals(9f, source.fakeWriteActions.lastScore)
        coVerify(exactly = 1) {
            localRatingDao.upsert(match { it.songId == "t1" && it.rating == 9f && it.needsSync })
            localRatingDao.markSynced("t1", MediaId.PROVIDER_SUBSONIC, "p1", 9f)
        }
    }

    @Test
    fun should_stopSyncingPendingRatingsAfterThreeConsecutiveFailures_when_offline() = runTest {
        val source = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC)
        source.fakeWriteActions.setRatingResult = Result.failure(IOException("timeout"))
        val pending = (1..5).map { idx ->
            LocalRating(
                profileId = "p1",
                songId = "t$idx",
                provider = MediaId.PROVIDER_SUBSONIC,
                rating = 8f,
                serverRating = 4,
                needsSync = true,
            )
        }
        every { localRatingDao.getRatingsNeedingSync(MediaId.PROVIDER_SUBSONIC, "p1") } returns flowOf(pending)
        pending.forEach { row ->
            coEvery {
                localRatingDao.getRatings(listOf(row.songId), MediaId.PROVIDER_SUBSONIC, "p1")
            } returns listOf(row)
        }
        val repo = repository(source)

        repo.syncPendingRatings()

        assertEquals(3, source.fakeWriteActions.serverRatings.size)
        coVerify(exactly = 0) { localRatingDao.markSynced(any(), any(), any(), any()) }
    }

    @Test
    fun should_stopSyncingPendingRatingsImmediately_when_providerDoesNotSupportServerRatings() = runTest {
        val source = FakeMusicSource(id = MediaId.PROVIDER_SPOTIFY)
        source.fakeWriteActions.setRatingResult = Result.failure(UnsupportedOperationException("local only"))
        val pending = listOf(
            LocalRating("p1", "t1", MediaId.PROVIDER_SPOTIFY, 8f, 4, needsSync = true),
            LocalRating("p1", "t2", MediaId.PROVIDER_SPOTIFY, 6f, 3, needsSync = true),
        )
        every { localRatingDao.getRatingsNeedingSync(MediaId.PROVIDER_SPOTIFY, "p1") } returns flowOf(pending)
        pending.forEach { row ->
            coEvery {
                localRatingDao.getRatings(listOf(row.songId), MediaId.PROVIDER_SPOTIFY, "p1")
            } returns listOf(row)
        }
        val repo = repository(source)

        repo.syncPendingRatings()

        assertEquals(1, source.fakeWriteActions.serverRatings.size)
    }
}
