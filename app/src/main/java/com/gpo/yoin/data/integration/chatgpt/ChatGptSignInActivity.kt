package com.gpo.yoin.data.integration.chatgpt

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.lifecycle.lifecycleScope
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.remote.chatgpt.ChatGptConnection
import com.gpo.yoin.data.remote.chatgpt.ChatGptSignIn
import com.gpo.yoin.data.remote.chatgpt.SiwcException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The empty page the browser tab of a ChatGPT sign-in opens from. Not exported: only Yoin starts a sign-in.
 *
 * It holds nothing of the sign-in: that runs in [ChatGptConnection], which hears the browser on 127.0.0.1. Being
 * started again ([bringToFront]) closes the tab above it, and once it is in front again it is done.
 */
class ChatGptSignInActivity : ComponentActivity() {
    private val connection: ChatGptConnection get() = (application as YoinApplication).container.chatGpt
    private var leftForBrowser = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val kind = intent.getStringExtra(EXTRA_KIND)?.let { name -> ChatGptSignIn.entries.firstOrNull { it.name == name } }
        // Recreated: the process was killed behind the browser, and the sign-in with it.
        if (savedInstanceState != null || kind == null) {
            finish()
            return
        }
        connection.signIn(kind, ::openTab)
        lifecycleScope.launch {
            // Ended before the browser opened. Later than that, the tab above goes first.
            connection.activity.collect { if (!it.signingIn && !leftForBrowser) finish() }
        }
    }

    override fun onStop() {
        super.onStop()
        leftForBrowser = true
    }

    override fun onResume() {
        super.onResume()
        if (leftForBrowser) finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) connection.returned()
    }

    companion object {
        private const val EXTRA_KIND = "kind"

        fun intent(context: Context, kind: ChatGptSignIn): Intent =
            Intent(context, ChatGptSignInActivity::class.java).putExtra(EXTRA_KIND, kind.name)

        /** The system may refuse a start from the background; the link on the browser's page is there for that. */
        fun bringToFront(context: Context) {
            runCatching {
                context.startActivity(
                    Intent(context, ChatGptSignInActivity::class.java).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP,
                    ),
                )
            }
        }
    }
}

/** Opens [url] in a tab above this activity: in the browser itself, never in the ChatGPT app. */
private suspend fun Activity.openTab(url: String) = withContext(Dispatchers.Main) {
    val tab = CustomTabsIntent.Builder().setShareState(CustomTabsIntent.SHARE_STATE_OFF).build()
    CustomTabsClient.getPackageName(this@openTab, null)?.let(tab.intent::setPackage)
    try {
        tab.launchUrl(this@openTab, Uri.parse(url))
    } catch (_: ActivityNotFoundException) {
        throw SiwcException("browser_missing")
    }
}

/**
 * The "Back to Yoin" link on the page the browser ends on (`yoin://auth/chatgpt/return`). Any site can open it: it
 * carries nothing, reads nothing, and does nothing unless a sign-in is out in the browser.
 */
class ChatGptReturnActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if ((application as YoinApplication).container.chatGpt.returnExpected) {
            ChatGptSignInActivity.bringToFront(this)
        }
        finish()
    }
}
