package com.gpo.yoin.ui.nowplaying

import androidx.media3.common.Player
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.repository.FavoriteState
import com.gpo.yoin.data.repository.LyricsLoadCoordinator
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.player.CastManager
import com.gpo.yoin.player.ConnectionPhase
import com.gpo.yoin.player.PlaybackManager
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import com.gpo.yoin.data.model.LyricLine as SourceLyricLine

@OptIn(ExperimentalCoroutinesApi::class)
class NowPlayingViewModelUpNextTest {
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

    private fun synced(vararg texts: String) = YoinRepository.LoadedLyrics(
        lyrics = Lyrics.Synced(texts.mapIndexed { i, text -> SourceLyricLine(startMs = i * 1_000L, text = text) }),
        providerName = "test",
        providerSongId = null,
    )

    private fun playing(current: Track, next: Track?, queue: List<Track> = listOf(a, b, c)) = PlaybackState(
        currentTrack = current,
        isPlaying = true,
        duration = 240_000L,
        queue = queue,
        currentIndex = queue.indexOf(current),
        nextTrack = next,
        connectionPhase = ConnectionPhase.Ready,
    )

    private class Fixture(
        val playback: MutableStateFlow<PlaybackState>,
        val repository: YoinRepository,
        val viewModel: NowPlayingViewModel,
    )

    private fun TestScope.fixture(
        initial: PlaybackState,
        lyricsLoader: LyricsLoadCoordinator? = null,
        shared: Pair<MutableStateFlow<PlaybackState>, YoinRepository>? = null,
        configure: (YoinRepository) -> Unit,
    ): Fixture {
        val playbackState = shared?.first ?: MutableStateFlow(initial)
        val playback = mockk<PlaybackManager>(relaxed = true)
        every { playback.playbackState } returns playbackState
        every { playback.currentActivityContext } returns MutableStateFlow<ActivityContext>(ActivityContext.None)
        val repository = shared?.second ?: mockk<YoinRepository>(relaxed = true)
        every { repository.currentProfileIdFlow } returns MutableStateFlow<String?>("profile")
        every { repository.currentCapabilities() } returns emptySet()
        every { repository.favoriteOverrides } returns MutableStateFlow(emptyMap())
        every { repository.getRating(any()) } returns flowOf(null)
        every { repository.observeFavoriteState(any()) } answers { flowOf(FavoriteState(firstArg<Track>().isStarred)) }
        every { repository.observeLibraryMembership(any()) } returns flowOf(LibraryMembership.Unknown)
        every { repository.resolveCoverUrl(any()) } returns null
        configure(repository)
        val viewModel = NowPlayingViewModel(
            playback,
            repository,
            mockk<CastManager>(relaxed = true),
            lyricsLoader = lyricsLoader,
        )
        backgroundScope.launch { viewModel.uiState.collect() }
        runCurrent()
        return Fixture(playbackState, repository, viewModel)
    }

    private val Fixture.playingState: NowPlayingUiState.Playing
        get() = viewModel.uiState.value as NowPlayingUiState.Playing

    @Test
    fun should_openTheNextSongWithItsPreloadedLyrics_when_itStarts() = runTest {
        val f = fixture(playing(a, next = b)) { repo ->
            coEvery { repo.getLoadedLyrics(a.id, any(), any(), any(), any(), any()) } returns synced("a1", "a2")
            coEvery { repo.getLoadedLyrics(b.id, any(), any(), any(), any(), any()) } returns synced("b1", "b2")
        }
        advanceTimeBy(4_001)
        runCurrent()
        assertEquals(b.id.toString(), f.playingState.upNextLyrics?.songId)

        f.playback.value = playing(b, next = c)
        runCurrent()

        assertEquals(b.id.toString(), f.playingState.songId)
        assertEquals(listOf("b1", "b2"), f.playingState.lyrics.map { it.text })
        assertFalse(f.playingState.lyricsLoading)
        coVerify(exactly = 1) { f.repository.getLoadedLyrics(b.id, any(), any(), any(), any(), any()) }
    }

