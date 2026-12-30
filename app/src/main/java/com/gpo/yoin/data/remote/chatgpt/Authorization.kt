package com.gpo.yoin.data.remote.chatgpt

import okhttp3.HttpUrl.Companion.toHttpUrl
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** One authorization attempt: fresh `state`, `nonce` and PKCE verifier, kept in memory only. */
internal class SignInAttempt(
    /** The issued client id of an earlier registration, or null for the first sign-in. */
    private val savedClientId: String?,
    private val issuer: String
) {
    val state = randomToken()
    val nonce = randomToken()
    val verifier = randomToken()

    fun authorizeUrl(
        config: SiwcConfig,
        redirectUri: String,
        hostId: String,
        idTokenHint: String?,
        askConsentAgain: Boolean
    ): String = config.authorizeUrl.toHttpUrl().newBuilder().apply {
        addQueryParameter("client_id", savedClientId ?: SiwcConfig.DYNAMIC_CLIENT)
        // "include it only on initial dynamic-registration requests"
        if (savedClientId == null) addQueryParameter("agent_name_hint", config.appName)
        addQueryParameter("ext_agent_host_id", hostId)
        if (savedClientId != null && idTokenHint != null) addQueryParameter("id_token_hint", idTokenHint)
        addQueryParameter("response_type", "code")
        addQueryParameter("redirect_uri", redirectUri)
        addQueryParameter("scope", SiwcConfig.SCOPES)
        addQueryParameter("resource", SiwcConfig.RESOURCE)
        addQueryParameter("state", state)
        addQueryParameter("nonce", nonce)
        addQueryParameter("code_challenge_method", "S256")
        addQueryParameter("code_challenge", challenge(verifier))
        if (askConsentAgain) addQueryParameter("prompt", "consent")
    }.build().toString()

    class Grant(val code: String, val clientId: String)

    /** `state` first; nothing else in the callback is looked at until it matches. */
    fun accept(callback: Map<String, String>): Grant {
        if (!sameText(callback["state"].orEmpty(), state)) throw SiwcException("state_mismatch")
        // RFC 9207. The discovery document announces `iss`, the docs' callback example has none: checked if present.
        callback["iss"]?.let { if (it != issuer) throw SiwcException("issuer_mismatch") }
        callback["error"]?.let { throw SiwcException(safeCode(it, "authorize_error")) }
        val code = callback["code"]?.takeIf { it.isNotEmpty() } ?: throw SiwcException("callback_without_code")
        val returned = callback["client_id"]?.takeIf { it.isNotEmpty() }
        val clientId = if (savedClientId == null) {
            // "If a new-registration callback does not include an issued ID, treat registration as incomplete."
            returned?.takeIf { it != SiwcConfig.DYNAMIC_CLIENT } ?: throw SiwcException("registration_incomplete")
        } else {
            // "If the callback supplies a different client ID, reject the result"
            if (returned != null && returned != savedClientId) throw SiwcException("client_id_mismatch")
            savedClientId
        }
        return Grant(code, clientId)
    }

    companion object {
        private val random = SecureRandom()
        private val base64 = Base64.getUrlEncoder().withoutPadding()

        /** 256 random bits; 43 characters, the length PKCE asks for at least. */
        fun randomToken(): String = base64.encodeToString(ByteArray(32).also(random::nextBytes))

        fun challenge(verifier: String): String =
            base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

        fun sameText(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())
    }
}
