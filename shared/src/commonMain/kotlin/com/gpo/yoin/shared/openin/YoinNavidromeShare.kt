package com.gpo.yoin.shared.openin

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/*
 * Inbox phase 2 (Rebecca's plan, "temporary source"): a friend's Navidrome public share link pasted or shared into
 * the Inbox. Navidrome serves a share without any login (navidrome/navidrome server/public/): its page
 * `<base>/share/<id>` is the web UI's index.html with the share injected as `window.__SHARE_INFO__ = "<json>"`
 * (server/serve_index.go: id, description, downloadable and its tracks, each with a signed token as its id), the
 * share's cover in `og:image`; a track streams from `<base>/share/s/<token>`, its cover is `<base>/share/img/<token>`
 * and a downloadable share zips from `<base>/share/d/<id>`. An unknown share answers 404, an expired one 410.
 * Android and iOS read the same rules from here; the network stays on each platform.
 */

/** A Navidrome public share page: [base] is everything before `/share` (scheme, host, port, a base path). */
data class YoinNavidromeShareLink(
    val shareId: String,
    val base: String,
) {
    /** The share's own page, as Navidrome builds it (`publicurl.ShareURL`). */
    val pageUrl: String get() = "$base/share/$shareId"

    /** The host, lower case, without a port: what an own server is compared on. */
    val host: String get() = YoinNavidromeShareParser.hostOf(base).orEmpty()

    /** A track's stream ([token]: the track's id in [YoinNavidromeShareInfo.tracks]). */
    fun streamUrl(token: String): String = "$base/share/s/$token"

    /** A track's (or the share's) cover, square, at [size] px. */
    fun coverUrl(token: String, size: Int = COVER_PX): String = "$base/share/img/$token?size=$size&square=true"

    /** The whole share as a zip, when it is [YoinNavidromeShareInfo.downloadable]. */
    val downloadUrl: String get() = "$base/share/d/$shareId"

    companion object {
        const val COVER_PX = 600
    }
}

/** One track of a share, in share order. [token] is the signed id its stream and cover are read by. */
data class YoinNavidromeShareTrack(
    val token: String,
    val title: String,
    val artist: String,
    val album: String?,
    val durationSec: Int?,
)

/** What a share page says. [title] is the page's `og:title` (the description, else what the share holds). */
data class YoinNavidromeShareInfo(
    val id: String,
    val description: String?,
    val title: String?,
    val imageUrl: String?,
    val downloadable: Boolean,
    val tracks: List<YoinNavidromeShareTrack>,
) {
    /** Every track is on one album (an album shared, or one song): what the Inbox keeps it as. */
    val oneAlbum: Boolean
        get() = tracks.isNotEmpty() && tracks.map { it.album.orEmpty().lowercase() }.distinct().size == 1 &&
            !tracks.first().album.isNullOrBlank()
}

object YoinNavidromeShareParser {

    private val URL = Regex("""https?://[^\s<>"'，。、；！？）】」』《》]+""", RegexOption.IGNORE_CASE)
    private val SHARE_ID = Regex("""[A-Za-z0-9_-]{4,64}""")

    /** Path parts of Navidrome's own routes under /share that are not a share id. */
    private val RESERVED = setOf("s", "d", "img", "static", "assets", "app")

    /** The share [url] names, or null when it isn't a `…/share/<id>` page (or its `/m3u`). */
    fun parse(url: String): YoinNavidromeShareLink? {
        val trimmed = url.trim().trimEnd('.', ',', ')', ']', '}', '>')
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = trimmed.substring(0, schemeEnd).lowercase()
        if (scheme != "http" && scheme != "https") return null
        val rest = trimmed.substring(schemeEnd + 3).substringBefore('#').substringBefore('?')
        val authority = rest.substringBefore('/')
        if (authority.isEmpty() || '@' in authority) return null
        val segments = rest.substringAfter('/', "").split('/').let { parts ->
            if (parts.lastOrNull()?.isEmpty() == true) parts.dropLast(1) else parts
        }
        val at = segments.lastIndexOf("share")
        if (at < 0 || at + 1 >= segments.size) return null
        val id = segments[at + 1]
        val tail = segments.drop(at + 2)
        if (tail.isNotEmpty() && tail != listOf("m3u")) return null
        if (id in RESERVED || !SHARE_ID.matches(id)) return null
        if (segments.take(at).any { it.isEmpty() }) return null
        val prefix = segments.take(at).joinToString("/") { it }.let { if (it.isEmpty()) "" else "/$it" }
        return YoinNavidromeShareLink(shareId = id, base = "$scheme://${authority.lowercase()}$prefix")
    }

