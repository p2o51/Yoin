package com.gpo.yoin.desktop.dlna

import com.gpo.yoin.shared.dlna.DlnaProtocol
import com.gpo.yoin.shared.dlna.DlnaSsdp
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketException
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import javax.xml.parsers.DocumentBuilderFactory

/**
 * An in-process UPnP MediaRenderer for tests and for trying the picker without a speaker: a device description,
 * AVTransport (SetAVTransportURI, Play, Pause, Stop, Seek, GetPositionInfo, GetTransportInfo) and RenderingControl
 * (GetVolume, SetVolume) over HTTP, and SSDP answers — on a unicast port in tests ([ssdpAddress]), or on the real
 * SSDP group ([multicast]) when run on its own ([main]). It plays nothing: time moves at [speed]× while PLAYING,
 * and a song ends (STOPPED, position back to 0, as many renderers report) at its DIDL duration.
 *
 * Faults to inject: [failing] actions answer a UPnP fault (501) and do nothing, [failingAfter] ones take effect and
 * then answer the fault, [seekFault] answers Seek with that code,
 * [stopLagMs] keeps PLAYING for that long after a Stop is acknowledged, and [ignoreStop] never stops at all.
 */
class FakeDlnaRenderer(
    val name: String = "Fake Renderer",
    val udn: String = "uuid:fake-renderer-1",
    private val speed: Double = 1.0,
    private val defaultDurationMs: Long = 180_000,
    private val withVolume: Boolean = true,
    /** Answer SSDP on the real group (239.255.255.250:1900) instead of a unicast test port. */
    private val multicast: Boolean = false,
    /** The group's port in [multicast] mode; 0 = any free one (tests, so they never meet a real 1900). */
    ssdpPort: Int = DlnaSsdp.PORT,
    /** The host put in LOCATION. */
    private val host: String = "127.0.0.1",
    httpPort: Int = 0,
    private val log: (String) -> Unit = {},
) : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1").takeIf { host == "127.0.0.1" } ?: InetAddress.getByName("0.0.0.0"), httpPort), 0)
    private val ssdp: DatagramSocket
    private val ssdpThread: Thread

    val calls: MutableList<String> = CopyOnWriteArrayList()
    val uris: MutableList<String> = CopyOnWriteArrayList()
    val soapActions: MutableList<String> = CopyOnWriteArrayList()
    val searches: MutableList<String> = CopyOnWriteArrayList()

    /** The interfaces whose SSDP group it joined ([multicast] mode). */
    val joined: MutableList<String> = CopyOnWriteArrayList()
    val failing: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Actions that take effect but whose reply is a fault (a reply lost on the way back). */
    val failingAfter: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    @Volatile var seekFault: Int? = null
    @Volatile var stopLagMs: Long = 0
    @Volatile var ignoreStop: Boolean = false
    @Volatile var volume: Int = 30
    @Volatile var lastMetadata: String = ""

    private val lock = Any()
    private var state = "NO_MEDIA_PRESENT"
    private var uri: String? = null
    private var durationMs = 0L
    private var basePositionMs = 0L
    private var playingSince = 0L
    private var stopAt = 0L
    private var endUnseen = false

    val port: Int get() = server.address.port
    val location: URI get() = URI("http://$host:$port/description.xml")

    /** Where a test sends its M-SEARCH (unicast; [DlnaSsdp.search] with this as the destination). */
    val ssdpAddress: InetSocketAddress get() = InetSocketAddress(InetAddress.getByName("127.0.0.1"), ssdp.localPort)

    /** The group at its port ([multicast] mode). */
    val ssdpGroup: InetSocketAddress get() = InetSocketAddress(InetAddress.getByName(DlnaSsdp.MULTICAST_HOST), ssdp.localPort)

    init {
        server.createContext("/description.xml") { ex -> respond(ex, 200, description()) }
        server.createContext("/avt") { ex -> soap(ex) }
        server.createContext("/rc") { ex -> soap(ex) }
        server.executor = Executors.newCachedThreadPool { r -> Thread(r, "fake-dlna-http").apply { isDaemon = true } }
        server.start()
        ssdp = if (multicast) {
            MulticastSocket(InetSocketAddress(ssdpPort)).apply {
                val group = InetSocketAddress(InetAddress.getByName(DlnaSsdp.MULTICAST_HOST), localPort)
                val nifs = DlnaSsdp.lanInterfaces() + listOfNotNull(NetworkInterface.getByInetAddress(InetAddress.getLoopbackAddress()))
                nifs.forEach { nif ->
                    runCatching { joinGroup(group, nif) }
                        .onSuccess { joined += nif.name }
                        .onFailure { log("can't join SSDP on ${nif.name}: $it") }
                }
            }
        } else {
            DatagramSocket(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0))
        }
        ssdpThread = Thread({ answerSearches() }, "fake-dlna-ssdp").apply {
            isDaemon = true
            start()
        }
    }

    /** What the renderer reports now: (state, position ms, duration ms, uri). */
    fun snapshot(): Snapshot = synchronized(lock) {
        tick()
        Snapshot(state, position(), durationMs, uri)
    }

    data class Snapshot(val state: String, val positionMs: Long, val durationMs: Long, val uri: String?)

    /** Play / Pause pressed on the speaker itself. */
    fun pressPause() = synchronized(lock) {
        tick()
        if (state == "PLAYING") {
            basePositionMs = position()
            state = "PAUSED_PLAYBACK"
        }
    }

    fun pressPlay() = synchronized(lock) {
        if (state == "PAUSED_PLAYBACK" || state == "STOPPED") start()
    }

    /**
     * Jumps the song to [ms] from its end (a test needn't wait a whole song). The song doesn't end before a
     * GetPositionInfo has reported where it jumped to: a real song is seen near its end by any poll in its last
     * seconds, while a 300 ms tail could otherwise run out between two polls on a busy machine.
     */
    fun jumpToEnd(ms: Long = 300) = synchronized(lock) {
        tick()
        if (durationMs > 0) {
            basePositionMs = (durationMs - ms).coerceAtLeast(0)
            if (state == "PLAYING") playingSince = System.nanoTime()
            endUnseen = true
        }
    }

    private fun description(): String = """<?xml version="1.0"?><root xmlns="urn:schemas-upnp-org:device-1-0"><specVersion><major>1</major><minor>0</minor></specVersion>""" +
        """<device><deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType><friendlyName>${DlnaProtocol.escape(name)}</friendlyName>""" +
        """<manufacturer>Yoin</manufacturer><modelName>Fake Renderer</modelName><UDN>$udn</UDN><serviceList>""" +
        """<service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><serviceId>urn:upnp-org:serviceId:AVTransport</serviceId><controlURL>/avt</controlURL></service>""" +
        (if (withVolume) """<service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType><serviceId>urn:upnp-org:serviceId:RenderingControl</serviceId><controlURL>/rc</controlURL></service>""" else "") +
        """</serviceList></device></root>"""

    private fun soap(ex: HttpExchange) {
        val header = ex.requestHeaders.getFirst("SOAPACTION").orEmpty().trim('"')
        val action = header.substringAfter('#')
        val service = header.substringBefore('#')
        soapActions += header
        val body = ex.requestBody.readBytes().toString(Charsets.UTF_8)
        val args = arguments(body, action)
        calls += action + (args["Target"]?.let { "($it)" } ?: args["DesiredVolume"]?.let { "($it)" } ?: "")
        log("$action ${args.filterKeys { it != "CurrentURIMetaData" && it != "CurrentURI" }}")
        if (action in failing) return respond(ex, 500, fault(501))
        if (action == "Seek") seekFault?.let { return respond(ex, 500, fault(it)) }
        val out: Map<String, String> = synchronized(lock) {
            tick()
            when (action) {
                "SetAVTransportURI" -> {
                    uri = args["CurrentURI"]
                    uri?.let(uris::add)
                    lastMetadata = args["CurrentURIMetaData"].orEmpty()
                    durationMs = Regex("duration=\"([^\"]+)\"").find(lastMetadata)?.groupValues?.get(1)?.let(DlnaProtocol::parseTime) ?: defaultDurationMs
                    basePositionMs = 0
                    state = "STOPPED"
                    endUnseen = false
                    emptyMap()
                }
                "Play" -> {
                    if (uri != null && state != "PLAYING") start()
                    emptyMap()
                }
                "Pause" -> {
                    if (state == "PLAYING") {
                        basePositionMs = position()
                        state = "PAUSED_PLAYBACK"
                    }
                    emptyMap()
                }
                "Stop" -> {
                    if (!ignoreStop) {
                        if (stopLagMs > 0 && state == "PLAYING") stopAt = System.nanoTime() + stopLagMs * 1_000_000 else halt()
                    }
                    emptyMap()
                }
                "Seek" -> {
                    basePositionMs = DlnaProtocol.parseTime(args["Target"]) ?: basePositionMs
                    if (state == "PLAYING") playingSince = System.nanoTime()
                    emptyMap()
                }
                "GetPositionInfo" -> mapOf(
                    "Track" to "1",
                    "TrackDuration" to DlnaProtocol.formatTime(durationMs),
                    "TrackURI" to uri.orEmpty(),
                    "RelTime" to DlnaProtocol.formatTime(minOf(position(), durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)).also { endUnseen = false },
                    "AbsTime" to "NOT_IMPLEMENTED",
                )
                "GetTransportInfo" -> mapOf("CurrentTransportState" to state, "CurrentTransportStatus" to "OK", "CurrentSpeed" to "1")
                "GetVolume" -> mapOf("CurrentVolume" to volume.toString())
                "SetVolume" -> {
                    volume = args["DesiredVolume"]?.toIntOrNull()?.coerceIn(0, 100) ?: volume
                    emptyMap()
                }
                else -> return respond(ex, 500, fault(401))
            }
        }
        if (action in failingAfter) return respond(ex, 500, fault(501))
        respond(
            ex, 200,
            """<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body>""" +
                """<u:${action}Response xmlns:u="$service">""" + out.entries.joinToString("") { (k, v) -> "<$k>${DlnaProtocol.escape(v)}</$k>" } +
                """</u:${action}Response></s:Body></s:Envelope>""",
        )
    }

    private fun start() {
        state = "PLAYING"
        playingSince = System.nanoTime()
    }

    private fun halt() {
        state = "STOPPED"
        basePositionMs = 0
        stopAt = 0
        endUnseen = false
    }

    private fun position(): Long = if (state == "PLAYING") {
        basePositionMs + ((System.nanoTime() - playingSince) / 1_000_000 * speed).toLong()
    } else {
        basePositionMs
    }

    /** Applies a lagging Stop, and a song's natural end. */
    private fun tick() {
        if (stopAt != 0L && System.nanoTime() >= stopAt) halt()
        if (state == "PLAYING" && durationMs > 0 && position() >= durationMs && !endUnseen) {
            state = "STOPPED"
            basePositionMs = 0
        }
    }

    private fun fault(code: Int) = """<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><s:Fault>""" +
        """<faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail><UPnPError xmlns="urn:schemas-upnp-org:control-1-0">""" +
        """<errorCode>$code</errorCode><errorDescription>Fake fault</errorDescription></UPnPError></detail></s:Fault></s:Body></s:Envelope>"""

    private fun arguments(body: String, action: String): Map<String, String> = runCatching {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
            .parse(body.byteInputStream())
        val node = doc.getElementsByTagNameNS("*", action).item(0) as org.w3c.dom.Element
        (0 until node.childNodes.length).mapNotNull { node.childNodes.item(it) as? org.w3c.dom.Element }
            .associate { (it.localName ?: it.tagName) to it.textContent }
    }.getOrDefault(emptyMap())

    private fun respond(ex: HttpExchange, code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        ex.responseHeaders.add("Content-Type", "text/xml; charset=\"utf-8\"")
        ex.sendResponseHeaders(code, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }

    private fun answerSearches() {
        val buffer = ByteArray(4096)
        while (!ssdp.isClosed) {
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                ssdp.receive(packet)
            } catch (_: SocketException) {
                return
            }
            val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
            if (!text.startsWith("M-SEARCH", ignoreCase = true)) continue
            val st = text.lineSequence().firstOrNull { it.startsWith("ST:", ignoreCase = true) }?.substringAfter(':')?.trim().orEmpty()
            if (st != "ssdp:all" && st !in DlnaSsdp.TARGETS) continue
            searches += st
            val reply = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nEXT:\r\nLOCATION: $location\r\nSERVER: Yoin/1.0 UPnP/1.0 FakeRenderer/1.0\r\n" +
                "ST: $st\r\nUSN: $udn::$st\r\n\r\n"
            val bytes = reply.toByteArray(Charsets.US_ASCII)
            runCatching { ssdp.send(DatagramPacket(bytes, bytes.size, packet.socketAddress)) }
        }
    }

    override fun close() {
        ssdp.close()
        server.stop(0)
        (server.executor as? java.util.concurrent.ExecutorService)?.shutdownNow()
    }
}

