package com.gpo.yoin.data.source.plex

import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.shared.data.plex.PlexClient
import com.gpo.yoin.shared.data.plex.PlexClients
import com.gpo.yoin.shared.data.plex.PlexConnection
import com.gpo.yoin.shared.data.plex.PlexConnectionKind
import com.gpo.yoin.shared.data.plex.PlexConnector
import com.gpo.yoin.shared.data.plex.PlexErrorKind
import com.gpo.yoin.shared.data.plex.PlexException
import com.gpo.yoin.shared.data.plex.PlexServer
import com.gpo.yoin.shared.data.plex.PlexToken
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One Plex account's way to its server, shared by its library reads, the player and the pictures: which address
 * answers now, and the token that opens it.
 *
 * - The server is looked for when first needed, once for everyone waiting, and again after [reconnect] (the network
 *   changed) or a lost connection. Where no address answers, plex.tv is asked for the current ones.
 * - A 401 means the server's token may have changed: plex.tv's list is read again before anyone bothers the user. Only
 *   when plex.tv turns the account down or no longer lists the server is the sign-in over ([onSignedOut]). A server
 *   that refuses the very token plex.tv gives for it (one just restarted, without internet) is waited for: signing in
 *   again would bring the same token.
 */
class PlexSession internal constructor(
    val profileId: String,
    credentials: ProfileCredentials.Plex,
    private val clients: PlexClients,
    private val connector: PlexConnector,
    private val scope: CoroutineScope,
    /** The server's token or addresses changed: keep these. */
    private val onRenewed: suspend (ProfileCredentials.Plex) -> Unit,
    private val onSignedOut: suspend () -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Failure(val error: PlexException, val until: Long)

    @Volatile
    var credentials: ProfileCredentials.Plex = credentials
        private set

    private val lock = Any()
    private var client: PlexClient? = null

    /** When a better address than [client]'s was last looked for. */
    private var lookedAt = 0L
    private var attempt: Deferred<PlexClient>? = null
    private var failure: Failure? = null

    /** Moves on with every [reconnect]: an address found before the network changed is looked for again. */
    private var generation = 0
    private var closed = false
    private val renewing = Mutex()

    /** What a refusal means while plex.tv says the token is right: a screen of covers must not each ask it anew. */
    private var refusal: Failure? = null

    /** The server at the address that answers now. */
    suspend fun client(): PlexClient {
        val search = synchronized(lock) {
            if (credentials.revoked) throw signedOut()
            client?.let { return it.also(::lookForBetter) }
            // A screen of covers must not each spend the timeouts anew.
            failure?.takeIf { it.until > clock() }?.let { throw it.error }
            attempt ?: search().also { attempt = it }
        }
        search.start()
        return try {
            search.await()
        } catch (cancelled: CancellationException) {
            // Ours to stop, or the search's own scope ending: only the first is a cancellation.
            currentCoroutineContext().ensureActive()
            throw PlexException(PlexErrorKind.NETWORK, "The search for the Plex server was stopped")
        }
    }

    /**
     * [block] with a working client, tried a second time after a renewed token or a lost connection. [repeatable] false
     * for a request that may have arrived although its answer didn't, and must not count twice.
     */
    suspend fun <T> call(repeatable: Boolean = true, block: suspend (PlexClient) -> T): T {
        val used = client()
        return try {
            block(used)
        } catch (e: PlexException) {
            if (!recover(used, e) || (!repeatable && !e.isAuthFailure)) throw e
            val again = client()
            // The same address already took its time once.
            if (e.kind == PlexErrorKind.TIMEOUT && again.connection == used.connection) throw e
            block(again)
        }
    }

    /**
     * After [error] from [used]: true when asking [client] again may go better. Throws when the sign-in is over, or
     * when the token is still good and only this request was refused.
     */
    suspend fun recover(used: PlexClient, error: PlexException): Boolean = when (error.kind) {
        PlexErrorKind.UNAUTHORIZED -> renew(used)
        PlexErrorKind.NETWORK, PlexErrorKind.TIMEOUT -> {
            forget(used)
            true
        }
        else -> false
    }

    /** The network changed: the next request looks for the best address again. Songs already streaming go on. */
    fun reconnect() = synchronized(lock) {
        generation++
        client = null
        failure = null
    }

    /** Replaced by another sign-in, or its account deleted: nothing it still learns is kept. */
    internal fun close() = synchronized(lock) { closed = true }

    /** Whether [other] is this same sign-in, whatever plex.tv has said about the server since. */
    internal fun isFor(other: ProfileCredentials.Plex): Boolean = credentials.let {
        it.accountToken == other.accountToken && it.server.id == other.server.id &&
            it.libraryId == other.libraryId && it.revoked == other.revoked
    }

    private fun forget(used: PlexClient) = synchronized(lock) { if (client === used) client = null }

    private fun search(): Deferred<PlexClient> = scope.async(start = CoroutineStart.LAZY) {
        var found: Result<PlexClient>
        while (true) {
            val before = synchronized(lock) { generation }
            found = try {
                Result.success(find())
            } catch (e: PlexException) {
                Result.failure(e)
            }
            val done = synchronized(lock) {
                if (generation != before) {
                    false
                } else {
                    attempt = null
                    client = found.getOrNull()
                    lookedAt = clock()
                    failure = (found.exceptionOrNull() as? PlexException)?.let { Failure(it, clock() + FAILED_FOR_MS) }
                    true
                }
            }
            if (done) break
        }
        found.getOrThrow()
    }

    /**
     * The relay nearly always answers, and the internet may too while home wakes up: from there, now and then, the way
     * home is tried again beside the requests, which go on as they are.
     */
    private fun lookForBetter(now: PlexClient) {
        if (now.connection.kind == PlexConnectionKind.LOCAL || clock() - lookedAt < LOOK_AGAIN_MS) return
        lookedAt = clock()
        scope.launch {
            val best = try {
                connector.connect(credentials.server.toPlex())
            } catch (e: PlexException) {
                return@launch
            }
            if (best.kind >= now.connection.kind) return@launch
            synchronized(lock) { if (client === now) client = clients.client(now.server, best) }
        }
    }

    private suspend fun find(): PlexClient {
        val known = credentials.server.toPlex()
        val connection = try {
            connector.connect(known)
        } catch (e: PlexException) {
            if (e.kind != PlexErrorKind.UNREACHABLE && e.kind != PlexErrorKind.NO_SECURE_CONNECTION) throw e
            // The server may have moved since plex.tv last listed it.
            val listed = readServer() ?: throw e
            if (listed.connections == known.connections) throw e
            connector.connect(listed)
        }
        return clients.client(credentials.server.toPlex(), connection)
    }

    private suspend fun renew(used: PlexClient): Boolean = renewing.withLock {
        // Someone else's 401 already brought a new token.
        if (credentials.server.accessToken != used.server.accessToken.value) {
            forgetOldToken()
            return true
        }
        refusal?.takeIf { it.until > clock() }?.let { throw it.error }
        val listed = readServer() ?: return false
        if (listed.accessToken == used.server.accessToken) {
            val error = if (opensNothing(used)) {
                PlexException(PlexErrorKind.HTTP, "The Plex server lets nobody in just now", httpStatus = 401)
            } else {
                PlexException(PlexErrorKind.FORBIDDEN, "The Plex server refused this one request", httpStatus = 401)
            }
            refusal = Failure(error, clock() + TOKEN_GOOD_MS)
            throw error
        }
        forgetOldToken()
        true
    }

    /** The client may be a newer one than the refused one, made with the same old token after the network changed. */
    private fun forgetOldToken() = synchronized(lock) {
        if (client?.server?.accessToken?.value != credentials.server.accessToken) client = null
    }

    /** Whether [used]'s token is refused for the libraries too, which any account on the server may read. */
    private suspend fun opensNothing(used: PlexClient): Boolean = try {
        used.libraries()
        false
    } catch (e: PlexException) {
        if (!e.isAuthFailure) throw e
        true
    }

    /** The server as plex.tv lists it now, kept; null when plex.tv can't say. */
    private suspend fun readServer(): PlexServer? {
        val account = clients.account()
        val servers = try {
            account.servers(PlexToken(credentials.accountToken))
        } catch (e: PlexException) {
            if (e.isAuthFailure) endSignIn()
            return null
        } finally {
            account.close()
        }
        // No server at all is more often plex.tv's bad moment than the last one taken away.
        if (servers.isEmpty()) return null
        val listed = servers.firstOrNull { it.id == credentials.server.id } ?: endSignIn()
        val renewed = credentials.copy(server = listed.toCredentials())
        if (renewed != credentials) {
            credentials = renewed
            // Kept or not (a full disk, a keystore error), it works for as long as the app runs.
            if (!synchronized(lock) { closed }) runSuspendCatching { onRenewed(renewed) }
        }
        return listed
    }

    private suspend fun endSignIn(): Nothing {
        credentials = credentials.copy(revoked = true)
        if (!synchronized(lock) { closed }) runSuspendCatching { onSignedOut() }
        throw signedOut()
    }

    private fun signedOut() = PlexException(PlexErrorKind.UNAUTHORIZED, "The Plex sign-in is over", httpStatus = 401)

    private companion object {
        const val FAILED_FOR_MS = 5_000L
        const val LOOK_AGAIN_MS = 5 * 60_000L
        const val TOKEN_GOOD_MS = 30_000L
    }
}

internal fun ProfileCredentials.Plex.Server.toPlex(): PlexServer = PlexServer(
    id = id,
    name = name,
    owned = owned,
    version = null,
    accessToken = PlexToken(accessToken),
    connections = connections.mapNotNull { connection ->
        PlexConnectionKind.entries.firstOrNull { it.name == connection.kind }?.let { PlexConnection(connection.uri, it) }
    },
)

internal fun PlexServer.toCredentials(): ProfileCredentials.Plex.Server = ProfileCredentials.Plex.Server(
    id = id,
    name = name,
    owned = owned,
    accessToken = accessToken.value,
    connections = connections.map { ProfileCredentials.Plex.Connection(it.uri, it.kind.name) },
)
