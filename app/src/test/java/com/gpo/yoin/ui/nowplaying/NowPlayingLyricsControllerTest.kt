package com.gpo.yoin.ui.nowplaying

import app.cash.turbine.test
import com.gpo.yoin.R
import com.gpo.yoin.data.model.LyricLine as SourceLyricLine
import com.gpo.yoin.data.model.Lyrics as SourceLyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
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
        val searchGate = CompletableDeferred<Result<List<YoinRepository.LyricsSearchProviderSection>>>()
        val applyGate = CompletableDeferred<Result<YoinRepository.LyricsApplyResult>>()
        coEvery { repository.searchLyricsProviderSections("Harbour Lights Night Band") } coAnswers {
            searchGate.await()
        }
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
                Result.success(listOf(YoinRepository.LyricsSearchProviderSection("qq", listOf(candidate), null))),
            )
            val loaded = awaitItem()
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
        val searchGate = CompletableDeferred<Result<List<YoinRepository.LyricsSearchProviderSection>>>()
        coEvery { repository.searchLyricsProviderSections("Harbour Lights Night Band") } coAnswers {
            searchGate.await()
        }
        val controller = controller()
        controller.openLyricsSearch()
        runCurrent()

        controller.updateLyricsSearchQuery("Harbour Lights Night Ban")
        val candidate = YoinRepository.LyricsSearchCandidate("qq", "qq-42", "Harbour Lights", "Night Band")
        searchGate.complete(
            Result.success(listOf(YoinRepository.LyricsSearchProviderSection("qq", listOf(candidate), null))),
        )
        advanceUntilIdle()

        val state = controller.lyricsSearchState.value
        assertFalse(state.loading)
        assertEquals("Harbour Lights Night Ban", state.query)
        assertEquals("qq:qq-42", state.providers.single().results.single().stableKey)
    }

    @Test
    fun should_showOnlyTheNewSearch_when_anotherIsStartedWhileOneRuns() = runTest {
        val searchGate = CompletableDeferred<Result<List<YoinRepository.LyricsSearchProviderSection>>>()
        coEvery { repository.searchLyricsProviderSections("Harbour Lights Night Band") } coAnswers {
            searchGate.await()
        }
        coEvery { repository.searchLyricsProviderSections("Harbour") } returns
            Result.success(listOf(YoinRepository.LyricsSearchProviderSection("netease", emptyList(), null)))
        val controller = controller()
        controller.openLyricsSearch()
        runCurrent()

        controller.updateLyricsSearchQuery("Harbour")
        controller.searchLyrics("Harbour")
        advanceUntilIdle()
        searchGate.complete(
            Result.success(listOf(YoinRepository.LyricsSearchProviderSection("qq", emptyList(), null))),
        )
        advanceUntilIdle()

        val state = controller.lyricsSearchState.value
        assertFalse(state.loading)
        assertEquals(listOf("netease"), state.providers.map { it.providerName })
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

    private fun controller() = NowPlayingLyricsController(
        scope = testScope,
        playbackState = playbackState,
        currentSongId = currentSongId,
        repository = repository,
        onMessage = { messages += it },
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
