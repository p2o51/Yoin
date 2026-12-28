package com.gpo.yoin.shared.data.plex

import io.ktor.client.engine.HttpClientEngine
import io.ktor.http.HttpMethod
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.cancellation.CancellationException

/**
 * Finds the address a server answers at: on the local network, else over the internet, else through Plex's relay.
 *
 * Each address is asked `/identity`, which needs no token, and must name the right server. So no token is sent while
 * trying, and another device that happens to have the home server's private address on some other network never gets
 * one.
 */
class PlexConnector internal constructor(identity: PlexIdentity, engine: HttpClientEngine?) {

    constructor(identity: PlexIdentity) : this(identity, null)

    private val http = PlexHttp(identity, engine)

    /**
     * The best address of [server] that answers now. Ask again after a network change. Throws
     * [PlexErrorKind.NO_SECURE_CONNECTION] when the server has no https address yet and can't be reached over plain
     * http at home, [PlexErrorKind.UNREACHABLE] when nothing answered.
     */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun connect(server: PlexServer): PlexConnection {
        val usable = server.connections.filter { PlexAddressRules.mayCarryToken(it.uri) }
        // Home first, and https first in each; the sort is stable, so the server's own order holds within that.
        val (relays, direct) = usable
            .sortedWith(compareBy<PlexConnection> { it.kind }.thenByDescending { it.isSecure })
            .partition { it.kind == PlexConnectionKind.RELAY }
        // The relay is slow and narrow, and nearly always answers: only when nothing else does.
        (bestThatAnswers(server.id, direct) ?: bestThatAnswers(server.id, relays))?.let { return it }
        throw if (server.connections.isNotEmpty() && usable.none { it.isSecure }) {
            PlexException(PlexErrorKind.NO_SECURE_CONNECTION, "The Plex server has no https address yet")
        } else {
            PlexException(PlexErrorKind.UNREACHABLE, "The Plex server didn't answer at any address")
        }
    }

    /**
     * All asked at once; the first in order wins. Once one has answered, those before it get only [GRACE_MS] more: a
     * server in a container lists addresses nobody can reach, and away from home every home address is dead.
     */
    private suspend fun bestThatAnswers(serverId: String, candidates: List<PlexConnection>): PlexConnection? =
        coroutineScope {
            val results = Channel<Pair<Int, Boolean>>(Channel.UNLIMITED)
            candidates.forEachIndexed { i, candidate -> launch { results.send(i to answers(serverId, candidate)) } }
            val said = arrayOfNulls<Boolean>(candidates.size)
            suspend fun listenUntil(enough: () -> Boolean) {
                while (!enough()) results.receive().let { (i, answered) -> said[i] = answered }
            }
            listenUntil { true in said || null !in said }
            withTimeoutOrNull(GRACE_MS) { listenUntil { null !in said.takeWhile { it != true } } }
            coroutineContext.cancelChildren()
            candidates.getOrNull(said.indexOfFirst { it == true })
        }

    private suspend fun answers(serverId: String, connection: PlexConnection): Boolean = try {
        val reply = http.send(
            HttpMethod.Get,
            connection.uri + "/identity",
            token = null,
            timeoutMs = when (connection.kind) {
                PlexConnectionKind.LOCAL -> LOCAL_TIMEOUT_MS
                PlexConnectionKind.REMOTE -> REMOTE_TIMEOUT_MS
                PlexConnectionKind.RELAY -> RELAY_TIMEOUT_MS
            },
        )
        reply.container().machineIdentifier == serverId
    } catch (e: PlexException) {
        false
    }

    /** Releases the HTTP engine. Calls after this fail. */
    fun close() = http.close()

    internal companion object {
        const val GRACE_MS = 1_000L
        const val LOCAL_TIMEOUT_MS = 3_000L
        const val REMOTE_TIMEOUT_MS = 5_000L
        const val RELAY_TIMEOUT_MS = 10_000L
    }
}
