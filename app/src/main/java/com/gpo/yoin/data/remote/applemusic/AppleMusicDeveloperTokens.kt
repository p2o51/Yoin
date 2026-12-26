package com.gpo.yoin.data.remote.applemusic

import okhttp3.HttpUrl.Companion.toHttpUrl

/** The app's developer tokens: one cache for Yoin's service, whoever asks, and a user's own service apart from it. */
class AppleMusicDeveloperTokens(store: AppleMusicDeveloperTokenStore) {
    /** Yoin's own service ([YoinTokenService]), kept on the device until the token expires. */
    val yoin = AppleMusicDeveloperTokenProvider(YoinTokenService.addresses, store = store)

    /** An account's token service: Yoin's, or the user's own, which is asked at its one address and never stored. */
    fun forEndpoint(endpoint: String): AppleMusicDeveloperTokenProvider =
        if (YoinTokenService.serves(endpoint)) yoin else AppleMusicDeveloperTokenProvider(endpoint.toHttpUrl())
}
