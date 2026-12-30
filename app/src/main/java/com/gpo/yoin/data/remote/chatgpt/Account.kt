package com.gpo.yoin.data.remote.chatgpt

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** One token set. Access token, expiry, scopes and refresh token only ever change together. */
class Tokens(
    val access: String,
    val refresh: String?,
    val expiresAt: Long,
    val scopes: Set<String>,
    val earliestRefreshAt: Long?
) {
    val planEnabled get() = SiwcConfig.PLAN_SCOPE in scopes
}

/**
 * The registration (issued client id and the verified subject it belongs to) and, while signed in, its tokens.
 * The registration outlives a sign-out: "Retain its account/client mapping … for a later sign-in."
 * Not data classes, so that no generated toString can print a token.
 */
class Account(
    val clientId: String,
    /** Null between the callback and the ID token's check. */
    val subject: String? = null,
    /** From the verified ID token, for the person to see which account this is. Gone with a sign-out. */
    val email: String? = null,
    /** Only ever sent back as `id_token_hint`. */
    val idToken: String? = null,
    val tokens: Tokens? = null
) {
    fun with(tokens: Tokens?) = Account(clientId, subject, email, idToken, tokens)

    internal fun encode(): String = buildJsonObject {
        put("client_id", clientId)
        put("subject", subject)
        put("email", email)
        put("id_token", idToken)
        if (tokens != null) {
            putJsonObject("tokens") {
                put("access_token", tokens.access)
                put("refresh_token", tokens.refresh)
                put("expires_at", tokens.expiresAt)
                put("scope", tokens.scopes.joinToString(" "))
                put("earliest_refresh_at", tokens.earliestRefreshAt)
            }
        }
    }.toString()

    internal companion object {
        fun decode(text: String): Account? {
            val json = parseObject(text) ?: return null
            val tokens = json["tokens"]?.let { saved ->
                Tokens(
                    access = saved.string("access_token") ?: return null,
                    refresh = saved.string("refresh_token"),
                    expiresAt = saved.string("expires_at")?.toLongOrNull() ?: return null,
                    scopes = saved.string("scope").orEmpty().split(' ').filter { it.isNotEmpty() }.toSet(),
                    earliestRefreshAt = saved.string("earliest_refresh_at")?.toLongOrNull()
                )
            }
            return Account(
                clientId = json.string("client_id") ?: return null,
                subject = json.string("subject"),
                email = json.string("email"),
                idToken = json.string("id_token"),
                tokens = tokens
            )
        }
    }
}

/** Encrypts the credential file; on Android with a Keystore key. */
interface SecretBox {
    fun seal(plain: ByteArray): ByteArray

    /** Throws when the bytes or the key are no good. */
    fun open(sealed: ByteArray): ByteArray
}

/** The one credential file, encrypted, replaced in one step: a crash leaves the old one or the new one. */
class AccountStore(private val file: File, private val box: SecretBox) {
    /** Null when there is none. Throws `storage_unreadable` when there is one that can't be opened. */
    fun load(): Account? {
        if (!file.exists()) return null
        return try {
            Account.decode(box.open(file.readBytes()).decodeToString())
        } catch (_: Exception) {
            null
        } ?: throw SiwcException("storage_unreadable")
    }

    fun save(account: Account?) {
        try {
            if (account == null) {
                Files.deleteIfExists(file.toPath())
                return
            }
            val sealed = box.seal(account.encode().encodeToByteArray())
            val next = File(file.parentFile, "${file.name}.new")
            FileOutputStream(next).use {
                it.write(sealed)
                it.fd.sync()
            }
            Files.move(next.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            throw SiwcException("storage_write_failed")
        }
    }
}

/** `ext_agent_host_id`: one random UUID per installation. "A host ID is not an authentication credential." */
class HostId(private val file: File) {
    @Synchronized
    fun get(): String {
        val saved = try {
            file.readText().takeIf { it.startsWith(PREFIX) }
        } catch (_: IOException) {
            null
        }
        // Saved before its first use; if that fails, the sign-in must not go out with an id we would lose.
        return saved ?: (PREFIX + UUID.randomUUID()).also {
            try {
                file.writeText(it)
            } catch (_: IOException) {
                throw SiwcException("storage_write_failed")
            }
        }
    }

    private companion object {
        const val PREFIX = "urn:uuid:"
    }
}
