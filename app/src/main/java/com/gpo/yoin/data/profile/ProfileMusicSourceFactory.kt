package com.gpo.yoin.data.profile

import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.ProfileDao
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.remote.ServerCredentials
import com.gpo.yoin.data.remote.SubsonicApiFactory
import com.gpo.yoin.data.remote.applemusic.AppleMusicDeveloperTokenProvider
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.applemusic.AppleMusicNameRegion
import com.gpo.yoin.data.source.applemusic.AppleMusicSource
import com.gpo.yoin.data.source.plex.PlexMusicSource
import com.gpo.yoin.data.source.plex.PlexSessions
import com.gpo.yoin.data.source.spotify.SpotifyApiClient
import com.gpo.yoin.data.source.spotify.SpotifyAuthService
import com.gpo.yoin.data.source.spotify.SpotifyElsewhere
import com.gpo.yoin.data.source.spotify.SpotifyMusicSource
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitGate
import com.gpo.yoin.data.source.spotify.pickSpotifyElsewhere
import com.gpo.yoin.data.source.spotify.toElsewhere
import com.gpo.yoin.data.source.subsonic.SubsonicMusicSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient

/**
 * Instantiates provider-specific [MusicSource] implementations from decoded [ProfileCredentials],
 * runs retry ping checks, and peeks inactive Spotify accounts via Web API without waking App Remote.
 */
internal class ProfileMusicSourceFactory(
    private val scope: CoroutineScope,
    private val spotifyClientIdProvider: () -> String,
    private val spotifyHttpClientProvider: () -> OkHttpClient,
    private val subsonicBaseHttpClientProvider: () -> OkHttpClient,
    private val spotifyRateLimitGate: SpotifyRateLimitGate?,
    private val appleMusicNameRegion: (profileId: String) -> AppleMusicNameRegion,
    private val appleMusicTokens: (endpoint: String) -> AppleMusicDeveloperTokenProvider,
    private val plexSessions: () -> PlexSessions,
    private val onPersistCredentialsSilently: suspend (id: String, credentials: ProfileCredentials) -> Unit,
    private val onMarkSpotifyRevoked: suspend (id: String) -> Unit,
) {
    fun build(profile: Profile, credentials: ProfileCredentials): MusicSource = when (credentials) {
        is ProfileCredentials.AppleMusic -> AppleMusicSource(
            credentials = credentials,
            tokenProvider = appleMusicTokens(credentials.endpoint),
            nameRegion = { appleMusicNameRegion(profile.id) },
        )
        is ProfileCredentials.Subsonic -> SubsonicMusicSource(
            credentials = ServerCredentials(
                serverUrl = credentials.serverUrl,
                username = credentials.username,
                password = credentials.password,
            ),
            apiFactory = { provider ->
                SubsonicApiFactory.create(
                    credentialsProvider = provider,
                    loggingEnabled = false,
                    baseHttpClient = subsonicBaseHttpClientProvider(),
                )
            },
            profileId = profile.id,
        )
        is ProfileCredentials.Plex -> plexSessions().let { sessions ->
            PlexMusicSource(sessions.open(profile.id, credentials))
        }
        is ProfileCredentials.Spotify -> SpotifyMusicSource(
            initialCredentials = credentials,
            clientIdProvider = spotifyClientIdProvider,
            httpClient = spotifyHttpClientProvider(),
            profileId = profile.id,
            rateLimitGate = spotifyRateLimitGate,
            onCredentialsPersisted = { refreshed ->
                scope.launch {
                    onPersistCredentialsSilently(profile.id, refreshed)
                }
            },
            onCredentialsRevoked = {
                scope.launch {
                    onMarkSpotifyRevoked(profile.id)
                }
            },
        )
    }

    /**
     * Builds [profile]'s source and pings it once for a reconnect retry. Disposes and returns null
     * when the server explicitly refuses credentials; timeouts or transient offline failures still
     * return the built source so Home/Library can surface network errors.
     */
    suspend fun buildAndVerifyForRetry(
        profile: Profile,
        credentials: ProfileCredentials,
    ): MusicSource? {
        val source = build(profile, credentials)
        val refused = try {
            withTimeoutOrNull(source.pingTimeoutMs) { source.library().ping() }
            false
        } catch (cancellation: CancellationException) {
            source.dispose()
            throw cancellation
        } catch (error: Exception) {
            error.refusesCredentials()
        }
        if (refused) {
            source.dispose()
            return null
        }
        return source
    }

    /**
     * Checks inactive Spotify profiles for active playback via Web API without waking App Remote.
     * Token refreshes persist synchronously before returning so a subsequent switch sees them.
     */
    suspend fun peekSpotifyElsewhere(
        activeId: String?,
        profileDao: ProfileDao,
        decodeCredentials: (Profile) -> ProfileCredentials?,
        timeoutMs: Long,
    ): SpotifyElsewhere? {
        val active = activeId?.let { profileDao.getById(it) }
        if (active?.provider == MediaId.PROVIDER_SPOTIFY) return null
        val answers = profileDao.getAll()
            .filter { it.id != activeId && it.provider == MediaId.PROVIDER_SPOTIFY }
            .mapNotNull { profile ->
                val credentials = withContext(Dispatchers.IO) { decodeCredentials(profile) }
                    as? ProfileCredentials.Spotify ?: return@mapNotNull null
                peekSpotify(profile, credentials, timeoutMs)
            }
        return pickSpotifyElsewhere(answers)
    }

    private suspend fun peekSpotify(
        profile: Profile,
        credentials: ProfileCredentials.Spotify,
        timeoutMs: Long,
    ): SpotifyElsewhere? {
        if (credentials.revoked) return null
        val httpClient = spotifyHttpClientProvider()
        val client = SpotifyApiClient(
            httpClient = httpClient,
            authService = SpotifyAuthService(httpClient),
            initialCredentials = credentials,
            clientIdProvider = spotifyClientIdProvider,
            onCredentialsRefreshed = { refreshed -> onPersistCredentialsSilently(profile.id, refreshed) },
            onCredentialsRevoked = { onMarkSpotifyRevoked(profile.id) },
            rateLimitGate = spotifyRateLimitGate,
            rateLimitProfileId = profile.id,
        )
        val state = try {
            withTimeoutOrNull(timeoutMs) { client.getPlaybackState() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return state?.toElsewhere(profile.id)
    }
}

/**
 * Detects AndroidKeyStore AES-GCM decryption failures (`AEADBadTagException` / `BadPaddingException`),
 * typically caused by restoring encrypted blobs onto a device without the original KeyStore key.
 * Matches by class FQN suffix to avoid Android API-level package differences.
 */
internal fun Throwable.isAeadBadTag(): Boolean {
    var cursor: Throwable? = this
    while (cursor != null) {
        if (cursor::class.java.name.endsWith("AEADBadTagException") ||
            cursor::class.java.name.endsWith("BadPaddingException")
        ) {
            return true
        }
        cursor = cursor.cause
    }
    return false
}