    /** The first share link in [text] ("听这个：https://music.example.com/share/AbC123xyz0"). */
    fun findFirst(text: String): YoinNavidromeShareLink? =
        URL.findAll(text).firstNotNullOfOrNull { parse(it.value) }

    /**
     * A link into a Navidrome web app's own pages (`…/app/#/album/<id>/show`): it needs the owner's login, so it
     * can't be played by anyone else. The base (everything before `/app`) when [text] holds one; else null.
     */
    fun findLoginLink(text: String): String? = URL.findAll(text).firstNotNullOfOrNull { match ->
        val url = match.value
        val hash = url.indexOf("/app/#/")
        if (hash < 0) return@firstNotNullOfOrNull null
        val route = url.substring(hash + "/app/#/".length).substringBefore('/')
        if (route !in APP_ROUTES) null else url.substring(0, hash)
    }

    private val APP_ROUTES = setOf("album", "song", "playlist", "artist", "share")

    /** [url]'s host, lower case, without a port or credentials; null when it has none. */
    fun hostOf(url: String): String? {
        val rest = url.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#')
        val host = rest.substringAfterLast('@').let { h ->
            if (h.startsWith("[")) h.substringBefore(']') + "]" else h.substringBefore(':')
        }
        return host.lowercase().takeIf { it.isNotEmpty() }
    }
}

/** Reads a Navidrome share page ([YoinNavidromeShareLink.pageUrl]). */
object YoinNavidromeSharePage {

    private val json = Json { ignoreUnknownKeys = true }

    /** What the page's injected share says; null when [html] is no Navidrome share page. Never throws. */
    fun decode(html: String, link: YoinNavidromeShareLink? = null): YoinNavidromeShareInfo? = runCatching {
        val share = shareObject(html) ?: return null
        val id = share.string("id") ?: link?.shareId ?: return null
        val tracks = (share["tracks"]?.let { runCatching { it.jsonArray }.getOrNull() } ?: emptyList())
            .mapNotNull { element ->
                val track = runCatching { element.jsonObject }.getOrNull() ?: return@mapNotNull null
                val token = track.string("id") ?: return@mapNotNull null
                YoinNavidromeShareTrack(
                    token = token,
                    title = track.string("title").orEmpty(),
                    artist = track.string("artist").orEmpty(),
                    album = track.string("album"),
                    durationSec = (track["duration"] as? JsonPrimitive)?.doubleOrNull
                        ?.takeIf { it > 0 }?.let { kotlin.math.round(it).toInt() },
                )
            }
        YoinNavidromeShareInfo(
            id = id,
            description = share.string("description"),
            title = meta(html, "og:title"),
            imageUrl = meta(html, "og:image"),
            downloadable = (share["downloadable"] as? JsonPrimitive)?.booleanOrNull ?: false,
            tracks = tracks,
        )
    }.getOrNull()

    /** `window.__SHARE_INFO__` (v0.50+), else a `shareInfo` inside `window.__APP_CONFIG__` (earlier builds). */
    private fun shareObject(html: String): JsonObject? {
        assigned(html, "__SHARE_INFO__")?.let { value -> return asObject(value) }
        val config = assigned(html, "__APP_CONFIG__")?.let(::asObject) ?: return null
        return config["shareInfo"]?.let(::asObject)
    }

