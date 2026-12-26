package com.gpo.yoin.ui.nowplaying

import app.cash.turbine.test
import com.gpo.yoin.R
import com.gpo.yoin.data.model.LyricLine as SourceLyricLine
import com.gpo.yoin.data.model.Lyrics as SourceLyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.LyricsLoadCoordinator
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.common.UiText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NowPlayingLyricsControllerTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val testScope = CoroutineScope(SupervisorJob() + mainDispatcherRule.dispatcher)
    private val repository = mockk<YoinRepository>(relaxed = true)
    private val songA = track("a", "Harbour Lights", "Night Band")
    private val songB = track("b", "Second Platform", "Night Band")
    private val playbackState = MutableStateFlow(PlaybackState(currentTrack = songA, nextTrack = songB))
    private val currentSongId = MutableStateFlow<MediaId?>(songA.id)
    private val messages = mutableListOf<UiText>()

    @Before
    fun setUp() {
        every { repository.lyricsProviderNames() } returns listOf("qq", "netease")
    }

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun should_searchAndApplyCandidate_when_openLyricsSearchRuns() = runTest {
        val candidate = YoinRepository.LyricsSearchCandidate(
            providerName = "qq",
            songId = "qq-42",
            title = "Harbour Lights",
            artist = "Night Band",
        )
        val searchGate = CompletableDeferred<List<YoinRepository.LyricsSearchProviderSection>>()
        val applyGate = CompletableDeferred<Result<YoinRepository.LyricsApplyResult>>()
        every { repository.searchLyrics("Harbour Lights Night Band", any()) } returns flow { emit(searchGate.await()) }
        coEvery { repository.applyLyricsSearchResult(songA.id, "qq", "qq-42") } coAnswers {
            applyGate.await()
        }

        val controller = controller()
        controller.lyricsSearchState.test {
            assertFalse(awaitItem().isOpen)

            controller.openLyricsSearch()
            val opened = awaitItem()
            assertTrue(opened.isOpen)
            val loading = if (opened.loading) opened else awaitItem()
            assertTrue(loading.isOpen)
            assertTrue(loading.loading)
            assertEquals("Harbour Lights Night Band", loading.query)

            searchGate.complete(
                listOf(YoinRepository.LyricsSearchProviderSection("qq", listOf(candidate), null)),
            )
            val loaded = awaitItem().let { if (it.loading) awaitItem() else it }
            assertFalse(loaded.loading)
            val uiCandidate = loaded.providers.single().results.single()
            assertEquals("qq:qq-42", uiCandidate.stableKey)

            controller.applyLyricsSearchResult(uiCandidate)
            val applying = awaitItem()
            assertEquals("qq:qq-42", applying.applyingCandidateKey)

            applyGate.complete(
                Result.success(
                    YoinRepository.LyricsApplyResult(
                        lyrics = synced("first line"),
                        providerName = "qq",
                        providerSongId = "qq-42",
                    ),
                ),
            )
            val closed = awaitItem()
            assertFalse(closed.isOpen)
            assertNull(closed.applyingCandidateKey)
            cancelAndIgnoreRemainingEvents()
        }

        assertEquals(listOf<UiText>(UiText.Res(R.string.np_msg_lyrics_applied_qq)), messages)
    }

    @Test
    fun should_showWhatTheSearchFound_when_theQueryIsEditedWhileItRuns() = runTest {
        val searchGate = CompletableDeferred<Unit>()
        val candidate = YoinRepository.LyricsSearchCandidate("qq", "qq-42", "Harbour Lights", "Night Band")
        every { repository.searchLyrics("Harbour Lights Night Band", any()) } returns flow {
            searchGate.await()
            emit(listOf(YoinRepository.LyricsSearchProviderSection("qq", listOf(candidate), null)))
        }
        val controller = controller()
        controller.openLyricsSearch()
        runCurrent()

        controller.updateLyricsSearchQuery("Harbour Lights Night Ban")
        searchGate.complete(Unit)
        advanceUntilIdle()

        val state = controller.lyricsSearchState.value
        assertFalse(state.loading)
        assertEquals("Harbour Lights Night Ban", state.query)
        assertEquals("qq:qq-42", state.providers.single().results.single().stableKey)
    }

    @Test
    fun should_showOnlyTheNewSearch_when_anotherIsStartedWhileOneRuns() = runTest {
        val searchGate = CompletableDeferred<Unit>()
        every { repository.searchLyrics("Harbour Lights Night Band", any()) } returns flow {
            searchGate.await()
            emit(listOf(YoinRepository.LyricsSearchProviderSection("qq", emptyList(), null)))
        }
        every { repository.searchLyrics("Harbour", any()) } returns
            flowOf(listOf(YoinRepository.LyricsSearchProviderSection("netease", emptyList(), null)))
        val controller = controller()
        controller.openLyricsSearch()
        runCurrent()

        controller.updateLyricsSearchQuery("Harbour")
        controller.searchLyrics("Harbour")
        advanceUntilIdle()
        searchGate.complete(Unit)
        advanceUntilIdle()

        val state = controller.lyricsSearchState.value
        assertFalse(state.loading)
        assertEquals(listOf("netease"), state.providers.map { it.providerName })
    }

    @Test
    fun should_searchOnceTheTypingRests_when_theQueryIsTyped() = runTest {
        every { repository.searchLyrics(any(), any()) } returns flowOf(answered("qq"))
        val controller = controller()
        controller.openLyricsSearch()
        runCurrent()

        for (typed in listOf("H", "Ha", "Har", "Harb ")) {
            controller.updateLyricsSearchQuery(typed)
            advanceTimeBy(100)
        }
        verify(exactly = 1) { repository.searchLyrics(any(), any()) }
        assertTrue(controller.lyricsSearchState.value.loading)
        advanceUntilIdle()

        verify(exactly = 2) { repository.searchLyrics(any(), any()) }
        verify(exactly = 1) { repository.searchLyrics("Harb", null) }
        // The field's own text, space and all: a trimmed one would be written back over it.
        assertEquals("Harb ", controller.lyricsSearchState.value.query)
        assertFalse(controller.lyricsSearchState.value.loading)
    }

    @Test
    fun should_nameTheSearchTheRowsAnswer_when_anotherOneStarts() = runTest {
        val searchGate = CompletableDeferred<Unit>()
        every { repository.searchLyrics("Harbour Lights Night Band", any()) } returns flowOf(answered("qq"))
        every { repository.searchLyrics("Harbour", any()) } returns flow {
            searchGate.await()
            emit(answered("qq"))
        }
        val controller = controller()
        controller.openLyricsSearch()
        advanceUntilIdle()
        assertEquals("Harbour Lights Night Band", controller.lyricsSearchState.value.resultsQuery)

        // The rows on show are still the first search's until the second one answers.
        controller.updateLyricsSearchQuery("Harbour")
        advanceUntilIdle()
        assertEquals("Harbour Lights Night Band", controller.lyricsSearchState.value.resultsQuery)

        searchGate.complete(Unit)
        advanceUntilIdle()
        assertEquals("Harbour", controller.lyricsSearchState.value.resultsQuery)

        controller.updateLyricsSearchQuery("")
        assertNull(controller.lyricsSearchState.value.resultsQuery)
    }

    @Test
    fun should_cancelTheRunningSearch_when_aTypedOneStarts() = runTest {
        var cancelled = false
        every { repository.searchLyrics("Harbour Lights Night Band", any()) } returns flow {
            try {
                CompletableDeferred<Unit>().await()
            } finally {
                cancelled = true
            }
        }
        every { repository.searchLyrics("Harbour", any()) } returns flowOf(answered("netease"))
        val controller = controller()
        controller.openLyricsSearch()
        runCurrent()

        controller.updateLyricsSearchQuery("Harbour")
        advanceUntilIdle()

        assertTrue(cancelled)
        assertEquals(listOf("netease"), controller.lyricsSearchState.value.providers.map { it.providerName })
    }

    @Test
    fun should_notAskAgain_when_theSearchKeyIsPressedOnWhatTypingSearched() = runTest {
        every { repository.searchLyrics(any(), any()) } returns flowOf(answered("qq"))
        val controller = controller()
        controller.openLyricsSearch()
        runCurrent()
        controller.updateLyricsSearchQuery("Harbour")
        advanceUntilIdle()

        controller.searchLyrics("Harbour")
        advanceUntilIdle()

        verify(exactly = 1) { repository.searchLyrics("Harbour", null) }
        assertFalse(controller.lyricsSearchState.value.loading)
    }

    @Test
    fun should_searchNothing_when_theFieldIsCleared() = runTest {
        every { repository.searchLyrics(any(), any()) } returns flowOf(answered("qq"))
        val controller = controller()
        controller.openLyricsSearch()
        runCurrent()

        controller.updateLyricsSearchQuery("")
        advanceUntilIdle()

        verify(exactly = 1) { repository.searchLyrics(any(), any()) }
        assertEquals(emptyList<LyricsSearchProviderUi>(), controller.lyricsSearchState.value.providers)
        assertFalse(controller.lyricsSearchState.value.loading)
    }

    @Test
    fun should_stayClosed_when_theSearchIsLeftRightAfterTyping() = runTest {
        every { repository.searchLyrics(any(), any()) } returns flowOf(answered("qq"))
        val controller = controller()
        controller.openLyricsSearch()
        runCurrent()

        controller.updateLyricsSearchQuery("Harbour")
        controller.dismissLyricsSearch()
        advanceUntilIdle()

        verify(exactly = 1) { repository.searchLyrics(any(), any()) }
        assertFalse(controller.lyricsSearchState.value.isOpen)
        assertFalse(controller.lyricsSearchState.value.loading)
    }

    @Test
    fun should_offerOneRetry_when_noSourceAnswered() = runTest {
        every { repository.searchLyrics(any(), any()) } returns flowOf(
            listOf("qq", "netease").map { YoinRepository.LyricsSearchProviderSection(it, emptyList(), "raw English") },
        ) andThen flowOf(answered("qq"))
        val controller = controller()

        controller.openLyricsSearch()
        runCurrent()
        val failed = controller.lyricsSearchState.value
        assertEquals(UiText.Res(R.string.np_msg_couldnt_search), failed.errorMessage)
        assertTrue(failed.searchFailed)
        assertEquals(emptyList<LyricsSearchProviderUi>(), failed.providers)

        controller.searchLyrics(failed.query)
        runCurrent()
        val retried = controller.lyricsSearchState.value
        assertNull(retried.errorMessage)
        assertFalse(retried.searchFailed)
        assertEquals(listOf("qq"), retried.providers.map { it.providerName })
    }

    private fun answered(provider: String) = listOf(
        YoinRepository.LyricsSearchProviderSection(
            provider,
            listOf(YoinRepository.LyricsSearchCandidate(provider, "1", "Harbour Lights", "Night Band")),
            null,
        ),
    )

    @Test
    fun should_showTheFirstRowsWhileOthersAreStillComing_when_searchingLyrics() = runTest {
        val more = CompletableDeferred<Unit>()
        fun section(vararg ids: String) = listOf(
            YoinRepository.LyricsSearchProviderSection(
                "qq",
                ids.map { YoinRepository.LyricsSearchCandidate("qq", it, "Harbour Lights", "Night Band") },
                null,
            ),
        )
        every { repository.searchLyrics(any(), any()) } returns flow {
            emit(section("1"))
            more.await()
            emit(section("2", "1"))
        }
        val controller = controller()

        controller.openLyricsSearch()
        runCurrent()
        val first = controller.lyricsSearchState.value
        assertEquals(listOf("1"), first.providers.single().results.map { it.songId })
        assertTrue(first.loading)

        more.complete(Unit)
        runCurrent()
        val last = controller.lyricsSearchState.value
        assertEquals(listOf("2", "1"), last.providers.single().results.map { it.songId })
        assertFalse(last.loading)
    }

    @Test
    fun should_nameTheSongOnlyForItsOwnQuery_when_searchingLyrics() = runTest {
        every { repository.searchLyrics(any(), any()) } returns flowOf(emptyList())
        val controller = controller()

        controller.openLyricsSearch()
        runCurrent()
        controller.searchLyrics("Harbour Lights")
        runCurrent()
        controller.searchLyrics(" Harbour Lights Night Band ")
        runCurrent()

        verify(exactly = 1) { repository.searchLyrics("Harbour Lights", null) }
        verify(exactly = 2) { repository.searchLyrics("Harbour Lights Night Band", songA.toLyricsRequest()) }
    }

    @Test
    fun should_showTheError_when_theSearchFails() = runTest {
        every { repository.searchLyrics(any(), any()) } returns flow { error("raw English") }
        val controller = controller()

        controller.openLyricsSearch()
        runCurrent()

        assertFalse(controller.lyricsSearchState.value.loading)
        assertEquals(UiText.Res(R.string.np_msg_couldnt_search), controller.lyricsSearchState.value.errorMessage)
    }

    @Test
    fun should_sayTheSearchFailedUnderTheSource_when_itDidNotAnswer() = runTest {
        every { repository.searchLyrics(any(), any()) } returns flowOf(
            listOf(
                YoinRepository.LyricsSearchProviderSection("qq", emptyList(), "QQ Music is unavailable right now"),
                YoinRepository.LyricsSearchProviderSection("netease", emptyList(), null),
            ),
        )
        val controller = controller()

        controller.openLyricsSearch()
        runCurrent()

        assertEquals(
            listOf(UiText.Res(R.string.np_msg_couldnt_search), null),
            controller.lyricsSearchState.value.providers.map { it.errorMessage },
        )
    }

    @Test
    fun should_sayItInTheAppLanguage_when_aPickHasNoLyrics() = runTest {
        every { repository.searchLyrics(any(), any()) } returns flowOf(emptyList())
        val controller = controller()
        val failures = listOf(
            NoSuchElementException("No lyrics found") to R.string.np_lyrics_none_found,
            IOException("raw English") to R.string.np_msg_couldnt_apply,
        )

        for ((failure, message) in failures) {
            coEvery { repository.applyLyricsSearchResult(any(), any(), any()) } returns Result.failure(failure)
            controller.openLyricsSearch()
            controller.applyLyricsSearchResult(LyricsSearchResultUi("netease", "n1", "Harbour Lights", "Night Band"))
            runCurrent()

            assertEquals(UiText.Res(message), controller.lyricsSearchState.value.errorMessage)
            assertEquals(UiText.Res(message), messages.last())
        }
    }

    @Test
    fun should_sayItInTheAppLanguage_when_theTranslationFails() = runTest {
        coEvery { repository.getLoadedLyrics(songA.id, any(), any(), any(), any(), any()) } returns
            YoinRepository.LoadedLyrics(synced("hello"), providerName = "lrclib", providerSongId = "1")
        val controller = controller()
        controller.onSongChanged(songA.id, songA)

        val failures = listOf(
            YoinRepository.LyricsTranslationResult.Error("raw English") to R.string.ai_failed,
            YoinRepository.LyricsTranslationResult.NothingToTranslate to R.string.np_lyrics_none,
        )

        for ((result, message) in failures) {
            coEvery { repository.translateLyrics(songA.id, any(), any(), any(), any(), any()) } returns result
            controller.translateLyrics()
            runCurrent()

            assertEquals(message, (messages.last() as UiText.Res).id)
        }
    }

    @Test
    fun should_emitNoticeWithoutOpeningSheet_when_trackHasNoTitleOrArtist() = runTest {
        playbackState.value = PlaybackState(currentTrack = track("blank", title = "  ", artist = ""))
        val controller = controller()

        controller.openLyricsSearch()

        assertFalse(controller.lyricsSearchState.value.isOpen)
        assertEquals(listOf<UiText>(UiText.Res(R.string.np_msg_need_title_artist)), messages)
    }

    @Test
    fun should_offerProviderSwitchAndApplyTranslation_when_translateLyricsFindsProvider() = runTest {
        coEvery { repository.getLoadedLyrics(songA.id, any(), any(), any(), any(), any()) } returns
            YoinRepository.LoadedLyrics(synced("hello"), providerName = "lrclib", providerSongId = "1")
        val offer = YoinRepository.LyricsTranslationProviderSwitchOffer(
            providerName = "netease",
            providerSongId = "ne-9",
            lyrics = synced("hello"),
            rawLrc = "[00:00.00]hello",
            translations = mapOf(0 to "你好"),
        )
        coEvery { repository.translateLyrics(songA.id, any(), any(), any(), any(), any()) } returns
            YoinRepository.LyricsTranslationResult.ProviderSwitchAvailable(offer)

        val controller = controller()
        controller.onSongChanged(songA.id, songA)

        controller.lyricsTranslationSwitchOffers.test {
            controller.translateLyrics()
            assertEquals(LyricsTranslationSwitchOfferUi("netease"), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }

        controller.uiState.test {
            awaitItem()
            controller.applyLyricsTranslationSwitchOffer()
            val translated = expectMostRecentItem()
            if (!translated.showTranslation) {
                advanceUntilIdle()
            }
            val finalState = expectMostRecentItem()
            assertTrue(finalState.showTranslation)
            assertEquals(listOf("你好"), finalState.lyrics.map { it.translation })

            // Subsequent translate tap toggles visibility locally without another repository call.
            controller.translateLyrics()
            assertFalse(awaitItem().showTranslation)
            cancelAndIgnoreRemainingEvents()
        }

        coVerify(exactly = 1) { repository.applyLyricsTranslationProviderSwitch(songA.id, offer) }
        coVerify(exactly = 1) { repository.translateLyrics(songA.id, any(), any(), any(), any(), any()) }
        assertEquals(listOf<UiText>(UiText.Res(R.string.np_msg_lyrics_translated_netease)), messages)
    }

    @Test
    fun should_ignoreStaleApplyResult_when_trackChangesBeforeApplyCompletes() = runTest {
        val gate = CompletableDeferred<Result<YoinRepository.LyricsApplyResult>>()
        coEvery { repository.applyLyrics(songA.id, any()) } coAnswers { gate.await() }
        coEvery { repository.getLoadedLyrics(songB.id, any(), any(), any(), any(), any()) } returns
            YoinRepository.LoadedLyrics(synced("song b line"), providerName = "qq", providerSongId = "b")

        val controller = controller()
        controller.applyLyrics("[00:00.00]stale")
        runCurrent()

        playbackState.value = PlaybackState(currentTrack = songB)
        currentSongId.value = songB.id
        controller.onSongChanged(songB.id, songB)

        gate.complete(Result.success(YoinRepository.LyricsApplyResult(synced("stale"), "local", null)))
        advanceUntilIdle()

        controller.uiState.test {
            val state = awaitItem()
            assertEquals(listOf("song b line"), state.lyrics.map { it.text })
            assertNull(state.actionInFlight)
            cancelAndIgnoreRemainingEvents()
        }
        assertTrue(messages.isEmpty())
    }

    @Test
    fun should_consumePrefetchedLyricsWithoutExtraFetch_when_nextTrackStarts() = runTest {
        coEvery { repository.getLoadedLyrics(songB.id, any(), any(), any(), any(), any()) } returns
            YoinRepository.LoadedLyrics(synced("prefetched b"), providerName = "qq", providerSongId = "b")

        val controller = controller()
        controller.startUpNextPrefetch()
        advanceTimeBy(4_001L)
        runCurrent()

        playbackState.value = PlaybackState(currentTrack = songB, nextTrack = null)
        currentSongId.value = songB.id
        controller.onSongChanged(songB.id, songB)

        controller.uiState.test {
            val state = awaitItem()
            assertFalse(state.loading)
            assertEquals(listOf("prefetched b"), state.lyrics.map { it.text })
            cancelAndIgnoreRemainingEvents()
        }
        coVerify(exactly = 1) { repository.getLoadedLyrics(songB.id, any(), any(), any(), any(), any()) }
    }

    @Test
    fun should_offerTheOriginal_when_theLoadedLyricsAreAPick() = runTest {
        coEvery { repository.getLoadedLyrics(songA.id, any(), any(), any(), any(), any()) } returns
            YoinRepository.LoadedLyrics(synced("picked"), "netease", "n1", userChosen = true)
        coEvery { repository.getLoadedLyrics(songB.id, any(), any(), any(), any(), any()) } returns
            YoinRepository.LoadedLyrics(synced("automatic"), "qq", "b")
        every { repository.searchLyrics(any(), any()) } returns flowOf(emptyList())
        val controller = controller()

        controller.onSongChanged(songA.id, songA)
        controller.openLyricsSearch()
        assertTrue(controller.lyricsSearchState.value.canRestoreOriginal)

        playbackState.value = PlaybackState(currentTrack = songB)
        currentSongId.value = songB.id
        controller.onSongChanged(songB.id, songB)
        controller.openLyricsSearch()
        assertFalse(controller.lyricsSearchState.value.canRestoreOriginal)
    }

    @Test
    fun should_goBackToTheOriginal_when_aPickIsRestored() = runTest {
        coEvery { repository.getLoadedLyrics(songA.id, any(), any(), any(), any(), any()) } returns
            YoinRepository.LoadedLyrics(synced("original"), "qq", "a")
        every { repository.searchLyrics(any(), any()) } returns flowOf(emptyList())
        coEvery { repository.applyLyricsSearchResult(songA.id, "netease", "n1") } returns
            Result.success(YoinRepository.LyricsApplyResult(synced("picked"), "netease", "n1"))
        coEvery { repository.restoreOriginalLyrics(songA.id, any(), any(), any(), any()) } returns
            Result.success(YoinRepository.LoadedLyrics(synced("original"), "qq", "a"))
        val controller = controller()
        controller.onSongChanged(songA.id, songA)
        controller.openLyricsSearch()
        assertFalse(controller.lyricsSearchState.value.canRestoreOriginal)
        assertEquals("qq", controller.lyricsSearchState.value.providerInUse)
        controller.applyLyricsSearchResult(LyricsSearchResultUi("netease", "n1", "Harbour Lights", "Night Band"))
        advanceUntilIdle()

        controller.openLyricsSearch()
        advanceUntilIdle()
        assertTrue(controller.lyricsSearchState.value.canRestoreOriginal)
        assertEquals("netease", controller.lyricsSearchState.value.providerInUse)
        controller.restoreOriginalLyrics()
        assertTrue(controller.lyricsSearchState.value.restoringOriginal)
        advanceUntilIdle()

        assertEquals(listOf("original"), controller.uiState.first().lyrics.map { it.text })
        assertNull(controller.uiState.first().actionInFlight)
        assertFalse(controller.lyricsSearchState.value.isOpen)
        controller.openLyricsSearch()
        assertFalse(controller.lyricsSearchState.value.canRestoreOriginal)
        assertEquals("qq", controller.lyricsSearchState.value.providerInUse)
        assertEquals(UiText.Res(R.string.np_msg_lyrics_original_restored), messages.last())
    }

    @Test
    fun should_keepThePickAndTheWayBack_when_theOriginalIsNotFound() = runTest {
        coEvery { repository.getLoadedLyrics(songA.id, any(), any(), any(), any(), any()) } returns
            YoinRepository.LoadedLyrics(synced("picked"), "manual", null, userChosen = true)
        every { repository.searchLyrics(any(), any()) } returns flowOf(emptyList())
        coEvery { repository.restoreOriginalLyrics(songA.id, any(), any(), any(), any()) } returns
            Result.failure(NoSuchElementException("No lyrics found"))
        val controller = controller()
        controller.onSongChanged(songA.id, songA)
        controller.openLyricsSearch()
        advanceUntilIdle()

        controller.restoreOriginalLyrics()
        advanceUntilIdle()

        val state = controller.lyricsSearchState.value
        assertTrue(state.isOpen)
        assertTrue(state.canRestoreOriginal)
        assertNull(state.applyingCandidateKey)
        assertEquals(UiText.Res(R.string.np_lyrics_none_found), state.errorMessage)
        assertEquals(listOf("picked"), controller.uiState.first().lyrics.map { it.text })
        assertNull(controller.uiState.first().actionInFlight)
    }

    @Test
    fun should_ignoreTheRestoredOriginal_when_theSongChangedMeanwhile() = runTest {
        val gate = CompletableDeferred<Result<YoinRepository.LoadedLyrics>>()
        coEvery { repository.restoreOriginalLyrics(songA.id, any(), any(), any(), any()) } coAnswers { gate.await() }
        coEvery { repository.getLoadedLyrics(songB.id, any(), any(), any(), any(), any()) } returns
            YoinRepository.LoadedLyrics(synced("song b line"), "qq", "b")
        val controller = controller()
        controller.restoreOriginalLyrics()
        runCurrent()

        playbackState.value = PlaybackState(currentTrack = songB)
        currentSongId.value = songB.id
        controller.onSongChanged(songB.id, songB)
        gate.complete(Result.success(YoinRepository.LoadedLyrics(synced("song a line"), "qq", "a")))
        advanceUntilIdle()

        assertEquals(listOf("song b line"), controller.uiState.first().lyrics.map { it.text })
        assertTrue(messages.isEmpty())
    }

    // ── Source order ─────────────────────────────────────────────────────────

    /** Every list of lines and loading flag the screen was given, in order. */
    private fun shownBy(controller: NowPlayingLyricsController): List<Pair<List<String>, Boolean>> {
        val shown = mutableListOf<Pair<List<String>, Boolean>>()
        testScope.launch {
            controller.uiState.map { state -> state.lyrics.map { it.text } to state.loading }.distinctUntilChanged()
                .collect { shown += it }
        }
        return shown
    }

    @Test
    fun should_swapThePlayingSongsLyricsInPlace_when_theSourceOrderChanges() = runTest {
        lyricsFor(songA, "qq line", "qq")
        val loader = loader()
        val controller = controller(loader)
        controller.startFollowingSourceOrder()
        controller.onSongChanged(songA.id, songA)
        advanceUntilIdle()
        val shown = shownBy(controller)
        advanceUntilIdle()
        val gate = CompletableDeferred<YoinRepository.LoadedLyrics?>()
        coEvery { repository.getLoadedLyrics(songA.id, any(), any(), any(), any(), any()) } coAnswers { gate.await() }

        loader.onSourceOrderChanged { !it.userChosen }
        advanceUntilIdle()
        gate.complete(YoinRepository.LoadedLyrics(synced("lrclib line"), "lrclib", "l"))
        advanceUntilIdle()

        assertEquals(
            "never blank, never loading",
            listOf(listOf("qq line") to false, listOf("lrclib line") to false),
            shown,
        )
    }

    @Test
    fun should_keepTheLyricsOnScreen_when_theNewLookupFails() = runTest {
        lyricsFor(songA, "qq line", "qq")
        val loader = loader()
        val controller = controller(loader)
        controller.startFollowingSourceOrder()
        controller.onSongChanged(songA.id, songA)
        advanceUntilIdle()
        coEvery { repository.getLoadedLyrics(songA.id, any(), any(), any(), any(), any()) } throws IOException("offline")

        loader.onSourceOrderChanged { true }
        advanceUntilIdle()

        assertEquals(listOf("qq line"), controller.uiState.first().lyrics.map { it.text })
        assertFalse(controller.uiState.first().loading)
    }

    @Test
    fun should_keepAPick_when_theSourceOrderChanges() = runTest {
        coEvery { repository.getLoadedLyrics(songA.id, any(), any(), any(), any(), any()) } returns
            YoinRepository.LoadedLyrics(synced("picked"), "netease", "n", userChosen = true)
        val loader = loader()
        val controller = controller(loader)
        controller.startFollowingSourceOrder()
        controller.onSongChanged(songA.id, songA)
        advanceUntilIdle()

        loader.onSourceOrderChanged { !it.userChosen }
        advanceUntilIdle()

        assertEquals(listOf("picked"), controller.uiState.first().lyrics.map { it.text })
        coVerify(exactly = 1) { repository.getLoadedLyrics(songA.id, any(), any(), any(), any(), any()) }
    }

    @Test
    fun should_openOnTheCachedLyrics_when_aSongFromAnOlderOrderIsLookedUpAgain() = runTest {
        val gate = CompletableDeferred<YoinRepository.LoadedLyrics?>()
        coEvery { repository.getLoadedLyrics(songA.id, any(), any(), any(), any(), any()) } coAnswers { gate.await() }
        val controller = controller(
            loader(olderOrder = { YoinRepository.LoadedLyrics(synced("qq line"), "qq", "q") }),
        )

        val opening = testScope.launch { controller.onSongChanged(songA.id, songA) }
        advanceUntilIdle()
        assertEquals(listOf("qq line"), controller.uiState.first().lyrics.map { it.text })
        assertFalse(controller.uiState.first().loading)

        gate.complete(YoinRepository.LoadedLyrics(synced("lrclib line"), "lrclib", "l"))
        opening.join()
        assertEquals(listOf("lrclib line"), controller.uiState.first().lyrics.map { it.text })
    }

    private fun lyricsFor(track: Track, line: String, provider: String) {
        coEvery { repository.getLoadedLyrics(track.id, any(), any(), any(), any(), any()) } returns
            YoinRepository.LoadedLyrics(synced(line), provider, "id")
    }

    private fun loader(olderOrder: suspend (MediaId) -> YoinRepository.LoadedLyrics? = { null }) = LyricsLoadCoordinator(
        scope = testScope,
        fetch = { request, askAi ->
            repository.getLoadedLyrics(
                request.trackId,
                request.title,
                request.artist,
                request.durationMs,
                album = request.album,
                askAi = askAi,
            )
        },
        cachedFromOlderOrder = olderOrder,
        log = {},
    )

    private fun controller(loader: LyricsLoadCoordinator? = null) = NowPlayingLyricsController(
        scope = testScope,
        playbackState = playbackState,
        currentSongId = currentSongId,
        repository = repository,
        onMessage = { messages += it },
        sharedLyricsLoader = loader,
    )

    private fun synced(vararg texts: String) = SourceLyrics.Synced(
        texts.mapIndexed { idx, line -> SourceLyricLine(startMs = idx * 1_000L, text = line) },
    )

    private fun track(rawId: String, title: String, artist: String) = Track(
        id = MediaId(MediaId.PROVIDER_SUBSONIC, rawId),
        title = title,
        artist = artist,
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
}
