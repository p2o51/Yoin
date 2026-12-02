package com.gpo.yoin.player

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.spotify.SpotifyConnectState
import com.spotify.android.appremote.api.error.SpotifyDisconnectedException
import com.spotify.android.appremote.api.error.UserNotAuthorizedException
import com.spotify.protocol.types.PlayerState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Unit tests for [SpotifyUnreachableWatch] grace timers, backoff retries, and held-start settlement. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SpotifyUnreachableWatchTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private class Harness(scope: TestScope, private val context: Context) {
        var connected = false
        var host: Context? = context
        var pendingOps = 1
        var pendingStart: SpotifyPendingStart? = SpotifyPendingStart(sampleTrack("t1"))
        var snapshot = SpotifyRemoteSnapshot(connectionPhase = ConnectionPhase.Connecting)
        var connectState: SpotifyConnectState? = null
        var openable = true
        var launchAttempts = 0
        var connectCalls = 0
        var disconnectForRetryCalls = 0
        var cancelConnectCalls = 0
        var droppedStarts = 0
        val startedElsewhere = mutableListOf<SpotifyConnectState>()
        val publishedErrors = mutableListOf<Pair<SpotifyConnectFailure, String>>()

        val watch = SpotifyUnreachableWatch(
            applicationContext = context,
            scope = scope,
            spotifyLaunchIntent = {
                if (openable) {
                    launchAttempts++
                    Intent(Intent.ACTION_MAIN).setPackage("com.spotify.music")
                } else {
                    null
                }
            },
            isConnected = { connected },
            hostContext = { host },
            pendingOperationCount = { pendingOps },
            pendingStart = { pendingStart },
            lastSnapshot = { snapshot },
            readConnectState = { connectState },
            onStartOnOtherDevice = { startedElsewhere += it },
            onPublishError = { failure, message ->
                snapshot = snapshot.copy(
                    connectionPhase = ConnectionPhase.Error,
                    connectionFailure = failure,
                    connectionErrorMessage = message,
                )
                publishedErrors += failure to message
            },
            onDropHeldStart = {
                pendingOps = 0
                pendingStart = null
                droppedStarts++
            },
            onCancelConnect = { cancelConnectCalls++ },
            onDisconnectForRetry = { disconnectForRetryCalls++ },
            onConnectIfPossible = { connectCalls++ },
        )
    }

    @Test
    fun should_growExponentiallyAndCapAt3200Ms_when_computingHeldRetryDelay() {
        assertEquals(800L, heldRetryDelay(0))
        assertEquals(1_600L, heldRetryDelay(1))
        assertEquals(3_200L, heldRetryDelay(2))
        assertEquals(3_200L, heldRetryDelay(3))
        assertEquals(3_200L, heldRetryDelay(13))
    }

    @Test
    fun should_reportUnreachableAfterStandardTimeout_when_notWakingSpotify() = runTest {
        val h = Harness(this, context)

        h.watch.armUnreachableWatch()
        advanceTimeBy(SPOTIFY_UNREACHABLE_AFTER_MS - 1)
        runCurrent()
        assertFalse(h.watch.parked)
        assertTrue(h.publishedErrors.isEmpty())

        advanceTimeBy(1)
        runCurrent()

        assertTrue(h.watch.parked)
        assertEquals(1, h.launchAttempts)
        assertEquals(1, h.cancelConnectCalls)
        assertEquals(SpotifyConnectFailure.SpotifyAsleep, h.publishedErrors.single().first)
        h.watch.onDisconnect()
    }

    @Test
    fun should_grantWakeGraceTimeout_when_spotifyWasJustOpened() = runTest {
        val h = Harness(this, context)
        assertTrue(h.watch.openSpotify())
        assertTrue(h.watch.wakingSpotify)

        h.watch.armUnreachableWatch()
        advanceTimeBy(SPOTIFY_UNREACHABLE_AFTER_MS + 1_000L)
        runCurrent()
        assertFalse(h.watch.parked)

        advanceTimeBy(SPOTIFY_WAKE_GRACE_MS)
        runCurrent()

        assertTrue(h.watch.parked)
        // Auto-open is skipped when already waking so Yoin doesn't bounce back to Spotify again.
        assertEquals(1, h.launchAttempts)
        assertEquals(SpotifyConnectFailure.SpotifyAsleep, h.publishedErrors.single().first)
        h.watch.onDisconnect()
    }

    @Test
    fun should_handOffToOtherDeviceInsteadOfParking_when_spotifyPlaysElsewhere() = runTest {
        val h = Harness(this, context)
        val elsewhere = SpotifyConnectState(
            deviceId = "speaker-1",
            deviceName = "Living Room",
            isThisDevice = false,
            isPlaying = true,
            track = sampleTrack("other"),
            progressMs = 1_000L,
            shuffle = false,
            repeatState = "off",
        )
        h.connectState = elsewhere

        h.watch.reportUnreachable()
        runCurrent()

        assertFalse(h.watch.parked)
        assertEquals(listOf(elsewhere), h.startedElsewhere)
        assertTrue(h.publishedErrors.isEmpty())
        assertEquals(0, h.launchAttempts)
        h.watch.onDisconnect()
    }

    @Test
    fun should_capHeldRetriesAtMax_when_spotifyStaysUnreachable() = runTest {
        val h = Harness(this, context)
        h.openable = false

        h.watch.reportUnreachable()
        runCurrent()
        // Simulate each scheduled connect failing and triggering the next backoff retry.
        repeat(SPOTIFY_HELD_RETRY_MAX + 5) {
            advanceTimeBy(5_000L)
            runCurrent()
            h.watch.scheduleHeldRetry()
        }
        advanceTimeBy(60_000L)
        runCurrent()

        assertEquals(SPOTIFY_HELD_RETRY_MAX, h.connectCalls)
        h.watch.onDisconnect()
    }

    @Test
    fun should_keepHeldStart_when_spotifyWasOpenedAndIsPausedOnReconnect() = runTest {
        val h = Harness(this, context)
        val fake = FakeAppRemote().apply {
            initialState = PlayerState(null, true, 1f, 0L, null, null)
        }
        h.watch.reportUnreachable()
        runCurrent()
        assertTrue(h.watch.parked)

        h.watch.settleHeldStart(fake.remote)

        assertFalse(h.watch.parked)
        assertEquals(0, h.droppedStarts)
        h.watch.onDisconnect()
    }

    @Test
    fun should_dropHeldStart_when_spotifyIsAlreadyPlayingOnReconnect() = runTest {
        val h = Harness(this, context)
        val fake = FakeAppRemote().apply {
            initialState = PlayerState(null, false, 1f, 0L, null, null)
        }
        h.watch.reportUnreachable()
        runCurrent()

        h.watch.settleHeldStart(fake.remote)

        assertFalse(h.watch.parked)
        assertEquals(1, h.droppedStarts)
        h.watch.onDisconnect()
    }

    @Test
    fun should_dropHeldStart_when_spotifyWasNotOpenedForStart() = runTest {
        val h = Harness(this, context)
        h.openable = false
        val fake = FakeAppRemote().apply {
            initialState = PlayerState(null, true, 1f, 0L, null, null)
        }
        h.watch.reportUnreachable()
        runCurrent()

        h.watch.settleHeldStart(fake.remote)

        assertFalse(h.watch.parked)
        assertEquals(1, h.droppedStarts)
        h.watch.onDisconnect()
    }

    @Test
    fun should_retryOnceAndThenExhaust_when_coldStartAuthAndTransportFail() = runTest {
        val h = Harness(this, context)
        val authError = UserNotAuthorizedException("auth", null)
        val authFailure = SpotifyConnectFailure.AuthFailure("auth")

        assertTrue(
            h.watch.tryRecoverError(
                error = authError,
                failure = authFailure,
                userStart = false,
                duringConnect = true,
                wantsConnection = true,
            ),
        )
        advanceTimeBy(SpotifyUnreachableWatch.COLD_START_AUTH_RETRY_DELAY_MS)
        runCurrent()
        assertEquals(1, h.connectCalls)
        assertEquals(1, h.disconnectForRetryCalls)

        // Second cold-start auth error exhausts the one-shot budget.
        assertFalse(
            h.watch.tryRecoverError(
                error = authError,
                failure = authFailure,
                userStart = false,
                duringConnect = true,
                wantsConnection = true,
            ),
        )

        // Transport one-shot budget recovers once before falling through to unreachable handling.
        val disconnectError = SpotifyDisconnectedException()
        val transportFailure = SpotifyConnectFailure.TransportFailure("lost")
        assertTrue(
            h.watch.tryRecoverError(
                error = disconnectError,
                failure = transportFailure,
                userStart = false,
                duringConnect = true,
                wantsConnection = true,
            ),
        )
        advanceTimeBy(SpotifyUnreachableWatch.TRANSPORT_RETRY_DELAY_MS)
        runCurrent()
        assertEquals(2, h.connectCalls)

        // Refilled on host stop.
        h.watch.onHostStop()
        assertTrue(
            h.watch.tryRecoverError(
                error = authError,
                failure = authFailure,
                userStart = false,
                duringConnect = true,
                wantsConnection = true,
            ),
        )
        h.watch.onDisconnect()
    }

    @Test
    fun should_retryClientIdBootstrapOncePerSession_when_clientIdIsBlank() = runTest {
        val h = Harness(this, context)

        assertTrue(h.watch.tryClientIdBootstrapRetry(wantsConnection = true))
        assertFalse(h.watch.tryClientIdBootstrapRetry(wantsConnection = true))
        advanceTimeBy(SpotifyUnreachableWatch.CLIENT_ID_BOOTSTRAP_GRACE_MS)
        runCurrent()
        assertEquals(1, h.connectCalls)

        h.watch.onClientIdPresent()
        assertTrue(h.watch.tryClientIdBootstrapRetry(wantsConnection = true))
        h.watch.onDisconnect()
    }

    companion object {
        private fun sampleTrack(rawId: String) = Track(
            id = MediaId.spotify(rawId),
            title = rawId,
            artist = "Artist",
            artistId = null,
            album = "Album",
            albumId = null,
            coverArt = null,
            durationSec = 180,
            trackNumber = null,
            year = null,
            genre = null,
            userRating = null,
        )
    }
}
