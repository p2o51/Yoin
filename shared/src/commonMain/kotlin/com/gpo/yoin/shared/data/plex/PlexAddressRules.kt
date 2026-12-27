package com.gpo.yoin.shared.data.plex

/**
 * Where a token may go: any https address, and plain http only when the address is one of a private network (or this
 * device). A host name over plain http is refused even if it looks local, since only the network says where it leads.
 */
object PlexAddressRules {
    // Read strictly: user info ("http://192.168.1.2@elsewhere"), backslashes and blanks never match, so no other
    // parser can take the host for a different one.
    private val address = Regex(
        """^(https?)://(\[[0-9a-f:.]+]|[^/?#@\\\s:\[\]]+)(?::\d{1,5})?([/?][^\s\\#]*)?(?:#.*)?$""",
        RegexOption.IGNORE_CASE,
    )

    fun mayCarryToken(url: String): Boolean {
        val match = address.matchEntire(url) ?: return false
        return match.groupValues[1].equals("https", ignoreCase = true) || isPrivateHost(match.groupValues[2])
    }

    /** `10/8`, `172.16/12`, `192.168/16`, `169.254/16`, loopback, IPv6 `fc00::/7`, `fe80::/10`. Not a VPN's `100.64/10`. */
    fun isPrivateHost(host: String): Boolean {
        val name = host.lowercase()
        if (name == "localhost") return true
        if (name.startsWith("[")) return isPrivateIpv6(name.removeSurrounding("[", "]"))
        val octets = octets(name.split('.')) ?: return false
        return when (octets[0]) {
            10, 127 -> true
            172 -> octets[1] in 16..31
            192 -> octets[1] == 168
            169 -> octets[1] == 254
            else -> false
        }
    }

    /**
     * The IPv4 address a `192-0-2-10.<hash>.plex.direct` name spells out, as four numbers; null for any other name.
     * Such a name always means that address, but many routers drop a private one from DNS answers, and the server at
     * home would then only be reached over the internet. Connecting to it directly is no weaker: the certificate is
     * still checked against the name.
     */
    fun plexDirectIpv4(host: String): List<Int>? {
        val labels = host.lowercase().removeSuffix(".").split('.')
        if (labels.size != 4 || labels[1].isEmpty() || labels[2] != "plex" || labels[3] != "direct") return null
        return octets(labels[0].split('-'))
    }

    private fun octets(parts: List<String>): List<Int>? {
        // A leading zero means octal to some parsers: not an address we can be sure of.
        if (parts.size != 4 || parts.any { it.isEmpty() || it.length > 3 || (it.length > 1 && it[0] == '0') }) return null
        return parts.map { part -> part.takeIf { p -> p.all { it in '0'..'9' } }?.toInt() ?: return null }
            .takeIf { octets -> octets.all { it <= 255 } }
    }

    private fun isPrivateIpv6(host: String): Boolean {
        if (host == "::1") return true
        val first = host.substringBefore(':').toIntOrNull(16) ?: return false
        return first in 0xfc00..0xfdff || first in 0xfe80..0xfebf
    }

    internal fun isHttps(url: String): Boolean =
        address.matchEntire(url)?.groupValues?.get(1).equals("https", ignoreCase = true)

    internal fun pathAndQuery(url: String): String? = address.matchEntire(url)?.groupValues?.get(3)
}
