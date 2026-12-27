package com.gpo.yoin.shared.data.plex

import io.ktor.client.engine.HttpClientEngine
import io.ktor.http.HttpMethod
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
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
        for (kind in PlexConnectionKind.entries) {
            // https first; the sort is stable, so the server's own order holds within each.
            val candidates = usable.filter { it.kind == kind }.sortedByDescending { it.isSecure }
            firstThatAnswers(server.id, candidates)?.let { return it }
        }
        throw if (server.connections.isNotEmpty() && usable.none { it.isSecure }) {
            PlexException(PlexErrorKind.NO_SECURE_CONNECTION, "The Plex server has no https address yet")
        } else {
            PlexException(PlexErrorKind.UNREACHABLE, "The Plex server didn't answer at any address")
        }
    }

    /** All asked at once, so one dead address costs one timeout and not one each; the first in order wins. */
    private suspend fun firstThatAnswers(serverId: String, candidates: List<PlexConnection>): PlexConnection? =
        coroutineScope {
            val answers = candidates.map { candidate -> candidate to async { answers(serverId, candidate) } }
            val found = answers.firstOrNull { (_, answer) -> answer.await() }?.first
            coroutineContext.cancelChildren()
            found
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
        const val LOCAL_TIMEOUT_MS = 3_000L
        const val REMOTE_TIMEOUT_MS = 5_000L
        const val RELAY_TIMEOUT_MS = 10_000L
    }
}
