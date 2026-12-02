package com.gpo.yoin.data.profile

import app.cash.turbine.test
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.player.PlaybackEvent
import com.gpo.yoin.player.SpotifyConnectFailure
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpotifyProviderStatusMonitorTest {

    private fun fakeSource(providerId: String): MusicSource = mockk {
        every { id } returns providerId
    }

    @Test
    fun should_reportReady_when_activeSourceIsNotSpotify() = runTest(UnconfinedTestDispatcher()) {
        val activeSource = MutableStateFlow<MusicSource?>(fakeSource(MediaId.PROVIDER_SUBSONIC))
        val clientId = MutableStateFlow("")
        val reconnectReason = MutableStateFlow<SpotifyProviderStatus.ReconnectReason?>(
            SpotifyProviderStatus.ReconnectReason.CredentialsRevoked,
        )
        val events = MutableSharedFlow<PlaybackEvent>(extraBufferCapacity = 4)

        val monitor = SpotifyProviderStatusMonitor(
            scope = backgroundScope,
            activeSource = activeSource,
            spotifyClientId = clientId,
            reconnectReason = reconnectReason,
            playbackEvents = events,
        )

        monitor.status.test {
            assertEquals(SpotifyProviderStatus.Ready, awaitItem())

            events.emit(
                PlaybackEvent.SpotifyConnectError(
                    failure = SpotifyConnectFailure.PremiumRequired,
                    message = "premium",
                ),
            )
            expectNoEvents()
        }
    }

    @Test
    fun should_transitionFromNoClientIdToReady_when_clientIdBecomesPresent() =
        runTest(UnconfinedTestDispatcher()) {
            val activeSource = MutableStateFlow<MusicSource?>(fakeSource(MediaId.PROVIDER_SPOTIFY))
            val clientId = MutableStateFlow("")
            val reconnectReason = MutableStateFlow<SpotifyProviderStatus.ReconnectReason?>(null)
            val events = MutableSharedFlow<PlaybackEvent>(extraBufferCapacity = 4)

            val monitor = SpotifyProviderStatusMonitor(
                scope = backgroundScope,
                activeSource = activeSource,
                spotifyClientId = clientId,
                reconnectReason = reconnectReason,
                playbackEvents = events,
            )

            monitor.status.test {
                assertEquals(SpotifyProviderStatus.NoClientId, awaitItem())

                // Sticky NoClientId error must also clear once a non-blank client id arrives.
                events.emit(
                    PlaybackEvent.SpotifyConnectError(
                        failure = SpotifyConnectFailure.NoClientId,
                        message = "missing",
                    ),
                )
                expectNoEvents()

                clientId.value = "spotify-client-id"
                assertEquals(SpotifyProviderStatus.Ready, awaitItem())
            }
        }

    @Test
    fun should_mapStickyFailuresAndIgnoreTransientEvents_when_playbackEventsArrive() =
        runTest(UnconfinedTestDispatcher()) {
            val activeSource = MutableStateFlow<MusicSource?>(fakeSource(MediaId.PROVIDER_SPOTIFY))
            val clientId = MutableStateFlow("spotify-client-id")
            val reconnectReason = MutableStateFlow<SpotifyProviderStatus.ReconnectReason?>(null)
            val events = MutableSharedFlow<PlaybackEvent>(extraBufferCapacity = 8)

            val monitor = SpotifyProviderStatusMonitor(
                scope = backgroundScope,
                activeSource = activeSource,
                spotifyClientId = clientId,
                reconnectReason = reconnectReason,
                playbackEvents = events,
            )

            monitor.status.test {
                assertEquals(SpotifyProviderStatus.Ready, awaitItem())

                // Transient transport / asleep errors and action-required notices do not stick.
                events.emit(
                    PlaybackEvent.SpotifyConnectError(
                        failure = SpotifyConnectFailure.TransportFailure("timeout"),
                        message = "timeout",
                    ),
                )
                events.emit(
                    PlaybackEvent.SpotifyConnectError(
                        failure = SpotifyConnectFailure.SpotifyAsleep,
                        message = "asleep",
                    ),
                )
                events.emit(
                    PlaybackEvent.SpotifyActionRequired(
                        failure = SpotifyConnectFailure.AuthFailure("scope"),
                        message = "scope",
                    ),
                )
                expectNoEvents()

                events.emit(
                    PlaybackEvent.SpotifyConnectError(
                        failure = SpotifyConnectFailure.SpotifyAppMissing,
                        message = "missing app",
                    ),
                )
                assertEquals(SpotifyProviderStatus.SpotifyAppMissing, awaitItem())

                events.emit(
                    PlaybackEvent.SpotifyConnectError(
                        failure = SpotifyConnectFailure.PremiumRequired,
                        message = "premium",
                    ),
                )
                assertEquals(SpotifyProviderStatus.NoPremium, awaitItem())

                events.emit(
                    PlaybackEvent.SpotifyConnectError(
                        failure = SpotifyConnectFailure.AuthFailure("not signed in"),
                        message = "not signed in",
                    ),
                )
                assertEquals(SpotifyProviderStatus.AuthFailure("not signed in"), awaitItem())

                // A later transient failure must not erase the sticky AuthFailure.
                events.emit(
                    PlaybackEvent.SpotifyConnectError(
                        failure = SpotifyConnectFailure.TransportFailure("network lost"),
                        message = "network lost",
                    ),
                )
                expectNoEvents()
            }
        }

    @Test
    fun should_prioritizeNeedsReconnectAndRecover_when_reconnectReasonClears() =
        runTest(UnconfinedTestDispatcher()) {
            val activeSource = MutableStateFlow<MusicSource?>(fakeSource(MediaId.PROVIDER_SPOTIFY))
            val clientId = MutableStateFlow("")
            val reconnectReason = MutableStateFlow<SpotifyProviderStatus.ReconnectReason?>(null)
            val events = MutableSharedFlow<PlaybackEvent>(extraBufferCapacity = 4)

            val monitor = SpotifyProviderStatusMonitor(
                scope = backgroundScope,
                activeSource = activeSource,
                spotifyClientId = clientId,
                reconnectReason = reconnectReason,
                playbackEvents = events,
            )

            monitor.status.test {
                assertEquals(SpotifyProviderStatus.NoClientId, awaitItem())

                // NeedsReconnect takes priority over blank client id.
                reconnectReason.value = SpotifyProviderStatus.ReconnectReason.CredentialsRevoked
                assertEquals(
                    SpotifyProviderStatus.NeedsReconnect(
                        SpotifyProviderStatus.ReconnectReason.CredentialsRevoked,
                    ),
                    awaitItem(),
                )

                // Fixing client id while reconnect is pending keeps NeedsReconnect active.
                clientId.value = "spotify-client-id"
                expectNoEvents()

                // Clearing reconnect reason returns to Ready.
                reconnectReason.value = null
                assertEquals(SpotifyProviderStatus.Ready, awaitItem())

                // BackupRestored also overrides a sticky AuthFailure until cleared.
                events.emit(
                    PlaybackEvent.SpotifyConnectError(
                        failure = SpotifyConnectFailure.AuthFailure("revoked"),
                        message = "revoked",
                    ),
                )
                assertEquals(SpotifyProviderStatus.AuthFailure("revoked"), awaitItem())

                reconnectReason.value = SpotifyProviderStatus.ReconnectReason.BackupRestored
                assertEquals(
                    SpotifyProviderStatus.NeedsReconnect(
                        SpotifyProviderStatus.ReconnectReason.BackupRestored,
                    ),
                    awaitItem(),
                )

                reconnectReason.value = null
                assertEquals(SpotifyProviderStatus.AuthFailure("revoked"), awaitItem())
            }
        }
}
