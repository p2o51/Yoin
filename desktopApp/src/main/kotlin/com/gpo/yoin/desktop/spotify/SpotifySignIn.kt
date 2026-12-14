package com.gpo.yoin.desktop.spotify

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The sign-in round trip (Android `SpotifyOAuthActivity`): open Spotify's authorize page in the browser with a
 * fresh PKCE pair and state, wait for `yoin://auth/spotify/callback` ([handleCallback], from the URL-scheme
 * handler), check the state, swap the code for tokens and read `/me`. One sign-in at a time; a new one cancels
 * the old.
 */
class SpotifySignIn(
    private val http: SpotifyHttp,
    private val openUrl: (String) -> Unit,
    private val authBase: String = SpotifyAuthConfig.authBase(),
    private val apiBase: String = SpotifyAuthConfig.apiBase(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    sealed interface Result {
        data class Success(val tokens: SpotifyTokens, val me: SpotifyMe) : Result
        data class Failed(val message: String) : Result
        data object Cancelled : Result
    }

    private class Pending(val state: String, val verifier: String, val clientId: String) {
        val callback = CompletableDeferred<SpotifyCallback>()
    }

    @Volatile
    private var pending: Pending? = null

    /** The authorize URL of the sign-in under way (tests and the dev hook follow it instead of a browser). */
    @Volatile
    var lastAuthorizeUrl: String? = null
        private set

    val inProgress: Boolean get() = pending != null

    suspend fun signIn(clientId: String, timeoutMs: Long = 10 * 60_000L): Result {
        val id = clientId.trim()
        if (id.isEmpty()) return Result.Failed("Add your Spotify Client ID first")
        cancel()
        val pkce = SpotifyPkce.generate()
        val p = Pending(SpotifyPkce.state(), pkce.verifier, id)
        pending = p
        val auth = SpotifyAuthService(http, authBase)
        try {
            val url = auth.authorizeUrl(id, pkce.challenge, p.state)
            lastAuthorizeUrl = url
            openUrl(url)
            val cb = withTimeoutOrNull(timeoutMs) { p.callback.await() } ?: return Result.Cancelled
            return when (cb) {
                is SpotifyCallback.Error -> if (cb.error == "access_denied" || cb.error == "cancelled") Result.Cancelled else Result.Failed("Spotify auth error: ${cb.error}")
                is SpotifyCallback.Code -> {
                    if (cb.state != p.state) return Result.Failed("Spotify state nonce mismatch — possible replay")
                    val token = auth.exchangeCode(cb.code, p.verifier, id)
                    val refresh = token.refreshToken ?: return Result.Failed("Spotify did not return a refresh token")
                    val tokens = SpotifyTokens(
                        accessToken = token.accessToken,
                        refreshToken = refresh,
                        expiresAtEpochMs = now() + token.expiresInSec * 1_000,
                        scopes = token.scope?.split(' ')?.filter(String::isNotBlank).orEmpty(),
                        clientId = id,
                    )
                    val me = SpotifyApi(SpotifyTransport(http, auth, tokens), apiBase).me()
                    Result.Success(tokens, me)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SpotifyAuthException) {
            return Result.Failed(e.message ?: "Spotify auth failed")
        } catch (e: Throwable) {
            return Result.Failed(e.message ?: "Spotify auth failed")
        } finally {
            if (pending === p) pending = null
        }
    }

    /** `yoin://auth/spotify/callback?…` arrived. True when it was Spotify's (even one no sign-in waits for). */
    fun handleCallback(uri: String): Boolean {
        val cb = SpotifyCallback.parse(uri) ?: return false
        pending?.callback?.complete(cb)
        return true
    }

    fun cancel() {
        pending?.callback?.complete(SpotifyCallback.Error("cancelled", null))
        pending = null
    }
}
