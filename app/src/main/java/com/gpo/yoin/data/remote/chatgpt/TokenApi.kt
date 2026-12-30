package com.gpo.yoin.data.remote.chatgpt

import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAPublicKeySpec
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.Base64

/** What the token endpoint returned. [toString] is the class name, on purpose. */
internal class TokenReply(
    val access: String,
    val refresh: String?,
    val idToken: String?,
    val expiresAt: Long,
    val scopes: Set<String>?,
    val earliestRefreshAt: Long?
)

/** What a checked ID token says about the person. */
internal class Identity(val subject: String, val email: String?)

/** The OAuth endpoints: code exchange, refresh, revocation, and the ID token's check. */
internal class TokenApi(
    private val config: SiwcConfig,
    private val http: OkHttpClient,
    private val now: () -> Long
) {
    suspend fun exchange(clientId: String, code: String, verifier: String, redirectUri: String): TokenReply = token(
        "grant_type" to "authorization_code",
        "client_id" to clientId,
        "code" to code,
        "code_verifier" to verifier,
        "redirect_uri" to redirectUri,
        "resource" to SiwcConfig.RESOURCE
    )

    /** "omit `scope` to retain the grant" */
    suspend fun refresh(clientId: String, refreshToken: String): TokenReply = token(
        "grant_type" to "refresh_token",
        "client_id" to clientId,
        "refresh_token" to refreshToken,
        "resource" to SiwcConfig.RESOURCE
    )

    private suspend fun token(vararg fields: Pair<String, String>): TokenReply {
        val reply = post(config.tokenUrl, *fields)
        if (!reply.ok) throw reply.failure("token_endpoint_error")
        val json = parseObject(reply.body)
        val access = json.string("access_token")?.takeIf { it.isNotEmpty() }
        val seconds = json.string("expires_in")?.toLongOrNull()
        val bearer = json.string("token_type")?.equals("Bearer", ignoreCase = true) ?: true
        if (access == null || seconds == null || !bearer) {
            throw SiwcException("token_reply_malformed", reply.status, reply.requestId)
        }
        return TokenReply(
            access = access,
            refresh = json.string("refresh_token")?.takeIf { it.isNotEmpty() },
            idToken = json.string("id_token"),
            expiresAt = now() + seconds * 1000,
            scopes = json.string("scope")?.split(' ')?.filter { it.isNotEmpty() }?.toSet(),
            earliestRefreshAt = instant(json.string("earliest_refresh_at"))
        )
    }

    /** The docs name `earliest_refresh_at` without its format: Unix seconds, milliseconds and ISO 8601 are read. */
    private fun instant(raw: String?): Long? {
        val number = raw?.toDoubleOrNull()?.toLong()
        return when {
            raw == null -> null
            number == null -> try {
                Instant.parse(raw).toEpochMilli()
            } catch (_: DateTimeParseException) {
                null
            }
            number > 100_000_000_000 -> number
            number > 1_000_000_000 -> number * 1000
            else -> null
        }
    }

    /**
     * True when the server confirmed with a 200. "For a network failure or `5xx`, retry with backoff"; after the
     * last try the caller clears the tokens anyway and says that nothing was confirmed.
     */
    suspend fun revoke(clientId: String, refreshToken: String, retry: Boolean = true): Boolean {
        val url = revocationUrl()
        val waits = if (retry) config.revokeBackoffMs else emptyList()
        for (attempt in 0..waits.size) {
            val status = try {
                post(
                    url,
                    "token" to refreshToken,
                    "token_type_hint" to "refresh_token",
                    "client_id" to clientId
                ).status
            } catch (_: SiwcException) {
                null
            }
            if (status == 200) return true
            if (status != null && status < 500) return false
            if (attempt < waits.size) delay(waits[attempt])
        }
        return false
    }

    /** The discovery document's endpoint, as long as it stays on the issuer's own origin. */
    private suspend fun revocationUrl(): String {
        val announced = try {
            parseObject(get(config.discoveryUrl).body).string("revocation_endpoint")?.toHttpUrlOrNull()
        } catch (_: SiwcException) {
            null
        }
        val issuer = config.issuer.toHttpUrlOrNull()
        val sameOrigin = announced != null && issuer != null &&
            announced.scheme == issuer.scheme && announced.host == issuer.host && announced.port == issuer.port
        return if (sameOrigin) announced.toString() else config.revokeUrl
    }

    /** Checks signature, issuer, audience, expiry and nonce; returns who it is. */
    suspend fun verifyIdToken(idToken: String?, clientId: String, nonce: String): Identity {
        fun bad(what: String): Nothing = throw SiwcException("id_token_$what")

        val parts = idToken?.split('.') ?: bad("missing")
        if (parts.size != 3) bad("malformed")
        val header = decodeJson(parts[0]) ?: bad("malformed")
        val claims = decodeJson(parts[1]) ?: bad("malformed")
        if (header.string("alg") != "RS256") bad("algorithm")
        val kid = header.string("kid") ?: bad("key")

        val jwks = get(config.jwksUrl)
        if (!jwks.ok) throw SiwcException("jwks_unavailable", jwks.status, jwks.requestId)
        val jwk = (parseObject(jwks.body)?.get("keys") as? JsonArray)
            ?.firstOrNull { it.string("kid") == kid && it.string("kty") == "RSA" }
            ?: bad("key")
        val valid = try {
            val decoder = Base64.getUrlDecoder()
            val key = KeyFactory.getInstance("RSA").generatePublic(
                RSAPublicKeySpec(
                    BigInteger(1, decoder.decode(jwk.string("n").orEmpty())),
                    BigInteger(1, decoder.decode(jwk.string("e").orEmpty()))
                )
            ) as RSAPublicKey
            key.modulus.bitLength() >= 2048 && Signature.getInstance("SHA256withRSA").run {
                initVerify(key)
                update("${parts[0]}.${parts[1]}".toByteArray(Charsets.US_ASCII))
                verify(decoder.decode(parts[2]))
            }
        } catch (_: GeneralSecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
        if (!valid) bad("signature")

        if (claims.string("iss") != config.issuer) bad("issuer")
        val audience = when (val aud = claims["aud"]) {
            is JsonArray -> aud.map { (it as? JsonPrimitive)?.contentOrNull }
            is JsonPrimitive -> listOf(aud.contentOrNull)
            else -> emptyList()
        }
        if (clientId !in audience) bad("audience")
        val expires = (claims["exp"] as? JsonPrimitive)?.longOrNull ?: bad("expiry")
        if (expires * 1000 + CLOCK_LEEWAY_MS <= now()) bad("expiry")
        if (!SignInAttempt.sameText(claims.string("nonce").orEmpty(), nonce)) bad("nonce")
        val subject = claims.string("sub")?.takeIf { it.isNotEmpty() } ?: bad("subject")
        return Identity(subject, claims.string("email")?.takeIf { it.length in 3..254 && '@' in it })
    }

    private fun decodeJson(part: String) = try {
        parseObject(String(Base64.getUrlDecoder().decode(part)))
    } catch (_: IllegalArgumentException) {
        null
    }

    private suspend fun get(url: String): Reply =
        http.run(Request.Builder().url(url).header("Accept", "application/json").build()) { it.toReply() }

    private suspend fun post(url: String, vararg fields: Pair<String, String>): Reply {
        val form = FormBody.Builder().apply { fields.forEach { (name, value) -> add(name, value) } }.build()
        val request = Request.Builder().url(url).header("Accept", "application/json").post(form).build()
        return http.run(request) { it.toReply() }
    }

    private companion object {
        /** The docs' own samples allow five seconds. */
        const val CLOCK_LEEWAY_MS = 5_000L
    }
}
