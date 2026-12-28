package com.gpo.yoin.shared.data.plex

import kotlinx.coroutines.runBlocking
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLAuthenticationChallenge
import platform.Foundation.NSURLSessionTask
import kotlin.concurrent.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class PlexClientsIosTest {
    /** Sends everything to a port nobody listens on, and remembers what was asked. */
    private class Nowhere : PlexReach {
        val asked = AtomicReference(emptyList<String>())

        override fun prepare(request: NSMutableURLRequest) {
            asked.value += request.URL?.absoluteString.orEmpty()
            request.setURL(NSURL(string = "http://127.0.0.1:1/"))
        }

        override fun check(task: NSURLSessionTask, challenge: NSURLAuthenticationChallenge) = PlexTrust.SYSTEM
    }

    private val identity = PlexIdentity("test-client", "1.0", "iOS", null, null, null)
    private val reach = Nowhere()
    private val clients = PlexClients(identity, reach)
    private val home = PlexConnection("https://192-0-2-10.abc.plex.direct:32400", PlexConnectionKind.LOCAL)
    private val server = PlexServer("srv1", "Attic", true, null, PlexToken("SECRET"), listOf(home))

    @Test
    fun everyClientAsksTheReach() = runBlocking {
        val account = assertFailsWith<PlexException> { clients.account().servers(PlexToken("SECRET")) }
        assertEquals(PlexErrorKind.NETWORK, account.kind)
        assertFailsWith<PlexException> { clients.connector().connect(server) }
        val client = assertFailsWith<PlexException> { clients.client(server, home).libraries() }
        assertFalse("SECRET" in client.message.orEmpty())
        assertEquals(
            listOf("plex.tv", "192-0-2-10.abc.plex.direct", "192-0-2-10.abc.plex.direct"),
            reach.asked.value.map { NSURL(string = it).host },
        )
    }

    @Test
    fun closingOneClientLeavesTheOthersWorking() = runBlocking {
        clients.account().close()
        val e = assertFailsWith<PlexException> { clients.client(server, home).libraries() }
        assertEquals(PlexErrorKind.NETWORK, e.kind)
        assertEquals(1, reach.asked.value.size)
    }
}
