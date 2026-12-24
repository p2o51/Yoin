package com.gpo.yoin.shared.dlna

import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

/**
 * Where a renderer may be. Anyone on the Wi-Fi can answer the search, and a renderer is later handed the stream URL
 * with the server's token in it, so an answer only ever leads to the machine that sent it: the description is on the
 * sender's address ([DlnaSsdp.search]), its control URLs are on the description's host ([DlnaProtocol.devices]) and
 * that host is on the LAN. Hosts are IP literals, as renderers write them; a name is refused rather than looked up.
 */
object DlnaLan {
    private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    /** Private or link-local, IPv4 or IPv6 (10/8, 172.16/12, 192.168/16, 169.254/16, fe80::/10, fc00::/7). */
    fun isLanAddress(address: InetAddress): Boolean = !address.isLoopbackAddress && !address.isAnyLocalAddress &&
        !address.isMulticastAddress &&
        (address.isSiteLocalAddress || address.isLinkLocalAddress || address.isUniqueLocal())

    /** [uri]'s host as an address when it is an IP literal (an IPv6 scope left off), never through DNS; null for a name. */
    fun literalHost(uri: URI): InetAddress? {
        val host = uri.host ?: return null
        if (host.startsWith("[")) {
            return runCatching { InetAddress.getByName(host.removeSurrounding("[", "]").substringBefore('%')) }.getOrNull()
        }
        if (!IPV4.matches(host)) return null
        // One spelling per address: "192.168.001.010" isn't read the same way by every HTTP client.
        return runCatching { InetAddress.getByName(host) }.getOrNull()?.takeIf { it.hostAddress == host }
    }

    /** Same host for a control URL: both literals of one address, any port. */
    fun sameHost(a: URI, b: URI): Boolean = literalHost(a).let { it != null && it == literalHost(b) }

    private fun InetAddress.isUniqueLocal(): Boolean =
        this is Inet6Address && (address[0].toInt() and 0xFE) == 0xFC
}
