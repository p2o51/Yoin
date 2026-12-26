package com.gpo.yoin.data.integration.neodb

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import java.net.URI

/**
 * The one NeoDB sign-in waiting for its browser redirect. In preferences, because the process can be killed while the
 * browser is in front. A redirect counts only with the `state` this sign-in sent (errors too), and only once.
 */
internal class NeoDBPendingSignIn(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    data class Registration(val instance: String, val clientId: String, val clientSecret: String)

    fun start(registration: Registration, state: String) = prefs.edit {
        putString(KEY_INSTANCE, registration.instance)
        putString(KEY_CLIENT_ID, registration.clientId)
        putString(KEY_CLIENT_SECRET, registration.clientSecret)
        putString(KEY_STATE, state)
    }

    /** Whether [redirect] answers the sign-in in progress. */
    fun answeredBy(redirect: Uri?): Boolean {
        if (!isCallback(redirect)) return false
        val state = prefs.getString(KEY_STATE, null)
        return !state.isNullOrBlank() && redirect?.getQueryParameter("state") == state
    }

    /** The registration [redirect] answers, taken out of storage so the same redirect finds nothing next time. */
    fun take(redirect: Uri): Registration? {
        if (!answeredBy(redirect)) return null
        val registration = Registration(
            instance = prefs.getString(KEY_INSTANCE, null).orEmpty(),
            clientId = prefs.getString(KEY_CLIENT_ID, null).orEmpty(),
            clientSecret = prefs.getString(KEY_CLIENT_SECRET, null).orEmpty(),
        )
        clear()
        return registration.takeIf { it.instance.isNotBlank() && it.clientId.isNotBlank() && it.clientSecret.isNotBlank() }
    }

    fun clear() = prefs.edit {
        remove(KEY_INSTANCE)
        remove(KEY_CLIENT_ID)
        remove(KEY_CLIENT_SECRET)
        remove(KEY_STATE)
    }

    companion object {
        const val CALLBACK_URI = "yoin://auth/neodb/callback"

        private const val PREFS_NAME = "yoin.neodb.oauth"
        private const val KEY_INSTANCE = "instance"
        private const val KEY_CLIENT_ID = "client_id"
        private const val KEY_CLIENT_SECRET = "client_secret"
        private const val KEY_STATE = "state"

        fun isCallback(uri: Uri?): Boolean =
            uri?.scheme == "yoin" && uri.host == "auth" && uri.path == "/neodb/callback"
    }
}

/**
 * [raw] as an instance the browser sign-in may use, `https://host[:port]`, or null. https only: the sign-in sends and
 * receives secrets. A bare host means https.
 */
internal fun neoDbSignInInstance(raw: String?): String? {
    val trimmed = raw?.trim()?.trimEnd('/').orEmpty()
    if (trimmed.isBlank()) return null
    val candidate = if ("://" in trimmed) trimmed else "https://$trimmed"
    return runCatching {
        val uri = URI(candidate)
        require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank())
        uri.resolve("/").toString().trimEnd('/')
    }.getOrNull()
}
