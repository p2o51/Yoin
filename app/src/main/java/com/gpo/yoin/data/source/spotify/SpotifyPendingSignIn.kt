package com.gpo.yoin.data.source.spotify

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit

/**
 * The Spotify sign-in waiting for the browser: what the code exchange needs, and the `state` its redirect must
 * carry. In [SharedPreferences], as the process can die behind the browser.
 */
internal class SpotifyPendingSignIn(context: Context) {
    data class Request(val verifier: String, val clientId: String, val targetProfileId: String?)

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val targetProfileId: String? get() = prefs.getString(KEY_TARGET_PROFILE_ID, null)

    fun start(request: Request, state: String) = prefs.edit {
        putString(KEY_VERIFIER, request.verifier)
        putString(KEY_STATE, state)
        putString(KEY_CLIENT_ID, request.clientId)
        putString(KEY_TARGET_PROFILE_ID, request.targetProfileId)
    }

    /** Whether [redirect], a code or an error, is the browser's answer to this sign-in. */
    fun answeredBy(redirect: Uri?): Boolean {
        if (!isCallback(redirect)) return false
        val state = prefs.getString(KEY_STATE, null)
        return !state.isNullOrBlank() && redirect?.getQueryParameter("state") == state
    }

    /** The request [redirect] answers; kept until [clear], so a page recreated mid-exchange can start it again. */
    fun request(redirect: Uri): Request? {
        if (!answeredBy(redirect)) return null
        return Request(
            verifier = prefs.getString(KEY_VERIFIER, null).orEmpty(),
            clientId = prefs.getString(KEY_CLIENT_ID, null).orEmpty(),
            targetProfileId = targetProfileId,
        ).takeIf { it.verifier.isNotBlank() && it.clientId.isNotBlank() }
    }

    fun clear() = prefs.edit {
        remove(KEY_VERIFIER)
        remove(KEY_STATE)
        remove(KEY_CLIENT_ID)
        remove(KEY_TARGET_PROFILE_ID)
    }

    companion object {
        private const val PREFS_NAME = "yoin_spotify_oauth"
        private const val KEY_VERIFIER = "pkce_verifier"
        private const val KEY_STATE = "state_nonce"
        private const val KEY_CLIENT_ID = "client_id_snapshot"
        private const val KEY_TARGET_PROFILE_ID = "target_profile_id"

        fun isCallback(uri: Uri?): Boolean = uri?.scheme == SpotifyAuthConfig.REDIRECT_SCHEME &&
            uri.host == SpotifyAuthConfig.REDIRECT_HOST &&
            uri.path == SpotifyAuthConfig.REDIRECT_PATH_PREFIX
    }
}
