package com.gpo.yoin.desktop.data

import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Where account secrets live. On the Mac: the login Keychain ([KeychainSecretStore]); tests use
 * [InMemorySecretStore]. Nothing here writes a secret to disk in plain text or to a log.
 */
interface SecretStore {
    fun put(account: String, secret: String): Boolean
    fun get(account: String): String?
    fun delete(account: String)
}

class InMemorySecretStore : SecretStore {
    private val map = HashMap<String, String>()
    override fun put(account: String, secret: String): Boolean { map[account] = secret; return true }
    override fun get(account: String): String? = map[account]
    override fun delete(account: String) { map.remove(account) }
}

/**
 * macOS Keychain through the `security` tool, as generic passwords under [service]. Writes go through
 * `security -i` on stdin (base64 of the secret, so it never appears in a process's arguments or needs
 * quoting); reads use `find-generic-password -w`, whose output is the base64 text.
 */
class KeychainSecretStore(private val service: String = SERVICE) : SecretStore {
    companion object {
        /** The installed app's service (its own data folder's). */
        const val SERVICE = "com.gpo.yoin.desktop"

        /**
         * The service for the data folder [dataDir]: the app's own ([SERVICE]) for its usual folder [usualDir]; for any
         * other (-Dyoin.desktop.dataDir: a test copy run beside the installed app) a service of its own, named after
         * that folder, so the copy's sign-ins — Google's fixed `google-drive-sync` among them — never read, overwrite or
         * delete the installed app's, and the same test folder finds its own again next run.
         */
        fun serviceFor(dataDir: java.nio.file.Path, usualDir: java.nio.file.Path): String {
            val dir = dataDir.toAbsolutePath().normalize()
            if (dir == usualDir.toAbsolutePath().normalize()) return SERVICE
            val hash = java.security.MessageDigest.getInstance("SHA-256").digest(dir.toString().toByteArray())
                .take(6).joinToString("") { "%02x".format(it) }
            return "$SERVICE.dev-$hash"
        }
    }

    override fun put(account: String, secret: String): Boolean {
        val b64 = Base64.getEncoder().encodeToString(secret.toByteArray())
        val acct = sanitize(account)
        val p = ProcessBuilder("/usr/bin/security", "-i").redirectErrorStream(true).start()
        p.outputStream.bufferedWriter().use {
            it.write("add-generic-password -U -a \"$acct\" -s \"$service\" -l \"Yoin ($acct)\" -w \"$b64\"\n")
        }
        p.inputStream.readAllBytes() // the prompt echo; never printed
        return p.waitFor(15, TimeUnit.SECONDS) && p.exitValue() == 0 && get(account) == secret
    }

    override fun get(account: String): String? = runCatching {
        val p = ProcessBuilder("/usr/bin/security", "find-generic-password", "-a", sanitize(account), "-s", service, "-w")
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val out = p.inputStream.readAllBytes().decodeToString().trim()
        if (p.waitFor(15, TimeUnit.SECONDS) && p.exitValue() == 0 && out.isNotEmpty()) {
            Base64.getDecoder().decode(out).decodeToString()
        } else {
            null
        }
    }.getOrNull()

    override fun delete(account: String) {
        runCatching {
            ProcessBuilder("/usr/bin/security", "delete-generic-password", "-a", sanitize(account), "-s", service)
                .redirectErrorStream(true).start().apply { inputStream.readAllBytes() }.waitFor(15, TimeUnit.SECONDS)
        }
    }

    /** Account names are Yoin's own ids; keep them to characters `security -i` reads as one word. */
    private fun sanitize(s: String) = s.filter { it.isLetterOrDigit() || it in "-_.:@" }
}

/** What a Subsonic account keeps in the Keychain: the Subsonic token pair, never the password. */
@Serializable
data class SubsonicSecret(val token: String, val salt: String) {
    fun encode(): String = Json.encodeToString(serializer(), this)

    companion object {
        fun decode(s: String?): SubsonicSecret? = s?.let { runCatching { Json.decodeFromString(serializer(), it) }.getOrNull() }
    }
}
