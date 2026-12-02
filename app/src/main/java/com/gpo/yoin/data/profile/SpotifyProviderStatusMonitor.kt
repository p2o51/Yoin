package com.gpo.yoin.data.profile

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.player.PlaybackEvent
import com.gpo.yoin.player.SpotifyConnectFailure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Single source of truth for whether the active Spotify backend can currently be used.
 *
 * Composes the active provider, the configured Spotify OAuth client id, profile reconnect signals,
 * and the latest non-transient App Remote connect failure into [status]. Transient transport and
 * asleep errors are ignored so a subsequent retry does not require a manual reset.
 */
class SpotifyProviderStatusMonitor(
    scope: CoroutineScope,
    activeSource: Flow<MusicSource?>,
    spotifyClientId: Flow<String>,
    reconnectReason: Flow<SpotifyProviderStatus.ReconnectReason?>,
    playbackEvents: Flow<PlaybackEvent>,
) {
    private val lastStickyFailure = MutableStateFlow<SpotifyConnectFailure?>(null)

    init {
        scope.launch {
            playbackEvents.collect { event ->
                when (event) {
                    is PlaybackEvent.SpotifyConnectError -> {
                        val failure = event.failure
                        if (failure !is SpotifyConnectFailure.TransportFailure &&
                            failure != SpotifyConnectFailure.SpotifyAsleep
                        ) {
                            lastStickyFailure.value = failure
                        }
                    }
                    is PlaybackEvent.SpotifyActionRequired -> Unit
                }
            }
        }
        scope.launch {
            spotifyClientId.collect { clientId ->
                if (clientId.isNotBlank() &&
                    lastStickyFailure.value == SpotifyConnectFailure.NoClientId
                ) {
                    lastStickyFailure.value = null
                }
            }
        }
    }

    val status: StateFlow<SpotifyProviderStatus> = combine(
        activeSource,
        spotifyClientId,
        lastStickyFailure,
        reconnectReason,
    ) { source, clientId, lastFailure, reason ->
        val isSpotify = source?.id == MediaId.PROVIDER_SPOTIFY
        when {
            !isSpotify -> SpotifyProviderStatus.Ready
            // NeedsReconnect takes precedence over client id and sticky connect failures.
            reason != null -> SpotifyProviderStatus.NeedsReconnect(reason)
            clientId.isBlank() -> SpotifyProviderStatus.NoClientId
            lastFailure == null -> SpotifyProviderStatus.Ready
            lastFailure is SpotifyConnectFailure.NoClientId -> SpotifyProviderStatus.NoClientId
            lastFailure is SpotifyConnectFailure.SpotifyAppMissing ->
                SpotifyProviderStatus.SpotifyAppMissing
            lastFailure is SpotifyConnectFailure.PremiumRequired ->
                SpotifyProviderStatus.NoPremium
            lastFailure is SpotifyConnectFailure.AuthFailure ->
                SpotifyProviderStatus.AuthFailure(lastFailure.message)
            else -> SpotifyProviderStatus.Ready
        }
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = SpotifyProviderStatus.Ready,
    )
}
