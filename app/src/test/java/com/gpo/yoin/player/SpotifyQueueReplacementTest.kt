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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    // ---- Put right twice ----

    @Test
    fun should_playTheLastOne_when_aSongToComeIsPutRightTwice() = runTest {
        val bridge = playing(at = 0)
        val last = track("last")

        bridge.replaceInQueue(list[1].id, right)
        bridge.replaceInQueue(right.id, last)
        assertEquals(listOf(list[0], last, list[2], list[3]).map { it.id }, state.queue.map { it.id })
        report(list[1])
        settle()

        assertEquals("spotify:track:last", appRemote.played.last())
        assertFalse("spotify:track:right" in appRemote.played)
    }

    @Test
    fun should_goOnWithTheLastOne_when_thePausedSongIsPutRightTwice() = runTest {
        val bridge = playing(at = 1)
        report(list[1], paused = true)
        val last = track("last")

        bridge.replaceInQueue(list[1].id, right)
        bridge.replaceInQueue(right.id, last)
        bridge.resume()
        settle()

        assertEquals("spotify:track:last", appRemote.played.last())
        assertEquals(last.id, state.queue[1].id)
    }

    @Test
    fun should_goOnWhereItWas_when_theOldSongIsTakenBack() = runTest {
        val bridge = playing(at = 1)
        report(list[1], paused = true, positionMs = 90_000L)
        val starts = appRemote.played.size

        bridge.replaceInQueue(list[1].id, right)
        bridge.replaceInQueue(right.id, list[1])
        bridge.resume()
        settle()

        assertEquals("nothing started anew", starts, appRemote.played.size)
        assertEquals(1, appRemote.resumes)
    }

    // ---- The paused song left before its replacement was heard ----

    @Test
    fun should_playTheReplacementLater_when_theListenerLeftThePausedSong() = runTest {
        val bridge = playing(at = 1)
        report(list[1], paused = true)
        bridge.replaceInQueue(list[1].id, right)

        report(list[0])
        settle()
        assertEquals("in the list like any other", right.id, state.queue[1].id)
        report(list[0], positionMs = 90_000L)
        report(list[0], paused = true, positionMs = 90_000L)
        val starts = appRemote.played.size
        bridge.resume()
        settle()
        assertEquals("another song just goes on", starts, appRemote.played.size)
        assertEquals(1, appRemote.resumes)
    }

    @Test
    fun should_playTheReplacement_when_spotifyComesToTheOldSongAgain() = runTest {
        val bridge = playing(at = 1)
        report(list[1], paused = true)
        bridge.replaceInQueue(list[1].id, right)

        report(list[2], positionMs = 90_000L)
        report(list[1])
        settle()

        assertEquals("spotify:track:right", appRemote.played.last())
    }

    @Test
    fun should_startTheReplacement_when_theListenerGoesOnInSpotify() = runTest {
        val bridge = playing(at = 1)
        report(list[1], paused = true, positionMs = 90_000L)
        bridge.replaceInQueue(list[1].id, right)

        report(list[1], positionMs = 90_000L)
        settle()

        assertEquals("spotify:track:right", appRemote.played.last())
    }

    // ---- A list put on paused ----

    @Test
    fun should_stayPausedWhereItWas_when_theListComesBackAfterAnotherSong() = runTest {
        val bridge = playing(at = 0)
        start(bridge, listOf(right), 0)
        report(right)
        val starts = appRemote.played.size

        start(bridge, list, 1, positionMs = 120_000L, paused = true)
        settle()

        assertEquals("what was heard stops", 1, appRemote.pauses)
        assertEquals("nothing sounds", starts, appRemote.played.size)
        assertEquals(list[1].id, state.currentTrack?.id)
        assertEquals(120_000L to false, state.position to state.isPlaying)
        assertEquals(list.map { it.id }, state.queue.map { it.id })
        report(right, paused = true, positionMs = 4_000L)
        assertEquals("nor does its last word change that", list[1].id, state.currentTrack?.id)

        bridge.resume()
        settle()
        assertEquals("spotify:track:t2", appRemote.played.last())
        report(list[1])
        settle()
        assertEquals(listOf(120_000L), appRemote.seeks)
        assertEquals(1, state.currentIndex)
        assertTrue(state.isPlaying)
    }

    @Test
    fun should_pauseTheSongStillStarting_when_theListComesBackPaused() = runTest {
        val bridge = playing(at = 0)
        start(bridge, listOf(right), 0)

        start(bridge, list, 1, positionMs = 1_000L, paused = true)
        report(right)
        settle()

        assertEquals(1, appRemote.pauses)
        assertEquals(list[1].id, state.currentTrack?.id)
        assertFalse(state.isPlaying)
    }

    @Test
    fun should_changeTheHeldList_when_itIsEditedBeforeItGoesOn() = runTest {
        val bridge = playing(at = 0)
        report(list[0], paused = true)
        start(bridge, list, 1, positionMs = 60_000L, paused = true)

        bridge.seekTo(30_000L)
        assertEquals(30_000L, state.position)
        bridge.replaceInQueue(list[2].id, right)
        assertEquals(30_000L, state.position)
        assertEquals(right.id, state.queue[2].id)
        bridge.skipNext()
        settle()
        assertEquals("spotify:track:right", appRemote.played.last())
        report(right)
        settle()
        assertEquals("from its beginning", emptyList<Long>(), appRemote.seeks)
    }

    @Test
    fun should_followSpotify_when_theListenerPlaysSomethingThereInstead() = runTest {
        val bridge = playing(at = 0)
        report(list[0], paused = true)
        start(bridge, list, 1, positionMs = 60_000L, paused = true)

        report(track("theirs"))
        settle()

        assertEquals("theirs", state.currentTrack?.id?.rawId)
        assertTrue(state.isPlaying)
        bridge.pause()
        settle()
        assertEquals(1, appRemote.pauses)
    }

    @Test
    fun should_goOnFromWhereItIs_when_theSongHeardIsTaken() = runTest {
        val bridge = playing(at = 0)

        start(bridge, list, 2, positionMs = 45_000L)
        report(list[2])
        settle()

        assertEquals("spotify:track:t3", appRemote.played.last())
        assertEquals(listOf(45_000L), appRemote.seeks)
    }

    private fun TestScope.start(bridge: SpotifyPlaybackBridge, tracks: List<Track>, at: Int, positionMs: Long = 0L, paused: Boolean = false) {
        bridge.startQueue(
            tracks = tracks,
            startIndex = at,
            source = mockk<MusicSource>(relaxed = true),
            activityContext = ActivityContext.None,
            shuffled = false,
            preferredPlayMode = PlayMode.RepeatAll,
            startPositionMs = positionMs,
            startPaused = paused,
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
