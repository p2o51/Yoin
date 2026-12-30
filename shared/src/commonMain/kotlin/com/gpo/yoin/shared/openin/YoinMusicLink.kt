package com.gpo.yoin.shared.openin

/*
 * "Open in Yoin" (docs/open-in-yoin.md): a music link found in shared text or on the clipboard, parsed
 * here so Android, iOS and HarmonyOS read links the same way. Pure: no network. A short link
 * (`spotify.link`, `c6.y.qq.com`, `163cn.tv`, `link.tidal.com`) is recognised as [YoinMusicLinkKind.ShortLink];
 * the app follows its redirect and parses where it lands.
 *
 * Swift sees flat names: YoinMusicLink, YoinMusicLinkService, YoinMusicLinkKind, YoinMusicLinkParser.
 */

/** The service a link belongs to. */
enum class YoinMusicLinkService {
    Spotify,
    AppleMusic,
    Tidal,
    Qobuz,
    QQMusic,
    NetEaseMusic,
    AmazonMusic,
    LineMusic,

    /** Deezer (0.6.4): deezer.com/[locale/]{track|album|artist|playlist}/<id>, link.deezer.com short links. */
    Deezer,
}

/** What a link points at. [ShortLink]: a redirect whose target isn't known yet. */
enum class YoinMusicLinkKind {
    Track,
    Album,
    Playlist,
    Artist,
    ShortLink,
}

/**
 * One music link. [id] is the service's own id (or token/code for a [YoinMusicLinkKind.ShortLink]).
 * [storefront] carries service-specific region info where canonical URLs depend on it: the Apple Music
 * storefront ("us", "jp"), or Amazon Music's host domain suffix ("com", "co.jp", "de"), null when none.
 * [url] is the link as it was found (what a short link or fallback page fetch reads from).
 */
data class YoinMusicLink(
    val service: YoinMusicLinkService,
    val kind: YoinMusicLinkKind,
    val id: String,
    val storefront: String?,
    val url: String,
) {
    /** A short link: follow its redirect, then parse the URL it lands on. */
    val needsRedirectResolution: Boolean get() = kind == YoinMusicLinkKind.ShortLink

    /** Only Spotify & Apple Music have direct Yoin accounts (`Hit`); all other services route as `Found`. */
    val supportsDirectOpen: Boolean
        get() = service == YoinMusicLinkService.Spotify || service == YoinMusicLinkService.AppleMusic

    /** The same item whatever the link's decorations (`si=`, `intl-de`, the slug): what de-duplication keys on. */
    val key: String get() = "${service.name}:${kind.name}:$id"

    /** The service's canonical web URL for the item; [url] for a short link or QQ Music id-based URLs. */
    val canonicalUrl: String
        get() = when {
            kind == YoinMusicLinkKind.ShortLink -> url
            service == YoinMusicLinkService.Spotify -> "https://open.spotify.com/${spotifyPath(kind)}/$id"
            service == YoinMusicLinkService.AppleMusic ->
                "https://music.apple.com/${storefront ?: DEFAULT_STOREFRONT}/${appleMusicPath(kind)}/$id"
            service == YoinMusicLinkService.Tidal -> "https://tidal.com/browse/${spotifyPath(kind)}/$id"
            service == YoinMusicLinkService.Qobuz -> "https://open.qobuz.com/${qobuzPath(kind)}/$id"
            service == YoinMusicLinkService.QQMusic -> qqCanonicalUrl()
            service == YoinMusicLinkService.NetEaseMusic && id.startsWith(NETEASE_PROGRAM_PREFIX) ->
                "https://music.163.com/program?id=${id.removePrefix(NETEASE_PROGRAM_PREFIX)}"
            service == YoinMusicLinkService.NetEaseMusic -> "https://music.163.com/${spotifyPath(kind).replace("track", "song")}?id=$id"
            service == YoinMusicLinkService.AmazonMusic ->
                "https://music.amazon.${storefront ?: "com"}/${amazonPath(kind)}/$id"
            service == YoinMusicLinkService.LineMusic -> "https://music.line.me/webapp/${spotifyPath(kind)}/$id"
            service == YoinMusicLinkService.Deezer -> "https://www.deezer.com/${spotifyPath(kind)}/$id"
            else -> url
        }

    private fun qqCanonicalUrl(): String {
        if (id.startsWith("songid:")) {
            return "https://i.y.qq.com/v8/playsong.html?songid=${id.removePrefix("songid:")}"
        }
        return when (kind) {
            YoinMusicLinkKind.Track -> "https://y.qq.com/n/ryqq/songDetail/$id"
            YoinMusicLinkKind.Album -> "https://y.qq.com/n/ryqq/albumDetail/$id"
            YoinMusicLinkKind.Artist -> "https://y.qq.com/n/ryqq/singer/$id"
            YoinMusicLinkKind.Playlist -> "https://y.qq.com/n/ryqq/playlist/$id"
            YoinMusicLinkKind.ShortLink -> url
        }
    }

    /**
     * A NetEase Cloud Music radio program (节目, "声音": a DJ's episode), kept as a [YoinMusicLinkKind.Playlist]
     * whose [id] is `program:<id>`: what Yoin reads of it is its song list, like a playlist's.
     */
    val isNetEaseProgram: Boolean
        get() = service == YoinMusicLinkService.NetEaseMusic && id.startsWith(NETEASE_PROGRAM_PREFIX)

    companion object {
        /** The storefront an Apple Music catalog read uses when the link names none. */
        const val DEFAULT_STOREFRONT = "us"

        /** [id]'s prefix for a NetEase radio program ([isNetEaseProgram]). */
        const val NETEASE_PROGRAM_PREFIX = "program:"
    }
}

