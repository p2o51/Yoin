package com.gpo.yoin.shared.data.plex

/** Keeps Plex tokens out of logs, error messages and cache keys. */
object PlexSecrets {
    internal const val TOKEN = "X-Plex-Token"
    private const val BLANK = "REDACTED"

    // Around a name or value: JSON's quotes, also escaped inside a string, a shell's, a list's bracket.
    private const val QUOTES = """[\\"'\[\]]*"""

    // As a parameter, a header line, or encoded once or twice inside another address (the photo transcoder's `url`).
    private val tokenParam = Regex(
        """(X-Plex-Token$QUOTES\s*(?:=|:|%3D|%253D)\s*$QUOTES)((?:(?!%26|%2526)[^&\s"'<>#,;)\]}\\])*)""",
        RegexOption.IGNORE_CASE,
    )

    // plex.tv's answers: JSON `"authToken":"…"`, XML `authToken="…"`.
    private val tokenField = Regex(
        """((?:authToken|accessToken|authenticationToken)$QUOTES\s*[=:]\s*$QUOTES)([^"'&\s,}\]\\]*)""",
        RegexOption.IGNORE_CASE,
    )

    /** [text] with every Plex token in it blanked. */
    fun redact(text: String): String = text
        .replace(tokenParam) { it.groupValues[1] + BLANK }
        .replace(tokenField) { it.groupValues[1] + BLANK }

    /**
     * The key to cache [url]'s answer under (artwork, a song's file): the server and the resource, without the token,
     * the session or the address it was reached at, so home, away and relay share one entry. Null when [url] isn't an
     * http(s) address.
     */
    fun cacheKey(url: String, serverId: String): String? {
        val path = PlexAddressRules.pathAndQuery(url) ?: return null
        val query = path.substringAfter('?', "").split('&')
            .filter { it.isNotEmpty() && !isPerRequest(it.substringBefore('=')) }
            .joinToString("&")
        val key = "plex://$serverId" + path.substringBefore('?') + if (query.isEmpty()) "" else "?$query"
        return redact(key)
    }

    // X-Plex-* says who asks; the rest name one playback or how the server was reached.
    private fun isPerRequest(name: String): Boolean =
        name.startsWith("X-Plex-", ignoreCase = true) || name in setOf("transcodeSessionId", "location")
}
