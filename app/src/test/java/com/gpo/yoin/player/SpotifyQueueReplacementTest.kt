package com.gpo.yoin.player

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import com.spotify.protocol.types.Artist
import com.spotify.protocol.types.PlayerState
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A song put right while Spotify plays its list: Spotify can't change a list it was handed, so Yoin's copy changes at
 * once and Spotify gets it with a start, as the next song begins.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SpotifyQueueReplacementTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val appRemote = FakeAppRemote()
    private val list = (1..4).map { track("t$it") }
    private val right = track("right")
    private var state = PlaybackState()
    private var backend = PlaybackBackend.SPOTIFY_REMOTE
    private var bridge: SpotifyPlaybackBridge? = null

    @After
    fun tearDown() {
        bridge?.onFullDisconnect()
    }

    @Test
    fun should_startTheListOverFromTheNewSong_when_theOneReplacedPlays() = runTest {
        val bridge = playing(at = 1)

        bridge.replaceInQueue(list[1].id, right)
        settle()

        assertEquals("spotify:track:right", appRemote.played.last())
        assertEquals(listOf(list[0], right, list[2], list[3]).map { it.id }, state.queue.map { it.id })
        assertEquals(1, state.currentIndex)
    }

    @Test
    fun should_changeTheQueueAtOnceAndHandItOverWithTheNextSong_when_itIsStillToCome() = runTest {
        val bridge = playing(at = 0)
        val starts = appRemote.played.size

        bridge.replaceInQueue(list[2].id, right)
        settle()
        assertEquals(listOf(list[0], list[1], right, list[3]).map { it.id }, state.queue.map { it.id })
        assertEquals("the song playing goes on", starts, appRemote.played.size)

        report(list[1])
        settle()
        assertEquals("spotify:track:t2", appRemote.played.last())
        assertEquals(starts + 1, appRemote.played.size)
        assertEquals(listOf(list[0], list[1], right, list[3]).map { it.id }, state.queue.map { it.id })
    }

    @Test
    fun should_playTheNewSongInstead_when_spotifyComesToTheOldOne() = runTest {
        val bridge = playing(at = 0)

        bridge.replaceInQueue(list[1].id, right)
        report(list[1])
        settle()

        assertEquals("spotify:track:right", appRemote.played.last())
        assertEquals(1, state.currentIndex)
    }

    @Test
    fun should_goStraightToTheNewSong_when_theListenerSkipsToIt() = runTest {
        val bridge = playing(at = 0)

        bridge.replaceInQueue(list[1].id, right)
        bridge.skipNext()
        settle()

        assertEquals("spotify:track:right", appRemote.played.last())
    }

    @Test
    fun should_waitForTheListener_when_theSongReplacedIsPaused() = runTest {
        val bridge = playing(at = 1)
        report(list[1], paused = true)
        val starts = appRemote.played.size

        bridge.replaceInQueue(list[1].id, right)
        settle()
        assertEquals(starts, appRemote.played.size)

        bridge.resume()
        settle()
        assertEquals("spotify:track:right", appRemote.played.last())
    }

    @Test
    fun should_leaveASongFarAlongAlone_when_yoinComesBackInTheMiddleOfIt() = runTest {
        val bridge = playing(at = 0)
        val starts = appRemote.played.size

        bridge.replaceInQueue(list[3].id, right)
        report(list[1], positionMs = 60_000L)
        settle()
        assertEquals(starts, appRemote.played.size)

        report(list[2])
        settle()
        assertEquals("spotify:track:t3", appRemote.played.last())
    }

    @Test
    fun should_forgetIt_when_anotherListStarts() = runTest {
        val bridge = playing(at = 0)
        bridge.replaceInQueue(list[1].id, right)

        val other = listOf(track("o1"), track("o2"))
        start(bridge, other, 0)
        report(other[0])
        val starts = appRemote.played.size
        report(other[1])
        settle()

        assertEquals(starts, appRemote.played.size)
        assertEquals(other.map { it.id }, state.queue.map { it.id })
    }

    private fun TestScope.playing(at: Int): SpotifyPlaybackBridge {
        val bridge = SpotifyPlaybackBridge(
            context = context,
            scope = CoroutineScope(mainDispatcherRule.dispatcher),
            repository = mockk<YoinRepository>(relaxed = true).also { every { it.currentProviderId() } returns MediaId.PROVIDER_SPOTIFY },
            spotifyClientIdProvider = { "client-id" },
            spotifyContextClock = { testScheduler.currentTime },
            activeBackend = { backend },
            setActiveBackend = { backend = it },
            hasLocalController = { false },
            currentPlaybackState = { state },
            currentActivityContext = { ActivityContext.None },
            setActivityContext = {},
            onPublishPlaybackState = { state = it },
            onAnchorSpotifyPosition = {},
            onDisconnectLocalController = {},
            onSyncLocalState = {},
            onRecordPlayIfDue = {},
            onEmitEvent = {},
            appRemote = appRemote,
        ).also { bridge = it }
        bridge.onHostStart(context)
        bridge.warmConnection()
        runCurrent()
        start(bridge, list, at)
        report(list[at])
        return bridge
    }

    private fun TestScope.start(bridge: SpotifyPlaybackBridge, tracks: List<Track>, at: Int) {
        bridge.startQueue(
            tracks = tracks,
            startIndex = at,
            source = mockk<MusicSource>(relaxed = true),
            activityContext = ActivityContext.None,
            shuffled = false,
            preferredPlayMode = PlayMode.RepeatAll,
        )
        runCurrent()
    }

    private fun TestScope.settle() {
        runCurrent()
        advanceTimeBy(500L)
        runCurrent()
    }

    private fun TestScope.report(track: Track, paused: Boolean = false, positionMs: Long = 0L) {
        appRemote.report(
            PlayerState(
                com.spotify.protocol.types.Track(
                    Artist("Kestrel Pine", "spotify:artist:a"),
                    listOf(Artist("Kestrel Pine", "spotify:artist:a")),
                    null,
                    200_000L,
                    track.title,
                    "spotify:track:${track.id.rawId}",
                    null,
                    false,
                    false,
                ),
                paused,
                1f,
                positionMs,
                null,
                null,
            ),
        )
        runCurrent()
    }

    private fun track(rawId: String) = Track(
        id = MediaId.spotify(rawId),
        title = rawId,
        artist = "Kestrel Pine",
        artistId = null,
        album = null,
        albumId = null,
        coverArt = null,
        durationSec = 200,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )
}
