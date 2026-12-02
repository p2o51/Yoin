package com.gpo.yoin.player

import android.content.res.Resources
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.spotify.SpotifyAuthException
import com.spotify.android.appremote.api.error.AuthenticationFailedException
import com.spotify.android.appremote.api.error.CouldNotFindSpotifyApp
import com.spotify.android.appremote.api.error.NotLoggedInException
import com.spotify.android.appremote.api.error.OfflineModeException
import com.spotify.android.appremote.api.error.SpotifyDisconnectedException
import com.spotify.android.appremote.api.error.SpotifyRemoteServiceException
import com.spotify.android.appremote.api.error.UnsupportedFeatureVersionException
import com.spotify.android.appremote.api.error.UserNotAuthorizedException
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyTypedFailureMappingTest {

    private val resources: Resources = mockk<Resources>().also { res ->
        every { res.getString(R.string.player_spotify_no_client_id) } returns "No client ID"
        every { res.getString(R.string.player_spotify_app_missing) } returns "App missing"
        every { res.getString(R.string.player_spotify_premium_required) } returns "Premium required"
        every { res.getString(R.string.player_spotify_auth_failed) } returns "Auth failed"
        every { res.getString(R.string.player_spotify_connection_lost) } returns "Connection lost"
        every { res.getString(R.string.player_spotify_asleep) } returns "Spotify asleep"
        every { res.getString(R.string.player_spotify_log_in) } returns "Log in to Spotify"
        every { res.getString(R.string.player_spotify_auth_reconnect) } returns "Reconnect Spotify"
        every { res.getString(R.string.player_spotify_offline) } returns "Spotify offline"
        every { res.getString(R.string.player_spotify_update_app) } returns "Update Spotify"
        every { res.getString(R.string.player_spotify_disconnected) } returns "Spotify disconnected"
        every { res.getString(R.string.player_spotify_unavailable) } returns "Spotify unavailable"
        every { res.getString(R.string.player_spotify_needs_permission) } returns "Needs permission"
        every { res.getString(R.string.player_spotify_needs_authorization) } returns "Needs authorization"
        every { res.getString(R.string.player_spotify_track_only_fallback) } returns "Track-only fallback"
    }

    @Test
    fun authorization_prompt_maps_to_auth_failure_with_user_actionable_copy() {
        val failure = userNotAuthorizedFailure(
            """{"message":"Explicit user authorization is required to use Spotify. The user has to complete the auth-flow to allow the app to use Spotify on their behalf"}""",
        )

        assertTrue(failure is SpotifyConnectFailure.AuthFailure)
        assertEquals(
            "Spotify needs permission in the Spotify app. Open Spotify, approve access if prompted, and try again.",
            failure.userMessage(),
        )
    }

    @Test
    fun premium_message_maps_to_premium_required() {
        val failure = userNotAuthorizedFailure(
            """{"message":"Spotify Premium is required for this operation"}""",
        )

        assertEquals(SpotifyConnectFailure.PremiumRequired, failure)
        assertEquals(
            "Spotify Premium is required for in-app playback.",
            failure.userMessage(),
        )
    }

    @Test
    fun should_provideFallbackUserMessages_when_resourcesAreAbsent() {
        assertTrue(SpotifyConnectFailure.NoClientId.userMessage().contains("Client ID"))
        assertTrue(SpotifyConnectFailure.SpotifyAppMissing.userMessage().contains("Spotify"))
        assertTrue(SpotifyConnectFailure.SpotifyAsleep.userMessage().contains("Spotify"))
        assertEquals("Custom auth", SpotifyConnectFailure.AuthFailure("Custom auth").userMessage())
        assertTrue(SpotifyConnectFailure.AuthFailure("   ").userMessage().contains("authorization"))
        assertEquals("Custom transport", SpotifyConnectFailure.TransportFailure("Custom transport").userMessage())
        assertTrue(SpotifyConnectFailure.TransportFailure("").userMessage().contains("connection"))
    }

    @Test
    fun should_resolveLocalizedUserMessages_when_resourcesAreProvided() {
        assertEquals("No client ID", SpotifyConnectFailure.NoClientId.userMessage(resources))
        assertEquals("App missing", SpotifyConnectFailure.SpotifyAppMissing.userMessage(resources))
        assertEquals("Premium required", SpotifyConnectFailure.PremiumRequired.userMessage(resources))
        assertEquals("Auth failed", SpotifyConnectFailure.AuthFailure("").userMessage(resources))
        assertEquals("Connection lost", SpotifyConnectFailure.TransportFailure(" ").userMessage(resources))
        assertEquals("Spotify asleep", SpotifyConnectFailure.SpotifyAsleep.userMessage(resources))
    }

    @Test
    fun should_mapEachAppRemoteExceptionKind_when_classifyingTypedFailures() {
        assertEquals(
            SpotifyConnectFailure.SpotifyAppMissing,
            failureFor(CouldNotFindSpotifyApp(), resources),
        )
        assertEquals(
            SpotifyConnectFailure.PremiumRequired,
            failureFor(UserNotAuthorizedException("Spotify Premium required", null), resources),
        )
        assertEquals(
            SpotifyConnectFailure.AuthFailure("Needs permission"),
            failureFor(UserNotAuthorizedException("Please authorize access", null), resources),
        )
        assertEquals(
            SpotifyConnectFailure.AuthFailure("Needs authorization"),
            failureFor(UserNotAuthorizedException(null, null), resources),
        )
        assertEquals(
            SpotifyConnectFailure.AuthFailure("Log in to Spotify"),
            failureFor(NotLoggedInException("logged out", null), resources),
        )
        assertEquals(
            SpotifyConnectFailure.AuthFailure("Reconnect Spotify"),
            failureFor(AuthenticationFailedException("bad token", null), resources),
        )
        assertEquals(
            SpotifyConnectFailure.TransportFailure("Spotify offline"),
            failureFor(OfflineModeException("offline", null), resources),
        )
        assertEquals(
            SpotifyConnectFailure.TransportFailure("Update Spotify"),
            failureFor(UnsupportedFeatureVersionException("old version", null), resources),
        )
        assertEquals(
            SpotifyConnectFailure.TransportFailure("Spotify disconnected"),
            failureFor(SpotifyDisconnectedException(), resources),
        )
        assertEquals(
            SpotifyConnectFailure.TransportFailure("ipc died"),
            failureFor(SpotifyRemoteServiceException("ipc died", null), resources),
        )
        assertEquals(
            SpotifyConnectFailure.TransportFailure("Spotify unavailable"),
            failureFor(RuntimeException(), resources),
        )
    }

    @Test
    fun should_distinguishUnreachableFromExplicitTransportErrors_when_checkingReachability() {
        assertTrue(isUnreachableError(SpotifyDisconnectedException(), resources))
        assertTrue(isUnreachableError(SpotifyRemoteServiceException("timeout", null), resources))
        assertFalse(isUnreachableError(OfflineModeException("offline", null), resources))
        assertFalse(isUnreachableError(UnsupportedFeatureVersionException("old", null), resources))
        assertFalse(isUnreachableError(CouldNotFindSpotifyApp(), resources))
        assertFalse(isUnreachableError(NotLoggedInException("logged out", null), resources))
    }

    @Test
    fun should_mapUnauthorizedAndForbiddenWebErrorsOnly_when_checkingContextPlaybackAction() {
        assertEquals(
            SpotifyConnectFailure.AuthFailure("Track-only fallback"),
            contextPlaybackActionFailure(SpotifyAuthException(401, "unauthorized"), resources),
        )
        assertEquals(
            SpotifyConnectFailure.AuthFailure("Track-only fallback"),
            contextPlaybackActionFailure(SpotifyAuthException(403, "forbidden"), resources),
        )
        assertNull(contextPlaybackActionFailure(SpotifyAuthException(503, "unavailable"), resources))
        assertNull(contextPlaybackActionFailure(IllegalStateException("no device"), resources))
    }

    @Test
    fun should_convertProtocolImageUriAndPassThroughHttps_when_resolvingArtwork() {
        assertEquals(
            "https://i.scdn.co/image/ab67616d0000b2731234",
            spotifyImageUrlFromProtocolUri("spotify:image:ab67616d0000b2731234"),
        )
        assertEquals(
            "https://cdn.example/cover.jpg",
            spotifyImageUrlFromProtocolUri("  https://cdn.example/cover.jpg  "),
        )
        assertNull(spotifyImageUrlFromProtocolUri("   "))
        assertNull(spotifyImageUrlFromProtocolUri("spotify:image:"))
    }

    @Test
    fun should_preserveCurrentOrPendingTrackAppropriately_when_buildingErrorSnapshot() {
        val pending = spotifyTrack("p1")
        val current = spotifyTrack("c1")

        val beforeFirstFrame = buildErrorSnapshot(
            lastSnapshot = SpotifyRemoteSnapshot(
                pendingTrack = pending,
                queue = listOf(pending),
                currentIndex = 0,
                observedPlayerState = false,
            ),
            failure = SpotifyConnectFailure.NoClientId,
            message = "No client ID",
        )
        assertNull(beforeFirstFrame.currentTrack)
        assertEquals(pending, beforeFirstFrame.pendingTrack)
        assertEquals(ConnectionPhase.Error, beforeFirstFrame.connectionPhase)
        assertEquals(SpotifyConnectFailure.NoClientId, beforeFirstFrame.connectionFailure)

        val afterFirstFrame = buildErrorSnapshot(
            lastSnapshot = SpotifyRemoteSnapshot(
                currentTrack = current,
                isPlaying = true,
                observedPlayerState = true,
            ),
            failure = SpotifyConnectFailure.TransportFailure("lost"),
            message = "lost",
        )
        assertEquals(current, afterFirstFrame.currentTrack)
        assertEquals(ConnectionPhase.Error, afterFirstFrame.connectionPhase)
        assertTrue(afterFirstFrame.observedPlayerState)
    }

    @Test
    fun should_formatSpotifyUriAndRejectNonSpotifyTrack_when_buildingTrackUri() {
        assertEquals("spotify:track:abc123", spotifyTrack("abc123").spotifyUri())
        val nonSpotify = spotifyTrack("s1").copy(id = MediaId.subsonic("s1"))
        val failure = runCatching { nonSpotify.spotifyUri() }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    private fun spotifyTrack(rawId: String) = Track(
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
