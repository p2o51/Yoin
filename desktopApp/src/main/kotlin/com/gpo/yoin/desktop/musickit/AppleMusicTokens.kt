package com.gpo.yoin.desktop.musickit

import com.gpo.yoin.desktop.mac.YoinMac
import com.gpo.yoin.desktop.mac.takeString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Apple Music API tokens for REST calls (catalog + `/v1/me/library`). Fakeable for previews and tests. */
interface AppleMusicTokenSource {
    /** Developer token (JWT), or null when MusicKit cannot mint one (unsigned build without the Worker token). */
    suspend fun developerToken(): String?

    /** Music-User-Token for the signed-in Apple Account, or null (not authorized, no account). */
    suspend fun userToken(): String?
}

enum class AppleMusicAuthorization { NOT_DETERMINED, DENIED, RESTRICTED, AUTHORIZED, UNKNOWN, UNAVAILABLE }

/**
 * Tokens from MusicKit through libYoinMacPlayer. The developer token comes from DefaultMusicTokenProvider,
 * which needs the app signed by team M75T74PTC4 as com.gpo.yoin.mac (mac/sign-app.sh), or from Yoin's
 * Worker when started with yoin.musickitToken=worker. Calls block a worker thread inside MusicKit, so
 * they run on [Dispatchers.IO]. Tokens are never logged; don't log them either.
 */
object AppleMusicTokens : AppleMusicTokenSource {
    private const val TIMEOUT_S = 20

    val isAvailable: Boolean get() = YoinMac.lib != null

    fun authorizationStatus(): AppleMusicAuthorization =
        YoinMac.lib?.let { authorization(it.yoin_mk_authorization_status()) } ?: AppleMusicAuthorization.UNAVAILABLE

    /** Shows the system's Apple Music consent prompt the first time; later calls return at once. */
    suspend fun requestAuthorization(timeoutSeconds: Int = 120): AppleMusicAuthorization = withContext(Dispatchers.IO) {
        YoinMac.lib?.let { authorization(it.yoin_mk_request_authorization(timeoutSeconds)) } ?: AppleMusicAuthorization.UNAVAILABLE
    }

    override suspend fun developerToken(): String? = withContext(Dispatchers.IO) {
        YoinMac.lib?.let { it.takeString(it.yoin_am_developer_token(TIMEOUT_S)) }
    }

    override suspend fun userToken(): String? = withContext(Dispatchers.IO) {
        YoinMac.lib?.let { it.takeString(it.yoin_am_user_token(TIMEOUT_S)) }
    }

    /** Why the last call failed (never contains a token). */
    fun lastMessage(): String? = YoinMac.lib?.yoin_mk_last_message()

    private fun authorization(code: Int) = when (code) {
        0 -> AppleMusicAuthorization.NOT_DETERMINED
        1 -> AppleMusicAuthorization.DENIED
        2 -> AppleMusicAuthorization.RESTRICTED
        3 -> AppleMusicAuthorization.AUTHORIZED
        else -> AppleMusicAuthorization.UNKNOWN
    }
}
