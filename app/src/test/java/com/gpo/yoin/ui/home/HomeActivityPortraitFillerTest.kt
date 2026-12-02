package com.gpo.yoin.ui.home

import com.gpo.yoin.data.local.ActivityActionType
import com.gpo.yoin.data.local.ActivityEntityType
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.spotify.SpotifyPortraitPassEnd
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeActivityPortraitFillerTest {

    @Test
    fun should_skipNonSpotifyProvidersAndBlankProfiles_when_fillCalled() = runTest {
        var calls = 0
        val filler = HomeActivityPortraitFiller(
            fillPortraits = { _, _, _ ->
                calls++
                SpotifyPortraitPassEnd.Done
            },
            matchesCurrentScope = { _, _ -> true },
            contentOf = { remoteFeed("artist-1") },
            isSnapshotEndpointFeed = { false },
            onContentUpdated = { _, _, _, _ -> },
        )

        filler.fill(HomeScope(MediaId.PROVIDER_SUBSONIC, "p1"))
        filler.fill(HomeScope(MediaId.PROVIDER_APPLE_MUSIC, "p1"))
        filler.fill(HomeScope(MediaId.PROVIDER_SPOTIFY, ""))
        filler.fill(HomeScope(MediaId.PROVIDER_SPOTIFY, null))

        assertEquals(0, calls)
    }

    @Test
    fun should_waitForRestSettleAndSplicePortraits_when_feedComesToRest() = runTest {
        val scope = HomeScope(MediaId.PROVIDER_SPOTIFY, "p1")
        var current = remoteFeed("artist-1")
        val asked = mutableListOf<List<String>>()
        val filler = HomeActivityPortraitFiller(
            fillPortraits = { artistIds, awaitTurn, onPortrait ->
                asked += artistIds
                awaitTurn()
                artistIds.forEach { id -> onPortrait(id, "https://img.example/$id.jpg") }
                SpotifyPortraitPassEnd.Done
            },
            matchesCurrentScope = { _, _ -> true },
            contentOf = { current },
            isSnapshotEndpointFeed = { false },
            onContentUpdated = { _, _, _, next -> current = next },
        )

        val job = backgroundScope.launch { filler.fill(scope) }
        filler.onActivityArtistsShown(listOf("spotify:artist-1"))
        filler.onFeedAtRestChanged(true)

        advanceTimeBy(ACTIVITY_PORTRAIT_SETTLE_MS - 100L)
        runCurrent()
        assertTrue(asked.isEmpty())

        advanceTimeBy(200L)
        runCurrent()
        assertEquals(listOf(listOf("artist-1")), asked)
        assertEquals("https://img.example/artist-1.jpg", current.activities.single().coverArtId)
        job.cancel()
    }

    @Test
    fun should_filterCandidatesToLiveRemoteSpotifyFeedArtists_when_computingCandidates() {
        val scope = HomeScope(MediaId.PROVIDER_SPOTIFY, "p1")
        val scopeKey = homeScopeKey(scope.providerId, scope.profileId)
        var inScope = true
        var snapshotEndpoint = false
        var content: HomeUiState.Content? = remoteFeed("artist-1", "artist-2")

        val filler = HomeActivityPortraitFiller(
            fillPortraits = { _, _, _ -> SpotifyPortraitPassEnd.Done },
            matchesCurrentScope = { _, _ -> inScope },
            contentOf = { content },
            isSnapshotEndpointFeed = { snapshotEndpoint },
            onContentUpdated = { _, _, _, _ -> },
        )

        assertEquals(
            listOf("artist-1", "artist-2"),
            filler.portraitCandidates(
                scope,
                scopeKey,
                listOf(
                    "subsonic:artist-1",
                    "spotify:other",
                    "spotify:artist-1",
                    "spotify:artist-1",
                    "spotify:artist-2",
                ),
            ),
        )

        snapshotEndpoint = true
        assertTrue(filler.portraitCandidates(scope, scopeKey, listOf("spotify:artist-1")).isEmpty())

        snapshotEndpoint = false
        content = content!!.copy(activitiesFromRemote = false)
        assertTrue(filler.portraitCandidates(scope, scopeKey, listOf("spotify:artist-1")).isEmpty())

        content = remoteFeed("artist-1")
        inScope = false
        assertTrue(filler.portraitCandidates(scope, scopeKey, listOf("spotify:artist-1")).isEmpty())
    }

    @Test
    fun should_pauseBetweenArtistsUntilFeedRestsAgain_when_feedLeavesRestMidPass() = runTest {
        val scope = HomeScope(MediaId.PROVIDER_SPOTIFY, "p1")
        var current = remoteFeed("artist-1", "artist-2")
        val gatedRequested = mutableListOf<String>()
        lateinit var controlledFiller: HomeActivityPortraitFiller
        controlledFiller = HomeActivityPortraitFiller(
            fillPortraits = { artistIds, awaitTurn, onPortrait ->
                for (id in artistIds) {
                    awaitTurn()
                    gatedRequested += id
                    onPortrait(id, "https://img.example/$id.jpg")
                }
                SpotifyPortraitPassEnd.Done
            },
            matchesCurrentScope = { _, _ -> true },
            contentOf = { current },
            isSnapshotEndpointFeed = { false },
            onContentUpdated = { _, _, _, next ->
                current = next
                if (gatedRequested.size == 1) controlledFiller.onFeedAtRestChanged(false)
            },
        )
        val controlledJob = backgroundScope.launch { controlledFiller.fill(scope) }
        controlledFiller.onFeedAtRestChanged(true)
        controlledFiller.onActivityArtistsShown(listOf("spotify:artist-1", "spotify:artist-2"))
        advanceTimeBy(ACTIVITY_PORTRAIT_SETTLE_MS + 100L)
        runCurrent()
        assertEquals(listOf("artist-1"), gatedRequested)

        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(listOf("artist-1"), gatedRequested)

        controlledFiller.onFeedAtRestChanged(true)
        advanceTimeBy(ACTIVITY_PORTRAIT_SETTLE_MS - 100L)
        runCurrent()
        assertEquals(listOf("artist-1"), gatedRequested)

        advanceTimeBy(200L)
        runCurrent()
        assertEquals(listOf("artist-1", "artist-2"), gatedRequested)
        controlledJob.cancel()
    }

    @Test
    fun should_retryWithEscalatingBackoffAndStopOnRateLimit_when_passesStop() = runTest {
        val scope = HomeScope(MediaId.PROVIDER_SPOTIFY, "p1")
        val ends = ArrayDeque(
            listOf(
                SpotifyPortraitPassEnd.Error,
                SpotifyPortraitPassEnd.Gate,
                SpotifyPortraitPassEnd.RateLimited,
            ),
        )
        var attempts = 0
        val filler = HomeActivityPortraitFiller(
            fillPortraits = { _, _, _ ->
                attempts++
                ends.removeFirst()
            },
            matchesCurrentScope = { _, _ -> true },
            contentOf = { remoteFeed("artist-1") },
            isSnapshotEndpointFeed = { false },
            onContentUpdated = { _, _, _, _ -> },
        )

        val job = backgroundScope.launch { filler.fill(scope) }
        val start = currentTime
        filler.onFeedAtRestChanged(true)
        filler.onActivityArtistsShown(listOf("spotify:artist-1"))

        advanceTo(start + ACTIVITY_PORTRAIT_SETTLE_MS + 100L)
        assertEquals(1, attempts)

        // First retry after 1 minute + settle.
        advanceTo(start + ACTIVITY_PORTRAIT_SETTLE_MS + 60_000L + ACTIVITY_PORTRAIT_SETTLE_MS - 100L)
        assertEquals(1, attempts)
        advanceTo(start + ACTIVITY_PORTRAIT_SETTLE_MS + 60_000L + ACTIVITY_PORTRAIT_SETTLE_MS + 100L)
        assertEquals(2, attempts)

        // Second retry after 5 minutes + settle -> RateLimited stops further retries.
        val secondPass = start + ACTIVITY_PORTRAIT_SETTLE_MS + 60_000L + ACTIVITY_PORTRAIT_SETTLE_MS
        advanceTo(secondPass + 5 * 60_000L + ACTIVITY_PORTRAIT_SETTLE_MS + 100L)
        assertEquals(3, attempts)

        advanceTo(currentTime + 2 * 60 * 60_000L)
        assertEquals(3, attempts)
        job.cancel()
    }

    @Test
    fun should_retryAfterThrownExceptionAndPropagateCancellation_when_fillPortraitsFails() = runTest {
        val scope = HomeScope(MediaId.PROVIDER_SPOTIFY, "p1")
        var attempts = 0
        val filler = HomeActivityPortraitFiller(
            fillPortraits = { _, _, _ ->
                attempts++
                if (attempts == 1) throw IOException("network error")
                SpotifyPortraitPassEnd.Done
            },
            matchesCurrentScope = { _, _ -> true },
            contentOf = { remoteFeed("artist-1") },
            isSnapshotEndpointFeed = { false },
            onContentUpdated = { _, _, _, _ -> },
        )

        val job = backgroundScope.launch { filler.fill(scope) }
        val start = currentTime
        filler.onFeedAtRestChanged(true)
        filler.onActivityArtistsShown(listOf("spotify:artist-1"))
        advanceTo(start + ACTIVITY_PORTRAIT_SETTLE_MS + 100L)
        assertEquals(1, attempts)

        advanceTo(start + ACTIVITY_PORTRAIT_SETTLE_MS + 60_000L + ACTIVITY_PORTRAIT_SETTLE_MS + 100L)
        assertEquals(2, attempts)
        job.cancel()

        var cancellationRethrown = false
        val cancellingFiller = HomeActivityPortraitFiller(
            fillPortraits = { _, _, _ -> throw CancellationException("cancelled") },
            matchesCurrentScope = { _, _ -> true },
            contentOf = { remoteFeed("artist-1") },
            isSnapshotEndpointFeed = { false },
            onContentUpdated = { _, _, _, _ -> },
        )
        val cancelJob = launch {
            try {
                cancellingFiller.fill(scope)
            } catch (_: CancellationException) {
                cancellationRethrown = true
            }
        }
        cancellingFiller.onFeedAtRestChanged(true)
        cancellingFiller.onActivityArtistsShown(listOf("spotify:artist-1"))
        advanceTimeBy(ACTIVITY_PORTRAIT_SETTLE_MS + 100L)
        runCurrent()
        assertTrue(cancellationRethrown)
        assertTrue(cancelJob.isCompleted)
    }

    @Test
    fun should_skipUpdate_when_spliceHasNoMatchingArtistOrSameUrlOrScopeMoved() {
        val scope = HomeScope(MediaId.PROVIDER_SPOTIFY, "p1")
        val scopeKey = homeScopeKey(scope.providerId, scope.profileId)
        var inScope = true
        var content = remoteFeed("artist-1")
        var updates = 0
        val filler = HomeActivityPortraitFiller(
            fillPortraits = { _, _, _ -> SpotifyPortraitPassEnd.Done },
            matchesCurrentScope = { _, _ -> inScope },
            contentOf = { content },
            isSnapshotEndpointFeed = { false },
            onContentUpdated = { _, _, _, next ->
                updates++
                content = next
            },
        )

        // Same cover URL -> no-op.
        filler.splicePortrait(scope, scopeKey, "artist-1", ALBUM_COVER)
        assertEquals(0, updates)

        // New URL -> splices once.
        filler.splicePortrait(scope, scopeKey, "artist-1", "https://img.example/p.jpg")
        assertEquals(1, updates)
        assertEquals("https://img.example/p.jpg", content.activities.single().coverArtId)

        // Scope moved -> no-op.
        inScope = false
        filler.splicePortrait(scope, scopeKey, "artist-1", "https://img.example/p2.jpg")
        assertEquals(1, updates)
    }

    private fun TestScope.advanceTo(timeMs: Long) {
        advanceTimeBy(timeMs - currentTime)
        runCurrent()
    }

    private fun remoteFeed(vararg artistRawIds: String): HomeUiState.Content = HomeUiState.Content(
        activities = artistRawIds.mapIndexed { index, rawId ->
            ActivityEvent(
                id = index.toLong() + 1L,
                entityType = ActivityEntityType.ARTIST.name,
                actionType = ActivityActionType.PLAYED.name,
                entityId = rawId,
                provider = MediaId.PROVIDER_SPOTIFY,
                title = "Artist $rawId",
                subtitle = "Artist",
                coverArtId = ALBUM_COVER,
            )
        },
        activitiesFromRemote = true,
    )

    private companion object {
        const val ALBUM_COVER = "https://i.scdn.co/image/album"
    }
}
