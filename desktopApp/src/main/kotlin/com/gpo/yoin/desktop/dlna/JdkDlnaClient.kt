package com.gpo.yoin.desktop.dlna

import com.gpo.yoin.shared.dlna.DlnaCommandException
import com.gpo.yoin.shared.dlna.DlnaDevice
import com.gpo.yoin.shared.dlna.DlnaGroupException
import com.gpo.yoin.shared.dlna.DlnaMetadata
import com.gpo.yoin.shared.dlna.DlnaPosition
import com.gpo.yoin.shared.dlna.DlnaProtocol
import com.gpo.yoin.shared.dlna.DlnaService
import com.gpo.yoin.shared.dlna.DlnaTransport
import com.gpo.yoin.shared.dlna.DlnaTransportInfo
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The renderer's SOAP actions over the JDK's HTTP client: Android's `DlnaClient` (OkHttp) on the desktop, with the
 * same timeouts, the same 1 MiB cap on a reply and the same rule that no exception carries a URL (a stream URL holds
 * the Subsonic token).
 */
class JdkDlnaClient(
    private val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(4))
        .followRedirects(HttpClient.Redirect.NEVER)
        .version(HttpClient.Version.HTTP_1_1)
        .build(),
    private val requestTimeout: Duration = Duration.ofSeconds(8),
) : DlnaTransport {
    /** A Sonos group takes AVTransport commands at its coordinator; never regroup a household. */
    suspend fun resolveCoordinator(device: DlnaDevice): DlnaDevice {
        val topology = device.zoneGroupTopology ?: return device
        try {
            val response = action(topology, "GetZoneGroupState", includeInstance = false)
            val location = DlnaProtocol.coordinatorLocation(response["ZoneGroupState"].orEmpty(), device.id) ?: return device
            return describe(location).firstOrNull() ?: throw DlnaGroupException()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            throw DlnaGroupException()
        }
    }

    /** The renderers a device description at [location] lists. */
    suspend fun describe(location: URI): List<DlnaDevice> = withContext(Dispatchers.IO) {
        val request = HttpRequest.newBuilder(location).timeout(requestTimeout).GET().build()
        val response = try {
            http.send(request, HttpResponse.BodyHandlers.ofInputStream())
        } catch (_: IOException) {
            throw IOException("DLNA description unavailable")
        }
        val xml = response.body().use(::readXml)
        if (response.statusCode() !in 200..299) throw IOException("DLNA description unavailable")
        DlnaProtocol.devices(xml, location)
    }

    override suspend fun setUri(device: DlnaDevice, metadata: DlnaMetadata) {
        require(DlnaProtocol.httpUri(metadata.uri) != null) { "DLNA requires an HTTP stream" }
        action(
            device.avTransport,
            "SetAVTransportURI",
            mapOf("CurrentURI" to metadata.uri, "CurrentURIMetaData" to DlnaProtocol.didl(metadata)),
        )
    }

    override suspend fun play(device: DlnaDevice) {
        action(device.avTransport, "Play", mapOf("Speed" to "1"))
    }

    override suspend fun pause(device: DlnaDevice) {
        action(device.avTransport, "Pause")
    }

    override suspend fun stop(device: DlnaDevice) {
        action(device.avTransport, "Stop")
    }

    override suspend fun seek(device: DlnaDevice, positionMs: Long) {
        action(device.avTransport, "Seek", mapOf("Unit" to "REL_TIME", "Target" to DlnaProtocol.formatTime(positionMs)))
    }

    override suspend fun position(device: DlnaDevice): DlnaPosition {
        val values = action(device.avTransport, "GetPositionInfo")
        return DlnaPosition(DlnaProtocol.parseTime(values["RelTime"]), DlnaProtocol.parseTime(values["TrackDuration"]), values["TrackURI"])
    }

    override suspend fun transportInfo(device: DlnaDevice): DlnaTransportInfo {
        val values = action(device.avTransport, "GetTransportInfo")
        return DlnaTransportInfo(values["CurrentTransportState"].orEmpty(), values["CurrentTransportStatus"])
    }

    override suspend fun volume(device: DlnaDevice): Int = action(
        requireNotNull(device.renderingControl), "GetVolume", mapOf("Channel" to "Master"),
    )["CurrentVolume"]?.toIntOrNull()?.coerceIn(0, 100) ?: throw DlnaCommandException("GetVolume")

    override suspend fun setVolume(device: DlnaDevice, volume: Int) {
        action(
            requireNotNull(device.renderingControl),
            "SetVolume",
            mapOf("Channel" to "Master", "DesiredVolume" to volume.coerceIn(0, 100).toString()),
        )
    }

    private suspend fun action(
        service: DlnaService,
        name: String,
        arguments: Map<String, String> = emptyMap(),
        includeInstance: Boolean = true,
    ): Map<String, String> = withContext(Dispatchers.IO) {
        val body = DlnaProtocol.envelope(service, name, (if (includeInstance) mapOf("InstanceID" to "0") else emptyMap()) + arguments)
        try {
            val request = HttpRequest.newBuilder(service.controlUrl)
                .timeout(requestTimeout)
                .header("SOAPACTION", "\"${service.type}#$name\"")
                .header("Content-Type", "text/xml; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(body, Charsets.UTF_8))
                .build()
            val response = http.send(request, HttpResponse.BodyHandlers.ofInputStream())
            val xml = response.body().use(::readXml)
            val result = DlnaProtocol.response(xml, name)
            if (response.statusCode() !in 200..299) throw DlnaCommandException(name, response.statusCode())
            result
        } catch (failure: DlnaCommandException) {
            throw failure
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw DlnaCommandException(name)
        } catch (_: Exception) {
            // The JDK's exceptions can name the URL; the stream URL inside a request holds credentials.
            throw DlnaCommandException(name)
        }
    }

    private fun readXml(input: InputStream): String {
        val bytes = input.readNBytes(MAX_XML_BYTES + 1)
        if (bytes.size > MAX_XML_BYTES) throw IOException("DLNA XML too large")
        return String(bytes, Charsets.UTF_8)
    }

    private companion object {
        const val MAX_XML_BYTES = 1_048_576
    }
}