/**
 * Runs a [FakeDlnaRenderer] on the real SSDP group, for trying the Play on popover without a speaker:
 * `./gradlew :desktopApp:runFakeDlnaRenderer [-PdlnaName=…]`. It appears in the popover of a Navidrome / Subsonic
 * account on this computer; it plays nothing, but it fetches the start of each stream it is given and logs whether
 * the server answered (so a stream URL a speaker couldn't reach shows here too). Ctrl+C stops it.
 */
fun main(args: Array<String>) {
    val name = args.firstOrNull()?.takeIf(String::isNotBlank) ?: "Yoin Fake Renderer"
    val renderer = FakeDlnaRenderer(name = name, udn = "uuid:yoin-fake-renderer-${name.hashCode().toUInt()}", multicast = true, log = { println("[fake-dlna] $it") })
    println("[fake-dlna] \"$name\" at ${renderer.location}; answering SSDP on ${DlnaSsdp.MULTICAST_HOST}:${DlnaSsdp.PORT}. Ctrl+C to stop.")
    var seen = 0
    while (true) {
        Thread.sleep(500)
        while (seen < renderer.uris.size) {
            val uri = renderer.uris[seen++]
            val result = runCatching {
                val connection = java.net.URI(uri).toURL().openConnection() as java.net.HttpURLConnection
                connection.connectTimeout = 4_000
                connection.readTimeout = 4_000
                connection.setRequestProperty("Range", "bytes=0-1023")
                val code = connection.responseCode
                val type = connection.contentType
                connection.disconnect()
                "HTTP $code, $type"
            }.getOrElse { "unreachable (${it.javaClass.simpleName})" }
            // The stream URL carries the Subsonic token: only its host and path are printed.
            val shown = runCatching { java.net.URI(uri).let { "${it.scheme}://${it.authority}${it.path}" } }.getOrDefault("?")
            println("[fake-dlna] stream $shown → $result")
        }
    }
}
