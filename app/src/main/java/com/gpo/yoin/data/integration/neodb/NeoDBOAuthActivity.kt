package com.gpo.yoin.data.integration.neodb

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.lifecycle.lifecycleScope
import com.gpo.yoin.MainActivity
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.local.NeoDBConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Drives NeoDB OAuth login for a specific instance. Not exported: only Yoin starts a sign-in.
 *
 * Flow:
 *  1. Register an OAuth app against the chosen NeoDB/Mastodon-compatible instance
 *  2. Open `/oauth/authorize` in a Custom Tab
 *  3. The browser lands on `yoin://auth/neodb/callback` ([NeoDBOAuthCallbackActivity], exported), which passes
 *     the redirect of the sign-in in progress on to here
 *  4. Exchange code for access token and return it to the caller
 *
 * If the process was killed behind the browser, the page that asked can be gone with it (Activity embedding drops
 * the Settings pages): the redirect then starts this Activity with nobody to return to, and it stores the sign-in
 * itself.
 */
class NeoDBOAuthActivity : ComponentActivity() {
    private val pending by lazy { NeoDBPendingSignIn(this) }
    private val api: NeoDBApi by lazy {
        NeoDBApi(
            client = OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build(),
            json = Json { ignoreUnknownKeys = true; isLenient = true },
        )
    }

    private var launchedAuthorization = false
    private var leftForBrowser = false
    private var exchangingCode = false
    private var terminalResultSent = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Recreated after the browser opened (the process was killed behind it): still waiting for the redirect, and
        // coming back without one is a cancel.
        launchedAuthorization = savedInstanceState?.getBoolean(SAVED_LAUNCHED) == true
        leftForBrowser = launchedAuthorization
        val data = intent?.data
        when {
            NeoDBPendingSignIn.isCallback(data) -> processRedirect(data!!)
            !launchedAuthorization -> startAuthorization()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val data = intent.data
        if (NeoDBPendingSignIn.isCallback(data)) processRedirect(data!!)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(SAVED_LAUNCHED, launchedAuthorization)
    }

    override fun onResume() {
        super.onResume()
        if (launchedAuthorization && leftForBrowser && !exchangingCode && !terminalResultSent) {
            finishCancelled()
        }
    }

    override fun onStop() {
        super.onStop()
        if (launchedAuthorization && !terminalResultSent) {
            leftForBrowser = true
        }
    }

    private fun startAuthorization() {
        val instance = neoDbSignInInstance(
            intent?.getStringExtra(NeoDBOAuthContract.EXTRA_INSTANCE),
        ) ?: run {
            finishWithFailure("Invalid NeoDB URL. Use an https:// address.")
            return
        }

        lifecycleScope.launch {
            try {
                val registration = withContext(Dispatchers.IO) {
                    api.registerOAuthApp(
                        instance = instance,
                        redirectUri = NeoDBPendingSignIn.CALLBACK_URI,
                        clientName = CLIENT_NAME,
                        website = APP_WEBSITE,
                    )
                }
                val state = UUID.randomUUID().toString()
                pending.start(
                    NeoDBPendingSignIn.Registration(instance, registration.clientId, registration.clientSecret),
                    state,
                )
                launchedAuthorization = true
                val authUrl = Uri.parse("$instance/oauth/authorize")
                    .buildUpon()
                    .appendQueryParameter("response_type", "code")
                    .appendQueryParameter("client_id", registration.clientId)
                    .appendQueryParameter("redirect_uri", NeoDBPendingSignIn.CALLBACK_URI)
                    .appendQueryParameter("scope", "read write")
                    .appendQueryParameter("state", state)
                    .build()
                CustomTabsIntent.Builder().build().launchUrl(this@NeoDBOAuthActivity, authUrl)
            } catch (cancelled: CancellationException) {
                // This instance is going away (a recreated one starts over): no result from here.
                throw cancelled
            } catch (t: Throwable) {
                finishWithFailure(t.message ?: "NeoDB sign-in failed", instance)
            }
        }
    }

    private fun processRedirect(data: Uri) {
        if (exchangingCode || terminalResultSent) return
        // Taken once: a redirect already used, or for another sign-in, changes nothing (onResume closes this page).
        val signIn = pending.take(data) ?: run {
            launchedAuthorization = true
            leftForBrowser = true
            return
        }
        val code = data.getQueryParameter("code")
        val error = data.getQueryParameter("error")
        if (error != null || code.isNullOrBlank()) {
            finishWithFailure(
                error?.let { "NeoDB auth error: $it" } ?: "NeoDB redirect missing required parameters",
                signIn.instance,
            )
            return
        }

        exchangingCode = true
        lifecycleScope.launch {
            try {
                val token = withContext(Dispatchers.IO) {
                    api.exchangeOAuthCode(
                        instance = signIn.instance,
                        clientId = signIn.clientId,
                        clientSecret = signIn.clientSecret,
                        code = code,
                        redirectUri = NeoDBPendingSignIn.CALLBACK_URI,
                    )
                }
                if (callingActivity == null) storeSignIn(signIn.instance, token.accessToken)
                finishWithSuccess(
                    instance = signIn.instance,
                    accessToken = token.accessToken,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                finishWithFailure(t.message ?: "NeoDB token exchange failed", signIn.instance)
            }
        }
    }

    private suspend fun storeSignIn(instance: String, accessToken: String) {
        val container = (application as YoinApplication).container
        withContext(Dispatchers.IO) {
            container.database.neoDbConfigDao().upsert(NeoDBConfig(instance = instance))
            container.neoDbTokenStore.writeToken(accessToken.trim())
        }
        // Yoin's first page, over the browser tab the sign-in left behind.
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    private fun finishWithSuccess(instance: String, accessToken: String) {
        terminalResultSent = true
        pending.clear()
        setResult(
            RESULT_OK,
            Intent().apply {
                putExtra(NeoDBOAuthContract.EXTRA_INSTANCE, instance)
                putExtra(NeoDBOAuthContract.EXTRA_ACCESS_TOKEN, accessToken)
            },
        )
        finish()
    }

    private fun finishWithFailure(message: String, instance: String? = null) {
        terminalResultSent = true
        pending.clear()
        setResult(
            RESULT_OK,
            Intent().apply {
                putExtra(NeoDBOAuthContract.EXTRA_FAILURE_MESSAGE, message)
                if (!instance.isNullOrBlank()) {
                    putExtra(NeoDBOAuthContract.EXTRA_INSTANCE, instance)
                }
            },
        )
        finish()
    }

    private fun finishCancelled() {
        terminalResultSent = true
        pending.clear()
        setResult(RESULT_CANCELED)
        finish()
    }

    private companion object {
        const val SAVED_LAUNCHED = "yoin.neodb.launched"
        const val CLIENT_NAME = "Yoin"
        const val APP_WEBSITE = "https://github.com/p2o51/Yoin"
    }
}
