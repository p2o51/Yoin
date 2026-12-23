package com.gpo.yoin.desktop.dlna

import com.gpo.yoin.shared.dlna.DlnaCommandException
import com.gpo.yoin.shared.dlna.DlnaSsdp
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue

/** The desktop's SOAP client and SSDP discovery against the in-process renderer (no device; multicast only on loopback). */
class JdkDlnaClientTest {
    private val renderer = FakeDlnaRenderer(name = "Kitchen & Bath")

    @AfterTest
    fun tearDown() = renderer.close()

    @Test
    fun should_findRendererThroughSsdpAndDescription_when_searchReachesIt() = runBlocking<Unit> {
        val locations = DlnaSsdp.search(destinations = listOf(renderer.ssdpAddress), windowMs = 800, accepts = { it.isLoopbackAddress })
        assertEquals(setOf(renderer.location), locations)
        assertTrue(renderer.searches.containsAll(DlnaSsdp.TARGETS), "searched for ${renderer.searches}")
        val devices = DlnaSsdp.describeAll(locations, JdkDlnaClient()::describe)
        val d = devices.single()
        assertEquals("Kitchen & Bath", d.name)
        assertEquals("uuid:fake-renderer-1", d.id)
        assertEquals("http://127.0.0.1:${renderer.port}/avt", d.avTransport.controlUrl.toString())
        assertNotNull(d.renderingControl)
    }

    @Test
    fun should_findRendererThroughTheGroup_when_searchingOnLoopback() = runBlocking<Unit> {
        // The real path: an IPv4 multicast out of a chosen interface (macOS refused it from a dual-stack socket).
        val loopback = java.net.NetworkInterface.getByInetAddress(java.net.InetAddress.getLoopbackAddress())
        assumeTrue("no loopback interface", loopback != null)
        assumeTrue("loopback has no multicast here", runCatching { loopback.isUp && loopback.supportsMulticast() }.getOrDefault(false))
        FakeDlnaRenderer(name = "Den", udn = "uuid:den", multicast = true, ssdpPort = 0).use { den ->
            assumeTrue("couldn't join the group on ${loopback.name}", loopback.name in den.joined)
            val locations = DlnaSsdp.search(destinations = listOf(den.ssdpGroup), interfaces = listOf(loopback), windowMs = 1_500, accepts = { it.isLoopbackAddress })
            assertTrue(den.location in locations, "found $locations")
            assertEquals(listOf("Den"), DlnaSsdp.describeAll(locations, JdkDlnaClient()::describe).map { it.name }.filter { it == "Den" })
        }
    }

    @Test
    fun should_sendUnicastByDefaultRoute_when_interfacesAreGiven() = runBlocking<Unit> {
        val elsewhere = java.net.NetworkInterface.getByInetAddress(java.net.InetAddress.getLoopbackAddress())
        assumeTrue("no loopback interface", elsewhere != null)
        val locations = DlnaSsdp.search(destinations = listOf(renderer.ssdpAddress), interfaces = listOf(elsewhere), windowMs = 800, accepts = { it.isLoopbackAddress })
        assertEquals(setOf(renderer.location), locations)
    }

    @Test
    fun should_skipUnreachableDescriptions_when_oneLocationFails() = runBlocking<Unit> {
        val dead = java.net.URI("http://127.0.0.1:1/description.xml")
        val devices = DlnaSsdp.describeAll(listOf(dead, renderer.location), JdkDlnaClient()::describe)
        assertEquals(listOf("Kitchen & Bath"), devices.map { it.name })
    }

    @Test
    fun should_sendSoapActionAndEscapedMetadata_when_loadingStream() = runBlocking<Unit> {
        val client = JdkDlnaClient()
        val device = renderer.device()
        val track = subsonicTrack(1, durationMs = 65_000)
        client.setUri(device, DlnaDesktopPlayer.metadataFor(track))
        assertEquals("urn:schemas-upnp-org:service:AVTransport:1#SetAVTransportURI", renderer.soapActions.single())
        // The renderer got the URL with its token intact (one escaping layer, undone by its XML parser).
        assertEquals(track.streamUrl, renderer.uris.single())
        assertTrue(renderer.lastMetadata.contains("<dc:title>Song 1</dc:title>"))
        assertTrue(renderer.lastMetadata.contains("Artist &amp; Friends"))
        assertTrue(renderer.lastMetadata.contains("http-get:*:audio/flac:*"))
        assertTrue(renderer.lastMetadata.contains("duration=\"00:01:05\""))
        client.play(device)
        assertEquals("PLAYING", client.transportInfo(device).state)
        val position = client.position(device)
        assertEquals(65_000L, position.durationMs)
        assertEquals(track.streamUrl, position.trackUri)
        client.setVolume(device, 42)
        assertEquals(42, client.volume(device))
    }

    @Test
    fun should_keepUpnpCodeWithoutUrl_when_rendererRejectsSeek() = runBlocking<Unit> {
        renderer.seekFault = 711
        val failure = runCatching { JdkDlnaClient().seek(renderer.device(), 65_000) }.exceptionOrNull()
        assertTrue(failure is DlnaCommandException, "$failure")
        assertEquals(711, failure.code)
        assertFalse(failure.message.orEmpty().contains("http"))
        assertEquals("Seek(00:01:05)", renderer.calls.last())
    }

    @Test
    fun should_failWithoutUrl_when_rendererIsGone() = runBlocking<Unit> {
        val device = renderer.device()
        renderer.close()
        val failure = runCatching { JdkDlnaClient().play(device) }.exceptionOrNull()
        assertTrue(failure is DlnaCommandException, "$failure")
        assertFalse(failure.message.orEmpty().contains("127.0.0.1"))
    }

    @Test
    fun should_confirmStop_when_rendererLagsAfterAcknowledging() = runBlocking<Unit> {
        val client = JdkDlnaClient()
        val device = renderer.device()
        client.setUri(device, DlnaDesktopPlayer.metadataFor(subsonicTrack(1)))
        client.play(device)
        renderer.stopLagMs = 600
        client.stopAndConfirm(device)
        assertEquals("STOPPED", renderer.snapshot().state)
        assertTrue(renderer.calls.count { it == "GetTransportInfo" } >= 2, "polled until stopped: ${renderer.calls}")
    }
}