private fun spotifyPath(kind: YoinMusicLinkKind): String = when (kind) {
    YoinMusicLinkKind.Track -> "track"
    YoinMusicLinkKind.Album -> "album"
    YoinMusicLinkKind.Playlist -> "playlist"
    YoinMusicLinkKind.Artist -> "artist"
    YoinMusicLinkKind.ShortLink -> ""
}

private fun appleMusicPath(kind: YoinMusicLinkKind): String = when (kind) {
    YoinMusicLinkKind.Track -> "song"
    YoinMusicLinkKind.Album -> "album"
    YoinMusicLinkKind.Playlist -> "playlist"
    YoinMusicLinkKind.Artist -> "artist"
    YoinMusicLinkKind.ShortLink -> ""
}

private fun qobuzPath(kind: YoinMusicLinkKind): String = when (kind) {
    YoinMusicLinkKind.Track -> "track"
    YoinMusicLinkKind.Album -> "album"
    YoinMusicLinkKind.Playlist -> "playlist"
    YoinMusicLinkKind.Artist -> "interpreter"
    YoinMusicLinkKind.ShortLink -> ""
}

private fun amazonPath(kind: YoinMusicLinkKind): String = when (kind) {
    YoinMusicLinkKind.Track -> "tracks"
    YoinMusicLinkKind.Album -> "albums"
    YoinMusicLinkKind.Playlist -> "playlists"
    YoinMusicLinkKind.Artist -> "artists"
    YoinMusicLinkKind.ShortLink -> ""
}

/**
 * Reads supported music links from Spotify, Apple Music, TIDAL, Qobuz, QQ Music, NetEase Cloud Music,
 * Amazon Music and LINE MUSIC. Pure; never throws.
 */
object YoinMusicLinkParser {

    /** The first supported link in [text] (shared text, a clipboard), or null. Never throws. */
    fun findFirst(text: String): YoinMusicLink? = links(text).firstOrNull()

    /** Every supported link in [text] in its order, the same item once ([YoinMusicLink.key]). Never throws. */
    fun findAll(text: String): List<YoinMusicLink> = links(text).distinctBy { it.key }.toList()

    private fun links(text: String): Sequence<YoinMusicLink> {
        if (text.isBlank()) return emptySequence()
        return (CANDIDATE.findAll(text) + SPOTIFY_URI_CANDIDATE.findAll(text))
            .sortedBy { it.range.first }
            .mapNotNull { parse(it.value) }
    }

