package com.gpo.yoin.desktop.auth

import java.io.ByteArrayInputStream
import java.net.BindException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The one-shot loopback listener the sign-ins use off the Mac: redirect URI, request parsing, what it answers. */
class LoopbackRedirectTest {
    private val received = CopyOnWriteArrayList<Map<String, String>>()
    private val arrived = CountDownLatch(1)
    private val open = mutableListOf<LoopbackRedirect>()

    @AfterTest
    fun tearDown() = open.forEach { it.close() }

    private fun listen(port: Int = 0, path: String = "/", fallback: Boolean = false) =
        LoopbackRedirect.open(port, path, fallback) { q -> received += q; arrived.countDown() }.also { open += it }

    private fun get(url: String): Pair<Int, String> {
        val c = URI(url).toURL().openConnection() as HttpURLConnection
        return try {
            val code = c.responseCode
            code to ((if (code < 400) c.inputStream else c.errorStream)?.readAllBytes()?.decodeToString().orEmpty())
        } finally {
            c.disconnect()
        }
    }

    @Test
    fun should_buildAHttpLoopbackRedirect_when_listeningOnAnOsAssignedPort() {
        val l = listen()
        assertTrue(l.port > 0)
        assertEquals("http://127.0.0.1:${l.port}/", l.redirectUri)
        assertEquals("http://127.0.0.1:43819/callback", LoopbackRedirect.uri(43819, "/callback"))
        assertTrue(LoopbackRedirect.isLoopback(l.redirectUri))
        assertTrue(!LoopbackRedirect.isLoopback("yoin://auth/spotify/callback"))
    }

    @Test
    fun should_parseTheCodeAndState_when_readingARequestLine() {
        val r = LoopbackRedirect.parseRequestLine("GET /callback?code=4%2F0Abc&state=s%201&scope=a+b HTTP/1.1")!!
        assertEquals("GET", r.method)
        assertEquals("/callback", r.path)
        assertEquals(mapOf("code" to "4/0Abc", "state" to "s 1", "scope" to "a b"), r.query)
        assertEquals(LoopbackRedirect.Request("GET", "/", emptyMap()), LoopbackRedirect.parseRequestLine("GET / HTTP/1.1"))
        assertEquals(mapOf("error" to "access_denied"), LoopbackRedirect.parseRequestLine("GET /?error=access_denied&error=x HTTP/1.1")!!.query)
        assertNull(LoopbackRedirect.parseRequestLine("garbage"))
        assertNull(LoopbackRedirect.parseRequestLine("GET http://evil/ HTTP/1.1"))
        assertEquals(
            "GET /?code=a HTTP/1.1",
            LoopbackRedirect.readRequestHead(ByteArrayInputStream("GET /?code=a HTTP/1.1\r\nHost: x\r\n\r\nbody".toByteArray())),
        )
        assertNull(LoopbackRedirect.readRequestHead(ByteArrayInputStream(ByteArray(0))))
    }

    @Test
    fun should_handOverTheCodeOnceAndShowTheClosePage_when_theBrowserComesBack() {
        val l = listen(path = "/callback")
        // Not the redirect: a favicon, the wrong path, the right path without a code.
        assertEquals(404, get("http://127.0.0.1:${l.port}/favicon.ico").first)
        assertEquals(404, get("http://127.0.0.1:${l.port}/?code=x&state=y").first)
        assertEquals(404, get("http://127.0.0.1:${l.port}/callback").first)
        assertTrue(received.isEmpty())
        val (status, page) = get("${l.redirectUri}?code=abc&state=s1")
        assertEquals(200, status)
        assertTrue("close this tab" in page, page)
        assertTrue(arrived.await(5, TimeUnit.SECONDS))
        assertEquals(listOf(mapOf("code" to "abc", "state" to "s1")), received.toList())
        // A reload shows the page again but hands nothing more over.
        assertEquals(200, get("${l.redirectUri}?code=abc&state=s1").first)
        assertEquals(1, received.size)
    }

    @Test
    fun should_takeAnError_when_theUserDeclines() {
        val l = listen()
        assertEquals(200, LoopbackRedirect.deliver("${l.redirectUri}?error=access_denied&state=s1"))
        assertTrue(arrived.await(5, TimeUnit.SECONDS))
        assertEquals(mapOf("error" to "access_denied", "state" to "s1"), received.single())
    }

    @Test
    fun should_notWaitForAnIdleConnection_when_theRedirectArrivesOnAnother() {
        val l = listen()
        // A browser preconnect that never sends a request.
        Socket("127.0.0.1", l.port).use {
            val started = System.nanoTime()
            assertEquals(200, LoopbackRedirect.deliver("${l.redirectUri}?code=c&state=s"))
            assertTrue((System.nanoTime() - started) / 1_000_000 < LoopbackRedirect.READ_TIMEOUT_MS)
        }
        assertEquals("c", received.single()["code"])
    }

    @Test
    fun should_stopListening_when_closed() {
        val l = listen()
        val port = l.port
        l.close()
        assertFailsWith<java.io.IOException> { Socket("127.0.0.1", port).close() }
    }

    @Test
    fun should_fallBackToAnyPort_when_theFixedOneIsTaken() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { taken ->
            assertFailsWith<BindException> { listen(port = taken.localPort) }
            val l = listen(port = taken.localPort, path = "/callback", fallback = true)
            assertNotEquals(taken.localPort, l.port)
            assertEquals(200, LoopbackRedirect.deliver("${l.redirectUri}?code=z&state=s"))
            assertEquals("z", received.single()["code"])
        }
    }
}
