package com.gpo.yoin.data.source.plex

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.shared.data.plex.PlexAccountClient
import com.gpo.yoin.shared.data.plex.PlexClients
import com.gpo.yoin.shared.data.plex.PlexErrorKind
import com.gpo.yoin.shared.data.plex.PlexException
import com.gpo.yoin.shared.data.plex.PlexLibrary
import com.gpo.yoin.shared.data.plex.PlexPin
import com.gpo.yoin.shared.data.plex.PlexServer
import com.gpo.yoin.shared.data.plex.PlexToken
import com.gpo.yoin.shared.data.plex.PlexUser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Signing in to Plex: a PIN, Plex's page in the browser, then the server and its music library, each asked about only
 * when there is more than one. This asks plex.tv until the user is done there; the page only calls Yoin back.
 *
 * [existing]: the account being signed in to again. It must stay the same Plex user on the same server, or the ratings
 * and notes kept for one account would become another's; its library is kept while it is there.
 */
class PlexSignIn(
    private val clients: PlexClients,
    private val pending: PlexPendingSignIn,
    private val scope: CoroutineScope,
    private val existing: suspend () -> ProfileCredentials.Plex?,
    private val openPage: (url: String) -> Unit,
    /** The user is done in the browser and may still be looking at it. */
    private val onPageDone: () -> Unit,
    /** Creates or updates the account. */
    private val save: suspend (credentials: ProfileCredentials.Plex, user: PlexUser) -> Unit,
) {
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private var job: Job? = null
    private var page: String? = null
    private var account: Account? = null
    private var server: PlexServer? = null

    fun start() = launch(State.Opening) {
        val account = clients.account()
        try {
            val pin = account.createPin()
            pending.start(pin)
            val url = account.authUrl(pin, PLEX_RETURN_PAGE).also { page = it }
            _state.value = State.InBrowser
            openPage(url)
            signedIn(account.tokenFromPage(pin))
        } finally {
            account.close()
        }
    }

    /** Goes on with a sign-in whose browser page outlived Yoin's process. */
    fun resume() {
        val pin = pending.pin() ?: return
        launch(State.InBrowser) {
            val account = clients.account()
            try {
                page = account.authUrl(pin, PLEX_RETURN_PAGE)
                signedIn(account.tokenFromPage(pin))
            } finally {
                account.close()
            }
        }
    }

    /**
     * The page's end is told twice: Plex sends the browser to [PLEX_RETURN_PAGE], and plex.tv gives the token. Behind the
     * browser Android keeps Yoin off the network, so the callback is what brings it back; the token alone is proof.
     */
    private suspend fun PlexAccountClient.tokenFromPage(pin: PlexPin): PlexToken = coroutineScope {
        val returning = launch { pending.returned.collect { onPageDone() } }
        try {
            awaitToken(pin)
        } finally {
            returning.cancel()
        }
    }

    /** Plex's page again, for a tab closed too early. */
    fun openAgain() {
        page?.takeIf { _state.value == State.InBrowser }?.let(openPage)
    }

    fun pickServer(id: String) {
        val account = account ?: return
        val server = account.servers.firstOrNull { it.id == id } ?: return
        launch(State.Connecting) {
            try {
                connect(account, server)
            } catch (e: PlexException) {
                // Off, out of reach or refusing: another may not be, and the sign-in still holds.
                _state.value = State.PickServer(account.servers, Problem.Plex(e))
            }
        }
    }

    /** From one server's libraries back to the servers. */
    fun otherServers() {
        val account = account ?: return
        if ((_state.value as? State.PickLibrary)?.otherServers == true) _state.value = State.PickServer(account.servers)
    }

    fun pickLibrary(id: String) {
        val library = (_state.value as? State.PickLibrary)?.libraries?.firstOrNull { it.id == id } ?: return
        launch(State.Connecting) { finish(library) }
    }

    fun cancel() {
        job?.cancel()
        forget()
        _state.value = State.Idle
    }

    private fun launch(first: State, block: suspend () -> Unit) {
        job?.cancel()
        _state.value = first
        job = scope.launch {
            try {
                block()
            } catch (e: PlexException) {
                forget()
                _state.value = State.Failed(
                    if (e.kind == PlexErrorKind.SIGN_IN_EXPIRED) Problem.Expired else Problem.Plex(e),
                )
            }
        }
    }

    private suspend fun signedIn(token: PlexToken) {
        _state.value = State.Connecting
        onPageDone()
        val plexTv = clients.account()
        val account = try {
            Account(token, plexTv.user(token), plexTv.servers(token))
        } finally {
            plexTv.close()
        }
        this.account = account
        val known = existing()
        when {
            known != null && known.userId != account.user.uuid -> fail(Problem.OtherAccount)
            known != null -> when (val server = account.servers.firstOrNull { it.id == known.server.id }) {
                null -> fail(Problem.ServerGone(known.server.name))
                else -> connect(account, server, keepLibrary = known.libraryId)
            }
            account.servers.isEmpty() -> fail(Problem.NoServer)
            account.servers.size == 1 -> connect(account, account.servers.single())
            else -> _state.value = State.PickServer(account.servers)
        }
    }

    private suspend fun connect(account: Account, server: PlexServer, keepLibrary: String? = null) {
        val connector = clients.connector()
        val connection = try {
            connector.connect(server)
        } finally {
            connector.close()
        }
        val client = clients.client(server, connection)
        val libraries = try {
            client.libraries()
        } finally {
            client.close()
        }
        this.server = server
        val kept = libraries.firstOrNull { it.id == keepLibrary }
        when {
            kept != null -> finish(kept)
            libraries.isNotEmpty() -> if (libraries.size == 1) {
                finish(libraries.single())
            } else {
                _state.value = State.PickLibrary(libraries, account.servers.size > 1 && keepLibrary == null)
            }
            // Another server may have the music.
            account.servers.size > 1 && keepLibrary == null ->
                _state.value = State.PickServer(account.servers, Problem.NoMusic(server.name))
            else -> fail(Problem.NoMusic(server.name))
        }
    }

    private suspend fun finish(library: PlexLibrary) {
        val account = account ?: return
        val server = server ?: return
        save(
            ProfileCredentials.Plex(
                accountToken = account.token.value,
                userId = account.user.uuid,
                userName = account.user.title?.takeIf { it.isNotBlank() } ?: account.user.username,
                server = server.toCredentials(),
                libraryId = library.id,
                libraryTitle = library.title,
            ),
            account.user,
        )
        forget()
        _state.value = State.Idle
    }

    private fun fail(problem: Problem) {
        forget()
        _state.value = State.Failed(problem)
    }

    private fun forget() {
        pending.clear()
        page = null
        account = null
        server = null
    }

    private class Account(val token: PlexToken, val user: PlexUser, val servers: List<PlexServer>)

    sealed interface State {
        data object Idle : State

        /** Asking plex.tv for the page. */
        data object Opening : State
        data object InBrowser : State
        data object Connecting : State
        data class PickServer(val servers: List<PlexServer>, val problem: Problem? = null) : State

        /** [otherServers]: there are more to go back to. */
        data class PickLibrary(val libraries: List<PlexLibrary>, val otherServers: Boolean = false) : State
        data class Failed(val problem: Problem) : State
    }

    sealed interface Problem {
        data class Plex(val error: PlexException) : Problem
        data object Expired : Problem
        data object OtherAccount : Problem
        data object NoServer : Problem
        data class ServerGone(val name: String) : Problem
        data class NoMusic(val server: String) : Problem
    }
}

