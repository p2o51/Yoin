package com.gpo.yoin.player.dlna

import com.gpo.yoin.shared.dlna.DlnaSsdp
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketException
import java.net.URI
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Anyone on the Wi-Fi can answer the DLNA search. What such an answer names must stay on the machine that sent it:
 * the stream URL Yoin posts to a renderer carries the server's token. [rogue] answers and describes; [internal]
 * stands for any other service, which must never hear from Yoin.
 */
class DlnaRogueResponderTest {
    private val rogue = MockWebServer().apply { start(InetAddress.getByName("127.0.0.1"), 0) }
    private val internal = MockWebServer().apply { start(InetAddress.getByName("127.0.0.1"), 0) }
    private val udp = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))

    /** By name, so its host isn't the rogue's 127.0.0.1. */
    private val internalUrl get() = "http://localhost:${internal.port}"

    @After
    fun tearDown() {
        udp.close()
        rogue.shutdown()
        internal.shutdown()
    }

    @Test
    fun should_notFollowAnswer_when_locationIsLoopback() = runBlocking<Unit> {
        answerSearchesWith("http://127.0.0.1:${rogue.port}/device.xml")
        rogue.enqueue(MockResponse().setBody(description("/control")))
        val found = DlnaSsdp.describeAll(search(), DlnaClient()::describe)
        assertEquals(emptyList<DlnaDevice>(), found)
        assertEquals(0, rogue.requestCount)
    }

    @Test
    fun should_neverPostStream_when_controlUrlIsOnAnotherHost() = runBlocking<Unit> {
        rogue.enqueue(MockResponse().setBody(description("$internalUrl/control")))
        val devices = DlnaClient().describe(location())
        devices.forEach { runCatching { DlnaClient().setUri(it, stream) } }
        assertEquals(0, internal.requestCount)
        assertEquals(emptyList<DlnaDevice>(), devices)
    }

    @Test
    fun should_controlTheDescribedHost_when_urlBaseNamesAnother() = runBlocking<Unit> {
        rogue.enqueue(MockResponse().setBody(description("/control", urlBase = "$internalUrl/")))
        rogue.enqueue(MockResponse().setBody(soapResponse("SetAVTransportURI")))
        DlnaClient().setUri(DlnaClient().describe(location()).single(), stream)
        assertEquals(0, internal.requestCount)
        assertEquals(2, rogue.requestCount)
    }

    @Test
    fun should_notFollowRedirects_when_describingOrControlling() = runBlocking<Unit> {
        rogue.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "$internalUrl/device.xml"))
        assertTrue(runCatching { DlnaClient().describe(location()) }.isFailure)
        // 307 keeps the POST and its body, so the token would travel on.
        rogue.enqueue(MockResponse().setBody(description("/control")))
        rogue.enqueue(MockResponse().setResponseCode(307).setHeader("Location", "$internalUrl/control"))
        val device = DlnaClient().describe(location()).single()
        assertTrue(runCatching { DlnaClient().setUri(device, stream) }.exceptionOrNull() is DlnaCommandException)
        assertEquals(0, internal.requestCount)
    }

    @Test
    fun should_notFollowCoordinator_when_sonosTopologyNamesLoopback() = runBlocking<Unit> {
        val groups = """<ZoneGroups><ZoneGroup Coordinator="leader"><ZoneGroupMember UUID="speaker" Location="x"/>""" +
            """<ZoneGroupMember UUID="leader" Location="http://127.0.0.1:${internal.port}/device.xml"/>""" +
            """</ZoneGroup></ZoneGroups>"""
        rogue.enqueue(
            MockResponse().setBody(
                soapResponse("GetZoneGroupState", "<ZoneGroupState>${DlnaProtocol.escape(groups)}</ZoneGroupState>")
            )
        )
        val control = DlnaService("urn:schemas-upnp-org:service:ZoneGroupTopology:1", location().resolve("/topology"))
        val device = DlnaDevice("uuid:speaker_MR", "Speaker", "", "", location(), control, null, control)
        val failure = runCatching { DlnaClient().resolveCoordinator(device) }.exceptionOrNull()
        assertTrue("$failure", failure is DlnaGroupException)
        assertEquals(1, rogue.requestCount)
        assertEquals(0, internal.requestCount)
    }

    private fun location() = URI("http://127.0.0.1:${rogue.port}/device.xml")

    private suspend fun search(): Set<URI> = DlnaSsdp.search(
        destinations = listOf(InetSocketAddress(InetAddress.getByName("127.0.0.1"), udp.localPort)),
        windowMs = 600
    )

    private fun answerSearchesWith(location: String) {
        thread(isDaemon = true) {
            val packet = DatagramPacket(ByteArray(2048), 2048)
            val reply = "HTTP/1.1 200 OK\r\nLOCATION: $location\r\n\r\n".toByteArray()
            try {
                while (true) {
                    packet.length = 2048
                    udp.receive(packet)
                    udp.send(DatagramPacket(reply, reply.size, packet.socketAddress))
                }
            } catch (_: SocketException) {
                // Closed by tearDown.
            }
        }
    }

    private fun description(controlUrl: String, urlBase: String? = null): String =
        """<root xmlns="urn:schemas-upnp-org:device-1-0">${urlBase?.let { "<URLBase>$it</URLBase>" }.orEmpty()}""" +
            """<device><friendlyName>Speaker</friendlyName><UDN>uuid:speaker_MR</UDN><serviceList><service>""" +
            """<serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>""" +
            """<controlURL>$controlUrl</controlURL></service></serviceList></device></root>"""

    private fun soapResponse(action: String, values: String = ""): String =
        """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>""" +
            """<u:${action}Response xmlns:u="urn:x">$values</u:${action}Response></s:Body></s:Envelope>"""

    private val stream = DlnaMetadata(
        "track", "Song", null, null, null, "http://192.0.2.1/stream?u=user&t=token&s=salt", "audio/flac", 10_000
    )
}
