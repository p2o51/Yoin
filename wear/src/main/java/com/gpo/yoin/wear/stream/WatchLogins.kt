package com.gpo.yoin.wear.stream

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import com.gpo.yoin.shared.wear.WearJson
import com.gpo.yoin.shared.wear.WearLoginRules
import com.gpo.yoin.shared.wear.WearProfile
import com.gpo.yoin.shared.wear.WearSubsonicLogin
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer

/** Seals bytes for the disk; [KeystoreSealer] in the app, a stand-in in tests. */
interface Sealer {
    fun seal(plain: ByteArray): ByteArray

    fun open(sealed: ByteArray): ByteArray
}

/**
 * AES-256-GCM with a key that never leaves the watch's Android Keystore (generated on first use, not
 * extractable, not backed up — the same scheme as the phone's AndroidKeyStoreCredentialsCipher). Output is the
 * 12-byte IV followed by the ciphertext and tag.
 */
class KeystoreSealer(private val alias: String = KEY_ALIAS) : Sealer {
    override fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun open(sealed: ByteArray): ByteArray {
        require(sealed.size > IV_BYTES) { "sealed blob too short" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES))
        return cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                // Playback continues with the screen off and after a reboot, before the watch is unlocked.
                .setUserAuthenticationRequired(false)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "yoin_watch_logins_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}

/**
 * The Subsonic sign-ins the phone granted this watch (docs/wear.md, P2): token + salt per account, never a
 * password. Kept sealed with the Keystore in `noBackupFilesDir` (not in a backup, not on another device), read
 * once into memory. [retain] applies revocation — an account removed or changed on the phone ([WearLoginRules.keep]).
 */
class WatchLogins(private val file: File, private val sealer: Sealer) {
    private val serializer = ListSerializer(WearSubsonicLogin.serializer())
    private val _logins = MutableStateFlow(load())

    /** By profile id. */
    val logins: StateFlow<Map<String, WearSubsonicLogin>> = _logins.asStateFlow()

    fun get(profileId: String): WearSubsonicLogin? = _logins.value[profileId]

    @Synchronized
    fun put(login: WearSubsonicLogin) {
        save(_logins.value + (login.profileId to login))
    }

    @Synchronized
    fun forget(profileId: String) {
        if (profileId in _logins.value) save(_logins.value - profileId)
    }

    /** Drops every grant the phone's account list no longer backs; returns the profile ids forgotten. */
    @Synchronized
    fun retain(profiles: List<WearProfile>, listKnown: Boolean): Set<String> {
        val current = _logins.value
        val kept = current.filterValues { WearLoginRules.keep(it, profiles, listKnown) }
        if (kept.size != current.size) save(kept)
        return current.keys - kept.keys
    }

    private fun load(): Map<String, WearSubsonicLogin> = try {
        if (!file.exists()) {
            emptyMap()
        } else {
            val sealed = Base64.decode(file.readText(), Base64.NO_WRAP)
            val json = sealer.open(sealed).decodeToString()
            WearJson.decodeFromString(serializer, json).associateBy { it.profileId }
        }
    } catch (error: Exception) {
        // A key gone (factory reset of the keystore, restore) or a torn write: sign in again through the phone.
        Log.w(TAG, "Watch sign-ins unreadable, starting over: ${error.javaClass.simpleName}")
        file.delete()
        emptyMap()
    }

    private fun save(next: Map<String, WearSubsonicLogin>) {
        _logins.value = next
        if (next.isEmpty()) {
            file.delete()
            return
        }
        val json = WearJson.encodeToString(serializer, next.values.toList())
        val text = Base64.encodeToString(sealer.seal(json.encodeToByteArray()), Base64.NO_WRAP)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    companion object {
        private const val TAG = "WatchLogins"

        @Volatile
        private var instance: WatchLogins? = null

        /** One store per process: the app's screens, the player service and the data listener share it. */
        fun get(context: Context): WatchLogins = instance ?: synchronized(this) {
            instance ?: WatchLogins(
                File(context.applicationContext.noBackupFilesDir, "watch_logins.sealed"),
                KeystoreSealer(),
            ).also { instance = it }
        }
    }
}
