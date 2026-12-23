package com.gpo.yoin.shared.dlna

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketException
import java.net.URI
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class DlnaLanTest {
    @Test
    fun should_acceptOnlyPrivateAndLinkLocal_when_addressIsJudged() {
        listOf("10.0.0.7", "172.16.0.1", "172.31.255.1", "192.168.1.50", "169.254.3.4", "fe80::1", "fd12:3456::7")
            .forEach { assertTrue(DlnaLan.isLanAddress(InetAddress.getByName(it)), it) }
        listOf(
            "127.0.0.1", "127.8.8.8", "::1", "::ffff:127.0.0.1", "0.0.0.0", "::", "8.8.8.8", "172.32.0.1", "192.169.0.1",
            "239.255.255.250", "ff02::c", "2001:4860:4860::8888"
        ).forEach { assertFalse(DlnaLan.isLanAddress(InetAddress.getByName(it)), it) }
    }

    @Test
    fun should_readLiteralsOnly_when_hostIsAName() {
        assertEquals(InetAddress.getByName("192.168.1.5"), DlnaLan.literalHost(URI("http://192.168.1.5:1400/d.xml")))
        assertEquals(InetAddress.getByName("fe80::1"), DlnaLan.literalHost(URI("http://[fe80::1]:1400/d.xml")))
        listOf("http://localhost/", "http://speaker.local/", "http://192.168.001.005/", "http://2130706433/", "http://127.1/")
            .forEach { assertNull(DlnaLan.literalHost(URI(it)), it) }
    }

    @Test
    fun should_keepOnlyTheSendersOwnDescription_when_answersNameOtherHosts() = runBlocking<Unit> {
        val own = "http://127.0.0.1:49152/description.xml"
        val answers = listOf(
            "http://192.168.1.1/admin", "http://127.0.0.2/device.xml", "http://localhost/device.xml",
            "http://evil.example/device.xml", own
        )
        assertEquals(setOf(URI(own)), search(answers) { it.isLoopbackAddress })
        // The default takes no loopback sender at all.
        assertEquals(emptySet(), search(answers))
    }

    /** What a search finds when one responder on 127.0.0.1 sends an answer for each of [locations]. */
    private suspend fun search(
        locations: List<String>,
        accepts: (InetAddress) -> Boolean = DlnaLan::isLanAddress,
    ): Set<URI> = DatagramSocket(0, InetAddress.getByName("127.0.0.1")).use { udp ->
        thread(isDaemon = true) {
            val packet = DatagramPacket(ByteArray(2048), 2048)
            try {
                while (true) {
                    packet.length = 2048
                    udp.receive(packet)
                    locations.forEach { location ->
                        val reply = "HTTP/1.1 200 OK\r\nLOCATION: $location\r\n\r\n".toByteArray()
                        udp.send(DatagramPacket(reply, reply.size, packet.socketAddress))
                    }
                }
            } catch (_: SocketException) {
                // Closed below.
            }
        }
        DlnaSsdp.search(
            destinations = listOf(InetSocketAddress(udp.localAddress, udp.localPort)),
            windowMs = 600,
            accepts = accepts,
        )
    }
}
