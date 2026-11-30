package com.gpo.yoin.wear

import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.shared.wear.WearLoginError
import com.gpo.yoin.shared.wear.WearLoginGrant
import com.gpo.yoin.shared.wear.WearLoginRequest
import com.gpo.yoin.shared.wear.WearLoginRules

/**
 * P2 (docs/wear.md): signs Yoin on the watch in to a Subsonic / Navidrome account so it can stream on its own.
 * The answer is a token + salt pair made for this grant ([WearLoginRules.grant]: a fresh salt, `md5(password +
 * salt)`) — the password itself never leaves the phone. It travels as the answer to the watch's message request
 * ([com.gpo.yoin.shared.wear.WearPaths.LOGIN], same package and signing key only, encrypted by the Data Layer)
 * and is never put in a data item, so nothing outside the watch app's own encrypted store keeps it. Spotify and
 * Apple Music are refused: they stay "play on the phone".
 */
internal object WearLoginGrants {

    suspend fun answer(container: AppContainer, request: WearLoginRequest, nowMs: Long): WearLoginGrant =
        grant(request.profileId, nowMs) { id -> container.profileManager.credentialsFor(id) }

    /** The decision, apart from the profile store so it can be tested. */
    internal suspend fun grant(
        profileId: String,
        nowMs: Long,
        credentialsFor: suspend (String) -> ProfileCredentials?,
    ): WearLoginGrant {
        val credentials = credentialsFor(profileId)
            ?: return WearLoginGrant(ok = false, error = WearLoginError.NO_CREDENTIALS)
        val subsonic = credentials as? ProfileCredentials.Subsonic
            ?: return WearLoginGrant(ok = false, error = WearLoginError.NOT_SUBSONIC)
        if (subsonic.serverUrl.isBlank() || subsonic.username.isBlank() || subsonic.password.isEmpty()) {
            return WearLoginGrant(ok = false, error = WearLoginError.NO_CREDENTIALS)
        }
        val login = WearLoginRules.grant(
            profileId = profileId,
            serverUrl = subsonic.serverUrl,
            username = subsonic.username,
            password = subsonic.password,
            nowMs = nowMs,
        )
        return WearLoginGrant(ok = true, login = login)
    }
}