/**
 * Where Plex's page sends the browser when the user is done, and where that page sends it on: [PlexCallbackActivity].
 * Plex takes only a web address; given an app's own it opens its home page and never signs in. Neither carries anything.
 */
internal const val PLEX_RETURN_PAGE = "https://yoin.gojyuplus.com/plex"
internal const val PLEX_CALLBACK = "yoin://auth/plex/callback"

/** The PIN waiting for the browser, kept because the process can die behind it. It opens nothing without the sign-in. */
class PlexPendingSignIn(context: Context, private val clock: () -> Long = System::currentTimeMillis) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _returned = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The browser came back from Plex's page. */
    val returned: SharedFlow<Unit> = _returned.asSharedFlow()

    fun pageReturned() {
        if (pin() != null) _returned.tryEmit(Unit)
    }

    fun start(pin: PlexPin) = prefs.edit {
        putLong(KEY_ID, pin.id)
        putString(KEY_CODE, pin.code)
        putLong(KEY_EXPIRES_AT, clock() + pin.expiresInSec * 1000L)
    }

    fun pin(): PlexPin? {
        val code = prefs.getString(KEY_CODE, null) ?: return null
        val left = (prefs.getLong(KEY_EXPIRES_AT, 0) - clock()) / 1000
        return if (left > 0) PlexPin(prefs.getLong(KEY_ID, 0), code, left.toInt()) else null
    }

    fun clear() = prefs.edit {
        remove(KEY_ID)
        remove(KEY_CODE)
        remove(KEY_EXPIRES_AT)
    }

    private companion object {
        const val PREFS_NAME = "yoin_plex_sign_in"
        const val KEY_ID = "pin_id"
        const val KEY_CODE = "pin_code"
        const val KEY_EXPIRES_AT = "expires_at"
    }
}
