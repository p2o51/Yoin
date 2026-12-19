package com.gpo.yoin.ui.nowplaying

import app.cash.turbine.test
import com.gpo.yoin.R
import com.gpo.yoin.data.album.aboutRef
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.common.UiText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NowPlayingAboutControllerTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val testScope = CoroutineScope(SupervisorJob() + mainDispatcherRule.dispatcher)
    private val repository = mockk<YoinRepository>(relaxed = true)
    private val songA = track("a", "Harbour Lights")
    private val songB = track("b", "Second Platform")
    private val playbackState = MutableStateFlow(PlaybackState(currentTrack = songA))
    private val currentSongId = MutableStateFlow<MediaId?>(songA.id)
    private val detailPage = MutableStateFlow(NowPlayingDetailPage.Lyrics)
    private val aboutEntries = MutableStateFlow<List<SongAboutEntry>>(emptyList())
    private val messages = mutableListOf<UiText>()

    @Before
    fun setUp() {
        every { repository.observeAbout(any(), any(), any()) } returns aboutEntries
        every { repository.activeAiProvider() } returns AiProvider.Gemini
    }

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun should_deduplicateConcurrentCanonicalFetchesAndTransitionUiState_when_aboutOpens() = runTest {
        val gate = CompletableDeferred<YoinRepository.AboutLoadResult>()
        coEvery { repository.ensureCanonicalAbout("Harbour Lights", "Night Band", "Tide", false) } coAnswers {
            gate.await()
        }

        val controller = controller()
        controller.aboutUiState.test {
            assertEquals(AboutUiState.Idle, awaitItem())

            controller.onAboutOpened()
            controller.onAboutOpened() // Deduplicated while first fetch is active.
            assertEquals(AboutUiState.Loading, awaitItem())

            gate.complete(YoinRepository.AboutLoadResult.ApiKeyMissing)
            assertEquals(AboutUiState.ApiKeyMissing, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }

        coVerify(exactly = 1) { repository.ensureCanonicalAbout("Harbour Lights", "Night Band", "Tide", false) }
    }

    @Test
    fun should_cancelPreviousFetchAndFetchNewSong_when_songChangesWhileOnAboutPage() = runTest {
        val firstGate = CompletableDeferred<YoinRepository.AboutLoadResult>()
        coEvery { repository.ensureCanonicalAbout("Harbour Lights", any(), any(), any()) } coAnswers {
            firstGate.await()
        }
        coEvery { repository.ensureCanonicalAbout("Second Platform", any(), any(), any()) } returns
            YoinRepository.AboutLoadResult.Success

        val controller = controller()
        controller.startObservingPage()
        detailPage.value = NowPlayingDetailPage.About
        runCurrent()

        playbackState.value = PlaybackState(currentTrack = songB)
        currentSongId.value = songB.id
        runCurrent()

        coVerify(exactly = 1) { repository.ensureCanonicalAbout("Harbour Lights", "Night Band", "Tide", false) }
        coVerify(exactly = 1) { repository.ensureCanonicalAbout("Second Platform", "Night Band", "Tide", false) }
    }

    @Test
    fun should_offerGenerateAndNeverFetch_when_autoGenerateIsOff() = runTest {
        autoGenerate.value = false
        coEvery { repository.ensureCanonicalAbout(any(), any(), any(), any()) } returns
            YoinRepository.AboutLoadResult.Success

        val controller = controller()
        controller.startObservingPage()
        controller.aboutUiState.test {
            assertEquals(AboutUiState.Idle, awaitItem())
            assertEquals(AboutUiState.OnRequest, awaitItem())

            detailPage.value = NowPlayingDetailPage.About
            controller.setAboutShownAtRest(true)
            controller.onAboutOpened()
            runCurrent()
            cancelAndIgnoreRemainingEvents()
        }

        coVerify(exactly = 0) { repository.ensureCanonicalAbout(any(), any(), any(), any()) }
    }

    @Test
    fun should_showCachedAbout_when_autoGenerateIsOff() = runTest {
        autoGenerate.value = false
        aboutEntries.value = listOf(entry(SongAboutEntry.KIND_CANONICAL, SongAboutEntry.CANON_REVIEW))

        val controller = controller()
        controller.aboutUiState.test {
            assertEquals(AboutUiState.Idle, awaitItem())
            assertTrue(awaitItem() is AboutUiState.Ready)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_generateOnTapAndSurfaceMissingKey_when_autoGenerateIsOff() = runTest {
        autoGenerate.value = false
        val gate = CompletableDeferred<YoinRepository.AboutLoadResult>()
        coEvery { repository.ensureCanonicalAbout("Harbour Lights", "Night Band", "Tide", true) } coAnswers {
            gate.await()
        }

        val controller = controller()
        controller.aboutUiState.test {
            assertEquals(AboutUiState.Idle, awaitItem())
            assertEquals(AboutUiState.OnRequest, awaitItem())

            controller.retryFetchSongInfo()
            assertEquals(AboutUiState.Loading, awaitItem())

            gate.complete(YoinRepository.AboutLoadResult.ApiKeyMissing)
            assertEquals(AboutUiState.ApiKeyMissing, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_fetch_when_autoGenerateTurnsOnWhileAboutIsShown() = runTest {
        autoGenerate.value = false
        coEvery { repository.ensureCanonicalAbout(any(), any(), any(), any()) } returns
            YoinRepository.AboutLoadResult.Success

        val controller = controller()
        controller.startObservingPage()
        detailPage.value = NowPlayingDetailPage.About
        runCurrent()
        coVerify(exactly = 0) { repository.ensureCanonicalAbout(any(), any(), any(), any()) }

        autoGenerate.value = true
        runCurrent()
        coVerify(exactly = 1) { repository.ensureCanonicalAbout("Harbour Lights", "Night Band", "Tide", false) }
    }

    @Test
    fun should_updateAskTitleAndSurfaceErrors_when_askQuestionLifecycleRuns() = runTest {
        val titleGate = CompletableDeferred<YoinRepository.AskTitleResult>()
        val answerGate = CompletableDeferred<YoinRepository.AskAboutResult>()
        coEvery { repository.generateAskTitle(any(), any(), any(), any()) } coAnswers { titleGate.await() }
        coEvery { repository.askAboutSong(any(), any(), any(), any()) } coAnswers { answerGate.await() }

        val controller = controller()
        controller.askState.test {
            assertEquals(AskBarState.Idle, awaitItem())

            controller.onAskBarFocused()
            assertEquals(AskBarState.Focused, awaitItem())
            controller.onAskBarCollapseRequested()
            assertEquals(AskBarState.Idle, awaitItem())

            controller.askQuestion("  Who mixed it? ")
            val initialLoading = awaitItem() as AskBarState.Loading
            assertEquals("Who mixed it?", initialLoading.title)

            titleGate.complete(YoinRepository.AskTitleResult.Success("Mixing credits"))
            val titledLoading = awaitItem() as AskBarState.Loading
            assertEquals("Mixing credits", titledLoading.title)

            answerGate.complete(YoinRepository.AskAboutResult.ApiKeyMissing)
            val error = awaitItem() as AskBarState.Error
            assertEquals(
                UiText.Res(R.string.ai_key_missing, listOf(UiText.Res(R.string.ai_provider_gemini))),
                error.message,
            )

            controller.dismissAskError()
            assertEquals(AskBarState.Idle, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_emitUndoEventAndSkipOwnEntries_when_regenerateAboutRuns() = runTest {
        val canonical = entry(SongAboutEntry.KIND_CANONICAL, SongAboutEntry.CANON_PRODUCER)
        val own = entry(SongAboutEntry.KIND_OWN, "my note")
        val ref = canonical.aboutRef()
        coEvery { repository.regenerateAboutEntry(ref) } returns
            YoinRepository.AboutRegenerateResult.Success("Producer", "Old answer")

        val controller = controller()
        controller.regenerateAbout(own)
        advanceUntilIdle()
        coVerify(exactly = 0) { repository.regenerateAboutEntry(any()) }

        controller.aboutRegenerated.test {
            controller.regenerateAbout(canonical)
            val undone = awaitItem()
            assertEquals(AboutRegenerated(ref, "Producer", "Old answer"), undone)
            assertTrue(controller.aboutRegenerating.value.isEmpty())

            controller.undoAboutRegenerate(undone)
            advanceUntilIdle()
            cancelAndIgnoreRemainingEvents()
        }

        coVerify(exactly = 1) { repository.editAboutEntry(ref, "Producer", "Old answer") }
    }

    private val autoGenerate = MutableStateFlow(true)

    private fun controller() = NowPlayingAboutController(
        scope = testScope,
        playbackState = playbackState,
        currentSongId = currentSongId,
        detailPage = detailPage,
        repository = repository,
        onMessage = { messages += it },
        autoGenerate = autoGenerate,
    )

    private fun track(rawId: String, title: String) = Track(
        id = MediaId(MediaId.PROVIDER_SUBSONIC, rawId),
        title = title,
        artist = "Night Band",
        artistId = null,
        album = "Tide",
        albumId = null,
        coverArt = null,
        durationSec = 200,
        trackNumber = 1,
        year = 2024,
        genre = null,
        userRating = null,
    )

    private fun entry(kind: String, key: String) = SongAboutEntry(
        titleKey = "harbour lights",
        artistKey = "night band",
        albumKey = "tide",
        titleDisplay = "Harbour Lights",
        artistDisplay = "Night Band",
        albumDisplay = "Tide",
        kind = kind,
        entryKey = key,
        promptText = null,
        titleText = "Producer",
        answerText = "Old answer",
        createdAt = 1L,
        updatedAt = 1L,
    )
}
