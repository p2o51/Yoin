package com.gpo.yoin.shared.dlna

import java.io.IOException
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URI
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * SSDP discovery of renderers (UPnP Device Architecture 1.1 §1.3): an M-SEARCH for MediaRenderer and AVTransport,
 * sent twice, and the LOCATION of every 200 reply within a bounded window. Explicit and bounded: nothing keeps
 * listening while Yoin is idle. Android holds a Wi-Fi multicast lock around [search]; the desktop sends on each
 * LAN interface ([lanInterfaces]) so a VPN or a second adapter doesn't swallow the search.
 */
object DlnaSsdp {
    const val MULTICAST_HOST = "239.255.255.250"
    const val PORT = 1900

    /** Untrusted multicast traffic must not create unlimited description requests. */
    const val MAX_LOCATIONS = 32

    const val WINDOW_MS = 4_000L

    val TARGETS = listOf("urn:schemas-upnp-org:device:MediaRenderer:1", "urn:schemas-upnp-org:service:AVTransport:1")

    fun searchRequest(target: String): String =
        "M-SEARCH * HTTP/1.1\r\nHOST: $MULTICAST_HOST:$PORT\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $target\r\n\r\n"

    /**
     * The description URLs that answer within [windowMs]. [destinations]: where the search goes (the SSDP group;
     * tests send it to a fake renderer's unicast port). [interfaces]: send a multicast search out of each of these;
     * empty = the system's default route.
     */
    suspend fun search(
        destinations: List<InetSocketAddress> = listOf(InetSocketAddress(InetAddress.getByName(MULTICAST_HOST), PORT)),
        interfaces: List<NetworkInterface> = emptyList(),
        windowMs: Long = WINDOW_MS,
    ): Set<URI> = withContext(Dispatchers.IO) {
        MulticastSocket().use { socket ->
            socket.timeToLive = 2
            socket.soTimeout = 500
            var sent = 0
            var lastFailure: IOException? = null
            repeat(2) {
                TARGETS.forEach { target ->
                    val bytes = searchRequest(target).toByteArray(Charsets.US_ASCII)
                    destinations.forEach { destination ->
                        val packet = DatagramPacket(bytes, bytes.size, destination)
                        val routes: List<NetworkInterface?> =
                            if (interfaces.isEmpty() || !destination.address.isMulticastAddress) listOf(null) else interfaces
                        routes.forEach { route ->
                            try {
                                if (route != null) socket.networkInterface = route
                                socket.send(packet)
                                sent++
                            } catch (failure: IOException) {
                                lastFailure = failure
                            }
                        }
                    }
                }
            }
            if (sent == 0) throw lastFailure ?: IOException("No network for DLNA discovery")
            val locations = linkedSetOf<URI>()
            val deadline = System.nanoTime() + windowMs * 1_000_000L
            val buffer = ByteArray(16_384)
            while (System.nanoTime() < deadline && locations.size < MAX_LOCATIONS) {
                coroutineContext.ensureActive()
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                    DlnaProtocol.ssdpLocation(String(packet.data, packet.offset, packet.length, Charsets.UTF_8))
                        ?.let(locations::add)
                } catch (_: SocketTimeoutException) {
                    // Recheck cancellation and the deadline.
                }
            }
            locations
        }
    }

    /** Each location's renderers ([describe]; a failing one is skipped), one per UDN, sorted by name. */
    suspend fun describeAll(locations: Collection<URI>, describe: suspend (URI) -> List<DlnaDevice>): List<DlnaDevice> =
        coroutineScope {
            locations.take(MAX_LOCATIONS).map { location ->
                async {
                    try {
                        describe(location)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }.awaitAll().flatten().distinctBy(DlnaDevice::id).sortedBy { it.name.lowercase() }
        }

    /** Up, multicast-capable IPv4 LAN interfaces (no loopback, no point-to-point VPN tunnels). */
    fun lanInterfaces(): List<NetworkInterface> = try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { nif ->
            runCatching {
                nif.isUp && !nif.isLoopback && !nif.isPointToPoint && nif.supportsMulticast() &&
                    nif.inetAddresses.toList().any { it is Inet4Address }
            }.getOrDefault(false)
        }
    } catch (_: IOException) {
        emptyList()
    }
}
