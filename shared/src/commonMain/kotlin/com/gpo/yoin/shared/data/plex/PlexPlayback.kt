package com.gpo.yoin.shared.data.plex

/**
 * Something to load from the server: a song or a picture. The token is in [headers], not in [url]; a player or image
 * loader that takes no headers gets [urlWithToken]. Neither may follow a redirect to another host with the headers.
 */
class PlexMediaAddress internal constructor(val url: String, val headers: Map<String, String>) {

    /** [url] with [headers] as parameters, which Plex takes just the same. Never log or store it ([PlexSecrets]). */
    fun urlWithToken(): String {
        val missing = headers.toList().filter { (name, _) -> "?$name=" !in url && "&$name=" !in url }
        if (missing.isEmpty()) return url
        return url + (if ('?' in url) "&" else "?") + plexQuery(missing)
    }

    override fun toString(): String = "PlexMediaAddress(${PlexSecrets.redact(url)})"
}

/** The network the player is on, as Plex's bandwidth decision wants it. */
enum class PlexNetwork(internal val wire: String) {
    LAN("lan"),
    WAN("wan"),
    CELLULAR("cellular"),
}

/** A song the server has agreed to send. */
class PlexStream internal constructor(
    val address: PlexMediaAddress,
    /** False: the file as it is, seekable by byte. True: an mp3 made on the way; seek by asking again with an offset. */
    val transcoded: Boolean,
    /**
     * About the mp3's bit rate; null for the file. It varies from frame to frame whatever was asked for (the server
     * runs LAME by quality), so bytes say nothing about time: seek by asking again, and take the length from
     * [durationMs], not from a player that reads the first frame's rate.
     */
    val bitRateKbps: Int?,
    /** Pass to [PlexClient.timeline], so the server sees one playback. */
    val sessionId: String,
    /** Where in the song the stream starts: the offset asked for when [transcoded], else 0. */
    val startsAtMs: Long,
    /** The whole song's length as the server gives it with a [transcoded] stream; null when it doesn't. */
    val durationMs: Long? = null,
) {
    /**
     * The same file by the server's download way, which also sends one it can't stream yet (HTTP 500 for a file just
     * added). Only then: the server gives downloads less bandwidth. Null when this is one, or no file.
     */
    fun asDownload(): PlexStream? {
        if (transcoded || DOWNLOAD in address.url) return null
        val url = address.url + (if ('?' in address.url) "&" else "?") + DOWNLOAD
        return PlexStream(PlexMediaAddress(url, address.headers), false, bitRateKbps, sessionId, startsAtMs)
    }

    private companion object {
        const val DOWNLOAD = "download=1"
    }

    override fun toString(): String = "PlexStream($address, transcoded=$transcoded, bitRateKbps=$bitRateKbps)"
}

/** The player's state for [PlexClient.timeline]. Plex has no "starting": that is [BUFFERING]. */
enum class PlexPlayState(internal val wire: String) {
    BUFFERING("buffering"),
    PLAYING("playing"),
    PAUSED("paused"),
    STOPPED("stopped"),
}

/** The server's owner ended this playback: stop, and show [text] (written by the server). */
data class PlexTermination(val code: Int, val text: String?)

internal object PlexTranscode {
    /** Without this the Generic profile has no mp3 to convert music to. */
    const val PROFILE_EXTRA = "add-transcode-target(type=musicProfile&context=streaming&protocol=http" +
        "&container=mp3&audioCodec=mp3&replace=true)"

    /** For a file the server won't send as it is. */
    const val FALLBACK_KBPS = 320
}
