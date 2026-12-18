package com.gpo.yoin.desktop.data

import java.nio.file.Files
import java.nio.file.Path

/**
 * Account secrets on Windows: each one encrypted with DPAPI for the signed-in Windows user (CryptProtectData, the same
 * protection Windows' Credential Manager gives a user's generic credentials) and kept as a file of its own in [dir]
 * (`%APPDATA%\Yoin\secrets`). Only this Windows account can decrypt them; nothing is written in plain text.
 * [protect] / [unprotect] are DPAPI in the app (jna-platform, on the classpath off the Mac only); tests pass their own.
 */
class DpapiSecretStore(
    private val dir: Path,
    private val protect: (ByteArray) -> ByteArray = { com.sun.jna.platform.win32.Crypt32Util.cryptProtectData(it) },
    private val unprotect: (ByteArray) -> ByteArray = { com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(it) },
) : SecretStore {
    override fun put(account: String, secret: String): Boolean = runCatching {
        AtomicFiles.write(fileFor(account), protect(secret.toByteArray(Charsets.UTF_8)))
        get(account) == secret
    }.getOrDefault(false)

    override fun get(account: String): String? = runCatching {
        val f = fileFor(account)
        if (!Files.isRegularFile(f)) return null
        unprotect(Files.readAllBytes(f)).toString(Charsets.UTF_8)
    }.getOrNull()

    override fun delete(account: String) {
        runCatching { Files.deleteIfExists(fileFor(account)) }
    }

    /** Account ids as file names: letters, digits and a few marks kept, anything else as its code. */
    private fun fileFor(account: String): Path {
        val name = account.map { c -> if (c.isLetterOrDigit() || c in "-_.@") c.toString() else "~%04x".format(c.code) }.joinToString("")
        return dir.resolve("$name.secret")
    }
}
