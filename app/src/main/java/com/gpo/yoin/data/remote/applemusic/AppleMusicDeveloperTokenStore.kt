package com.gpo.yoin.data.remote.applemusic

import com.gpo.yoin.data.profile.CredentialsCipher
import com.gpo.yoin.data.profile.EncryptedBlob
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Times are epoch seconds on this device's clock. Not a data class: its toString would print the token. */
@Serializable
class CachedDeveloperToken(val token: String, val fetchedAt: Long, val expiresAt: Long) {
    /**
     * Whether it has more than [secondsLeft] to run at [now]. A clock that now reads earlier than when the token was
     * fetched was set back, so nothing says how old the token is: it doesn't count. Small corrections do pass.
     */
    fun hasLeft(secondsLeft: Long, now: Long): Boolean =
        now >= fetchedAt - CLOCK_CORRECTION_S && expiresAt > now + secondsLeft
}

// Not in a private companion: the serializer is looked up through the companion, and a private one hides it.
private const val CLOCK_CORRECTION_S = 60L

/** Where Yoin's developer token waits between starts. */
interface AppleMusicDeveloperTokenStore {
    /** null when there is none, or it can't be read. */
    fun read(): CachedDeveloperToken?
    fun write(token: CachedDeveloperToken)
    fun clear()
}

/**
 * The token in one encrypted file, as the other credentials are kept: [storageDir] is under `noBackupFilesDir`, out of
 * Auto Backup, device transfer and cloud sync. It is a cache, so a failed read or write only means another fetch.
 */
internal class EncryptedDeveloperTokenStore(
    private val cipher: CredentialsCipher,
    private val storageDir: File,
) : AppleMusicDeveloperTokenStore {
    private val file get() = File(storageDir, FILE_NAME)

    override fun read(): CachedDeveloperToken? = runCatching {
        val bytes = file.takeIf(File::exists)?.readBytes() ?: return null
        val blob = EncryptedBlob(bytes.copyOfRange(0, IV_LENGTH), bytes.copyOfRange(IV_LENGTH, bytes.size))
        Json.decodeFromString<CachedDeveloperToken>(cipher.decrypt(blob).decodeToString())
    }.getOrElse {
        clear()
        null
    }

    override fun write(token: CachedDeveloperToken) {
        runCatching {
            storageDir.mkdirs()
            val blob = cipher.encrypt(Json.encodeToString(token).encodeToByteArray())
            val temporary = File(storageDir, "$FILE_NAME.tmp")
            temporary.writeBytes(blob.iv + blob.ciphertext)
            if (!temporary.renameTo(file)) temporary.delete()
        }
    }

    override fun clear() {
        file.delete()
    }

    private companion object {
        const val FILE_NAME = "developer_token.bin"

        // AES-GCM's standard IV size (AndroidKeyStoreCredentialsCipher).
        const val IV_LENGTH = 12
    }
}