    /** A JSON object, or a JSON string holding one (Navidrome injects JSON as a JS string). */
    private fun asObject(value: JsonElement): JsonObject? = when {
        value is JsonObject -> value
        value is JsonPrimitive && value.isString -> value.content.trim().takeIf { it.startsWith("{") }
            ?.let { runCatching { json.parseToJsonElement(it) }.getOrNull() as? JsonObject }
        else -> null
    }

    /** What `window.<name> = …` is set to: a JS string literal or an object literal, read as JSON. */
    private fun assigned(html: String, name: String): JsonElement? {
        val at = html.indexOf(name).takeIf { it >= 0 } ?: return null
        var i = html.indexOf('=', at + name.length).takeIf { it >= 0 } ?: return null
        i++
        while (i < html.length && html[i].isWhitespace()) i++
        if (i >= html.length) return null
        return when (val c = html[i]) {
            '"', '\'' -> jsString(html, i, c)?.let(::JsonPrimitive)
            '{' -> {
                val end = html.indexOf("</script>", i).takeIf { it > i } ?: html.length
                val body = html.substring(i, end).trim().trimEnd(';').trim()
                runCatching { json.parseToJsonElement(body) }.getOrNull()
            }
            else -> null
        }
    }

    /** A JS string literal starting at [start] (its [quote]), unescaped; null when it never ends. */
    internal fun jsString(text: String, start: Int, quote: Char): String? {
        val out = StringBuilder()
        var i = start + 1
        while (i < text.length) {
            val c = text[i]
            when {
                c == quote -> return out.toString()
                c == '\\' && i + 1 < text.length -> {
                    val e = text[i + 1]
                    i += 2
                    when (e) {
                        'n' -> out.append('\n')
                        't' -> out.append('\t')
                        'r' -> out.append('\r')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'v' -> out.append('\u000B')
                        '0' -> out.append('\u0000')
                        'x' -> {
                            val hex = text.substring(i, minOf(i + 2, text.length))
                            hex.toIntOrNull(16)?.let { out.append(it.toChar()) } ?: out.append(hex)
                            i += hex.length
                        }
                        'u' -> {
                            if (i < text.length && text[i] == '{') {
                                val close = text.indexOf('}', i)
                                val code = text.substring(i + 1, close.coerceAtLeast(i + 1)).toIntOrNull(16)
                                if (close > i && code != null) {
                                    appendCodePoint(out, code)
                                    i = close + 1
                                }
                            } else {
                                val hex = text.substring(i, minOf(i + 4, text.length))
                                hex.toIntOrNull(16)?.let { out.append(it.toChar()) } ?: out.append(hex)
                                i += hex.length
                            }
                        }
                        '\n' -> Unit
                        else -> out.append(e)
                    }
                    continue
                }
                else -> out.append(c)
            }
            i++
        }
        return null
    }

    private fun appendCodePoint(out: StringBuilder, code: Int) {
        if (code < 0x10000) {
            out.append(code.toChar())
        } else {
            val v = code - 0x10000
            out.append((0xD800 + (v shr 10)).toChar())
            out.append((0xDC00 + (v and 0x3FF)).toChar())
        }
    }

    /** A `<meta property="…" content="…">`'s content, HTML entities read; null when absent or empty. */
    internal fun meta(html: String, property: String): String? {
        val tag = Regex("""<meta\b[^>]*\bproperty\s*=\s*["']${Regex.escape(property)}["'][^>]*>""", RegexOption.IGNORE_CASE)
            .find(html)?.value ?: return null
        val content = Regex("""\bcontent\s*=\s*(["'])(.*?)\1""", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(2)
        return content?.let(::unescapeHtml)?.trim()?.takeIf(String::isNotEmpty)
    }

    private fun unescapeHtml(text: String): String = Regex("""&(#x?[0-9a-fA-F]+|amp|lt|gt|quot|apos);""").replace(text) { m ->
        when (val v = m.groupValues[1]) {
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            else -> {
                val code = if (v.startsWith("#x") || v.startsWith("#X")) v.drop(2).toIntOrNull(16) else v.drop(1).toIntOrNull()
                code?.let { StringBuilder().also { sb -> appendCodePoint(sb, it) }.toString() } ?: m.value
            }
        }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)
}
