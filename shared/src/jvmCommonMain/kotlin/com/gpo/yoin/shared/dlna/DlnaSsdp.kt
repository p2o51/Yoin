package com.gpo.yoin.shared.dlna

import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.StandardProtocolFamily
import java.net.StandardSocketOptions
import java.net.URI
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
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
     * empty = the system's default route. Unicast destinations always go by the default route. [accepts]: whose
     * answers count, LAN addresses ([DlnaLan]) unless a test or a dev run is on loopback; an answer's LOCATION must
     * be on the very address that sent it.
     *
     * IPv4 [DatagramChannel]s, one per route, each reading the replies to its own searches. Not a [java.net.MulticastSocket]:
     * on macOS its dual-stack (IPv6) socket can't send to an IPv4 group out of a chosen interface (NoRouteToHost).
     */
    suspend fun search(
        destinations: List<InetSocketAddress> = listOf(InetSocketAddress(InetAddress.getByName(MULTICAST_HOST), PORT)),
        interfaces: List<NetworkInterface> = emptyList(),
        windowMs: Long = WINDOW_MS,
        accepts: (InetAddress) -> Boolean = DlnaLan::isLanAddress,
    ): Set<URI> = withContext(Dispatchers.IO) {
        val multicast = destinations.filter { it.address.isMulticastAddress }
        val unicast = destinations - multicast.toSet()
        // A route: an interface for the group, or null = the default route.
        val routes = buildMap<NetworkInterface?, List<InetSocketAddress>> {
            if (interfaces.isEmpty()) {
                if (destinations.isNotEmpty()) put(null, destinations)
            } else {
                if (multicast.isNotEmpty()) interfaces.distinct().forEach { put(it, multicast) }
                if (unicast.isNotEmpty()) put(null, unicast)
            }
        }
        var lastFailure: IOException? = null
        Selector.open().use { selector ->
            val channels = routes.mapNotNull { (route, targets) ->
                try {
                    open(route).also { it.register(selector, SelectionKey.OP_READ) } to targets
                } catch (failure: IOException) {
                    lastFailure = failure
                    null
                }
            }
            try {
                var sent = 0
                repeat(2) {
                    TARGETS.forEach { target ->
                        val bytes = searchRequest(target).toByteArray(Charsets.US_ASCII)
                        channels.forEach { (channel, targets) ->
                            targets.forEach { destination ->
                                try {
                                    if (channel.send(ByteBuffer.wrap(bytes), destination) > 0) sent++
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
                val buffer = ByteBuffer.allocate(16_384)
                while (locations.size < MAX_LOCATIONS) {
                    coroutineContext.ensureActive()
                    val leftMs = (deadline - System.nanoTime()) / 1_000_000L
                    if (leftMs <= 0) break
                    // Short waits, so cancellation and the deadline are rechecked.
                    if (selector.select(minOf(leftMs, 250L)) == 0) continue
                    val ready = selector.selectedKeys().iterator()
                    while (ready.hasNext()) {
                        val channel = ready.next().channel() as DatagramChannel
                        ready.remove()
                        while (locations.size < MAX_LOCATIONS) {
                            buffer.clear()
                            val from = try {
                                channel.receive(buffer)
                            } catch (_: IOException) {
                                null
                            }
                            if (from == null) break
                            buffer.flip()
                            val sender = (from as InetSocketAddress).address
                            DlnaProtocol.ssdpLocation(Charsets.UTF_8.decode(buffer).toString())
                                ?.takeIf { accepts(sender) && DlnaLan.literalHost(it) == sender }
                                ?.let(locations::add)
                        }
                    }
                }
                locations
            } finally {
                channels.forEach { (channel, _) -> runCatching { channel.close() } }
            }
        }
    }

    /** A non-blocking IPv4 UDP channel on an ephemeral port, multicasting out of [route] (null = the default). */
    private fun open(route: NetworkInterface?): DatagramChannel {
        val channel = DatagramChannel.open(StandardProtocolFamily.INET)
        try {
            channel.setOption(StandardSocketOptions.IP_MULTICAST_TTL, 2)
            if (route != null) channel.setOption(StandardSocketOptions.IP_MULTICAST_IF, route)
            channel.bind(null)
            channel.configureBlocking(false)
            return channel
        } catch (failure: IOException) {
            channel.close()
            throw failure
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
