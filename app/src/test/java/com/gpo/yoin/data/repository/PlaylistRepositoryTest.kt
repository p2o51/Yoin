package com.gpo.yoin.data.repository

import app.cash.turbine.test
import com.gpo.yoin.data.local.ActivityEventDao
import com.gpo.yoin.data.local.HomeGridPoolDao
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaylistItemRef
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.testPlaylist
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistRepositoryTest {

    private val database = mockk<YoinDatabase>(relaxed = true)
    private val activityEventDao = mockk<ActivityEventDao>(relaxed = true)
    private val homeGridPoolDao = mockk<HomeGridPoolDao>(relaxed = true)
    private val source = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC)
    private val activeSource = MutableStateFlow<MusicSource?>(source)
    private val activeProfileId = MutableStateFlow<String?>("p1")
    private var staleMarks = 0
    private val invalidated = mutableListOf<MediaId>()

    private fun repository(): PlaylistRepository {
        every { database.activityEventDao() } returns activityEventDao
        every { database.homeGridPoolDao() } returns homeGridPoolDao
        return PlaylistRepository(
            activeSource = activeSource,
            activeProfileId = activeProfileId,
            database = database,
            onMarkSpotifyLibraryStale = { staleMarks++ },
            onInvalidatePlaylistDetail = { invalidated += it },
        )
    }

    @Test
    fun should_createPlaylistAndMarkLibraryStale_when_writeSucceeds() = runTest {
        val created = testPlaylist(id = MediaId.subsonic("pl1"), name = "Focus")
        source.fakeWriteActions.createPlaylistResult = Result.success(created)
        val repo = repository()

        val result = repo.createPlaylist("Focus", description = "Deep work")

        assertEquals(created, result.getOrThrow())
        assertEquals(1, staleMarks)
    }

    @Test
    fun should_emitRenameEventInvalidateDetailAndUpdateStoredRows_when_renameSucceeds() = runTest {
        val id = MediaId.subsonic("pl1")
        source.fakeWriteActions.renamePlaylistResult = Result.success(Unit)
        val repo = repository()

        repo.playlistRenames.test {
            val result = repo.renamePlaylist(id, "Renamed List")
            assertTrue(result.isSuccess)
            assertEquals(YoinRepository.PlaylistRename("p1", id, "Renamed List"), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }

        assertEquals(1, staleMarks)
        assertEquals(listOf(id), invalidated)
        coVerify(exactly = 1) {
            activityEventDao.renamePlaylist("p1", MediaId.PROVIDER_SUBSONIC, listOf("pl1", id.toString()), "Renamed List")
            homeGridPoolDao.renamePlaylist("p1", MediaId.PROVIDER_SUBSONIC, "pl1", "Renamed List")
        }
    }

    @Test
    fun should_notEmitRenameOrInvalidate_when_renameFails() = runTest {
        val id = MediaId.subsonic("pl1")
        source.fakeWriteActions.renamePlaylistResult = Result.failure(IOException("boom"))
        val repo = repository()

        repo.playlistRenames.test {
            val result = repo.renamePlaylist(id, "Renamed List")
            assertTrue(result.isFailure)
            expectNoEvents()
        }

        assertEquals(0, staleMarks)
        assertTrue(invalidated.isEmpty())
    }

    @Test
    fun should_invalidateAndForgetStoredRows_when_deleteSucceeds() = runTest {
        val id = MediaId.subsonic("pl1")
        source.fakeWriteActions.deletePlaylistResult = Result.success(Unit)
        val repo = repository()

        val result = repo.deletePlaylist(id)

        assertTrue(result.isSuccess)
        assertEquals(1, staleMarks)
        assertEquals(listOf(id), invalidated)
        coVerify(exactly = 1) {
            activityEventDao.deletePlaylist("p1", MediaId.PROVIDER_SUBSONIC, listOf("pl1", id.toString()))
            homeGridPoolDao.deletePlaylist("p1", MediaId.PROVIDER_SUBSONIC, "pl1")
        }
    }

    @Test
    fun should_failDeferredDelete_when_accountSwitchesBeforeExecution() = runTest {
        val id = MediaId.subsonic("pl1")
        source.fakeWriteActions.deletePlaylistResult = Result.success(Unit)
        val repo = repository()

        val deleter = repo.playlistDeleterForCurrentAccount()
        activeSource.value = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC)

        val result = deleter(id)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalStateException)
        assertTrue(invalidated.isEmpty())
    }

    @Test
    fun should_markStaleAndInvalidateDetail_when_addAndRemoveTracksSucceed() = runTest {
        val id = MediaId.subsonic("pl1")
        val t1 = MediaId.subsonic("t1")
        source.fakeWriteActions.addTracksResult = Result.success("snap-2")
        source.fakeWriteActions.removeTracksResult = Result.success("snap-3")
        val repo = repository()

        assertEquals("snap-2", repo.addTracksToPlaylist(id, listOf(t1)).getOrThrow())
        assertEquals(
            "snap-3",
            repo.removeTracksFromPlaylist(id, listOf(PlaylistItemRef(t1, position = 0)), snapshotId = "snap-2").getOrThrow(),
        )
        assertEquals(2, staleMarks)
        assertEquals(listOf(id, id), invalidated)
    }
}
