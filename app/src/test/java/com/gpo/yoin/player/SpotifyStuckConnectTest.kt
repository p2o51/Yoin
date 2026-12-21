package com.gpo.yoin.player

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.testutil.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Connects Spotify never answers (2026-12-20: a Pixel 11 Pro stuck on "can't reach Spotify"
 * while Spotify played, two binds leaked on its service, until Yoin was force-stopped): each
 * given-up attempt is torn down, a run of them resets App Remote, and coming back to Yoin or
 * opening Spotify from the hint connects afresh instead of waiting on the retry loop.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SpotifyStuckConnectTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val appRemote = FakeAppRemote(answers = false)
    private val players = mutableListOf<SpotifyAppRemotePlayer>()

    private fun playerTest(body: suspend TestScope.() -> Unit) = runTest {
        try {
            body()
        } finally {
            players.forEach { it.disconnect(resetState = true) }
        }
    }

    @Test
    fun should_tearDownTheAttempt_when_spotifyDoesntAnswerItInTime() = playerTest {
        val player = hostedPlayer()
        player.warmConnection()
        runCurrent()
        assertEquals(1, appRemote.connects)
        assertEquals(0, appRemote.aborted)

        advanceTimeBy(SPOTIFY_CONNECT_ATTEMPT_TIMEOUT_MS + 1)
        runCurrent()

        assertEquals(1, appRemote.connects)
        assertEquals(1, appRemote.aborted)
    }

    @Test
    fun should_resetAppRemote_when_connectsTimeOutThreeTimesInARow() = playerTest {
        val player = hostedPlayer()
        player.warmConnection()
        runCurrent()

        // Resets seen once n attempts have timed out (each timed-out attempt is aborted once).
        val resetsAfter = mutableMapOf<Int, Int>()
        repeat(600) {
            advanceTimeBy(100)
            runCurrent()
            resetsAfter[appRemote.aborted] = appRemote.resets
        }

        assertEquals(0, resetsAfter[SPOTIFY_CONNECT_TIMEOUTS_BEFORE_RESET - 1])
        assertEquals(1, resetsAfter[SPOTIFY_CONNECT_TIMEOUTS_BEFORE_RESET])
    }

    @Test
    fun should_countTimeoutsAfresh_when_aConnectGetsThroughInBetween() = playerTest {
        val player = hostedPlayer()
        player.warmConnection()
        runCurrent()
        timeOut(SPOTIFY_CONNECT_TIMEOUTS_BEFORE_RESET - 1)

        // Spotify answers once, then goes quiet again.
        player.onHostStop()
        runCurrent()
        appRemote.answers = true
        player.onHostStart(context)
        runCurrent()
        player.onHostStop()
        runCurrent()
        appRemote.answers = false
        val resets = appRemote.resets
        player.onHostStart(context)
        runCurrent()
        timeOut(SPOTIFY_CONNECT_TIMEOUTS_BEFORE_RESET - 1)

        assertEquals(resets, appRemote.resets)
    }

    @Test
    fun should_connectAfresh_when_yoinComesBackAfterConnectsTimedOut() = playerTest {
        val player = hostedPlayer()
        player.warmConnection()
        runCurrent()
        timeOut(1)
        player.onHostStop()
        runCurrent()
        val connects = appRemote.connects
        val resets = appRemote.resets
        appRemote.answers = true

        player.onHostStart(context)
        runCurrent()

        assertEquals(connects + 1, appRemote.connects)
        assertEquals(resets + 1, appRemote.resets)
        assertTrue("subscribed to Spotify's state", appRemote.playerStates.isNotEmpty())
    }

    @Test
    fun should_connectAfresh_when_theHintsOpenSpotifyIsTappedWhileAConnectHangs() = playerTest {
        val player = hostedPlayer()
        tap(player)
        advanceTimeBy(SPOTIFY_UNREACHABLE_AFTER_MS + 500)
        runCurrent()
        // The held start's first retry is now waiting on a Spotify that doesn't answer.
        advanceTimeBy(heldRetryDelay(0) + 100)
        runCurrent()
        val connects = appRemote.connects
        val aborted = appRemote.aborted
        val resets = appRemote.resets

        assertTrue(player.openSpotify())
        runCurrent()

        assertEquals("the hanging attempt is torn down", aborted + 1, appRemote.aborted)
        assertEquals(resets + 1, appRemote.resets)
        assertEquals("a new attempt starts at once", connects + 1, appRemote.connects)
    }

    /** Lets [count] more silent attempts hit [SPOTIFY_CONNECT_ATTEMPT_TIMEOUT_MS]. */
    private fun TestScope.timeOut(count: Int) {
        val target = appRemote.aborted + count
        var waited = 0L
        while (appRemote.aborted < target && waited < 60_000L) {
            advanceTimeBy(100)
            runCurrent()
            waited += 100
        }
        assertEquals(target, appRemote.aborted)
    }

    private fun TestScope.tap(player: SpotifyAppRemotePlayer) {
        player.playQueue(listOf(song), startIndex = 0)
        runCurrent()
    }

    private fun hostedPlayer(): SpotifyAppRemotePlayer = SpotifyAppRemotePlayer(
        applicationContext = context,
        clientIdProvider = { "client-id" },
        onSnapshot = {},
        appRemote = appRemote,
        spotifyLaunchIntent = { Intent(Intent.ACTION_MAIN).setPackage("com.spotify.music") },
    ).also {
        players += it
        it.onHostStart(context)
    }

    private val song = Track(
        id = MediaId.spotify("t1"),
        title = "t1",
        artist = null,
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