    @Test
    fun should_neverEmitALoadingFrame_when_aPreloadedSongStarts() = runTest {
        val f = fixture(playing(a, next = b)) { repo ->
            coEvery { repo.getLoadedLyrics(a.id, any(), any(), any(), any(), any()) } returns synced("a1")
            coEvery { repo.getLoadedLyrics(b.id, any(), any(), any(), any(), any()) } returns synced("b1", "b2")
        }
        advanceTimeBy(4_001)
        runCurrent()
        val seen = mutableListOf<NowPlayingUiState>()
        backgroundScope.launch { f.viewModel.uiState.collect { seen += it } }
        runCurrent()

        f.playback.value = playing(b, next = c)
        runCurrent()

        val bFrames = seen.filterIsInstance<NowPlayingUiState.Playing>().filter { it.songId == b.id.toString() }
        assertFalse(bFrames.isEmpty())
        bFrames.forEach { frame ->
            assertFalse("B never shows a loading frame", frame.lyricsLoading)
            assertEquals(listOf("b1", "b2"), frame.lyrics.map { it.text })
        }
    }

    @Test
    fun should_keepThePreload_when_theQueueRunsOutAtTheSongChange() = runTest {
        // b is the last song: nextTrack turns null in the very emission that
        // starts b. The preload used to be wiped right there (loading beat).
        val f = fixture(playing(a, next = b, queue = listOf(a, b))) { repo ->
            coEvery { repo.getLoadedLyrics(a.id, any(), any(), any(), any(), any()) } returns synced("a1")
            coEvery { repo.getLoadedLyrics(b.id, any(), any(), any(), any(), any()) } returns synced("b1")
        }
        advanceTimeBy(4_001)
        runCurrent()

        // Repeat off: nothing follows b (under repeat-all a would, and a's lyrics are known).
        f.playback.value = playing(b, next = null, queue = listOf(a, b)).copy(repeatMode = Player.REPEAT_MODE_OFF)
        runCurrent()

        assertEquals(listOf("b1"), f.playingState.lyrics.map { it.text })
        assertFalse(f.playingState.lyricsLoading)
        assertNull(f.playingState.upNextLyrics)
        coVerify(exactly = 1) { f.repository.getLoadedLyrics(b.id, any(), any(), any(), any(), any()) }
    }

    @Test
    fun should_preloadFromTheQueue_when_theBackendReportsNoNextTrack() = runTest {
        // Spotify App Remote: no nextTrack, but Yoin's mirrored queue in order.
        val f = fixture(playing(a, next = null)) { repo ->
            coEvery { repo.getLoadedLyrics(a.id, any(), any(), any(), any(), any()) } returns synced("a1")
            coEvery { repo.getLoadedLyrics(b.id, any(), any(), any(), any(), any()) } returns synced("b1")
        }
        advanceTimeBy(4_001)
        runCurrent()

        assertEquals(b.id.toString(), f.playingState.upNextLyrics?.songId)
    }

    @Test
    fun should_notGuessTheNextSong_when_shuffleHidesIt() = runTest {
        val f = fixture(playing(a, next = null).copy(shuffleEnabled = true)) { repo ->
            coEvery { repo.getLoadedLyrics(a.id, any(), any(), any(), any(), any()) } returns synced("a1")
            coEvery { repo.getLoadedLyrics(b.id, any(), any(), any(), any(), any()) } returns synced("b1")
        }
        advanceTimeBy(30_000)
        runCurrent()

        assertNull(f.playingState.upNextLyrics)
        coVerify(exactly = 0) { f.repository.getLoadedLyrics(b.id, any(), any(), any(), any(), any()) }
    }

    @Test
    fun should_retryThePreload_when_theFirstFetchFails() = runTest {
        var calls = 0
        val f = fixture(playing(a, next = b)) { repo ->
            coEvery { repo.getLoadedLyrics(a.id, any(), any(), any(), any(), any()) } returns synced("a1")
            coEvery { repo.getLoadedLyrics(b.id, any(), any(), any(), any(), any()) } answers {
                calls += 1
                if (calls == 1) throw IOException("offline") else synced("b1")
            }
        }
        advanceTimeBy(4_001)
        runCurrent()
        assertNull(f.playingState.upNextLyrics)

        advanceTimeBy(15_001)
        runCurrent()
        assertEquals(b.id.toString(), f.playingState.upNextLyrics?.songId)
    }

