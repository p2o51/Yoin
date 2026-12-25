package com.gpo.yoin.player

import android.content.Context
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import app.cash.turbine.test
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaybackHandle
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.MusicPlayback
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.player.scrobble.ScrobbleReporter
import com.gpo.yoin.testutil.MainDispatcherRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * End-to-end routing, queue mutation, transport dispatch, typed Spotify error event emission,
 * and profile-switch teardown tests for [PlaybackManager].
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PlaybackManagerRoutingAndRecoveryTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val activeProviderId = MutableStateFlow<String?>(MediaId.PROVIDER_SUBSONIC)
    private val repository = mockk<YoinRepository>(relaxed = true).also {
        every { it.activeProviderId } returns activeProviderId
        every { it.currentProviderId() } answers { activeProviderId.value }
        every { it.currentProfileId() } returns "profile-1"
    }
    private val scrobbleReporter = mockk<ScrobbleReporter>(relaxed = true)
    private val controller = mockk<MediaController>(relaxed = true)
    private val managers = mutableListOf<PlaybackManager>()

    @After
    fun tearDown() {
        managers.forEach { it.closeForTest() }
        managers.clear()
    }

    private fun buildManager(attachController: Boolean = true): PlaybackManager = PlaybackManager(
        context = mockk<Context>(relaxed = true),
        repository = repository,
        castManager = null,
        dlnaManager = null,
        spotifyClientIdProvider = { "test-client" },
        scrobbleReporter = scrobbleReporter,
    ).also { mgr ->
        managers += mgr
        if (attachController) mgr.attachLocalControllerForTest(controller, activateLocalBackend = true)
    }

    @Test
    fun should_dispatchDirectStreamQueueToLocalController_when_playingSubsonicTrack() = runTest {
        val manager = buildManager()
        val source = directSource(MediaId.PROVIDER_SUBSONIC)
        val first = track(MediaId.subsonic("s1"), "First")
        val second = track(MediaId.subsonic("s2"), "Second")
        val itemsSlot = slot<List<MediaItem>>()

        manager.play(listOf(first, second), startIndex = 1, source = source)
        runCurrent()

        verifyOrder {
            controller.setMediaItems(capture(itemsSlot), 1, 0L)
            controller.prepare()
            controller.play()
        }
        assertEquals(listOf("subsonic:s1", "subsonic:s2"), itemsSlot.captured.map { it.mediaId })
    }

    @Test
    fun should_dispatchSingleTrack_when_playSingleIsCalled() = runTest {
        val manager = buildManager()
        val source = directSource(MediaId.PROVIDER_SUBSONIC)
        val single = track(MediaId.subsonic("solo"), "Solo")
        val albumCtx = ActivityContext.Album("subsonic:al1", "Album")

        manager.playSingle(single, source, albumCtx)
        runCurrent()

        assertEquals(albumCtx, manager.currentActivityContext.value)
        verify { controller.setMediaItems(match { it.size == 1 && it[0].mediaId == "subsonic:solo" }, 0, 0L) }
    }

    @Test
    fun should_dispatchAppleMusicKitHandleWithPlayWhenReady_when_playingAppleMusic() = runTest {
        activeProviderId.value = MediaId.PROVIDER_APPLE_MUSIC
        val manager = buildManager(attachController = false)
        manager.attachLocalControllerForTest(controller, activateLocalBackend = true, usesMusicKit = true)
        val appleSource = mockk<MusicSource>(relaxed = true).also { src ->
            every { src.id } returns MediaId.PROVIDER_APPLE_MUSIC
            every { src.playback() } returns object : MusicPlayback {
                override suspend fun handleFor(track: Track): PlaybackHandle =
                    PlaybackHandle.ExternalController(PlaybackHandle.ControllerType.APPLE_MUSIC_KIT, track.id.rawId)
            }
        }
        val song = track(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1440857701"), "Apple Song")
        val itemsSlot = slot<List<MediaItem>>()

        manager.play(listOf(song), startIndex = 0, source = appleSource, startPositionMs = 12_000L, startPaused = true)
        runCurrent()

        verifyOrder {
            controller.setMediaItems(capture(itemsSlot), 0, 12_000L)
            controller.playWhenReady = false
            controller.prepare()
        }
        assertNull(itemsSlot.captured.single().localConfiguration)
        assertEquals(
            "1440857701",
            itemsSlot.captured.single().mediaMetadata.extras?.getString(EXTRA_APPLE_MUSIC_CATALOG_ID),
        )
    }

    @Test
    fun should_routeTransportControlsToLocalController_when_localBackendIsActive() = runTest {
        val manager = buildManager()
        every { controller.hasNextMediaItem() } returns true
        every { controller.repeatMode } returns Player.REPEAT_MODE_ALL
        every { controller.shuffleModeEnabled } returns false

        manager.pause()
        manager.resume()
        manager.skipNext()
        manager.skipPrevious()
        manager.seekTo(45_000L)
        manager.setRepeatMode(Player.REPEAT_MODE_ONE)
        manager.setPlayMode(PlayMode.Shuffle)

        verify { controller.pause() }
        verify { controller.play() }
        verify { controller.seekToNextMediaItem() }
        verify { controller.seekToPrevious() }
        verify { controller.seekTo(45_000L) }
        verify { controller.repeatMode = Player.REPEAT_MODE_ONE }
        verify { controller.shuffleModeEnabled = true }
    }

    @Test
    fun should_mutateLocalQueueCorrectly_when_addingMovingRemovingAndClearingItems() = runTest {
        val manager = buildManager()
        val source = directSource(MediaId.PROVIDER_SUBSONIC)
        val userQueuedItem = MediaItem.Builder()
            .setMediaId("subsonic:uq1")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setExtras(Bundle().apply { putBoolean("yoin_user_queued", true) })
                    .build(),
            )
            .build()
        val normalItem = MediaItem.Builder().setMediaId("subsonic:n1").build()

        every { controller.mediaItemCount } returns 4
        every { controller.currentMediaItemIndex } returns 0
        every { controller.getMediaItemAt(0) } returns normalItem
        every { controller.getMediaItemAt(1) } returns userQueuedItem
        every { controller.getMediaItemAt(2) } returns normalItem
        every { controller.getMediaItemAt(3) } returns userQueuedItem

        // Add to queue (next = false) inserts after existing contiguous user-queued block at index 2.
        manager.addToQueue(track(MediaId.subsonic("new1"), "New 1"), source)
        runCurrent()
        verify { controller.addMediaItems(2, match { it.size == 1 && it[0].mediaId == "subsonic:new1" }) }

        // Play next inserts immediately after currentMediaItemIndex (index 1).
        manager.addToQueue(listOf(track(MediaId.subsonic("next1"), "Next 1")), source, next = true)
        runCurrent()
        verify { controller.addMediaItems(1, match { it.size == 1 && it[0].mediaId == "subsonic:next1" }) }

        manager.moveQueueItem(1, 3)
        verify { controller.moveMediaItem(1, 3) }

        // Removing the currently playing index (0) is ignored; removing non-current index (2) succeeds.
        manager.removeQueueItem(0)
        manager.removeQueueItem(2)
        verify(exactly = 0) { controller.removeMediaItem(0) }
        verify(exactly = 1) { controller.removeMediaItem(2) }

        manager.clearUserQueue()
        verify { controller.removeMediaItem(3) }
        verify { controller.removeMediaItem(1) }

        manager.skipToQueueItem(2)
        verify { controller.seekToDefaultPosition(2) }

        manager.clearQueue()
        verify { controller.clearMediaItems() }
    }

    @Test
    fun should_removeTheEntryAskedFor_when_itsIndexIsStale() = runTest {
        val manager = buildManager()
        fun entry(id: String, song: String) = MediaItem.Builder().setMediaId("subsonic:$song")
            .setMediaMetadata(
                MediaMetadata.Builder().setExtras(Bundle().apply { putString("yoin_queue_entry", id) }).build(),
            )
            .build()
        val items = listOf(entry("e0", "now"), entry("e1", "a"), entry("e2", "b"), entry("e3", "a"))
        every { controller.mediaItemCount } returns items.size
        every { controller.currentMediaItemIndex } returns 0
        items.forEachIndexed { i, item -> every { controller.getMediaItemAt(i) } returns item }

        // The sheet last saw it at 1: it is at 3 by now (and another copy of the song is at 1).
        manager.removeQueueItem(1, entryId = "e3", songId = "subsonic:a")
        verify(exactly = 1) { controller.removeMediaItem(3) }

        // Gone already, or playing: nothing goes in its place.
        manager.removeQueueItem(2, entryId = "gone", songId = "subsonic:b")
        manager.removeQueueItem(1, entryId = "e0", songId = "subsonic:now")
        verify(exactly = 1) { controller.removeMediaItem(any()) }
    }

    @Test
    fun should_playTheEntryPicked_when_itsIndexIsStale() = runTest {
        val manager = buildManager()
        fun entry(id: String, song: String) = MediaItem.Builder().setMediaId("subsonic:$song")
            .setMediaMetadata(
                MediaMetadata.Builder().setExtras(Bundle().apply { putString("yoin_queue_entry", id) }).build(),
            )
            .build()
        // "b" was picked at 2; "a", above it, has been taken out since.
        val items = listOf(entry("e0", "now"), entry("e2", "b"), entry("e3", "c"))
        every { controller.mediaItemCount } returns items.size
        every { controller.currentMediaItemIndex } returns 0
        items.forEachIndexed { i, item -> every { controller.getMediaItemAt(i) } returns item }

        manager.skipToQueueItem(2, entryId = "e2", songId = "subsonic:b")
        verify(exactly = 1) { controller.seekToDefaultPosition(1) }

        // Not in the queue at all: nothing plays in its place.
        manager.skipToQueueItem(1, entryId = "gone", songId = "subsonic:b")
        verify(exactly = 1) { controller.seekToDefaultPosition(any()) }
    }

    @Test
    fun should_leaveTheNeighbourAlone_when_entriesHaveNoIdOfTheirOwn() = runTest {
        val manager = buildManager()
        val items = listOf("now", "a", "b").map { MediaItem.Builder().setMediaId("subsonic:$it").build() }
        every { controller.mediaItemCount } returns items.size
        every { controller.currentMediaItemIndex } returns 0
        items.forEachIndexed { i, item -> every { controller.getMediaItemAt(i) } returns item }

        manager.removeQueueItem(1, entryId = "i1", songId = "subsonic:b")
        verify(exactly = 0) { controller.removeMediaItem(any()) }

        manager.removeQueueItem(2, entryId = "i2", songId = "subsonic:b")
        verify(exactly = 1) { controller.removeMediaItem(2) }
    }

    @Test
    fun should_emitTypedSpotifyConnectErrorEventsAndDeduplicate_when_errorStateChanges() = runTest {
        activeProviderId.value = MediaId.PROVIDER_SPOTIFY
        val manager = buildManager(attachController = false)
        val pending = track(MediaId.spotify("sp1"), "Spotify Song")

        manager.events.test {
            manager.setPendingSpotifyHandoffForTest(true)

            // Transition into NoClientId error emits once.
            manager.publishRemoteStateForTest(
                SpotifyRemoteSnapshot(
                    pendingTrack = pending,
                    connectionPhase = ConnectionPhase.Error,
                    connectionFailure = SpotifyConnectFailure.NoClientId,
                    connectionErrorMessage = "Enter client ID",
                ),
            )
            runCurrent()
            val first = awaitItem() as PlaybackEvent.SpotifyConnectError
            assertEquals(SpotifyConnectFailure.NoClientId, first.failure)
            assertEquals("Enter client ID", first.message)
            assertEquals(ConnectionPhase.Error, manager.playbackState.value.connectionPhase)

            // Steady-state re-publish of the same failure is suppressed.
            manager.setPendingSpotifyHandoffForTest(true)
            manager.publishRemoteStateForTest(
                SpotifyRemoteSnapshot(
                    pendingTrack = pending,
                    connectionPhase = ConnectionPhase.Error,
                    connectionFailure = SpotifyConnectFailure.NoClientId,
                    connectionErrorMessage = "Enter client ID",
                ),
            )
            runCurrent()
            expectNoEvents()

            // Changing to a different failure kind (PremiumRequired) emits a new event.
            manager.setPendingSpotifyHandoffForTest(true)
            manager.publishRemoteStateForTest(
                SpotifyRemoteSnapshot(
                    pendingTrack = pending,
                    connectionPhase = ConnectionPhase.Error,
                    connectionFailure = SpotifyConnectFailure.PremiumRequired,
                    connectionErrorMessage = "Premium required",
                ),
            )
            runCurrent()
            val second = awaitItem() as PlaybackEvent.SpotifyConnectError
            assertEquals(SpotifyConnectFailure.PremiumRequired, second.failure)
            assertEquals(SpotifyConnectFailure.PremiumRequired, manager.playbackState.value.connectionFailure)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_preserveLocalPlaybackOnFailedSpotifyHandoff_when_localTrackWasPlaying() = runTest {
        val manager = buildManager(attachController = true)
        val localTrack = track(MediaId.subsonic("local-1"), "Local Song")
        val spotifySource = mockk<MusicSource>(relaxed = true).also { src ->
            every { src.id } returns MediaId.PROVIDER_SPOTIFY
            every { src.playback() } returns object : MusicPlayback {
                override suspend fun handleFor(track: Track): PlaybackHandle =
                    PlaybackHandle.ExternalController(PlaybackHandle.ControllerType.SPOTIFY_APP_REMOTE, track.id)
            }
        }
        val localItem = MediaItem.Builder().setMediaId("subsonic:local-1").build()
        every { controller.mediaItemCount } returns 1
        every { controller.currentMediaItemIndex } returns 0
        every { controller.getMediaItemAt(0) } returns localItem
        every { controller.currentMediaItem } returns localItem
        every { controller.isPlaying } returns true
        every { controller.playbackState } returns Player.STATE_READY

        // Seed state with a playing local track via a direct stream play + listener sync equivalent.
        manager.play(listOf(localTrack), source = directSource(MediaId.PROVIDER_SUBSONIC))
        runCurrent()
        // Pretend local track is visible in state before attempting Spotify handoff.
        manager.publishRemoteStateForTest(
            SpotifyRemoteSnapshot(
                currentTrack = localTrack,
                connectionPhase = ConnectionPhase.Ready,
                observedPlayerState = true,
            ),
        )
        // Re-attach local backend with an active Spotify handoff failure.
        manager.attachLocalControllerForTest(controller, activateLocalBackend = true)

        manager.events.test {
            manager.play(listOf(track(MediaId.spotify("sp-fail"), "Fail")), source = spotifySource)
            runCurrent()

            manager.publishRemoteStateForTest(
                SpotifyRemoteSnapshot(
                    pendingTrack = track(MediaId.spotify("sp-fail"), "Fail"),
                    connectionPhase = ConnectionPhase.Error,
                    connectionFailure = SpotifyConnectFailure.SpotifyAppMissing,
                    connectionErrorMessage = "Install Spotify",
                ),
            )
            runCurrent()

            val event = awaitItem() as PlaybackEvent.SpotifyConnectError
            assertEquals(SpotifyConnectFailure.SpotifyAppMissing, event.failure)
            // Local controller was NOT released and stays active.
            verify(exactly = 0) { controller.release() }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_resetToIdleAndStopScrobbleSession_when_disconnectForProfileChangeCompletes() = runTest {
        val manager = buildManager(attachController = true)
        every { controller.currentPosition } returns 15_000L

        assertEquals(15_000L, manager.livePositionMs())

        manager.disconnectForProfileChange()

        assertEquals(ConnectionPhase.Idle, manager.playbackState.value.connectionPhase)
        assertNull(manager.playbackState.value.currentTrack)
        assertNull(manager.localControllerForTest)
        verify { controller.stop() }
        verify { controller.release() }
        verify(atLeast = 1) { scrobbleReporter.onState(null) }
        assertTrue(manager.playbackState.value.queue.isEmpty())
    }

    private fun directSource(providerId: String): MusicSource = mockk<MusicSource>(relaxed = true).also { src ->
        every { src.id } returns providerId
        every { src.playback() } returns object : MusicPlayback {
            override suspend fun handleFor(track: Track): PlaybackHandle =
                PlaybackHandle.DirectStream("https://music.example/stream/${track.id.rawId}")
        }
    }

    private fun track(id: MediaId, title: String) = Track(
        id = id,
        title = title,
        artist = "Artist",
        artistId = MediaId(id.provider, "ar-1"),
        album = "Album",
        albumId = MediaId(id.provider, "al-1"),
        coverArt = null,
        durationSec = 180,
        trackNumber = 1,
        year = 2024,
        genre = "Indie",
        userRating = 4,
    )
}
