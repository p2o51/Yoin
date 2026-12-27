package com.gpo.yoin.data.profile

import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiFailure
import com.gpo.yoin.data.repository.SubsonicException
import com.gpo.yoin.data.source.spotify.SpotifyAuthConfig
import com.gpo.yoin.data.source.spotify.SpotifyAuthException
import com.gpo.yoin.shared.data.plex.PlexErrorKind
import com.gpo.yoin.shared.data.plex.PlexException
import java.io.IOException
import java.net.SocketTimeoutException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class ProfileReconnectTest {

    private fun validSpotifyCredentials(
        scopes: List<String> = SpotifyAuthConfig.REQUIRED_SCOPES.toList(),
        revoked: Boolean = false,
    ) = ProfileCredentials.Spotify(
        accessToken = "acc",
        refreshToken = "ref",
        expiresAtEpochMs = 999_999L,
        scopes = scopes,
        revoked = revoked,
    )

    private fun httpException(code: Int): HttpException =
        HttpException(Response.error<Any>(code, "err".toResponseBody("text/plain".toMediaType())))

    // ── ProfileCredentials?.needsReconnect() ──────────────────────────

    @Test
    fun should_requireReconnect_when_credentialsAreNull() {
        val missing: ProfileCredentials? = null
        assertTrue(missing.needsReconnect())
    }

    @Test
    fun should_notRequireReconnect_when_subsonicOrAppleMusicCredentialsExist() {
        val subsonic: ProfileCredentials = ProfileCredentials.Subsonic(
            serverUrl = "https://music.example.com",
            username = "alice",
            password = "secret",
        )
        val appleMusic: ProfileCredentials = ProfileCredentials.AppleMusic(
            endpoint = "https://api.music.apple.com",
            musicUserToken = "mut-123",
        )
        assertFalse(subsonic.needsReconnect())
        assertFalse(appleMusic.needsReconnect())
    }

    @Test
    fun should_requireReconnectForSpotify_when_revokedOrMissingAnyRequiredScope() {
        assertFalse(validSpotifyCredentials().needsReconnect())
        assertTrue(validSpotifyCredentials(revoked = true).needsReconnect())

        // Removing any single required scope triggers reconnect.
        for (missing in SpotifyAuthConfig.REQUIRED_SCOPES) {
            val reduced = SpotifyAuthConfig.REQUIRED_SCOPES.filterNot { it == missing }
            assertTrue(
                "Missing required scope '$missing' must require reconnect",
                validSpotifyCredentials(scopes = reduced).needsReconnect(),
            )
        }
    }

    // ── Throwable.refusesCredentials() ────────────────────────────────

    @Test
    fun should_classifySubsonicAuthErrors40To44Only_when_checkingRefusesCredentials() {
        for (code in 40..44) {
            assertTrue(
                "Subsonic code $code must refuse credentials",
                SubsonicException(code = code, message = "auth").refusesCredentials(),
            )
        }
        for (code in listOf(0, 10, 20, 30, 39, 45, 50, 70)) {
            assertFalse(
                "Subsonic code $code must not refuse credentials",
                SubsonicException(code = code, message = "other").refusesCredentials(),
            )
        }
    }

    @Test
    fun should_classifyHttp401And403Only_when_checkingRefusesCredentials() {
        assertTrue(httpException(401).refusesCredentials())
        assertTrue(httpException(403).refusesCredentials())

        for (code in listOf(400, 404, 429, 500, 502, 503)) {
            assertFalse(
                "HTTP $code must not refuse credentials",
                httpException(code).refusesCredentials(),
            )
        }
    }

    @Test
    fun should_classifySpotifyAuthRevocationAnd401Or403Only_when_checkingRefusesCredentials() {
        assertTrue(SpotifyAuthException(code = 400, message = "revoked", oauthError = "invalid_grant").refusesCredentials())
        assertTrue(SpotifyAuthException(code = 401, message = "unauthorized").refusesCredentials())
        assertTrue(SpotifyAuthException(code = 403, message = "forbidden").refusesCredentials())

        assertFalse(SpotifyAuthException(code = 400, message = "bad request", oauthError = "invalid_request").refusesCredentials())
        assertFalse(SpotifyAuthException(code = 429, message = "rate limited").refusesCredentials())
        assertFalse(SpotifyAuthException(code = 500, message = "server error").refusesCredentials())
    }

    @Test
    fun should_classifyAppleMusicUserAuthAndAccessDeniedOnly_when_checkingRefusesCredentials() {
        assertTrue(AppleMusicApiException(AppleMusicApiFailure.UserAuthorizationRequired).refusesCredentials())
        assertTrue(AppleMusicApiException(AppleMusicApiFailure.AccessDenied, status = 403).refusesCredentials())

        assertFalse(AppleMusicApiException(AppleMusicApiFailure.DeveloperTokenRequired).refusesCredentials())
        assertFalse(AppleMusicApiException(AppleMusicApiFailure.DeveloperTokenRejected, status = 401).refusesCredentials())
        assertFalse(AppleMusicApiException(AppleMusicApiFailure.RateLimited, status = 429).refusesCredentials())
        assertFalse(AppleMusicApiException(AppleMusicApiFailure.Http(500), status = 500).refusesCredentials())
    }

    @Test
    fun should_returnFalseForNetworkAndGenericErrors_when_checkingRefusesCredentials() {
        assertFalse(IOException("offline").refusesCredentials())
        assertFalse(SocketTimeoutException("timeout").refusesCredentials())
        assertFalse(IllegalStateException("unexpected").refusesCredentials())
    }

    @Test
    fun should_requireReconnectForPlex_when_plexTvEndedTheSignIn() {
        val plex = ProfileCredentials.Plex(
            accountToken = "a",
            userId = "u",
            userName = null,
            server = ProfileCredentials.Plex.Server("s", "Attic", true, "t", emptyList()),
            libraryId = "3",
            libraryTitle = "Music",
        )
        assertFalse(plex.needsReconnect())
        assertTrue(plex.copy(revoked = true).needsReconnect())
        assertTrue(PlexException(PlexErrorKind.UNAUTHORIZED, "over", httpStatus = 401).refusesCredentials())
        assertFalse(PlexException(PlexErrorKind.UNREACHABLE, "away").refusesCredentials())
    }
}
