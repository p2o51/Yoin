package com.gpo.yoin.ui.home

import app.cash.turbine.test
import com.gpo.yoin.data.highlight.LyricHighlightProcessor
import com.gpo.yoin.data.highlight.LyricHighlightSelector
import com.gpo.yoin.data.highlight.NanoStatus
import com.gpo.yoin.data.local.LyricHighlight
import com.gpo.yoin.data.local.LyricHighlightDao
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.player.PlaybackManager
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.testutil.testTrack
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LyricHighlightViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private fun highlight(
        songId: String,
        provider: String = MediaId.PROVIDER_SPOTIFY,
        model: String = "gemini-nano",
        lastShownAt: Long? = null,
    ) = LyricHighlight(
        profileId = "p1",
        provider = provider,
        songId = songId,
        title = "Title $songId",
        artist = "Artist $songId",
        album = "Album $songId",
        albumId = "al-$songId",
        coverArtId = "https://img.example/$songId.jpg",
        durationMs = 200_000L,
        text = "Line for $songId",
        startMs = 12_000L,
        lyricsFingerprint = "fp-$songId",
        model = model,
        attemptedAt = 1_000L,
        lastShownAt = lastShownAt,
    )

    private class Harness(
        private val ioDispatcher: CoroutineDispatcher,
    ) {
        var nowMs = 100_000L
        val statusFlow = MutableStateFlow<NanoStatus?>(null)
        val introSeenFlow = MutableStateFlow(false)
        val revisionFlow = MutableStateFlow(0L)
        val eventsFlow = MutableStateFlow<List<String>>(emptyList())
        val activeProfileId = MutableStateFlow<String?>("p1")
        val source = FakeMusicSource(id = MediaId.PROVIDER_SPOTIFY, profileId = "p1")
        val activeSource = MutableStateFlow<MusicSource?>(source)
        val playbackState = MutableStateFlow(PlaybackState())
        var usableRows: List<LyricHighlight> = emptyList()
        val markedShown = mutableListOf<Pair<String, Long>>()

        val dao: LyricHighlightDao = mockk(relaxed = true) {
            coEvery { usable(any(), any()) } answers { usableRows }
            coEvery { songSignals(any(), any()) } returns emptyList()
            coEvery { playsSince(any(), any(), any()) } returns emptyList()
            coEvery { markShown(any(), any(), any(), any()) } answers {
                markedShown += thirdArg<String>() to arg<Long>(3)
            }
        }
        val processor: LyricHighlightProcessor = mockk(relaxed = true) {
            every { status } returns statusFlow
            every { introSeen } returns introSeenFlow
            every { revision } returns revisionFlow
            every { events } returns eventsFlow
        }
        val profiles: ProfileManager = mockk(relaxed = true) {
            every { this@mockk.activeProfileId } returns this@Harness.activeProfileId
            every { this@mockk.activeSource } returns this@Harness.activeSource
        }
        val playback: PlaybackManager = mockk(relaxed = true) {
            every { this@mockk.playbackState } returns this@Harness.playbackState
        }

        fun createViewModel() = LyricHighlightViewModel(
            dao = dao,
            processor = processor,
            profiles = profiles,
            playback = playback,
            clock = { nowMs },
            ioDispatcher = ioDispatcher,
        )
    }

    private fun harness() = Harness(mainDispatcherRule.dispatcher)

    @Test
    fun should_mapNanoStatusAndIntroSeenIntoIntroState_when_processorUpdates() = runTest {
        val h = harness()
        val viewModel = h.createViewModel()

        viewModel.intro.test {
            assertNull(awaitItem())

            h.statusFlow.value = NanoStatus.UNAVAILABLE
            assertEquals(LyricHighlightIntro.Unsupported, awaitItem())

            h.statusFlow.value = NanoStatus.DOWNLOADABLE
            assertEquals(LyricHighlightIntro.Supported(ready = false), awaitItem())

            h.statusFlow.value = NanoStatus.AVAILABLE
            assertEquals(LyricHighlightIntro.Supported(ready = true), awaitItem())

            h.introSeenFlow.value = true
            assertNull(awaitItem())
        }

        viewModel.optIn()
        viewModel.dismissIntro()
        verify(exactly = 1) { h.processor.optIn() }
        verify(exactly = 1) { h.processor.dismissIntro() }
    }

    @Test
    fun should_throttleRotationToTwentyMinutes_when_onHomeShownIsCalled() = runTest {
        val h = harness()
        h.usableRows = listOf(highlight("s1"), highlight("s2"))
        val viewModel = h.createViewModel()
        advanceUntilIdle()
        val initialMarks = h.markedShown.size
        assertTrue(initialMarks >= 2)

        // 19m 59.999s later: still within rotation window, no redraw.
        h.nowMs += 20L * 60L * 1_000L - 1L
        viewModel.onHomeShown()
        advanceUntilIdle()
        assertEquals(initialMarks, h.markedShown.size)

        // At 20m: redraws fresh set and marks shown with the new timestamp.
        h.nowMs += 1L
        viewModel.onHomeShown()
        advanceUntilIdle()
        assertEquals(initialMarks + 2, h.markedShown.size)
        assertEquals(h.nowMs, h.markedShown.last().second)
    }

    @Test
    fun should_excludeCurrentlyPlayingTrackAndTagUserPicks_when_pickingCards() = runTest {
        val h = harness()
        val playing = testTrack(id = MediaId.spotify("s-playing"))
        h.playbackState.value = PlaybackState(currentTrack = playing)
        h.usableRows = listOf(
            highlight("s-playing"),
            highlight("s-user", model = LyricHighlightProcessor.USER_PICK),
            highlight("s-other-1"),
            highlight("s-other-2"),
            highlight("s-other-3"),
        )

        val viewModel = h.createViewModel()
        advanceUntilIdle()

        val cards = viewModel.cards.value
        assertEquals(4, cards.size)
        // Playing track is excluded while other highlights can fill all 4 slots.
        assertFalse(cards.any { it.songId.rawId == "s-playing" })
        val userCard = cards.first { it.songId.rawId == "s-user" }
        assertEquals(LyricHighlightSelector.Bucket.USER, userCard.kind)
    }

    @Test
    fun should_onlyFillEmptySlotsWithoutSwappingExistingCards_when_revisionAdvances() = runTest {
        val h = harness()
        h.usableRows = listOf(highlight("s1"))
        val viewModel = h.createViewModel()
        advanceUntilIdle()
        assertEquals(listOf("s1"), viewModel.cards.value.map { it.songId.rawId })

        h.usableRows = listOf(highlight("s1"), highlight("s2"))
        h.revisionFlow.value = 1L
        advanceUntilIdle()
        assertEquals(listOf("s1", "s2"), viewModel.cards.value.map { it.songId.rawId })
    }

    @Test
    fun should_guardPlayWhenActiveProviderDiffers_when_tappingLyricCard() = runTest {
        val h = harness()
        h.usableRows = listOf(highlight("s1", provider = MediaId.PROVIDER_SPOTIFY))
        val viewModel = h.createViewModel()
        advanceUntilIdle()
        val spotifyCard = viewModel.cards.value.single()

        // Active source is Subsonic: tapping a Spotify card must not trigger playback.
        val subsonicSource = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC, profileId = "p2")
        h.activeSource.value = subsonicSource
        viewModel.play(spotifyCard)
        advanceUntilIdle()
        verify(exactly = 0) { h.playback.playSingle(any(), any(), any()) }

        // Matching Spotify source dispatches playSingle.
        h.activeSource.value = h.source
        viewModel.play(spotifyCard)
        advanceUntilIdle()
        verify(exactly = 1) {
            h.playback.playSingle(
                track = spotifyCard.asTrack(),
                source = h.source,
            )
        }
        assertTrue(viewModel.available.value)
        coVerify(atLeast = 1) { h.dao.usable("p1", MediaId.PROVIDER_SPOTIFY) }
    }

    @Test
    fun should_swapOnlyThatCardsLine_when_askedForAnother() = runTest {
        val h = harness()
        h.usableRows = (1..5).map { highlight("s$it") }
        val viewModel = h.createViewModel()
        advanceUntilIdle()
        val before = viewModel.cards.value
        val left = h.usableRows.map { it.songId }.single { id -> before.none { it.songId.rawId == id } }

        viewModel.another(before[1], shown = 4)
        advanceUntilIdle()

        val after = viewModel.cards.value
        assertEquals(listOf(before[0], before[2], before[3]), listOf(after[0], after[2], after[3]))
        assertEquals(left, after[1].songId.rawId)
        assertEquals(left, h.markedShown.last().first)
    }

    @Test
    fun should_bringForwardALinePastTheOnesShown_when_noOtherIsLeft() = runTest {
        val h = harness()
        h.usableRows = (1..3).map { highlight("s$it") }
        val viewModel = h.createViewModel()
        advanceUntilIdle()
        val (first, second, third) = viewModel.cards.value

        // Home shows two of the three: the third takes the first's place, which waits in its.
        viewModel.another(first, shown = 2)
        advanceUntilIdle()
        assertEquals(listOf(third, second, first).map { it.songId }, viewModel.cards.value.map { it.songId })

        // With all three on show there is nothing to change to.
        viewModel.another(second, shown = 3)
        advanceUntilIdle()
        assertEquals(listOf(third, second, first).map { it.songId }, viewModel.cards.value.map { it.songId })
    }

    @Test
    fun should_countTheSongsWithALine_soTheMenuKnowsIfThereIsAnother() = runTest {
        val h = harness()
        h.usableRows = (1..4).map { highlight("s$it") }
        coEvery { h.dao.usableCount(any(), any()) } answers { h.usableRows.size }
        val viewModel = h.createViewModel()
        advanceUntilIdle()
        assertEquals(4, viewModel.songs.value)

        // A fifth arrives while the section is full: no card changes, the count does.
        h.usableRows = (1..5).map { highlight("s$it") }
        val cards = viewModel.cards.value
        h.revisionFlow.value = 1L
        advanceUntilIdle()
        assertEquals(cards, viewModel.cards.value)
        assertEquals(5, viewModel.songs.value)
    }
}