    @Test
    fun should_preloadUntimedLyricsWithoutChoreographingThem_when_theNextSongIsUntimed() = runTest {
        val f = fixture(playing(a, next = b)) { repo ->
            coEvery { repo.getLoadedLyrics(a.id, any(), any(), any(), any(), any()) } returns synced("a1")
            coEvery {
                repo.getLoadedLyrics(b.id, any(), any(), any(), any(), any())
            } returns YoinRepository.LoadedLyrics(
                lyrics = Lyrics.Unsynced("plain one\nplain two"),
                providerName = "test",
                providerSongId = null,
            )
        }
        advanceTimeBy(4_001)
        runCurrent()
        assertNull(f.playingState.upNextLyrics)

        f.playback.value = playing(b, next = c)
        runCurrent()

        assertEquals(listOf("plain one", "plain two"), f.playingState.lyrics.map { it.text })
        assertFalse(f.playingState.lyricsLoading)
        coVerify(exactly = 1) { f.repository.getLoadedLyrics(b.id, any(), any(), any(), any(), any()) }
    }

    @Test
    fun should_tagThePlayheadWithItsSong_when_positionTicks() = runTest {
        val f = fixture(playing(a, next = b).copy(position = 1_234L)) { repo ->
            coEvery { repo.getLoadedLyrics(any(), any(), any(), any(), any(), any()) } returns null
        }

        assertEquals(NowPlayingPlayhead(a.id.toString(), 1_234L), f.viewModel.playhead.value)

        f.playback.value = playing(b, next = c).copy(position = 0L)
        runCurrent()
        assertEquals(NowPlayingPlayhead(b.id.toString(), 0L), f.viewModel.playhead.value)
    }

    @Test
    fun should_prefetchTheNextTwoSongs_when_aSongStarts() = runTest {
        val d = track("d")
        val queue = listOf(a, b, c, d)
        val f = fixture(playing(a, next = b, queue = queue).copy(upcoming = listOf(1, 2, 3))) { repo ->
            coEvery { repo.getLoadedLyrics(a.id, any(), any(), any(), any(), any()) } returns synced("a1")
            coEvery { repo.getLoadedLyrics(b.id, any(), any(), any(), any(), any()) } returns synced("b1")
            coEvery { repo.getLoadedLyrics(c.id, any(), any(), any(), any(), any()) } returns synced("c1")
            coEvery { repo.getLoadedLyrics(d.id, any(), any(), any(), any(), any()) } returns synced("d1")
        }
        advanceTimeBy(4_001)
        runCurrent()
        coVerify(exactly = 1) { f.repository.getLoadedLyrics(b.id, any(), any(), any(), any(), askAi = false) }
        coVerify(exactly = 1) { f.repository.getLoadedLyrics(c.id, any(), any(), any(), any(), askAi = false) }
        coVerify(exactly = 0) { f.repository.getLoadedLyrics(d.id, any(), any(), any(), any(), any()) }

        // b, then c start: both open on their lines with no lookup of their own.
        f.playback.value = playing(b, next = c, queue = queue).copy(upcoming = listOf(2, 3))
        runCurrent()
        assertEquals(listOf("b1"), f.playingState.lyrics.map { it.text })
        f.playback.value = playing(c, next = d, queue = queue).copy(upcoming = listOf(3))
        runCurrent()
        assertEquals(listOf("c1"), f.playingState.lyrics.map { it.text })
        assertFalse(f.playingState.lyricsLoading)
        coVerify(exactly = 1) { f.repository.getLoadedLyrics(b.id, any(), any(), any(), any(), any()) }
        coVerify(exactly = 1) { f.repository.getLoadedLyrics(c.id, any(), any(), any(), any(), any()) }
    }

