package com.gpo.yoin.shared.data.plex

import io.ktor.client.engine.okhttp.OkHttp
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.InetAddress

/**
 * The Plex clients on one [OkHttpClient] of the app's: its connections, its [Dns] ([PlexDirectDns]), its interceptors.
 * Redirects are never followed, whatever [okHttp] says ([PlexHttp]). Meant to live as long as the app; closing a client
 * made here leaves the others working.
 */
class PlexClients(private val identity: PlexIdentity, okHttp: OkHttpClient) {
    private val engine = OkHttp.create { preconfigured = okHttp }

    fun account(): PlexAccountClient = PlexAccountClient(identity, engine)

    fun connector(): PlexConnector = PlexConnector(identity, engine)

    fun client(server: PlexServer, connection: PlexConnection): PlexClient =
        PlexClient(server, connection, identity, engine)
}

/** Reads a dashed IPv4 in a `*.plex.direct` name as that address ([PlexAddressRules.plexDirectIpv4]); asks [system] the rest. */
class PlexDirectDns(private val system: Dns = Dns.SYSTEM) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val octets = PlexAddressRules.plexDirectIpv4(hostname) ?: return system.lookup(hostname)
        return listOf(InetAddress.getByAddress(hostname, ByteArray(octets.size) { octets[it].toByte() }))
    }
}
