package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.repository.FavoriteState
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.player.CastManager
import com.gpo.yoin.player.ConnectionPhase
import com.gpo.yoin.player.PlaybackManager
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.testutil.MainDispatcherRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** YOI-47 (51): collapsing Now Playing from Focus resets it; the next open shows the resting player. */
@OptIn(ExperimentalCoroutinesApi::class)
class NowPlayingViewModelFocusResetTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private fun track(id: String) = Track(
        id = MediaId(MediaId.PROVIDER_SUBSONIC, id),
        title = "Song $id", artist = "Artist", artistId = null,
        album = null, albumId = null, coverArt = null,
        durationSec = 240, trackNumber = null, year = null,
        genre = null, userRating = null,
    )

    private val a = track("a")
    private val b = track("b")
    private val c = track("c")
    private val queue = listOf(a, b, c)

    private fun playing(current: Track) = PlaybackState(
        currentTrack = current,
        isPlaying = true,
        duration = 240_000L,
        queue = queue,
        currentIndex = queue.indexOf(current),
        nextTrack = queue.getOrNull(queue.indexOf(current) + 1),
        connectionPhase = ConnectionPhase.Ready,
    )

    private class Fixture(
        val playback: MutableStateFlow<PlaybackState>,
        val manager: PlaybackManager,
        val viewModel: NowPlayingViewModel,
    )

    private fun TestScope.fixture(initial: PlaybackState): Fixture {
        val playbackState = MutableStateFlow(initial)
        val playback = mockk<PlaybackManager>(relaxed = true)
        every { playback.playbackState } returns playbackState
        every { playback.currentActivityContext } returns MutableStateFlow<ActivityContext>(ActivityContext.None)
        val repository = mockk<YoinRepository>(relaxed = true)
        every { repository.currentProfileIdFlow } returns MutableStateFlow<String?>("profile")
        every { repository.currentCapabilities() } returns emptySet()
        every { repository.favoriteOverrides } returns MutableStateFlow(emptyMap())
        every { repository.getRating(any()) } returns flowOf(null)
        every { repository.observeFavoriteState(any()) } answers { flowOf(FavoriteState(firstArg<Track>().isStarred)) }
        every { repository.observeLibraryMembership(any()) } returns flowOf(LibraryMembership.Unknown)
        every { repository.resolveCoverUrl(any()) } returns null
        val viewModel = NowPlayingViewModel(playback, repository, mockk<CastManager>(relaxed = true))
        backgroundScope.launch { viewModel.uiState.collect() }
        runCurrent()
        return Fixture(playbackState, playback, viewModel)
    }

    @Test
    fun should_openOnTheRestingPlayer_afterAPlayerClosedFromFocus() = runTest {
        val f = fixture(playing(b))
        f.viewModel.setStageMode(NowPlayingStageMode.Immersive)
        assertEquals(NowPlayingStageMode.Immersive, f.viewModel.stageMode.value)
        // a rotation (nothing called): Focus stays — the view model outlives it
        assertEquals(NowPlayingStageMode.Immersive, f.viewModel.stageMode.value)
        // the player closed and opened again
        f.viewModel.resetFocusForOpen()
        assertEquals(NowPlayingStageMode.Compact, f.viewModel.stageMode.value)
    }

    @Test
    fun should_stepBackToTheRestingPlayer_fromLyricsOpenedInFocus_afterAReopen() = runTest {
        val f = fixture(playing(b))
        f.viewModel.setStageMode(NowPlayingStageMode.Immersive)
        f.viewModel.setStageMode(NowPlayingStageMode.Expanded)
        f.viewModel.resetFocusForOpen()
        // the lyrics page stays open, but no longer steps back into Focus
        assertEquals(NowPlayingStageMode.Expanded, f.viewModel.stageMode.value)
        f.viewModel.stepBackStage()
        assertEquals(NowPlayingStageMode.Compact, f.viewModel.stageMode.value)
    }
}