    @Test
    fun should_lookUpEachSongOnce_when_twoNowPlayingModelsShareTheAppLoader() = runTest {
        // The shell and a detail Activity each hold a NowPlayingViewModel; the Factory hands both
        // the app's one loader (device QA 2026-12-07: every prefetch ran twice, one per model).
        val loader = LyricsLoadCoordinator(
            scope = CoroutineScope(SupervisorJob() + mainDispatcherRule.dispatcher),
            fetch = { request, askAi ->
                sharedRepository.getLoadedLyrics(
                    request.trackId,
                    request.title,
                    request.artist,
                    request.durationMs,
                    album = request.album,
                    askAi = askAi,
                )
            },
            log = {},
        )
        val playback = MutableStateFlow(playing(a, next = b).copy(upcoming = listOf(1, 2)))
        val configure: (YoinRepository) -> Unit = { repo ->
            coEvery { repo.getLoadedLyrics(a.id, any(), any(), any(), any(), any()) } returns synced("a1")
            coEvery { repo.getLoadedLyrics(b.id, any(), any(), any(), any(), any()) } returns synced("b1")
            coEvery { repo.getLoadedLyrics(c.id, any(), any(), any(), any(), any()) } returns synced("c1")
        }
        val shell = fixture(playback.value, loader, playback to sharedRepository, configure)
        // The second model subscribes a few ms later.
        advanceTimeBy(15)
        val detail = fixture(playback.value, loader, playback to sharedRepository, configure)
        assertSame(loader, shell.viewModel.lyricsLoaderInUse)
        assertSame(loader, detail.viewModel.lyricsLoaderInUse)

        advanceTimeBy(4_001)
        runCurrent()
        coVerify(exactly = 1) { sharedRepository.getLoadedLyrics(a.id, any(), any(), any(), any(), any()) }
        coVerify(exactly = 1) { sharedRepository.getLoadedLyrics(b.id, any(), any(), any(), any(), any()) }
        coVerify(exactly = 1) { sharedRepository.getLoadedLyrics(c.id, any(), any(), any(), any(), any()) }

        playback.value = playing(b, next = c).copy(upcoming = listOf(2))
        runCurrent()
        assertEquals(listOf("b1"), shell.playingState.lyrics.map { it.text })
        assertEquals(listOf("b1"), detail.playingState.lyrics.map { it.text })
        coVerify(exactly = 1) { sharedRepository.getLoadedLyrics(b.id, any(), any(), any(), any(), any()) }
    }

    private val sharedRepository = mockk<YoinRepository>(relaxed = true)

    @Test
    fun should_pickPrefetchCandidates_when_theOrderIsKnown() {
        val d = track("d")
        val queue = listOf(a, b, c, d)
        val base = playing(a, next = null, queue = queue).copy(upcoming = listOf(1, 2, 3))
        assertEquals(listOf(b, c), base.lyricsPrefetchCandidates())
        // Media3 resolves shuffle itself: its order is real.
        assertEquals(
            listOf(d, b),
            base.copy(shuffleEnabled = true, nextTrack = d, upcoming = listOf(3, 1, 2)).lyricsPrefetchCandidates(),
        )
        // Spotify's shuffle order is a guess, except what the user queued.
        assertEquals(
            listOf(c),
            base.copy(shuffleEnabled = true, upcoming = listOf(2, 1, 3), userQueued = setOf(2)).lyricsPrefetchCandidates(),
        )
        assertEquals(emptyList<Track>(), base.copy(shuffleEnabled = true).lyricsPrefetchCandidates())
        assertEquals(emptyList<Track>(), base.copy(repeatMode = Player.REPEAT_MODE_ONE).lyricsPrefetchCandidates())
        // Current track not where the queue says it is: don't guess.
        assertEquals(emptyList<Track>(), base.copy(currentIndex = 2).lyricsPrefetchCandidates())
    }

    @Test
    fun should_resolveTheNextTrack_when_theBackendOrQueueKnowsIt() {
        assertEquals(c, playing(a, next = c).resolvedNextTrack())
        assertEquals(b, playing(a, next = null).resolvedNextTrack())
        assertNull(playing(c, next = null).copy(repeatMode = Player.REPEAT_MODE_OFF).resolvedNextTrack())
        assertEquals(a, playing(c, next = null).copy(repeatMode = Player.REPEAT_MODE_ALL).resolvedNextTrack())
        assertNull(playing(a, next = null).copy(repeatMode = Player.REPEAT_MODE_ONE).resolvedNextTrack())
        assertNull(playing(a, next = null).copy(shuffleEnabled = true).resolvedNextTrack())
        // Current track not where the queue says it is: don't guess.
        assertNull(playing(a, next = null).copy(currentIndex = 2).resolvedNextTrack())
    }
}
