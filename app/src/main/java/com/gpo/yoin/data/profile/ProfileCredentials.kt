package com.gpo.yoin.data.profile

import com.gpo.yoin.data.model.MediaId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Provider-specific credential blob persisted inside
 * [com.gpo.yoin.data.local.Profile.credentialsJson].
 *
 * Treat this as opaque outside the Profile layer — callers serialise via
 * [ProfileCredentialsCodec].
 */
@Serializable
sealed class ProfileCredentials {

    @Serializable
    @SerialName("subsonic")
    data class Subsonic(
        val serverUrl: String,
        val username: String,
        val password: String
    ) : ProfileCredentials()

    /**
     * Bundle returned from Spotify's OAuth token endpoint. [expiresAtEpochMs]
     * is the absolute wall-clock deadline — clients should proactively refresh
     * before this minus a small buffer (see `SpotifyApiClient`).
     *
     * @property revoked Set when a refresh attempt is rejected with
     *   `error: "invalid_grant"` (user revoked access from the Spotify
     *   dashboard, scope-bump invalidated the token, etc). The token is
     *   effectively dead; UI surfaces a Reconnect affordance instead of
     *   silently 401-ing on every API call. Cleared by overwriting
     *   credentials via the OAuth reconnect flow. Defaults to false so
     *   existing persisted blobs migrate without a Room change.
     */
    @Serializable
    @SerialName("spotify")
    data class Spotify(
        val accessToken: String,
        val refreshToken: String,
        val expiresAtEpochMs: Long,
        val scopes: List<String>,
        val revoked: Boolean = false,
        /**
         * The Client ID the tokens were issued under (set on authorization and on every refresh). Only for
         * diagnostics: the global Client ID setting can change after a profile is authorized. Null for
         * credentials saved before it was recorded.
         */
        val clientId: String? = null
    ) : ProfileCredentials()

    @Serializable
    @SerialName("applemusic")
    data class AppleMusic(val endpoint: String, val musicUserToken: String) : ProfileCredentials()

    /**
     * A signed-in Plex account and the one server and music library this profile plays from. [server] is as plex.tv
     * last listed it; its token and addresses change, and `PlexSession` writes the new ones back without a sign-in.
     *
     * @property revoked Set once plex.tv no longer takes [accountToken], or no longer lists the server for this
     *   account; cleared by signing in again.
     */
    @Serializable
    @SerialName("plex")
    data class Plex(
        val accountToken: String,
        /** plex.tv's id of the user, which stays the same when the account is renamed. */
        val userId: String,
        val userName: String? = null,
        val server: Server,
        val libraryId: String,
        val libraryTitle: String,
        val revoked: Boolean = false,
    ) : ProfileCredentials() {

        @Serializable
        data class Server(
            /** The server's `machineIdentifier`. */
            val id: String,
            val name: String,
            val owned: Boolean = true,
            /** The server's own token, not the account's. */
            val accessToken: String,
            val connections: List<Connection> = emptyList(),
        ) {
            override fun toString(): String = "Server(id=$id, connections=${connections.size})"
        }

        /** [kind] is a :shared `PlexConnectionKind` name. */
        @Serializable
        data class Connection(val uri: String, val kind: String)

        // No token in a log, however this gets there.
        override fun toString(): String = "Plex(server=${server.id}, libraryId=$libraryId, revoked=$revoked)"
    }

    val providerId: String
        get() = when (this) {
            is Subsonic -> MediaId.PROVIDER_SUBSONIC
            is Spotify -> MediaId.PROVIDER_SPOTIFY
            is AppleMusic -> MediaId.PROVIDER_APPLE_MUSIC
            is Plex -> MediaId.PROVIDER_PLEX
        }
}
