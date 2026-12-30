package com.gpo.yoin.data.integration.chatgpt

import android.content.Context
import com.gpo.yoin.R
import com.gpo.yoin.data.local.AiProviderStore
import com.gpo.yoin.data.profile.AndroidKeyStoreCredentialsCipher
import com.gpo.yoin.data.profile.EncryptedBlob
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.chatgpt.BrowserPage
import com.gpo.yoin.data.remote.chatgpt.ChatGptConnection
import com.gpo.yoin.data.remote.chatgpt.SecretBox
import java.io.File
import kotlinx.coroutines.CoroutineScope

/** The app's one [ChatGptConnection]. Everything it saves is in [chatGptDirectory] and, without a secret, [store]. */
internal fun chatGptConnection(context: Context, scope: CoroutineScope, store: AiProviderStore) = ChatGptConnection(
    scope = scope,
    directory = chatGptDirectory(context),
    box = KeyStoreBox(),
    prefs = { store.prefs.value.chatGpt },
    updatePrefs = { change -> store.update { it.copy(chatGpt = change(it.chatGpt)) } },
    keepAlive = ChatGptSignInService.Holder(context),
    bringToFront = { ChatGptSignInActivity.bringToFront(context) },
    page = { accepted ->
        BrowserPage(
            title = context.getString(
                if (accepted) R.string.chatgpt_page_done_title else R.string.chatgpt_page_failed_title,
            ),
            text = context.getString(
                if (accepted) R.string.chatgpt_page_done_text else R.string.chatgpt_page_failed_text,
            ),
            back = context.getString(R.string.chatgpt_page_back),
        )
    },
    // Signing in for the first time is choosing ChatGPT: no second tap to make it answer.
    onFirstSignIn = { store.update { it.copy(provider = AiProvider.ChatGpt) } },
)

/** In `no_backup`: out of Auto Backup, device transfer, Yoin's own backups and Cloud sync. */
internal fun chatGptDirectory(context: Context) = File(context.noBackupFilesDir, "chatgpt")

/** AES-GCM under a Keystore key of its own. The file is the 12-byte IV, then the ciphertext. */
private class KeyStoreBox : SecretBox {
    private val cipher = AndroidKeyStoreCredentialsCipher(keyAlias = "yoin_chatgpt_v1")

    override fun seal(plain: ByteArray): ByteArray = cipher.encrypt(plain).let { it.iv + it.ciphertext }

    override fun open(sealed: ByteArray): ByteArray = cipher.decrypt(
        EncryptedBlob(iv = sealed.copyOfRange(0, IV_BYTES), ciphertext = sealed.copyOfRange(IV_BYTES, sealed.size)),
    )

    private companion object {
        const val IV_BYTES = 12
    }
}
