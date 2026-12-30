package com.gpo.yoin.data.remote.chatgpt

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicBoolean

/** One ChatGPT account on this device: sign in, keep the tokens fresh, sign out. */
class SiwcSession(
    private val config: SiwcConfig,
    http: OkHttpClient,
    private val store: AccountStore,
    private val hostId: HostId,
    private val now: () -> Long = System::currentTimeMillis,
    /** Steps for the person watching. Never gets a token, a code, an id or an address. */
    private val log: (String) -> Unit = {}
) {
    private val api = TokenApi(config, http, now)
    private val signingIn = AtomicBoolean()

    /** Held by everything that reads or replaces the tokens, so two refreshes can't race one rotating token. */
    private val lock = Mutex()

    private val _account = MutableStateFlow<Account?>(null)
    val account: StateFlow<Account?> = _account.asStateFlow()

    /** Reads the saved login. Throws `storage_unreadable`; the next sign-in then replaces the file. */
    suspend fun load() = lock.withLock { _account.value = store.load() }

    /**
     * The whole sign-in. False when a login it replaced couldn't be revoked ([anotherAccount]). [openBrowser] gets the authorization URL once the listener is up; [page] makes the HTML
     * the browser shows at the end (true: go back to the app, the code has arrived); [onCallback] runs when the
     * browser's part is over. Until then cancelling stops everything; after it the exchange runs to its end, since
     * the code is spent by then.
     *
     * [anotherAccount] registers anew, as another ChatGPT account must; the one signed in stays until the new one
     * is checked, and only then is replaced and revoked.
     */
    suspend fun signIn(
        askConsentAgain: Boolean = false,
        anotherAccount: Boolean = false,
        openBrowser: suspend (url: String) -> Unit,
        page: (accepted: Boolean) -> String,
        onCallback: () -> Unit = {}
    ): Boolean {
        if (!signingIn.compareAndSet(false, true)) throw SiwcException("sign_in_in_progress")
        try {
            val saved = _account.value.takeUnless { anotherAccount }
            val attempt = SignInAttempt(saved?.clientId, config.issuer)
            val server = LoopbackServer.open(config.loopbackPort)
            val grant = server.use {
                log("listening on port ${server.port}")
                val url = attempt.authorizeUrl(
                    config,
                    server.redirectUri,
                    hostId.get(),
                    saved?.idToken,
                    askConsentAgain
                )
                var outcome: Result<SignInAttempt.Grant>? = null
                withTimeoutOrNull(config.signInTimeoutMs) {
                    openBrowser(url)
                    log(if (saved == null) "browser open, first registration" else "browser open, saved registration")
                    server.await { callback ->
                        val checked = runCatching { attempt.accept(callback) }
                        outcome = checked
                        page(checked.isSuccess)
                    }
                } ?: throw SiwcException("sign_in_timeout")
                onCallback()
                checkNotNull(outcome).getOrThrow()
            }
            log("callback accepted, listener closed")
            return withContext(NonCancellable) { finish(attempt, grant, server.redirectUri, saved) }
        } finally {
            signingIn.set(false)
        }
    }

    private suspend fun finish(
        attempt: SignInAttempt,
        grant: SignInAttempt.Grant,
        redirectUri: String,
        saved: Account?
    ): Boolean = lock.withLock {
        val before = _account.value
        // Kept from here on: if the exchange fails, the next try must use the issued client id, not register again.
        // Not over another account's registration: that one stays until this one is checked.
        if (before == null) commit(Account(grant.clientId))
        val reply = api.exchange(grant.clientId, grant.code, attempt.verifier, redirectUri)
        log("code exchanged")
        val identity = try {
            val identity = api.verifyIdToken(reply.idToken, grant.clientId, attempt.nonce)
            if (saved?.subject != null && saved.subject != identity.subject) throw SiwcException("account_mismatch")
            identity
        } catch (e: SiwcException) {
            // Tokens we refuse to keep shouldn't stay alive for 30 days either.
            reply.refresh?.let { api.revoke(grant.clientId, it, retry = false) }
            throw e
        }
        log("ID token checked")
        val tokens = Tokens(
            access = reply.access,
            refresh = reply.refresh,
            expiresAt = reply.expiresAt,
            scopes = reply.scopes.orEmpty(),
            earliestRefreshAt = reply.earliestRefreshAt
        )
        commit(Account(grant.clientId, identity.subject, identity.email, reply.idToken, tokens))
        log(if (tokens.planEnabled) "signed in, plan enabled" else "signed in without the plan permission")
        // Another account's login, replaced just now. (The same registration's older token is OpenAI's to rotate.)
        val replaced = before?.takeIf { it.clientId != grant.clientId }
        replaced?.tokens?.refresh?.let { api.revoke(replaced.clientId, it) } ?: true
    }

    /**
     * A usable access token, refreshed first when it is about to end. After a 401 pass the refused token as
     * [rejected]: it is refreshed once, unless somebody else already did.
     */
    suspend fun accessToken(rejected: String? = null): String = lock.withLock {
        val tokens = _account.value?.tokens ?: throw SiwcException("not_signed_in", loginRequired = true)
        val left = tokens.expiresAt - now()
        when {
            rejected != null && tokens.access != rejected -> tokens.access
            rejected != null -> refreshLocked().access
            left > REFRESH_BEFORE_MS -> tokens.access
            left > 0 && (tokens.earliestRefreshAt ?: 0) > now() -> tokens.access
            else -> try {
                refreshLocked().access
            } catch (e: SiwcException) {
                // A hiccup, and the old token still has minutes to live.
                if (e.loginRequired || left <= 0) throw e
                tokens.access
            }
        }
    }

    private suspend fun refreshLocked(): Tokens = withContext(NonCancellable) {
        val account = _account.value
        val old = account?.tokens ?: throw SiwcException("not_signed_in", loginRequired = true)
        val refreshToken = old.refresh ?: run {
            // No offline_access granted: nothing to refresh with.
            commit(account.with(tokens = null))
            throw SiwcException("no_refresh_token", loginRequired = true)
        }
        log("refreshing")
        val reply = try {
            api.refresh(account.clientId, refreshToken)
        } catch (e: SiwcException) {
            if (e.code !in DEAD_REFRESH_TOKEN) throw e
            commit(account.with(tokens = null))
            throw SiwcException(e.code, e.http, e.requestId, loginRequired = true)
        }
        val fresh = Tokens(
            access = reply.access,
            refresh = reply.refresh ?: refreshToken,
            expiresAt = reply.expiresAt,
            scopes = reply.scopes ?: old.scopes,
            earliestRefreshAt = reply.earliestRefreshAt
        )
        commit(account.with(tokens = fresh))
        log(if (reply.refresh != null) "refreshed, refresh token rotated" else "refreshed, same refresh token")
        fresh
    }

    /**
     * Revokes, then deletes the tokens here whatever the answer was. The registration stays, as the docs ask.
     * False: the server didn't confirm, and the person should disconnect the app in ChatGPT's settings.
     */
    suspend fun signOut(): Boolean = withContext(NonCancellable) {
        lock.withLock {
            val account = _account.value ?: return@withLock true
            val confirmed = account.tokens?.refresh?.let { api.revoke(account.clientId, it) } ?: true
            _account.value = Account(account.clientId, account.subject)
            try {
                store.save(_account.value)
            } catch (_: SiwcException) {
                // Writing failed (full disk?): deleting still works then, and the tokens must go.
                store.save(null)
            }
            confirmed
        }
    }

    /** Memory first: if the disk refuses, the rotated token at least lives as long as the process. */
    private fun commit(account: Account) {
        _account.value = account
        try {
            store.save(account)
        } catch (e: SiwcException) {
            log("not saved (${e.code}): lasts as long as the process")
        }
    }

    private companion object {
        const val REFRESH_BEFORE_MS = 5 * 60_000L

        /** "Unusable refresh token" in the docs' Errors and recovery. */
        val DEAD_REFRESH_TOKEN = setOf(
            "invalid_grant",
            "invalid_refresh_token",
            "token_expired",
            "refresh_token_expired",
            "refresh_token_invalidated",
            "refresh_token_reused"
        )
    }
}
