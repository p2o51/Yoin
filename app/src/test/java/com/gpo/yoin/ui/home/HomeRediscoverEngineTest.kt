package com.gpo.yoin.ui.home

import app.cash.turbine.test
import com.gpo.yoin.data.local.PlayHistory
import com.gpo.yoin.data.local.PlayHistoryDao
import com.gpo.yoin.data.local.SongMemoryAggregate
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.memory.AlbumMemoryCandidate
import com.gpo.yoin.data.memory.AlbumMemoryTitleSource
import com.gpo.yoin.data.memory.REDISCOVER_AWAY_MS
import com.gpo.yoin.data.memory.RediscoverSongSource
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.ui.memories.MemoryEntityType
import com.gpo.yoin.ui.memories.MemoryScoreKind
import com.gpo.yoin.ui.memories.ResolvedMemoryTitle
import com.gpo.yoin.ui.memories.copy.MemoryProseLanguage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeRediscoverEngineTest {

    @Test
    fun should_delegateToPlayHistoryDao_when_roomRediscoverSongSourceLoads() = runTest {
        val dao = mockk<PlayHistoryDao>()
        val expected = listOf(songAggregate("s1", rating = 9f))
        coEvery {
            dao.getRediscoverSongs(
                profileId = PROFILE,
                provider = MediaId.PROVIDER_SUBSONIC,
                playedBefore = NOW - REDISCOVER_AWAY_MS,
                limit = REDISCOVER_SONG_QUERY_LIMIT,
            )
        } returns expected

        val source = RoomRediscoverSongSource(dao)
        val result = source.load(
            provider = MediaId.PROVIDER_SUBSONIC,
            profileId = PROFILE,
            playedBefore = NOW - REDISCOVER_AWAY_MS,
            limit = REDISCOVER_SONG_QUERY_LIMIT,
        )

        assertEquals(expected, result)
    }

    @Test
    fun should_loadSignalsWithTitleMarksAndHiddenFiltering_when_scoped() = runTest {
        val repository = baseRepository()
        val hiddenStore = JbiHiddenStore.InMemory()
        val scopeKey = homeScopeKey(MediaId.PROVIDER_SUBSONIC, PROFILE)
        hiddenStore.hide(scopeKey, jbiAlbumHideKey(MediaId.subsonic("hidden").toString()), NOW + 60_000L)

        val latest = candidate(
            "latest",
            lastWrittenAt = NOW - 1_000L,
            eligible = true,
            albumRating = 9f,
            review = true,
        )
        val hidden = candidate(
            "hidden",
            lastWrittenAt = NOW - 2_000L,
            eligible = true,
            albumRating = 8.5f,
            review = true,
        )
        val visible = candidate(
            "visible",
            lastWrittenAt = NOW - 3_000L,
            eligible = true,
            albumRating = 8f,
            review = true,
        )
        coEvery { repository.getAlbumMemoryCandidates(MEMORY_CANDIDATE_LIMIT, true) } returns listOf(
            latest,
            hidden,
            visible,
        )
        coEvery { repository.countNotes() } returns 4
        every { repository.observeMemorySignalStamp() } returns flowOf(42L)

        var queriedBefore: Long? = null
        val engine = engine(
            scope = backgroundScope,
            repository = repository,
            jbiHiddenStore = hiddenStore,
            rediscoverSongs = RediscoverSongSource { _, _, playedBefore, _ ->
                queriedBefore = playedBefore
                listOf(songAggregate("s1", rating = 9f))
            },
            memoryTitle = { c ->
                ResolvedMemoryTitle(
                    text = "Title for ${c.albumId}",
                    source = AlbumMemoryTitleSource.AI,
                    canRestoreGenerated = false,
                    generatedText = "Title for ${c.albumId}",
                    generatedSource = AlbumMemoryTitleSource.AI,
                    proseLanguage = MemoryProseLanguage.EN,
                    albumName = c.albumName,
                )
            },
        )

        val signals = engine.loadMemorySignals()

        assertNotNull(signals)
        assertEquals(42L, signals!!.stamp)
        assertEquals(NOW - REDISCOVER_AWAY_MS, queriedBefore)
        assertEquals("Title for latest", signals.pill.latest?.memoryTitle)
        assertEquals(4, signals.pill.noteCount)
        assertEquals(MediaId.subsonic("visible"), signals.memoryCard?.second)
        assertEquals("Title for visible", signals.memoryCard?.first?.comment)
        assertEquals(setOf("latest", "hidden", "visible"), signals.albumMarks.keys)
    }

    @Test
    fun should_returnNullOnFailureOrScopeMoveAndRetainCachedSongsOnSongReadError_when_loadingSignals() = runTest {
        val repository = baseRepository()
        val scopeKey = homeScopeKey(MediaId.PROVIDER_SUBSONIC, PROFILE)
        var inScope = true
        val cachedSong = songAggregate("cached-song", rating = 8.5f)
        val engine = engine(
            scope = backgroundScope,
            repository = repository,
            rediscoverSongs = RediscoverSongSource { _, _, _, _ -> throw IOException("songs unavailable") },
            matchesCurrentScope = { _, _ -> inScope },
        )
        engine.recordScopeSignals(
            scopeKey,
            MemorySignals(
                pill = buildHomeMemoryPill(emptyList(), 0, scopeKey),
                memoryCard = null,
                songs = listOf(cachedSong),
            ),
        )

        coEvery { repository.getAlbumMemoryCandidates(any(), any()) } returns listOf(
            candidate("a1", eligible = true, albumRating = 8f),
        )
        val fallbackSignals = engine.loadMemorySignals()
        assertEquals(listOf(cachedSong), fallbackSignals?.songs)

        // Scope moved mid-build -> returns null.
        inScope = false
        assertNull(engine.loadMemorySignals())

        // Candidate failure -> returns null.
        inScope = true
        coEvery { repository.getAlbumMemoryCandidates(any(), any()) } throws IOException("db failed")
        assertNull(engine.loadMemorySignals())

        // CancellationException propagates.
        coEvery { repository.getAlbumMemoryCandidates(any(), any()) } throws CancellationException("cancelled")
        var caughtCancel = false
        try {
            engine.loadMemorySignals()
        } catch (_: CancellationException) {
            caughtCancel = true
        }
        assertTrue(caughtCancel)
    }

    @Test
    fun should_loadDistinctVisibleNotedTrackCardsAndWarmMissingCover_when_notesExist() = runTest {
        val repository = baseRepository()
        val hiddenStore = JbiHiddenStore.InMemory()
        val scopeKey = homeScopeKey(MediaId.PROVIDER_SUBSONIC, PROFILE)
        hiddenStore.hide(scopeKey, jbiSongHideKey(MediaId.subsonic("t-hidden")), NOW + 60_000L)

        coEvery { repository.getRecentSongNotes(JBI_NOTE_READ_LIMIT) } returns listOf(
            note("n1", "t-hidden", "Hidden"),
            note("n2", "t1", "First note"),
            note("n3", "t1", "Duplicate track"),
            note("n4", "t2", "Second note"),
        )
        coEvery { repository.coverForTrack(MediaId.subsonic("t1")) } returns null
        coEvery { repository.coverForTrack(MediaId.subsonic("t2")) } returns CoverRef.Url("https://img.example/t2.jpg")
        coEvery { repository.coverForTrack(MediaId.subsonic("t1"), allowNetwork = true) } throws IOException("offline")

        val engine = engine(scope = backgroundScope, repository = repository, jbiHiddenStore = hiddenStore)

        val result = engine.loadNotedTrackCards()
        runCurrent()

        assertTrue(result.isSuccess)
        val cards = result.getOrThrow()
        assertEquals(MediaId.subsonic("t1"), cards.primary?.second)
        assertEquals(listOf(MediaId.subsonic("t2")), cards.extras.map { it.second })
        coVerify(exactly = 1) { repository.coverForTrack(MediaId.subsonic("t1"), allowNetwork = true) }
    }

    @Test
    fun should_dedupeGridPillRecentlyAddedAndSessionPlays_when_selectingRediscover() = runTest {
        val repository = baseRepository()
        val engine = engine(scope = backgroundScope, repository = repository)
        val signals = MemorySignals(
            pill = buildHomeMemoryPill(
                listOf(candidate("pill-album", eligible = true, albumRating = 9f, lastWrittenAt = NOW - 1_000L)),
                1,
                homeScopeKey(MediaId.PROVIDER_SUBSONIC, PROFILE),
            ),
            memoryCard = null,
            pool = listOf(
                candidate("grid-album", albumRating = 9f),
                candidate("pill-album", albumRating = 9f),
                candidate("added-album", albumRating = 9f),
                candidate("played-album", albumRating = 9f),
                candidate("keep-album", albumRating = 8.5f),
            ),
            songs = listOf(
                songAggregate("noted-song", rating = 9f, albumId = "other-1"),
                songAggregate("added-song", rating = 9f, albumId = "other-2"),
                songAggregate("song-on-added-album", rating = 9f, albumId = "added-album"),
                songAggregate("keep-song", rating = 8.5f, albumId = "other-3"),
            ),
        )
        engine.recordPlay(playHistory(albumId = "played-album", songId = "played-song", playedAt = NOW + 1_000L))
        val grid = listOf(
            HomeWidgetCard(
                stableId = "${MEMORY_CARD_PREFIX}subsonic:grid-album",
                entityType = MemoryEntityType.ALBUM,
                title = "Grid Album",
                subtitle = "Artist",
                coverArtUrl = null,
                expanded = true,
                target = HomeWidgetTarget.MemoryFocus(1L, MediaId.subsonic("grid-album")),
            ),
            HomeWidgetCard(
                stableId = "grid-note:1",
                entityType = MemoryEntityType.SONG,
                title = "Noted Song",
                subtitle = "Artist",
                coverArtUrl = null,
                expanded = true,
                target = HomeWidgetTarget.PlaySong(
                    Track(
                        id = MediaId.subsonic("noted-song"),
                        title = "Noted Song",
                        artist = "Artist",
                        artistId = null,
                        album = null,
                        albumId = null,
                        coverArt = null,
                        durationSec = null,
                        trackNumber = null,
                        year = null,
                        genre = null,
                        userRating = null,
                    ),
                ),
            ),
        )
        val recentlyAdded = RecentlyAdded(
            tracks = listOf(
                Track(
                    id = MediaId.subsonic("added-song"),
                    title = "Added Song",
                    artist = "Artist",
                    artistId = null,
                    album = null,
                    albumId = null,
                    coverArt = null,
                    durationSec = null,
                    trackNumber = null,
                    year = null,
                    genre = null,
                    userRating = null,
                ),
            ),
            albums = listOf(
                Album(
                    id = MediaId.subsonic("added-album"),
                    name = "Added Album",
                    artist = "Artist",
                    artistId = null,
                    coverArt = null,
                    songCount = 8,
                    durationSec = null,
                    year = 2024,
                    genre = null,
                ),
            ),
        )

        val shelf = engine.rediscoverFor(
            signals = signals,
            grid = grid,
            pill = signals.pill,
            recentlyAdded = recentlyAdded,
            fallback = emptyList(),
        )

        assertEquals(
            listOf("rediscover:subsonic:keep-album", "rediscover-song:subsonic:keep-song"),
            shelf.map(HomeRediscoverItem::shelfKey),
        )

        // When signals are null, fallback keeps unplayed/non-recently-added entries only.
        val fallback = engine.rediscoverFor(
            signals = null,
            grid = grid,
            pill = signals.pill,
            recentlyAdded = recentlyAdded,
            fallback = listOf(
                rediscoverItem("played-album"),
                rediscoverItem("added-album"),
                rediscoverItem("keep-album"),
            ),
        )
        assertEquals(listOf("keep-album"), fallback.map { it.albumId.rawId })
    }

    @Test
    fun should_prunePlayedCardsLiveAndIgnorePreSubscriptionPlays_when_observingRediscoverRemovals() = runTest {
        val plays = MutableStateFlow<PlayHistory?>(playHistory("a", "s1", playedAt = NOW - 10_000L))
        val repository = baseRepository()
        every { repository.observeMostRecentPlay() } returns plays
        val engine = engine(scope = backgroundScope, repository = repository)
        val initial = HomeUiState.Content(
            activities = emptyList(),
            rediscover = listOf(rediscoverItem("a"), rediscoverItem("b")),
        )
        val emitted = MutableStateFlow(initial)
        val job = backgroundScope.launch {
            engine.observeRediscoverRemovals(
                currentContentForScope = { emitted.value },
                onContentUpdated = { _, _, _, next -> emitted.value = next },
            )
        }

        emitted.test {
            assertEquals(listOf("a", "b"), awaitItem().rediscover.map { it.albumId.rawId })

            // Play after subscription removes "a" immediately.
            plays.value = playHistory("a", "s2", playedAt = NOW + 500L)
            assertEquals(listOf("b"), awaitItem().rediscover.map { it.albumId.rawId })
            cancelAndIgnoreRemainingEvents()
        }
        job.cancel()
    }

    @Test
    fun should_replayMissedSignalTickOnceLoadSettles_when_stampMovedDuringLoad() = runTest {
        val stamp = MutableStateFlow(1L)
        val turn = MutableStateFlow(0L)
        val repository = baseRepository()
        every { repository.observeMemorySignalStamp() } returns stamp
        var rating = 7f
        coEvery { repository.getAlbumMemoryCandidates(any(), any()) } answers {
            listOf(candidate("a1", eligible = true, albumRating = rating))
        }
        val engine = engine(scope = backgroundScope, repository = repository)
        val scopeKey = homeScopeKey(MediaId.PROVIDER_SUBSONIC, PROFILE)
        var pendingScope: String? = scopeKey
        val contentFlow = MutableStateFlow(HomeUiState.Content(activities = emptyList()))

        val job = backgroundScope.launch {
            engine.observeMemorySignals(
                debounceMs = 100L,
                jbiMemoryTurnFlow = turn,
                currentContentForScope = { contentFlow.value },
                activeLoadSignalsPending = { pendingScope },
                repackGrid = { current, memory, _, _ -> listOfNotNull(memory?.first) + current },
                onFreshSignals = {},
                onContentUpdated = { _, _, _, next -> contentFlow.value = next },
            )
        }

        contentFlow.test {
            assertTrue(awaitItem().albumMemoryMarks.isEmpty())

            val ticksBeforeLoad = engine.currentSignalTickCount()
            // A write arrives while the load still owns signalsPending: held back, not spliced yet.
            rating = 9f
            stamp.value = 2L
            advanceTimeBy(200L)
            runCurrent()
            expectNoEvents()

            // Load settles on older stamp 1 -> missed tick 2 replays and updates marks!
            pendingScope = null
            engine.onSignalsSettled(scopeKey, stamp = 1L, ticksBeforeLoad = ticksBeforeLoad)
            advanceTimeBy(200L)
            runCurrent()
            assertEquals("9.0", awaitItem().albumMemoryMarks.getValue("a1").scoreText)
            cancelAndIgnoreRemainingEvents()
        }
        job.cancel()
    }

    private fun baseRepository(): YoinRepository {
        val repository = mockk<YoinRepository>(relaxed = true)
        every { repository.currentProviderId() } returns MediaId.PROVIDER_SUBSONIC
        every { repository.observeMemorySignalStamp() } returns flowOf(0L)
        every { repository.observeMostRecentPlay() } returns flowOf()
        every { repository.resolveCoverUrl(any(), any()) } answers { (firstArg<CoverRef?>() as? CoverRef.Url)?.url }
        every { repository.getRating(any()) } returns flowOf(null)
        coEvery { repository.countNotes() } returns 0
        coEvery { repository.getMostRecentPlay(any()) } returns null
        coEvery { repository.getRecentSongNotes(any()) } returns emptyList()
        return repository
    }

    private fun engine(
        scope: kotlinx.coroutines.CoroutineScope,
        repository: YoinRepository,
        jbiHiddenStore: JbiHiddenStore = JbiHiddenStore.InMemory(),
        rediscoverSongs: RediscoverSongSource = RediscoverSongSource.None,
        memoryTitle: suspend (AlbumMemoryCandidate) -> ResolvedMemoryTitle? = { null },
        matchesCurrentScope: (String?, String?) -> Boolean = { _, _ -> true },
    ) = HomeRediscoverEngine(
        scope = scope,
        repository = repository,
        activeProfileId = { PROFILE },
        nowMillis = { NOW },
        rediscoverSongs = rediscoverSongs,
        memoryTitle = memoryTitle,
        jbiMemoryTurn = { 0L },
        jbiHiddenStore = jbiHiddenStore,
        matchesCurrentScope = matchesCurrentScope,
    )

    private fun candidate(
        albumId: String,
        eligible: Boolean = false,
        albumRating: Float? = 8f,
        review: Boolean = false,
        lastWrittenAt: Long? = null,
    ) = AlbumMemoryCandidate(
        profileId = PROFILE,
        provider = MediaId.PROVIDER_SUBSONIC,
        albumId = albumId,
        albumName = "Album $albumId",
        artistName = "Artist",
        totalTracks = 10,
        ratedTrackCount = 6,
        ratingCoverage = 0.6f,
        averageSongRating = null,
        albumRating = albumRating,
        hasAlbumReview = review,
        noteCount = 0,
        askAiCount = 0,
        firstPlayedAt = NOW - 400 * DAY,
        lastPlayedAt = NOW - 200 * DAY,
        lastWrittenAt = lastWrittenAt,
        playCount = 12,
        neoDbSynced = false,
        isMemoryEligible = eligible,
        year = 2024,
        durationSeconds = 2000,
        coverArtUrl = null,
        firstPlayedFromHistoryAt = NOW - 400 * DAY,
        lastPlayedFromHistoryAt = NOW - 200 * DAY,
        playCountFromHistory = 12,
    )

    private fun songAggregate(songId: String, rating: Float?, albumId: String = "al-$songId") = SongMemoryAggregate(
        songId = songId,
        provider = MediaId.PROVIDER_SUBSONIC,
        title = "Song $songId",
        artist = "Artist",
        album = "Album $albumId",
        albumId = albumId,
        coverArtId = null,
        durationMs = 200_000L,
        playCount = 6,
        firstPlayedAt = NOW - 300 * DAY,
        lastPlayedAt = NOW - 150 * DAY,
        rating = rating,
        noteCount = 0,
        latestNote = null,
    )

    private fun note(id: String, trackId: String, content: String) = SongNote(
        id = id,
        profileId = PROFILE,
        trackId = trackId,
        provider = MediaId.PROVIDER_SUBSONIC,
        content = content,
        createdAt = NOW - 1_000L,
        updatedAt = NOW - 1_000L,
        title = "Song $trackId",
        artist = "Artist",
    )

    private fun playHistory(albumId: String, songId: String, playedAt: Long) = PlayHistory(
        id = 1L,
        songId = songId,
        profileId = PROFILE,
        provider = MediaId.PROVIDER_SUBSONIC,
        title = "Song",
        artist = "Artist",
        album = "Album $albumId",
        albumId = albumId,
        coverArtId = null,
        playedAt = playedAt,
        durationMs = 200_000L,
        completedPercent = 1f,
    )

    private fun rediscoverItem(rawAlbumId: String) = HomeRediscoverItem(
        albumId = MediaId.subsonic(rawAlbumId),
        albumName = "Album $rawAlbumId",
        artistName = "Artist",
        coverArtUrl = null,
        score = 8f,
        scoreText = "8.0",
        scoreKind = MemoryScoreKind.ALBUM_RATING,
        lastPlayedAt = NOW - 200 * DAY,
        firstPlayedAt = NOW - 400 * DAY,
        playCount = 5,
    )

    private companion object {
        const val PROFILE = "subsonic-rediscover-test"
        const val NOW = 1_800_000_000_000L
        const val DAY = 24L * 60L * 60L * 1000L
    }
}
