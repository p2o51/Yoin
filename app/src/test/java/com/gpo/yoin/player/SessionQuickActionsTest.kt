package com.gpo.yoin.player

import android.content.Context
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.testutil.testTrack
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowToast

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SessionQuickActionsTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private lateinit var context: Context
    private val created = mutableListOf<SessionQuickActions>()

    private val shuffleCmd = SessionCommand("com.gpo.yoin.session.SHUFFLE", Bundle.EMPTY)
    private val favoriteCmd = SessionCommand("com.gpo.yoin.session.FAVORITE", Bundle.EMPTY)
    private val libraryAddCmd = SessionCommand("com.gpo.yoin.session.LIBRARY_ADD", Bundle.EMPTY)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ShadowToast.reset()
    }

    @After
    fun tearDown() {
        created.forEach {
            it.detach()
            it.release()
        }
        created.clear()
        ShadowToast.reset()
    }

    private class Harness(
        context: Context,
        created: MutableList<SessionQuickActions>,
    ) {
        val playbackStateFlow = MutableStateFlow(PlaybackState())
        val capabilitiesFlow = MutableStateFlow<Set<Capability>>(setOf(Capability.FAVORITES))
        val favoriteOverridesFlow = MutableStateFlow<Map<MediaId, Boolean>>(emptyMap())
        val membershipFlows = mutableMapOf<MediaId, MutableStateFlow<LibraryMembership>>()
        val publishedButtons = mutableListOf<List<CommandButton>>()

        val playbackManager: PlaybackManager = mockk(relaxed = true) {
            every { playbackState } returns playbackStateFlow
        }
        val repository: YoinRepository = mockk(relaxed = true) {
            every { capabilities } returns capabilitiesFlow
            every { currentCapabilities() } answers { capabilitiesFlow.value }
            every { favoriteOverrides } returns favoriteOverridesFlow
            every { observeLibraryMembership(any()) } answers {
                membershipFlows.getOrPut(firstArg()) { MutableStateFlow(LibraryMembership.Unknown) }
            }
            coEvery { setFavorite(any<Track>(), any()) } returns Result.success(Unit)
            coEvery { addToLibrary(any()) } returns Result.success(LibraryMembership.Added)
        }
        val session: MediaSession = mockk(relaxed = true) {
            every { setMediaButtonPreferences(any()) } answers {
                publishedButtons += firstArg<List<CommandButton>>()
            }
        }
        val controllerInfo: MediaSession.ControllerInfo = mockk(relaxed = true)

        val actions = SessionQuickActions(
            context = context,
            playbackManager = { playbackManager },
            repository = { repository },
        ).also { created += it }
    }

    private fun harness() = Harness(context, created)

    @Test
    fun should_exposeAllQuickActionCommandsOnConnectAndRejectUnknownCommands_when_handlingCallbacks() {
        val h = harness()

        val result = h.actions.callback.onConnect(h.session, h.controllerInfo)
        assertTrue(result.availableSessionCommands.contains(shuffleCmd))
        assertTrue(result.availableSessionCommands.contains(favoriteCmd))
        assertTrue(result.availableSessionCommands.contains(libraryAddCmd))

        val unknown = h.actions.callback.onCustomCommand(
            h.session,
            h.controllerInfo,
            SessionCommand("com.gpo.yoin.session.UNKNOWN", Bundle.EMPTY),
            Bundle.EMPTY,
        ).get()
        assertEquals(SessionResult.RESULT_ERROR_NOT_SUPPORTED, unknown.resultCode)
    }

    @Test
    fun should_flipOnlyShuffleAxisPreservingRepeatOne_when_shuffleCommandRuns() {
        val h = harness()
        h.playbackStateFlow.value = PlaybackState(repeatMode = Player.REPEAT_MODE_ONE, shuffleEnabled = false)

        val res = h.actions.callback.onCustomCommand(h.session, h.controllerInfo, shuffleCmd, Bundle.EMPTY).get()

        assertEquals(SessionResult.RESULT_SUCCESS, res.resultCode)
        verify(exactly = 1) { h.playbackManager.setPlayMode(PlayMode.ShuffleRepeatOne) }
    }

    @Test
    fun should_guardOptimisticFavoriteWriteAgainstReentrancyAndShowToastOnFailure_when_favoriteCommandRuns() = runTest {
        val h = harness()
        val track = testTrack(id = MediaId.subsonic("t1"), isStarred = false)
        h.playbackStateFlow.value = PlaybackState(currentTrack = track)
        h.capabilitiesFlow.value = setOf(Capability.FAVORITES)

        val writeGate = CompletableDeferred<Result<Unit>>()
        var setFavoriteCalls = 0
        coEvery { h.repository.setFavorite(track, true) } coAnswers {
            setFavoriteCalls++
            writeGate.await()
        }

        h.actions.attach(h.session)
        runCurrent()
        assertEquals(CommandButton.ICON_HEART_UNFILLED, h.publishedButtons.last().last().icon)

        // First tap immediately flips button optimistically to filled heart.
        val res1 = h.actions.callback.onCustomCommand(h.session, h.controllerInfo, favoriteCmd, Bundle.EMPTY).get()
        assertEquals(SessionResult.RESULT_SUCCESS, res1.resultCode)
        runCurrent()
        assertEquals(CommandButton.ICON_HEART_FILLED, h.publishedButtons.last().last().icon)

        // Second tap while the first write is still in flight is blocked.
        h.actions.callback.onCustomCommand(h.session, h.controllerInfo, favoriteCmd, Bundle.EMPTY).get()
        runCurrent()
        assertEquals(1, setFavoriteCalls)

        // Failure shows toast and reverts optimistic heart back to unfilled.
        writeGate.complete(Result.failure(IOException("offline")))
        advanceUntilIdle()
        assertNotNull(ShadowToast.getTextOfLatestToast())
        assertEquals(CommandButton.ICON_HEART_UNFILLED, h.publishedButtons.last().last().icon)
    }

    @Test
    fun should_gateFavoriteAndLibraryCommandsByCapabilitiesAndSavableTrackId_when_unavailable() = runTest {
        val h = harness()
        val unsavable = testTrack(id = MediaId.subsonic("   "))
        h.playbackStateFlow.value = PlaybackState(currentTrack = unsavable)
        h.capabilitiesFlow.value = setOf(Capability.FAVORITES, Capability.LIBRARY_ADD)

        h.actions.attach(h.session)
        runCurrent()
        // Blank rawId is not savable -> only shuffle button is shown.
        assertEquals(1, h.publishedButtons.last().size)
        h.actions.callback.onCustomCommand(h.session, h.controllerInfo, favoriteCmd, Bundle.EMPTY).get()
        h.actions.callback.onCustomCommand(h.session, h.controllerInfo, libraryAddCmd, Bundle.EMPTY).get()
        advanceUntilIdle()
        coVerify(exactly = 0) { h.repository.setFavorite(any<Track>(), any()) }
        coVerify(exactly = 0) { h.repository.addToLibrary(any()) }

        // Valid track without capabilities also suppresses save button and commands.
        h.playbackStateFlow.value = PlaybackState(currentTrack = testTrack(id = MediaId.subsonic("t2")))
        h.capabilitiesFlow.value = emptySet()
        runCurrent()
        assertEquals(1, h.publishedButtons.last().size)
        h.actions.callback.onCustomCommand(h.session, h.controllerInfo, favoriteCmd, Bundle.EMPTY).get()
        h.actions.callback.onCustomCommand(h.session, h.controllerInfo, libraryAddCmd, Bundle.EMPTY).get()
        advanceUntilIdle()
        coVerify(exactly = 0) { h.repository.setFavorite(any<Track>(), any()) }
        coVerify(exactly = 0) { h.repository.addToLibrary(any()) }
    }

    @Test
    fun should_guardLibraryAddReentrancyAndSkipAlreadyAddedTracks_when_libraryCommandRuns() = runTest {
        val h = harness()
        val track = testTrack(id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "am-1"))
        h.playbackStateFlow.value = PlaybackState(currentTrack = track)
        h.capabilitiesFlow.value = setOf(Capability.LIBRARY_ADD)
        h.membershipFlows[track.id] = MutableStateFlow(LibraryMembership.NotAdded)

        val addGate = CompletableDeferred<Result<LibraryMembership>>()
        var addCalls = 0
        coEvery { h.repository.addToLibrary(track) } coAnswers {
            addCalls++
            addGate.await()
        }

        h.actions.attach(h.session)
        runCurrent()
        assertEquals(CommandButton.ICON_PLUS_CIRCLE_UNFILLED, h.publishedButtons.last().last().icon)

        // Concurrent second tap is guarded until first write settles.
        h.actions.callback.onCustomCommand(h.session, h.controllerInfo, libraryAddCmd, Bundle.EMPTY).get()
        runCurrent()
        h.actions.callback.onCustomCommand(h.session, h.controllerInfo, libraryAddCmd, Bundle.EMPTY).get()
        runCurrent()
        assertEquals(1, addCalls)

        addGate.complete(Result.failure(IOException("apple 500")))
        advanceUntilIdle()
        assertNotNull(ShadowToast.getTextOfLatestToast())

        // Once Added, tapping library add is a no-op and button displays filled check.
        h.membershipFlows[track.id]!!.value = LibraryMembership.Added
        runCurrent()
        assertEquals(CommandButton.ICON_CHECK_CIRCLE_FILLED, h.publishedButtons.last().last().icon)
        h.actions.callback.onCustomCommand(h.session, h.controllerInfo, libraryAddCmd, Bundle.EMPTY).get()
        advanceUntilIdle()
        assertEquals(1, addCalls)
    }

    @Test
    fun should_debounceLibraryMembershipRefreshBy1500msAndCancelOnTrackChange_when_attached() = runTest {
        val h = harness()
        val firstTrack = testTrack(id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "am-1"))
        val secondTrack = testTrack(id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "am-2"))
        h.capabilitiesFlow.value = setOf(Capability.LIBRARY_ADD)
        h.membershipFlows[firstTrack.id] = MutableStateFlow(LibraryMembership.Unknown)
        h.membershipFlows[secondTrack.id] = MutableStateFlow(LibraryMembership.Unknown)
        h.playbackStateFlow.value = PlaybackState(currentTrack = firstTrack)

        h.actions.attach(h.session)
        runCurrent()

        // Track changes at 1_000ms: pending check for am-1 is cancelled before 1_500ms.
        advanceTimeBy(1_000L)
        h.playbackStateFlow.value = PlaybackState(currentTrack = secondTrack)
        advanceTimeBy(1_499L)
        runCurrent()
        coVerify(exactly = 0) { h.repository.refreshLibraryMembership(any()) }

        // At 1_500ms after am-2 started, refreshLibraryMembership fires only for am-2.
        advanceTimeBy(1L)
        runCurrent()
        coVerify(exactly = 0) { h.repository.refreshLibraryMembership(firstTrack) }
        coVerify(exactly = 1) { h.repository.refreshLibraryMembership(secondTrack) }

        // detach() stops collecting updates cleanly.
        val countBeforeDetach = h.publishedButtons.size
        h.actions.detach()
        h.playbackStateFlow.value = PlaybackState(shuffleEnabled = true, currentTrack = secondTrack)
        advanceUntilIdle()
        assertEquals(countBeforeDetach, h.publishedButtons.size)
    }
}