    /** Whether [text] holds a supported link: [findFirst] without keeping it. */
    fun containsLink(text: String): Boolean = findFirst(text) != null

    /** [value] read as one link, or null when it is none Yoin supports. Never throws. */
    fun parse(value: String): YoinMusicLink? {
        val trimmed = value.trim().trimEnd(*TRAILING_PUNCTUATION)
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("spotify:", ignoreCase = true)) return parseSpotifyUri(trimmed)
        val url = splitUrl(trimmed) ?: return null
        return when {
            url.host == "open.spotify.com" || url.host == "play.spotify.com" -> parseSpotifyWeb(url, trimmed)
            url.host == "spotify.link" || url.host == "spoti.fi" || url.host == "spotify.app.link" ->
                parseSimpleShortLink(YoinMusicLinkService.Spotify, url)
            url.host == "music.apple.com" || url.host == "geo.music.apple.com" ||
                url.host == "embed.music.apple.com" || url.host == "itunes.apple.com" ||
                url.host == "geo.itunes.apple.com" -> parseAppleMusic(url, trimmed)
            url.host == "tidal.com" || url.host == "listen.tidal.com" || url.host == "embed.tidal.com" ->
                parseTidal(url, trimmed)
            url.host == "link.tidal.com" -> parseSimpleShortLink(YoinMusicLinkService.Tidal, url)
            url.host == "open.qobuz.com" || url.host == "play.qobuz.com" || url.host == "qobuz.com" ->
                parseQobuz(url, trimmed)
            url.host == "c6.y.qq.com" -> parseQQShortLink(url, trimmed)
            // i2.y.qq.com and the like: the app's share pages (`/n3/other/pages/share/…playlist…`).
            url.host == "y.qq.com" || url.host.endsWith(".y.qq.com") -> parseQQMusic(url, trimmed)
            url.host == "music.163.com" || url.host == "y.music.163.com" -> parseNetEase(url, trimmed)
            url.host == "163cn.tv" -> parseSimpleShortLink(YoinMusicLinkService.NetEaseMusic, url)
            url.host.startsWith("music.amazon.") -> parseAmazonMusic(url, trimmed)
            url.host == "music.line.me" -> parseLineMusic(url, trimmed)
            url.host == "deezer.com" || url.host == "www.deezer.com" -> parseDeezer(url, trimmed)
            url.host == "link.deezer.com" -> parseDeezerShortLink(url)
            url.host == "deezer.page.link" -> parseSimpleShortLink(YoinMusicLinkService.Deezer, url)
            else -> null
        }
    }

    private fun parseSpotifyUri(value: String): YoinMusicLink? {
        val parts = value.substringBefore('?').split(':')
        val kindIndex = parts.indexOfFirst { mediaKind(it) != null }.takeIf { it > 0 } ?: return null
        val kind = mediaKind(parts[kindIndex]) ?: return null
        val id = parts.getOrNull(kindIndex + 1)?.takeIf(SPOTIFY_ID::matches) ?: return null
        return YoinMusicLink(YoinMusicLinkService.Spotify, kind, id, storefront = null, url = value)
    }

    private fun parseSpotifyWeb(url: ParsedUrl, original: String): YoinMusicLink? {
        val segments = url.segments.toMutableList()
        if (segments.firstOrNull()?.startsWith("intl-", ignoreCase = true) == true) segments.removeAt(0)
        if (segments.firstOrNull().equals("embed", ignoreCase = true)) segments.removeAt(0)
        if (segments.firstOrNull().equals("user", ignoreCase = true) && segments.size >= 4) {
            segments.removeAt(0)
            segments.removeAt(0)
        }
        val kind = mediaKind(segments.getOrNull(0)) ?: return null
        val id = segments.getOrNull(1)?.takeIf(SPOTIFY_ID::matches) ?: return null
        return YoinMusicLink(YoinMusicLinkService.Spotify, kind, id, storefront = null, url = original)
    }

    private fun parseSimpleShortLink(service: YoinMusicLinkService, url: ParsedUrl): YoinMusicLink? {
        val code = url.segments.firstOrNull()?.takeIf(SHORT_CODE::matches) ?: return null
        return YoinMusicLink(
            service = service,
            kind = YoinMusicLinkKind.ShortLink,
            id = code,
            storefront = null,
            url = "https://${url.host}/$code",
        )
    }

    private fun parseAppleMusic(url: ParsedUrl, original: String): YoinMusicLink? {
        val segments = url.segments.toMutableList()
        val storefront = segments.firstOrNull()?.lowercase()?.takeIf(STOREFRONT::matches)
        if (storefront != null) segments.removeAt(0)
        val kindSegment = segments.firstOrNull()?.lowercase() ?: return null
        val rest = segments.drop(1)
        val last = rest.lastOrNull()?.removePrefix("id") ?: return null
        val trackId = url.query["i"]?.takeIf(APPLE_ID::matches)
        val link = { kind: YoinMusicLinkKind, id: String ->
            YoinMusicLink(YoinMusicLinkService.AppleMusic, kind, id, storefront, original)
        }
        return when (kindSegment) {
            "song" -> last.takeIf(APPLE_ID::matches)?.let { link(YoinMusicLinkKind.Track, it) }
            "album" -> when {
                trackId != null -> link(YoinMusicLinkKind.Track, trackId)
                APPLE_ID.matches(last) -> link(YoinMusicLinkKind.Album, last)
                else -> null
            }
            "playlist" -> rest.lastOrNull()?.takeIf(APPLE_PLAYLIST_ID::matches)
                ?.let { link(YoinMusicLinkKind.Playlist, it) }
            "artist" -> last.takeIf(APPLE_ID::matches)?.let { link(YoinMusicLinkKind.Artist, it) }
            else -> null
        }
    }

    /**
     * TIDAL: `/[browse/]{track|album|artist|playlist}/[<slug>/]<id>[/u]`,
     * `/[browse/]album/[<slug>/]<albumId>/track/<trackId>[/u]`, or `link.tidal.com/<code>`.
     * Trailing `/u` on `tidal.com/track/123/u` is a share marker: ignore `/u` after the id.
     */
    private fun parseTidal(url: ParsedUrl, original: String): YoinMusicLink? {
        val segments = url.segments.toMutableList()
        if (segments.firstOrNull().equals("browse", ignoreCase = true)) segments.removeAt(0)
        if (segments.lastOrNull().equals("u", ignoreCase = true) && segments.size >= 3) segments.removeAt(segments.lastIndex)
        if (segments.firstOrNull().equals("album", ignoreCase = true)) {
            val trackIdx = segments.indexOfFirst { it.equals("track", ignoreCase = true) }
            if (trackIdx >= 2 && segments.size == trackIdx + 2) {
                val trackId = segments[trackIdx + 1].takeIf(DIGITS_ID::matches) ?: return null
                return YoinMusicLink(YoinMusicLinkService.Tidal, YoinMusicLinkKind.Track, trackId, storefront = null, url = original)
            }
        }
        val kind = mediaKind(segments.getOrNull(0)) ?: return null
        val rest = segments.drop(1)
        if (rest.size !in 1..2) return null
        val rawId = rest.lastOrNull() ?: return null
        val valid = when (kind) {
            YoinMusicLinkKind.Playlist -> UUID_OR_ID.matches(rawId)
            else -> DIGITS_ID.matches(rawId)
        }
        if (!valid) return null
        return YoinMusicLink(YoinMusicLinkService.Tidal, kind, rawId, storefront = null, url = original)
    }

    /** Qobuz: `open.qobuz.com/{track|album|playlist|interpreter|artist}/[<slug>/]<id>` and `qobuz.com/<lang>/album/<slug>/<id>`. */
    private fun parseQobuz(url: ParsedUrl, original: String): YoinMusicLink? {
        val segments = url.segments.toMutableList()
        if (segments.firstOrNull()?.let(LOCALE_SEGMENT::matches) == true) segments.removeAt(0)
        val kindSeg = segments.firstOrNull()?.lowercase() ?: return null
        val kind = when (kindSeg) {
            "track" -> YoinMusicLinkKind.Track
            "album" -> YoinMusicLinkKind.Album
            "playlist" -> YoinMusicLinkKind.Playlist
            "interpreter", "artist" -> YoinMusicLinkKind.Artist
            else -> return null
        }
        val id = segments.drop(1).lastOrNull()?.takeIf(ALNUM_ID::matches) ?: return null
        return YoinMusicLink(YoinMusicLinkService.Qobuz, kind, id, storefront = null, url = original)
    }

    /**
     * QQ Music:
     * - Web: `y.qq.com/n/ryqq/{songDetail|albumDetail|singer|playlist}/<id>` (also `ryqq_v2`),
     *   legacy `y.qq.com/n/yqq/{song|album|singer|playsquare|playlist}/<id>.html`
     * - Mobile share: `i.y.qq.com/n2/m/share/details/{song|album|singer|taoge}.html?...`,
     *   `y.qq.com/n/m/detail/{taoge|album|singer}/index.html?...`, `/v8/playsong.html?songmid=...`, `/w/{album|singer|taoge}.html?...`
     */
    private fun parseQQMusic(url: ParsedUrl, original: String): YoinMusicLink? {
        val normalizedSegments = url.segments
        if (normalizedSegments.size >= 4 && normalizedSegments[0].equals("n", ignoreCase = true) &&
            (normalizedSegments[1].equals("ryqq", ignoreCase = true) || normalizedSegments[1].equals("ryqq_v2", ignoreCase = true))
        ) {
            val type = normalizedSegments[2].lowercase()
            val id = normalizedSegments[3]
            val kind = when (type) {
                "songdetail" -> YoinMusicLinkKind.Track
                "albumdetail" -> YoinMusicLinkKind.Album
                "singer" -> YoinMusicLinkKind.Artist
                "playlist" -> YoinMusicLinkKind.Playlist
                else -> null
            } ?: return null
            if (!ALNUM_ID.matches(id)) return null
            return YoinMusicLink(YoinMusicLinkService.QQMusic, kind, id, storefront = null, url = original)
        }
        if (normalizedSegments.size >= 4 && normalizedSegments[0].equals("n", ignoreCase = true) &&
            normalizedSegments[1].equals("yqq", ignoreCase = true)
        ) {
            val type = normalizedSegments[2].lowercase()
            val id = normalizedSegments[3].removeSuffix(".html")
            val kind = when (type) {
                "song" -> YoinMusicLinkKind.Track
                "album" -> YoinMusicLinkKind.Album
                "singer" -> YoinMusicLinkKind.Artist
                "playsquare", "playlist" -> YoinMusicLinkKind.Playlist
                else -> null
            } ?: return null
            val valid = if (kind == YoinMusicLinkKind.Playlist) DIGITS_ID.matches(id) else ALNUM_ID.matches(id)
            if (!valid) return null
            return YoinMusicLink(YoinMusicLinkService.QQMusic, kind, id, storefront = null, url = original)
        }
        url.query["songmid"]?.takeIf(ALNUM_ID::matches)?.let {
            return YoinMusicLink(YoinMusicLinkService.QQMusic, YoinMusicLinkKind.Track, it, null, original)
        }
        url.query["songid"]?.takeIf(DIGITS_ID::matches)?.let {
            return YoinMusicLink(YoinMusicLinkService.QQMusic, YoinMusicLinkKind.Track, "songid:$it", null, original)
        }
        url.query["albummid"]?.takeIf(ALNUM_ID::matches)?.let {
            return YoinMusicLink(YoinMusicLinkService.QQMusic, YoinMusicLinkKind.Album, it, null, original)
        }
        url.query["albumid"]?.takeIf(DIGITS_ID::matches)?.let {
            return YoinMusicLink(YoinMusicLinkService.QQMusic, YoinMusicLinkKind.Album, "albumid:$it", null, original)
        }
        url.query["singermid"]?.takeIf(ALNUM_ID::matches)?.let {
            return YoinMusicLink(YoinMusicLinkService.QQMusic, YoinMusicLinkKind.Artist, it, null, original)
        }
        // `taoge.html`, `/playlist/`, and the app's share pages (`personalized_playlist_v2/index.html?id=`).
        if (normalizedSegments.any { it.contains("taoge", ignoreCase = true) || it.contains("playlist", ignoreCase = true) }) {
            val disstid = (url.query["id"] ?: url.query["disstid"])?.takeIf(DIGITS_ID::matches)
            if (disstid != null) {
                return YoinMusicLink(YoinMusicLinkService.QQMusic, YoinMusicLinkKind.Playlist, disstid, null, original)
            }
        }
        return null
    }

    private fun parseQQShortLink(url: ParsedUrl, original: String): YoinMusicLink? {
        val token = url.query["__"]?.takeIf(SHORT_CODE::matches) ?: return null
        val normalized = if (original.startsWith("http", ignoreCase = true)) original else "https://$original"
        return YoinMusicLink(
            service = YoinMusicLinkService.QQMusic,
            kind = YoinMusicLinkKind.ShortLink,
            id = token,
            storefront = null,
            url = normalized,
        )
    }

    /**
     * NetEase Cloud Music: supports both path (`/song?id=186016`, `/m/song?id=186016`, `/song/186016`)
     * and SPA hash fragment (`/#/song?id=186016`, `/#/album?id=...`, `/#/artist?id=...`, `/#/playlist?id=...`).
     * A radio program (`/program?id=`, `/m/program?id=`, `/#/program?id=`) is a playlist `program:<id>`.
     */
    private fun parseNetEase(url: ParsedUrl, original: String): YoinMusicLink? {
        val eff = if (url.fragment.startsWith("/")) parsePathAndQuery(url.fragment) else (url.segments to url.query)
        val segments = eff.first.toMutableList()
        val query = eff.second
        if (segments.firstOrNull().equals("m", ignoreCase = true) ||
            segments.firstOrNull().equals("my", ignoreCase = true)
        ) {
            segments.removeAt(0)
        }
        if (segments.size >= 2 && segments[0].equals("m", ignoreCase = true) && segments[1].equals("music", ignoreCase = true)) {
            segments.removeAt(0)
            segments.removeAt(0)
        }
        val kindSeg = segments.firstOrNull()?.lowercase() ?: return null
        val kind = when (kindSeg) {
            "song" -> YoinMusicLinkKind.Track
            "album" -> YoinMusicLinkKind.Album
            "artist" -> YoinMusicLinkKind.Artist
            "playlist" -> YoinMusicLinkKind.Playlist
            "program" -> YoinMusicLinkKind.Playlist
            else -> return null
        }
        val id = (query["id"] ?: segments.getOrNull(1))?.takeIf(DIGITS_ID::matches) ?: return null
        val keptId = if (kindSeg == "program") YoinMusicLink.NETEASE_PROGRAM_PREFIX + id else id
        return YoinMusicLink(YoinMusicLinkService.NetEaseMusic, kind, keptId, storefront = null, url = original)
    }

    /**
     * Amazon Music: `music.amazon.<domain>/{tracks|albums|artists|playlists}/<ASIN>` and
     * `/albums/<ASIN>?trackAsin=<TRACK_ASIN>`. Stores the explicit domain suffix in [YoinMusicLink.storefront].
     */
    private fun parseAmazonMusic(url: ParsedUrl, original: String): YoinMusicLink? {
        val domainSuffix = url.host.removePrefix("music.amazon.").takeIf { it in AMAZON_MUSIC_DOMAINS } ?: return null
        val kindSeg = url.segments.firstOrNull()?.lowercase() ?: return null
        val rawId = url.segments.getOrNull(1)?.takeIf(AMAZON_ID::matches) ?: return null
        val trackAsin = url.query["trackAsin"]?.takeIf(AMAZON_ID::matches)
        return when (kindSeg) {
            "tracks" -> YoinMusicLink(YoinMusicLinkService.AmazonMusic, YoinMusicLinkKind.Track, rawId, domainSuffix, original)
            "albums" -> YoinMusicLink(
                service = YoinMusicLinkService.AmazonMusic,
                kind = if (trackAsin != null) YoinMusicLinkKind.Track else YoinMusicLinkKind.Album,
                id = trackAsin ?: rawId,
                storefront = domainSuffix,
                url = original,
            )
            "artists" -> YoinMusicLink(YoinMusicLinkService.AmazonMusic, YoinMusicLinkKind.Artist, rawId, domainSuffix, original)
            "playlists", "user-playlists" ->
                YoinMusicLink(YoinMusicLinkService.AmazonMusic, YoinMusicLinkKind.Playlist, rawId, domainSuffix, original)
            else -> null
        }
    }

    /** LINE MUSIC: `music.line.me/[webapp/]{track|album|artist|playlist}/<id>` or `/launch?target=...&item=...`. */
    private fun parseLineMusic(url: ParsedUrl, original: String): YoinMusicLink? {
        val segments = url.segments.toMutableList()
        if (segments.firstOrNull().equals("launch", ignoreCase = true)) {
            val kind = mediaKind(url.query["target"]) ?: return null
            val id = url.query["item"]?.takeIf(LINE_ID::matches) ?: return null
            return YoinMusicLink(YoinMusicLinkService.LineMusic, kind, id, storefront = null, url = original)
        }
        if (segments.firstOrNull().equals("webapp", ignoreCase = true)) segments.removeAt(0)
        val kind = mediaKind(segments.getOrNull(0)) ?: return null
        val id = segments.getOrNull(1)?.takeIf(LINE_ID::matches) ?: return null
        return YoinMusicLink(YoinMusicLinkService.LineMusic, kind, id, storefront = null, url = original)
    }

    /** Deezer: `deezer.com/[<locale>/]{track|album|artist|playlist}/<digits>` (locale `en`, `fr`, `pt-br`…). */
    private fun parseDeezer(url: ParsedUrl, original: String): YoinMusicLink? {
        val segments = url.segments.toMutableList()
        if (segments.firstOrNull()?.let(DEEZER_LOCALE::matches) == true) segments.removeAt(0)
        val kind = mediaKind(segments.getOrNull(0)) ?: return null
        val id = segments.getOrNull(1)?.takeIf(DIGITS_ID::matches) ?: return null
        return YoinMusicLink(YoinMusicLinkService.Deezer, kind, id, storefront = null, url = original)
    }

    /** `link.deezer.com/s/<code>`: Deezer's share link, a redirect to the item's page. */
    private fun parseDeezerShortLink(url: ParsedUrl): YoinMusicLink? {
        if (!url.segments.firstOrNull().equals("s", ignoreCase = true)) return null
        val code = url.segments.getOrNull(1)?.takeIf(SHORT_CODE::matches) ?: return null
        return YoinMusicLink(
            service = YoinMusicLinkService.Deezer,
            kind = YoinMusicLinkKind.ShortLink,
            id = code,
            storefront = null,
            url = "https://link.deezer.com/s/$code",
        )
    }

    private fun mediaKind(segment: String?): YoinMusicLinkKind? = when (segment?.lowercase()) {
        "track", "song" -> YoinMusicLinkKind.Track
        "album" -> YoinMusicLinkKind.Album
        "playlist" -> YoinMusicLinkKind.Playlist
        "artist" -> YoinMusicLinkKind.Artist
        else -> null
    }

    private class ParsedUrl(
        val host: String,
        val segments: List<String>,
        val query: Map<String, String>,
        val fragment: String,
    )

    private fun parsePathAndQuery(pathAndQuery: String): Pair<List<String>, Map<String, String>> {
        val path = pathAndQuery.substringBefore('?')
        val query = pathAndQuery.substringAfter('?', missingDelimiterValue = "")
        val segments = path.split('/').filter(String::isNotEmpty)
        val params = query.split('&').mapNotNull { pair ->
            val name = pair.substringBefore('=').takeIf(String::isNotEmpty) ?: return@mapNotNull null
            name to pair.substringAfter('=', missingDelimiterValue = "")
        }.toMap()
        return segments to params
    }

    /** scheme://host[:port]/path?query#fragment, a missing scheme read as https. Only http(s). */
    private fun splitUrl(value: String): ParsedUrl? {
        val schemeEnd = value.indexOf("://")
        val rest = if (schemeEnd >= 0) {
            val scheme = value.substring(0, schemeEnd).lowercase()
            if (scheme != "https" && scheme != "http") return null
            value.substring(schemeEnd + 3)
        } else {
            value
        }
        val fragment = rest.substringAfter('#', missingDelimiterValue = "")
        val withoutFragment = rest.substringBefore('#')
        val authorityEnd = withoutFragment.indexOfAny(charArrayOf('/', '?'))
            .let { if (it < 0) withoutFragment.length else it }
        val authority = withoutFragment.substring(0, authorityEnd)
        if (authority.contains('@')) return null
        val host = authority.substringBefore(':').lowercase().removePrefix("www.").trimEnd('.')
        if (host.isEmpty()) return null
        val pathAndQuery = withoutFragment.substring(authorityEnd)
        val (segments, params) = parsePathAndQuery(pathAndQuery)
        return ParsedUrl(host, segments, params, fragment)
    }

    private val SPOTIFY_ID = Regex("[A-Za-z0-9]{22}")
    private val SHORT_CODE = Regex("[A-Za-z0-9_-]{4,64}")
    private val STOREFRONT = Regex("[a-z]{2}")
    private val LOCALE_SEGMENT = Regex("[a-z]{2}-[a-z]{2}", RegexOption.IGNORE_CASE)
    private val APPLE_ID = Regex("[0-9]{1,15}")
    private val APPLE_PLAYLIST_ID = Regex("pl\\.[A-Za-z0-9-]{4,64}")
    private val DIGITS_ID = Regex("[0-9]{1,20}")
    private val ALNUM_ID = Regex("[A-Za-z0-9_-]{3,64}")
    private val UUID_OR_ID = Regex("[A-Za-z0-9-]{6,64}")
    private val AMAZON_MUSIC_DOMAINS = setOf(
        "com", "co.jp", "co.uk", "de", "fr", "it", "es", "ca", "com.au",
        "in", "com.mx", "com.br", "nl", "se", "pl", "sg", "ae", "sa",
        "com.tr", "eg", "com.be",
    )
    private val AMAZON_ID = Regex("[A-Za-z0-9_-]{6,64}")
    private val LINE_ID = Regex("[A-Za-z0-9_-]{6,64}")
    private val DEEZER_LOCALE = Regex("[a-z]{2}(-[a-z]{2})?", RegexOption.IGNORE_CASE)
    private val TRAILING_PUNCTUATION = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '>', '"', '\'')

    // Supported hosts (scheme optional). Ends at whitespace, quotes, angle brackets and CJK/full-width
    // punctuation; raw Unicode slugs and `#/` SPA paths stay intact.
    private val CANDIDATE = Regex(
        "(?i)(?:https?://)?(?:[a-z0-9-]+\\.)*(?:spotify\\.com|spotify\\.link|spoti\\.fi|spotify\\.app\\.link|" +
            "apple\\.com|tidal\\.com|qobuz\\.com|y\\.qq\\.com|163\\.com|163cn\\.tv|" +
            "amazon\\.[a-z.]{2,8}|line\\.me|deezer\\.com|deezer\\.page\\.link)(?:[/?][^\\s<>\"'\\u3000-\\u303F\\uFF01-\\uFF0F\\uFF1A-\\uFF20\\uFF3B-\\uFF40\\uFF5B-\\uFF65]*)?",
    )
    private val SPOTIFY_URI_CANDIDATE =
        Regex("(?i)spotify:(?:user:[^\\s:]+:)?(?:track|album|playlist|artist):[A-Za-z0-9]{22}")
}
