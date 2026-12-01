package com.gpo.yoin.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.SpotifyLibraryTrackCache
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.FavoriteStatesIncompleteException
import com.gpo.yoin.data.source.MusicLibrary
import com.gpo.yoin.data.source.spotify.SpotifyLibraryReadTimes
import com.gpo.yoin.data.source.spotify.SpotifyLibrarySyncCoordinator
import com.gpo.yoin.data.source.spotify.SpotifyMusicSource
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitException
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitGate
import com.gpo.yoin.testutil.FakeWriteActions
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.testutil.cancelAndAwait
import com.gpo.yoin.testutil.testTrack
import com.gpo.yoin.testutil.testYoinRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The repository's favorite-state overlay (P4) end to end: Spotify's answer
 * turns on a like the 200-track mirror can't show, a landed write holds for
 * the grace, an unlike stays an explicit false, a track is asked about once
 * per interval, a closed rate-limit gate asks nothing, a read stopped part
 * way keeps what it learned, and nothing crosses an account switch.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class YoinRepositoryFavoriteStateTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: YoinDatabase
    private val writeActions = FakeWriteActions()
    private val source = mockk<SpotifyMusicSource>()
    private val profileIds = MutableStateFlow<String?>(PROFILE)
    private var now = 1_760_000_000_000L
    private val gate = SpotifyRateLimitGate(clock = { now })
    private lateinit var coordinatorScope: CoroutineScope
    private lateinit var repositoryScope: CoroutineScope
    private lateinit var repository: YoinRepository
    private lateinit var coordinator: SpotifyLibrarySyncCoordinator

    private val oldLike = track("old-like", isStarred = false)

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), YoinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        every { source.id } returns MediaId.PROVIDER_SPOTIFY
        every { source.profileId } answers { profileIds.value }
        every { source.capabilities } returns setOf(Capability.FAVORITES)
        every { source.library() } returns mockk<MusicLibrary>(relaxed = true)
        every { source.writeActions() } returns writeActions
        coordinatorScope = CoroutineScope(SupervisorJob())
        // The account-switch clear runs at once.
        repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        repository = testYoinRepository(
            repositoryScope = repositoryScope,
            activeSource = MutableStateFlow(source),
            activeProfileId = profileIds,
            database = database,
            spotifyLibrarySyncCoordinator = SpotifyLibrarySyncCoordinator(
                database = database,
                rateLimitGate = gate,
                scope = coordinatorScope,
                clock = { now },
            ).also { coordinator = it },
            spotifyRateLimitGate = gate,
            clock = { now },
        )
    }

    @After
    fun tearDown() {
        repositoryScope.cancelAndAwait()
        coordinatorScope.cancelAndAwait()
        database.close()
    }

    @Test
    fun should_showLiked_when_spotifySaysSavedForATrackOutsideTheMirror() = runTest {
        writeActions.favoriteStatesAnswer = mapOf(oldLike.id to true)

        assertEquals(FavoriteState(isStarred = false), heart(oldLike))
        repository.refreshFavoriteStates(listOf(oldLike))

        assertEquals(answer(isStarred = true, atMs = now), heart(oldLike))
    }

    @Test
    fun should_stayUnliked_when_theQueuesCopyStillSaysLiked() = runTest {
        val queued = track("t1", isStarred = true)

        repository.setFavorite(queued, favorite = false)

        assertEquals(FavoriteState(isStarred = false, fromUser = true), heart(queued))
    }

    @Test
    fun should_stopCountingAsTheUsersTap_when_theWritesGraceIsOver() = runTest {
        val track = track("t1", isStarred = false)
        repository.setFavorite(track, favorite = true)
        assertEquals(FavoriteState(isStarred = true, fromUser = true), heart(track))

        now += FAVORITE_WRITE_GRACE_MS

        // Still liked, but a later read (Now Playing coming back to it) is no tap to beat for.
        assertEquals(FavoriteState(isStarred = true, fromUser = false), heart(track))
    }

    @Test
    fun should_holdTheLikeForTheGrace_when_spotifyHasNotAppliedItYet() = runTest {
        val track = track("t1", isStarred = false)
        repository.setFavorite(track, favorite = true)
        writeActions.favoriteStatesAnswer = mapOf(track.id to false)

        now += 10_000L
        repository.refreshFavoriteStates(listOf(track), minIntervalMs = 0L)
        assertEquals(FavoriteState(isStarred = true, fromUser = true, answeredAtMs = now), heart(track))

        // Past the grace Spotify's answer is the truth (unliked elsewhere).
        now += FAVORITE_WRITE_GRACE_MS
        repository.refreshFavoriteStates(listOf(track), minIntervalMs = 0L)
        assertEquals(answer(isStarred = false, atMs = now), heart(track))
    }

    @Test
    fun should_followTheMirror_when_aSyncAfterTheAnswerSavedTheTrack() = runTest {
        writeActions.favoriteStatesAnswer = mapOf(oldLike.id to false)
        repository.refreshFavoriteStates(listOf(oldLike))
        val answeredAt = now

        now += 1_000L
        database.spotifyLibraryCacheDao().upsertTrack(mirrorRow(oldLike.id.rawId, cachedAt = now))

        assertEquals(FavoriteState(isStarred = true, answeredAtMs = answeredAt), heart(oldLike))
    }

    @Test
    fun should_keepAnAnswerNewerThanTheList_when_aSyncWritesTheMirrorFromAnEarlierRead() = runTest {
        // prime() read the saved tracks (t1 liked) at listReadAt; App Remote
        // then said t1 was unliked in Spotify; the cold start's first sync
        // writes the mirror from that earlier read after both.
        val listReadAt = now
        val liked = track("t1", isStarred = true)
        val lists = mockk<MusicLibrary>(relaxed = true)
        coEvery { lists.getArtists() } returns emptyList()
        coEvery { lists.getAlbumList("alphabeticalByName", Int.MAX_VALUE) } returns emptyList()
        coEvery { lists.getPlaylists() } returns emptyList()
        coEvery { lists.getStarred() } returns Starred(tracks = listOf(liked))
        every { source.library() } returns lists
        every { source.hasUnsettledFavoriteWrites() } returns false
        coEvery { source.warmLibraryCaches() } returns
            SpotifyLibraryReadTimes(listReadAt, listReadAt, listReadAt, listReadAt)
        now += 2_000L
        repository.recordFavoriteState(PROFILE, liked.id, saved = false)
        val answered = answer(isStarred = false, atMs = now)

        now += 2_000L
        assertTrue(coordinator.refreshLibrary(PROFILE, source).isSuccess)

        // The mirror row stands on the list read before the answer: the answer still shows.
        assertEquals(listReadAt, database.spotifyLibraryCacheDao().getTrack(PROFILE, "t1")?.cachedAt)
        assertEquals(answered, heart(liked))
    }

    @Test
    fun should_keepSpotifysNewerAnswer_when_aLikeWriteFailsAndRollsBack() = runTest {
        // The mirror (synced a while ago) still has the track liked; App
        // Remote has since said it was unliked in Spotify.
        val syncedAt = now - 10 * 60_000L
        database.spotifyLibraryCacheDao().upsertTrack(mirrorRow("t1", cachedAt = syncedAt))
        val track = track("t1", isStarred = true)
        repository.recordFavoriteState(PROFILE, track.id, saved = false)
        val answered = answer(isStarred = false, atMs = now)
        assertEquals(answered, heart(track))

        // A like from Yoin, refused: the mirror row goes back as it was, read time and all.
        now += 1_000L
        writeActions.setFavoriteResult = Result.failure(IOException("429"))
        assertTrue(repository.setFavorite(track, favorite = true).isFailure)

        assertEquals(answered, heart(track))
        val row = database.spotifyLibraryCacheDao().getTrack(PROFILE, "t1")
        assertEquals(true, row?.isSaved)
        assertEquals(syncedAt, row?.cachedAt)
    }

    @Test
    fun should_askOnce_when_refreshedTwiceWithinTheInterval() = runTest {
        writeActions.favoriteStatesAnswer = mapOf(oldLike.id to true)

        repository.refreshFavoriteStates(listOf(oldLike))
        now += FAVORITE_RECHECK_INTERVAL_MS - 1
        repository.refreshFavoriteStates(listOf(oldLike, oldLike))
        assertEquals(1, writeActions.favoriteLookups.size)

        now += 1
        repository.refreshFavoriteStates(listOf(oldLike))
        assertEquals(2, writeActions.favoriteLookups.size)
    }

    @Test
    fun should_askNothing_when_theRateLimitGateIsClosed() = runTest {
        gate.recordBackoff(PROFILE, retryAfterSeconds = 60)

        repository.refreshFavoriteStates(listOf(oldLike))

        assertEquals(0, writeActions.favoriteLookups.size)
    }

    @Test
    fun should_keepTheAnsweredTracks_when_aLaterBatchIsRateLimited() = runTest {
        val unanswered = track("unanswered", isStarred = false)
        writeActions.favoriteStatesFailure = FavoriteStatesIncompleteException(
            answered = mapOf(oldLike.id to true),
            cause = SpotifyRateLimitException(retryAfterSeconds = 30, endpoint = "me/library/contains")
        )

        repository.refreshFavoriteStates(listOf(oldLike, unanswered))

        assertEquals(answer(isStarred = true, atMs = now), heart(oldLike))
        assertEquals(FavoriteState(isStarred = false), heart(unanswered))
        // The failure isn't retried: the unanswered track stays asked for the interval.
        writeActions.favoriteStatesFailure = null
        repository.refreshFavoriteStates(listOf(unanswered))
        assertEquals(1, writeActions.favoriteLookups.size)
    }

    @Test
    fun should_dropTheAnswer_when_theAccountSwitchedWhileItWasOut() = runTest {
        val answer = CompletableDeferred<Map<MediaId, Boolean>>()
        writeActions.pendingFavoriteStates = answer
        val check = async { repository.refreshFavoriteStates(listOf(oldLike)) }
        runCurrent()
        assertEquals(1, writeActions.favoriteLookups.size)

        profileIds.value = OTHER_PROFILE
        answer.complete(mapOf(oldLike.id to true))
        check.await()
        profileIds.value = PROFILE

        assertEquals(FavoriteState(isStarred = false), heart(oldLike))
    }

    @Test
    fun should_forgetLearnedStates_when_theAccountSwitches() = runTest {
        writeActions.favoriteStatesAnswer = mapOf(oldLike.id to true)
        repository.refreshFavoriteStates(listOf(oldLike))
        repository.recordFavoriteState(PROFILE, MediaId.spotify("t2"), saved = true)

        profileIds.value = OTHER_PROFILE
        assertEquals(FavoriteState(isStarred = false), heart(oldLike))
        // An App Remote answer for the account that is gone is dropped.
        repository.recordFavoriteState(PROFILE, oldLike.id, saved = true)
        profileIds.value = PROFILE

        assertEquals(FavoriteState(isStarred = false), heart(oldLike))
        assertEquals(FavoriteState(isStarred = false), heart(track("t2", isStarred = false)))
    }

    private suspend fun heart(track: Track): FavoriteState = repository.observeFavoriteState(track).first()

    /** Spotify's answer to a check, which came in at [atMs]. */
    private fun answer(isStarred: Boolean, atMs: Long) =
        FavoriteState(isStarred = isStarred, fromAnswer = true, answeredAtMs = atMs)

    private fun track(rawId: String, isStarred: Boolean) = testTrack(
        id = MediaId.spotify(rawId),
        title = rawId,
        artist = null,
        album = null,
        durationSec = null,
        isStarred = isStarred,
    )

    private fun mirrorRow(rawId: String, cachedAt: Long) = SpotifyLibraryTrackCache(
        profileId = PROFILE,
        trackId = rawId,
        title = rawId,
        artist = null,
        artistId = null,
        album = null,
        albumId = null,
        coverArtKey = null,
        durationSec = null,
        addedAt = null,
        isSaved = true,
        cachedAt = cachedAt
    )

    private companion object {
        const val PROFILE = "spotify-a"
        const val OTHER_PROFILE = "spotify-b"
    }
}
