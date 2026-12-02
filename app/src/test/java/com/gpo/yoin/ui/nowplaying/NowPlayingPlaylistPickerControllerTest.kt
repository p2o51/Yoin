package com.gpo.yoin.ui.nowplaying

import app.cash.turbine.test
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.common.UiText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NowPlayingPlaylistPickerControllerTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val testScope = CoroutineScope(SupervisorJob() + mainDispatcherRule.dispatcher)
    private val repository = mockk<YoinRepository>(relaxed = true)
    private val currentSongId = MutableStateFlow<MediaId?>(MediaId.subsonic("t1"))
    private var mutations = 0

    @Before
    fun setUp() {
        every { repository.resolveCoverUrl(any(), any()) } returns null
    }

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun should_filterWritablePlaylistsAndClearOnDismiss_when_targetOpensAndCloses() = runTest {
        val writable = playlist("pl-1", "Night Drive", canWrite = true, songCount = 5)
        val readonly = playlist("pl-2", "Followed", canWrite = false, songCount = 20)
        coEvery { repository.getPlaylists() } returns listOf(writable, readonly)

        val controller = controller()
        controller.writablePlaylists.test {
            assertEquals(emptyList<Any>(), awaitItem())

            controller.requestAddTracksToPlaylist(listOf(MediaId.subsonic("t1"), MediaId.subsonic("t1")))
            assertEquals(listOf(MediaId.subsonic("t1")), controller.addToPlaylistTarget.value)

            val rows = awaitItem()
            assertEquals(listOf(writable.id), rows.map { it.id })
            assertEquals(listOf("Night Drive"), rows.map { it.name })

            controller.dismissAddToPlaylistSheet()
            assertNull(controller.addToPlaylistTarget.value)
            assertEquals(emptyList<Any>(), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_addToExistingPlaylistAndEmitFeedback_when_addTargetsRuns() = runTest {
        val targetPlaylist = playlist("pl-1", "Night Drive", canWrite = true, songCount = 5)
        coEvery { repository.getPlaylists() } returns listOf(targetPlaylist)
        var addAttempt = 0
        coEvery { repository.addTracksToPlaylist(targetPlaylist.id, any()) } coAnswers {
            if (addAttempt++ == 0) Result.success("snap-1") else Result.failure(IllegalStateException("Disk full"))
        }

        val controller = controller()
        controller.writablePlaylists.test {
            awaitItem()
            controller.requestAddCurrentToPlaylist()
            awaitItem() // Populates writablePlaylists so playlist name resolves.

            controller.addToPlaylistMessages.test {
                controller.addTargetsToExistingPlaylist(targetPlaylist.id)
                assertEquals(
                    UiText.Res(R.string.np_msg_added_to, listOf("Night Drive")),
                    awaitItem(),
                )
                assertEquals(1, mutations)
                assertNull(controller.addToPlaylistTarget.value)

                controller.requestAddCurrentToPlaylist()
                advanceUntilIdle()
                controller.addTargetsToExistingPlaylist(targetPlaylist.id)
                assertEquals(UiText.Raw("Disk full"), awaitItem())
                assertEquals(1, mutations)
                cancelAndIgnoreRemainingEvents()
            }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_createPlaylistAndHandlePartialFailure_when_createPlaylistAndAddTargetsRuns() = runTest {
        val created = playlist("pl-new", "Late Rain", canWrite = true, songCount = 0)
        coEvery { repository.createPlaylist("Late Rain") } coAnswers { Result.success(created) }
        var addAttempt = 0
        coEvery { repository.addTracksToPlaylist(created.id, listOf(MediaId.subsonic("t1"))) } coAnswers {
            if (addAttempt++ == 0) Result.success("snap-2") else Result.failure(IllegalStateException(""))
        }

        val controller = controller()
        controller.addToPlaylistMessages.test {
            // Blank name dismisses silently without calling repository.
            controller.requestAddCurrentToPlaylist()
            controller.createPlaylistAndAddTargets("   ")
            assertNull(controller.addToPlaylistTarget.value)
            coVerify(exactly = 0) { repository.createPlaylist(any()) }

            // Create + add success.
            controller.requestAddCurrentToPlaylist()
            controller.createPlaylistAndAddTargets("  Late Rain ")
            assertEquals(UiText.Res(R.string.np_msg_added_to, listOf("Late Rain")), awaitItem())
            assertEquals(1, mutations)

            // Create succeeds, add fails: still notifies mutation and emits partial-failure copy.
            controller.requestAddCurrentToPlaylist()
            controller.createPlaylistAndAddTargets("Late Rain")
            assertEquals(
                UiText.Res(R.string.np_msg_created_but_failed, listOf("Late Rain")),
                awaitItem(),
            )
            assertEquals(2, mutations)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_notFallbackToEmptyList_when_getPlaylistsIsCancelled() = runTest {
        coEvery { repository.getPlaylists() } throws CancellationException("cancelled")

        val controller = controller()
        controller.writablePlaylists.test {
            assertEquals(emptyList<Any>(), awaitItem())
            controller.requestAddCurrentToPlaylist()
            advanceUntilIdle()
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun controller() = NowPlayingPlaylistPickerController(
        scope = testScope,
        currentSongId = currentSongId,
        repository = repository,
        onPlaylistMutated = { mutations += 1 },
    )

    private fun playlist(id: String, name: String, canWrite: Boolean, songCount: Int) = Playlist(
        id = MediaId.subsonic(id),
        name = name,
        owner = "me",
        coverArt = null,
        songCount = songCount,
        durationSec = 0,
        canWrite = canWrite,
    )
}
