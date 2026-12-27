package com.gpo.yoin.player.blend

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.blend.BlendQueueEntry
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaybackHandle
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.remote.GeminiService
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.repository.ProfileSourceProvider
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.MusicPlayback
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.MusicWriteActions
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.player.PlaybackManager
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.player.scrobble.PendingScrobble
import com.gpo.yoin.player.scrobble.PendingScrobbleStore
import com.gpo.yoin.player.scrobble.ScrobbleReporter
import com.gpo.yoin.player.scrobble.SourceScrobbleTarget
import com.gpo.yoin.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class BlendPlaybackCoordinatorTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private lateinit var context: Context
    private lateinit var db: YoinDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, YoinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun should_playSequentiallyRepeatListAndRepeatOne_matchingStandardPlaylistSemantics() = runTest(mainDispatcherRule.dispatcher) {
        val driver = FakeBlendDriver()
        val states = mutableListOf<PlaybackState>()
        var repeatTransitions = 0
        val coordinatorScope = CoroutineScope(mainDispatcherRule.dispatcher + SupervisorJob())
        val coordinator = BlendPlaybackCoordinator(
            driver = driver,
            scope = coordinatorScope,
            random = Random(42),
        )
        try {
            coordinator.attachListener(
                object : BlendPlaybackCoordinator.StateListener {
                    override fun onBlendStatePublished(state: PlaybackState) {
                        states += state
                    }

                    override fun onBlendActivityContext(context: ActivityContext) = Unit
                    override fun onBlendRepeatTransition() {
                        repeatTransitions++
                    }

                    override fun onBlendIdleReset() = Unit
                },
            )
            val entries = listOf(
                sampleEntry("e1", "prof-am", MediaId(MediaId.PROVIDER_APPLE_MUSIC, "101"), "AM 1"),
                sampleEntry("e2", "prof-nav", MediaId.subsonic("s1"), "Nav 1"),
                sampleEntry("e3", "prof-am", MediaId(MediaId.PROVIDER_APPLE_MUSIC, "102"), "AM 2"),
            )

            coordinator.startBlend(
                blendId = "b1",
                blendName = "Cross Source",
                coverArtId = null,
                entries = entries,
                startIndex = 0,
                shuffled = false,
                preferredPlayMode = PlayMode.RepeatAll,
            )
            advanceUntilIdle()

            assertEquals("101", states.last().currentTrack?.id?.rawId)
            assertEquals("prof-am", states.last().currentTrackProfileId)
            assertTrue(states.last().isPlaying)
            assertEquals(listOf(1, 2), states.last().upcoming)

            // Natural end advances sequentially: AM 1 -> Nav 1 -> AM 2 -> wraps to AM 1 (RepeatAll)
            driver.triggerNaturalEnd()
            advanceUntilIdle()
            assertEquals("s1", states.last().currentTrack?.id?.rawId)
            assertEquals("prof-nav", states.last().currentTrackProfileId)

            driver.triggerNaturalEnd()
            advanceUntilIdle()
            assertEquals("102", states.last().currentTrack?.id?.rawId)

            driver.triggerNaturalEnd()
            advanceUntilIdle()
            assertEquals("101", states.last().currentTrack?.id?.rawId)

            // RepeatOne replays current track on natural end and notifies repeat transition.
            coordinator.setPlayMode(PlayMode.RepeatOne)
            driver.triggerNaturalEnd()
            advanceUntilIdle()
            assertEquals("101", states.last().currentTrack?.id?.rawId)
            assertEquals(1, repeatTransitions)

            // RepeatOff stops cleanly at the end of the queue.
            coordinator.setPlayMode(PlayMode.RepeatOff)
            coordinator.skipToQueueItem(2)
            advanceUntilIdle()
            assertEquals("102", states.last().currentTrack?.id?.rawId)
            assertNull(states.last().nextTrack)

            driver.triggerNaturalEnd()
            advanceUntilIdle()
            assertFalse(states.last().playWhenReady)
            assertFalse(states.last().isPlaying)
        } finally {
            coordinatorScope.cancel()
        }
    }

    @Test
    fun should_shuffleFullFlattenedQueue_withoutAlternatingMixConstraint() = runTest {
        val entries = (0 until 8).map { i ->
            val isApple = i < 4
            sampleEntry(
                entryId = "e$i",
                profileId = if (isApple) "prof-am" else "prof-nav",
                id = if (isApple) MediaId(MediaId.PROVIDER_APPLE_MUSIC, "${100 + i}") else MediaId.subsonic("s$i"),
                title = "Track $i",
            )
        }
        val machine = BlendQueueStateMachine(random = Random(7))
        val first = machine.start(entries, startIndex = 0, shuffled = true, preferredPlayMode = PlayMode.Shuffle, explicitStart = false)
        val order = machine.activePlayOrder()

        assertEquals(8, order.size)
        assertEquals(entries.indices.toSet(), order.toSet())
        assertEquals(first, order.first())
        // Verify full-flattened shuffle order is not forced to alternate providers.
        val providersInOrder = order.map { entries[it].provider }
        val hasConsecutiveSameProvider = providersInOrder.zipWithNext().any { (a, b) -> a == b }
        assertTrue("Full-flattened shuffle should allow consecutive same-provider tracks", hasConsecutiveSameProvider)
        assertNotEquals(entries.indices.toList(), order)
    }

    @Test
    fun should_skipUnavailableAccountEntriesGracefully_duringStartAndAdvance() = runTest(mainDispatcherRule.dispatcher) {
        val driver = FakeBlendDriver(unavailableProfileIds = setOf("prof-removed"))
        val states = mutableListOf<PlaybackState>()
        val coordinatorScope = CoroutineScope(mainDispatcherRule.dispatcher + SupervisorJob())
        val coordinator = BlendPlaybackCoordinator(driver = driver, scope = coordinatorScope)
        try {
            coordinator.attachListener(
                object : BlendPlaybackCoordinator.StateListener {
                    override fun onBlendStatePublished(state: PlaybackState) {
                        states += state
                    }

                    override fun onBlendActivityContext(context: ActivityContext) = Unit
                    override fun onBlendRepeatTransition() = Unit
                    override fun onBlendIdleReset() = Unit
                },
            )
            val entries = listOf(
                sampleEntry("e1", "prof-removed", MediaId.subsonic("dead-1"), "Missing 1"),
                sampleEntry("e2", "prof-am", MediaId(MediaId.PROVIDER_APPLE_MUSIC, "201"), "Available AM"),
                sampleEntry("e3", "prof-removed", MediaId.subsonic("dead-2"), "Missing 2"),
                sampleEntry("e4", "prof-nav", MediaId.subsonic("live-2"), "Available Nav"),
            )

            coordinator.startBlend("b1", "Partial Blend", null, entries, startIndex = 0, preferredPlayMode = PlayMode.RepeatOff)
            advanceUntilIdle()

            // Automatically skipped dead-1 and started on Available AM.
            assertEquals("201", states.last().currentTrack?.id?.rawId)
            assertEquals("prof-am", states.last().currentTrackProfileId)

            // Natural end skips dead-2 and advances straight to Available Nav.
            driver.triggerNaturalEnd()
            advanceUntilIdle()
            assertEquals("live-2", states.last().currentTrack?.id?.rawId)
            assertEquals("prof-nav", states.last().currentTrackProfileId)
        } finally {
            coordinatorScope.cancel()
        }
    }

    @Test
    fun should_ignoreStaleNaturalEndAfterPauseOrRapidSkip() = runTest(mainDispatcherRule.dispatcher) {
        val driver = FakeBlendDriver()
        val states = mutableListOf<PlaybackState>()
        val coordinatorScope = CoroutineScope(mainDispatcherRule.dispatcher + SupervisorJob())
        val coordinator = BlendPlaybackCoordinator(driver = driver, scope = coordinatorScope)
        try {
            coordinator.attachListener(
                object : BlendPlaybackCoordinator.StateListener {
                    override fun onBlendStatePublished(state: PlaybackState) {
                        states += state
                    }

                    override fun onBlendActivityContext(context: ActivityContext) = Unit
                    override fun onBlendRepeatTransition() = Unit
                    override fun onBlendIdleReset() = Unit
                },
            )
            val entries = listOf(
                sampleEntry("e1", "prof-am", MediaId(MediaId.PROVIDER_APPLE_MUSIC, "101"), "AM 1"),
                sampleEntry("e2", "prof-nav", MediaId.subsonic("s1"), "Nav 1"),
                sampleEntry("e3", "prof-am", MediaId(MediaId.PROVIDER_APPLE_MUSIC, "102"), "AM 2"),
            )

            coordinator.startBlend("b1", "Epoch Blend", null, entries, startIndex = 0, preferredPlayMode = PlayMode.RepeatAll)
            advanceUntilIdle()
            assertEquals("101", states.last().currentTrack?.id?.rawId)

            // Natural end followed immediately by pause must NOT auto-advance.
            driver.triggerNaturalEnd()
            coordinator.pause()
            advanceUntilIdle()
            assertEquals("101", states.last().currentTrack?.id?.rawId)
            assertFalse(states.last().isPlaying)

            // Resume then skip rapidly: lands on final target without double-advancing.
            coordinator.resume()
            advanceUntilIdle()
            coordinator.skipNext()
            coordinator.skipToQueueItem(2)
            advanceUntilIdle()
            assertEquals("102", states.last().currentTrack?.id?.rawId)
            assertTrue(states.last().isPlaying)
        } finally {
            coordinatorScope.cancel()
        }
    }

    @Test
    fun should_handoffCleanlyBetweenBlendAndNormalPlayback_andRouteWriteBacksToOwningAccount() = runTest(mainDispatcherRule.dispatcher) {
        val activeProfileId = MutableStateFlow<String?>("prof-apple")
        val appleWriteActions = mockk<MusicWriteActions>(relaxed = true)
        coEvery { appleWriteActions.setFavorite(any(), any()) } returns Result.success(Unit)
        coEvery { appleWriteActions.setScore(any(), any(), any()) } returns Result.success(Unit)

        val navWriteActions = mockk<MusicWriteActions>(relaxed = true)
        coEvery { navWriteActions.setFavorite(any(), any()) } returns Result.success(Unit)
        coEvery { navWriteActions.setScore(any(), any(), any()) } returns Result.success(Unit)

        val navPlayback = mockk<MusicPlayback>(relaxed = true)
        coEvery { navPlayback.handleFor(any()) } returns PlaybackHandle.DirectStream("https://nav.test/stream/s1")
        coEvery { navPlayback.supportsPlaybackStateReport() } returns false
        coEvery { navPlayback.reportNowPlaying(any()) } returns Result.success(Unit)
        coEvery { navPlayback.submitPlays(any()) } returns Result.success(Unit)

        val appleSource = mockk<MusicSource>(relaxed = true).also { src ->
            every { src.id } returns MediaId.PROVIDER_APPLE_MUSIC
            every { src.profileId } returns "prof-apple"
            every { src.capabilities } returns setOf(Capability.FAVORITES, Capability.LIBRARY_ADD)
            every { src.writeActions() } returns appleWriteActions
        }
        val navSource = mockk<MusicSource>(relaxed = true).also { src ->
            every { src.id } returns MediaId.PROVIDER_SUBSONIC
            every { src.profileId } returns "prof-nav"
            every { src.capabilities } returns setOf(Capability.FAVORITES, Capability.PLAY_REPORTING)
            every { src.writeActions() } returns navWriteActions
            every { src.playback() } returns navPlayback
        }
        val activeSource = MutableStateFlow<MusicSource?>(appleSource)

        val sourceProvider = object : ProfileSourceProvider {
            override suspend fun <T> withSourceFor(profileId: String, block: suspend (MusicSource) -> T): T? =
                when (profileId) {
                    "prof-apple" -> block(appleSource)
                    "prof-nav" -> block(navSource)
                    else -> null
                }
        }

        val repository = YoinRepository(
            activeSource = activeSource,
            activeProfileId = activeProfileId,
            database = db,
            geminiService = mockk<GeminiService>(relaxed = true),
            songAboutEntryDao = db.songAboutEntryDao(),
            geminiConfigDao = db.geminiConfigDao(),
            lyricsCacheDao = db.lyricsCacheDao(),
            lyricsTranslationCacheDao = db.lyricsTranslationCacheDao(),
            songNoteDao = db.songNoteDao(),
            albumNoteDao = db.albumNoteDao(),
            albumRatingDao = db.albumRatingDao(),
            memoryCopyCacheDao = db.memoryCopyCacheDao(),
            neoDbSyncService = mockk(relaxed = true),
            repositoryScope = backgroundScope,
            profileSourceProvider = sourceProvider,
        )

        var monoMs = 0L
        val scrobbleStore = object : PendingScrobbleStore {
            private var list: List<PendingScrobble> = emptyList()
            override fun load(): List<PendingScrobble> = list
            override fun save(queue: List<PendingScrobble>) {
                list = queue
            }
        }
        val scrobbleReporter = ScrobbleReporter(
            scope = backgroundScope,
            store = scrobbleStore,
            target = { SourceScrobbleTarget.of(activeSource.value) },
            monotonicMs = { monoMs },
            wallMs = { 1_000_000L + monoMs },
            ioDispatcher = mainDispatcherRule.dispatcher,
            targetForProfile = { profileId, block ->
                sourceProvider.withSourceFor(profileId) { src ->
                    val target = SourceScrobbleTarget.of(src) ?: return@withSourceFor false
                    block(target)
                    true
                } ?: false
            },
        )

        val driver = FakeBlendDriver()
        val coordinatorScope = CoroutineScope(mainDispatcherRule.dispatcher + SupervisorJob())
        val coordinator = BlendPlaybackCoordinator(driver = driver, scope = coordinatorScope)
        val manager = PlaybackManager(
            context = context,
            repository = repository,
            spotifyClientIdProvider = { "" },
            scrobbleReporter = scrobbleReporter,
            blendCoordinator = coordinator,
        )
        try {
            val navTrack = sampleEntry("e-nav", "prof-nav", MediaId.subsonic("s1"), "Nav Track")
            val appleTrack = sampleEntry("e-am", "prof-apple", MediaId(MediaId.PROVIDER_APPLE_MUSIC, "501"), "AM Track")

            // Active profile stays Apple Music throughout!
            manager.playBlend(
                blendId = "blend-42",
                blendName = "Hybrid Tape",
                entries = listOf(navTrack, appleTrack),
                startIndex = 0,
            )
            advanceUntilIdle()

            assertEquals("prof-apple", activeProfileId.value)
            assertEquals(ActivityContext.Blend("blend-42", "Hybrid Tape", "cov-s1"), manager.currentActivityContext.value)
            assertEquals("prof-nav", manager.playbackState.value.currentTrackProfileId)
            assertEquals("s1", manager.playbackState.value.currentTrack?.id?.rawId)
            assertTrue(manager.playbackState.value.isPlaying)

            // Returning to shell triggers connectInBackground() — must not clobber active Blend state!
            manager.connectInBackground()
            advanceUntilIdle()
            assertEquals("s1", manager.playbackState.value.currentTrack?.id?.rawId)
            assertTrue(manager.playbackState.value.isPlaying)
            assertTrue(manager.playbackState.value.controllerReady)

            // Play history recorded under owning Navidrome profile (prof-nav), NOT active Apple Music profile!
            // recordPlay runs on Dispatchers.IO, so wait briefly for the Room write to land on slower CI runners.
            val navHistory = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                kotlinx.coroutines.withTimeout(5_000L) {
                    db.playHistoryDao().getRecentHistory("prof-nav", MediaId.PROVIDER_SUBSONIC, 10)
                        .first { it.isNotEmpty() }
                }
            }
            val appleHistory = db.playHistoryDao().getRecentHistory("prof-apple", MediaId.PROVIDER_SUBSONIC, 10).first()
            assertEquals(listOf("s1"), navHistory.map { it.songId })
            assertTrue(appleHistory.isEmpty())

            // Cross-account scrobble now-playing went to Navidrome via targetForProfile without switching activeProfileId!
            coVerify(atLeast = 1) { navPlayback.reportNowPlaying(MediaId.subsonic("s1")) }
            assertEquals("prof-apple", activeProfileId.value)

            // Cross-account favorite, rating, and note write back to prof-nav!
            val favResult = repository.setFavoriteForProfile(navTrack.track, true, "prof-nav")
            assertTrue(favResult.isSuccess)
            coVerify(exactly = 1) { navWriteActions.setFavorite(MediaId.subsonic("s1"), true) }
            coVerify(exactly = 0) { appleWriteActions.setFavorite(any(), any()) }

            repository.setRatingForProfile(navTrack.track.id, 9.0f, "prof-nav").join()
            val storedRating = db.localRatingDao().getRating("s1", MediaId.PROVIDER_SUBSONIC, "prof-nav").first()
            assertEquals(9.0f, storedRating?.rating ?: 0f, 0.01f)
            assertNull(db.localRatingDao().getRating("s1", MediaId.PROVIDER_SUBSONIC, "prof-apple").first())
            coVerify(exactly = 1) { navWriteActions.setScore(MediaId.subsonic("s1"), 9f, 5) }

            val note = repository.addNoteForProfile(navTrack.track, "Heard inside Blend", "prof-nav")
            assertNotNull(note)
            assertEquals("prof-nav", note?.profileId)
            assertEquals(1, repository.observeNotesForProfile(navTrack.track.id, "prof-nav").first().size)
            assertTrue(repository.observeNotesForProfile(navTrack.track.id, "prof-apple").first().isEmpty())
            assertEquals("prof-apple", activeProfileId.value)

            // Starting normal playback stops Blend cleanly and hands off!
            manager.play(
                tracks = listOf(appleTrack.track),
                startIndex = 0,
                source = appleSource,
                activityContext = ActivityContext.Album("applemusic:al-1", "Normal Album"),
            )
            advanceUntilIdle()
            assertFalse(coordinator.isActive)
            assertTrue(driver.stoppedReasons.any { it == "blend_stop" })
            assertEquals(ActivityContext.Album("applemusic:al-1", "Normal Album"), manager.currentActivityContext.value)
        } finally {
            manager.closeForTest()
            coordinatorScope.cancel()
        }
    }

    private fun sampleEntry(
        entryId: String,
        profileId: String,
        id: MediaId,
        title: String,
    ) = BlendQueueEntry(
        entryId = entryId,
        blendId = "blend-1",
        blockId = "block-1",
        profileId = profileId,
        provider = id.provider,
        accountDisplayName = profileId,
        track = Track(
            id = id,
            title = title,
            artist = "Artist",
            artistId = null,
            album = "Album",
            albumId = MediaId(id.provider, "al-${id.rawId}"),
            coverArt = CoverRef.SourceRelative("cov-${id.rawId}"),
            durationSec = 180,
            trackNumber = 1,
            year = 2026,
            genre = null,
            userRating = null,
        ),
    )

    private class FakeBlendDriver(
        private val unavailableProfileIds: Set<String> = emptySet(),
    ) : BlendBackendDriver {
        private var onBackendChanged: (() -> Unit)? = null
        private var onExternalCommand: ((BlendTransportCommand) -> Unit)? = null
        private var status = BlendBackendStatus()
        val stoppedReasons = mutableListOf<String>()

        override suspend fun ensureConnected() = Unit

        override suspend fun resolveEntry(entry: BlendQueueEntry): BlendResolvedEntry? {
            if (entry.profileId in unavailableProfileIds) return null
            return BlendResolvedEntry(
                entry = entry,
                mediaItem = MediaItem.Builder().setMediaId(entry.track.id.toString()).build(),
                coverUrl = "https://img.test/${entry.track.id.rawId}.jpg",
            )
        }

        override suspend fun startEntry(
            resolved: BlendResolvedEntry,
            play: Boolean,
            positionMs: Long,
            isTicketCurrent: () -> Boolean,
        ) {
            status = BlendBackendStatus(
                isPlaying = play,
                playWhenReady = play,
                positionMs = positionMs,
                bufferedPositionMs = 180_000L,
                durationMs = (resolved.entry.track.durationSec ?: 180) * 1_000L,
                isEnded = false,
                isBuffering = false,
            )
        }

        override suspend fun pause() {
            status = status.copy(isPlaying = false, playWhenReady = false)
            onBackendChanged?.invoke()
        }

        override suspend fun resume(isTicketCurrent: () -> Boolean) {
            status = status.copy(isPlaying = true, playWhenReady = true, isEnded = false)
            onBackendChanged?.invoke()
        }

        override suspend fun seekTo(positionMs: Long) {
            status = status.copy(positionMs = positionMs)
            onBackendChanged?.invoke()
        }

        override suspend fun stopAndQuiesce(reason: String) {
            stoppedReasons += reason
            status = status.copy(isPlaying = false, playWhenReady = false, isEnded = false)
        }

        override suspend fun releaseSession() = Unit

        override fun syncMirror(
            entries: List<BlendQueueEntry>,
            currentIndex: Int,
            playMode: PlayMode,
            wantsPlay: Boolean,
            transitioning: Boolean,
            completed: Boolean,
            failureMessage: String?,
            resolvedMediaItems: Map<String, MediaItem>,
        ) = Unit

        override fun currentStatus(): BlendBackendStatus = status

        override fun setCallbacks(
            onBackendChanged: () -> Unit,
            onExternalCommand: (BlendTransportCommand) -> Unit,
        ) {
            this.onBackendChanged = onBackendChanged
            this.onExternalCommand = onExternalCommand
        }

        fun triggerNaturalEnd() {
            status = status.copy(isPlaying = false, isEnded = true, positionMs = status.durationMs)
            onBackendChanged?.invoke()
        }
    }
}
