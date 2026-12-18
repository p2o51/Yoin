package com.gpo.yoin.desktop.data

import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.shared.openin.YoinNavidromeShareInfo
import com.gpo.yoin.shared.openin.YoinNavidromeShareLink
import com.gpo.yoin.shared.openin.YoinNavidromeShareParser
import com.gpo.yoin.shared.openin.YoinNavidromeSharePage
import com.gpo.yoin.shared.openin.YoinSpotifyPageParser
import com.gpo.yoin.shared.openin.YoinTextSong
import com.gpo.yoin.shared.openin.YoinTextSongList
import com.gpo.yoin.shared.openin.YoinTextSongListParser
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * The Inbox's other ways in (Inbox phase 2; Android `OpenInInbox`, `MusicLinkResolver`, `NavidromeShares`,
 * `InboxAudioFiles`): what pasted text is (a music link, a Navidrome public share, a song list), reading a link's song,
 * album, playlist or artist without signing in, reading a share's tracks, and keeping an audio file from this computer.
 * The rules are :shared's (`openin/`); the network is here, behind [InboxHttp] so tests never reach a real service.
 */

/** One GET's answer: [location] is a redirect's target (redirects are never followed by themselves). */
data class InboxHttpReply(val status: Int, val body: String, val location: String? = null)

/** The Inbox's HTTP: plain GETs of public pages and APIs, no cookies, no account. */
fun interface InboxHttp {
    suspend fun get(url: String): InboxHttpReply
}

/** The JDK's client: ten seconds, English pages (what :shared's page readers expect), redirects left to the caller. */
class JdkInboxHttp : InboxHttp {
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(10)).build()

    override suspend fun get(url: String): InboxHttpReply = withContext(Dispatchers.IO) {
        val request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
            .header("Accept-Language", "en").header("User-Agent", "Mozilla/5.0 (Yoin desktop)").GET().build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        InboxHttpReply(response.statusCode(), response.body().orEmpty(), response.headers().firstValue("location").orElse(null))
    }
}

/** What pasted text is (Android `OpenInInbox.classify`). */
sealed interface InboxPasted {
    data class Link(val link: YoinMusicLink) : InboxPasted
    data class Share(val link: YoinNavidromeShareLink) : InboxPasted

    /** A share or page of a server signed in here: it's in the library already. */
    data object OwnServer : InboxPasted

    /** A Navidrome page that needs signing in (`/app/#/…`): only a public share opens for anyone. */
    data object NeedsPublicShare : InboxPasted
    data class TextList(val list: YoinTextSongList) : InboxPasted
    data object NoLink : InboxPasted
}

object InboxPaste {
    /** [ownHosts]: the hosts of this computer's Subsonic servers, lower case. */
    fun classify(text: String, ownHosts: Set<String>): InboxPasted {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return InboxPasted.NoLink
        YoinNavidromeShareParser.findFirst(trimmed)?.let { share ->
            return if (share.host in ownHosts) InboxPasted.OwnServer else InboxPasted.Share(share)
        }
        YoinMusicLinkParser.findFirst(trimmed)?.let { return InboxPasted.Link(it) }
        YoinNavidromeShareParser.findLoginLink(trimmed)?.let { login ->
            return if (YoinNavidromeShareParser.hostOf(login) in ownHosts) InboxPasted.OwnServer else InboxPasted.NeedsPublicShare
        }
        val list = YoinTextSongListParser.parse(trimmed)
        return if (list.isList) InboxPasted.TextList(list) else InboxPasted.NoLink
    }

    /** Whether the search field's text is something to paste rather than search for (a URL or several lines). */
    fun looksPasted(text: String): Boolean = text.contains("://") || text.trim().lines().count(String::isNotBlank) >= 2

    /** The service as the row names it ("Spotify link"); product names, never translated. */
    fun serviceName(service: YoinMusicLinkService): String = when (service) {
        YoinMusicLinkService.Spotify -> "Spotify"
        YoinMusicLinkService.AppleMusic -> "Apple Music"
        YoinMusicLinkService.Tidal -> "TIDAL"
        YoinMusicLinkService.Qobuz -> "Qobuz"
        YoinMusicLinkService.QQMusic -> "QQ Music"
        YoinMusicLinkService.NetEaseMusic -> "NetEase Cloud Music"
        YoinMusicLinkService.AmazonMusic -> "Amazon Music"
        YoinMusicLinkService.LineMusic -> "LINE MUSIC"
        YoinMusicLinkService.Deezer -> "Deezer"
    }

    fun kindOf(kind: YoinMusicLinkKind): String = when (kind) {
        YoinMusicLinkKind.Album -> InboxEntries.KIND_ALBUM
        YoinMusicLinkKind.Playlist -> InboxEntries.KIND_PLAYLIST
        YoinMusicLinkKind.Artist -> InboxEntries.KIND_ARTIST
        else -> InboxEntries.KIND_SONG
    }
}

/**
 * Reads a music link's song, album, playlist or artist without signing in (Android `MusicLinkResolver`): a short link's
 * redirect followed by hand (HTTPS only, five hops), then the service's public API where it has one (Apple's iTunes
 * lookup, Deezer, NetEase) or its page (Spotify and the rest, :shared's page readers). What can't be read is still kept,
 * by its link, and the row offers it to open.
 */
class InboxLinkReader(private val http: InboxHttp) {
    private val json = Json { ignoreUnknownKeys = true }

    /** [link] with a short link's redirect followed; null when it leads nowhere Yoin reads. */
    suspend fun resolve(link: YoinMusicLink): YoinMusicLink? {
        var current = link
        repeat(MAX_HOPS) {
            if (!current.needsRedirectResolution) return current
            val reply = runCatching { http.get(current.url) }.getOrNull() ?: return null
            val next = reply.location?.let { runCatching { URI(current.url).resolve(it).toString() }.getOrNull() }
                ?: YoinMusicLinkParser.findFirst(reply.body)?.url
                ?: return null
            if (!next.startsWith("https://")) return null
            current = YoinMusicLinkParser.parse(next) ?: return null
        }
        return current.takeUnless { it.needsRedirectResolution }
    }

    /** [link] as an Inbox entry (never throws): what the service says of it, else its link alone. */
    suspend fun read(link: YoinMusicLink, now: Long): InboxEntryRecord {
        val resolved = resolve(link)
        val base = InboxEntryRecord(
            kind = resolved?.let { InboxPaste.kindOf(it.kind) } ?: InboxEntries.KIND_SONG, title = "", artist = "",
            origin = InboxEntries.ORIGIN_LINK, originService = InboxPaste.serviceName(link.service), addedAt = now,
            linkUrl = (resolved ?: link).canonicalUrl,
        )
        resolved ?: return base
        val meta = runCatching { meta(resolved) }.getOrNull() ?: return base
        return base.copy(
            title = meta.title.orEmpty(), artist = meta.artist.orEmpty(), album = meta.album,
            artworkUrl = meta.imageUrl, durationSec = meta.durationSec,
        )
    }

    private data class Meta(val title: String?, val artist: String?, val album: String?, val imageUrl: String?, val durationSec: Int?)

    private suspend fun meta(link: YoinMusicLink): Meta? = when (link.service) {
        YoinMusicLinkService.AppleMusic -> apple(link) ?: page(link)
        YoinMusicLinkService.Deezer -> deezer(link) ?: page(link)
        YoinMusicLinkService.NetEaseMusic -> netease(link) ?: page(link)
        else -> page(link)
    }?.takeIf { !it.title.isNullOrBlank() }

    private suspend fun page(link: YoinMusicLink): Meta? {
        val reply = http.get(link.canonicalUrl).takeIf { it.status in 200..299 } ?: return null
        val m = if (link.service == YoinMusicLinkService.Spotify) {
            YoinSpotifyPageParser.parse(reply.body)
        } else {
            YoinSpotifyPageParser.parseServicePage(link.service, link.kind, reply.body)
        }
        val artist = if (link.kind == YoinMusicLinkKind.Playlist) m.owner ?: m.artist else m.artist
        return Meta(m.title, artist.takeUnless { link.kind == YoinMusicLinkKind.Artist }, m.album, m.imageUrl, m.durationSec)
    }

    private suspend fun apple(link: YoinMusicLink): Meta? {
        if (link.kind == YoinMusicLinkKind.Playlist) return null
        val country = (link.storefront ?: YoinMusicLink.DEFAULT_STOREFRONT).lowercase(Locale.ROOT)
        val o = jsonOf("https://itunes.apple.com/lookup?id=${link.id}&country=$country")?.obj("results")?.let { (it as? JsonArray)?.firstOrNull() as? JsonObject }
            ?: return null
        val art = o.str("artworkUrl100")?.replace("100x100bb", "600x600bb")
        return when (link.kind) {
            YoinMusicLinkKind.Album -> Meta(o.str("collectionName"), o.str("artistName"), null, art, null)
            YoinMusicLinkKind.Artist -> Meta(o.str("artistName"), null, null, null, null)
            else -> Meta(o.str("trackName"), o.str("artistName"), o.str("collectionName"), art, o.str("trackTimeMillis")?.toLongOrNull()?.let { (it / 1000).toInt() })
        }
    }

    private suspend fun deezer(link: YoinMusicLink): Meta? {
        val type = when (link.kind) {
            YoinMusicLinkKind.Album -> "album"
            YoinMusicLinkKind.Playlist -> "playlist"
            YoinMusicLinkKind.Artist -> "artist"
            else -> "track"
        }
        val o = jsonOf("https://api.deezer.com/$type/${link.id}") as? JsonObject ?: return null
        if (o["error"] != null) return null
        val album = o.obj("album") as? JsonObject
        return when (link.kind) {
            YoinMusicLinkKind.Artist -> Meta(o.str("name"), null, null, o.str("picture_xl"), null)
            YoinMusicLinkKind.Playlist -> Meta(o.str("title"), (o.obj("creator") as? JsonObject)?.str("name"), null, o.str("picture_xl"), null)
            YoinMusicLinkKind.Album -> Meta(o.str("title"), (o.obj("artist") as? JsonObject)?.str("name"), null, o.str("cover_xl"), null)
            else -> Meta(o.str("title"), (o.obj("artist") as? JsonObject)?.str("name"), album?.str("title"), album?.str("cover_xl"), o.str("duration")?.toIntOrNull())
        }
    }

    private suspend fun netease(link: YoinMusicLink): Meta? = when (link.kind) {
        YoinMusicLinkKind.Track -> {
            val song = (jsonOf("https://music.163.com/api/song/detail/?ids=%5B${link.id}%5D")?.obj("songs") as? JsonArray)?.firstOrNull() as? JsonObject
            song?.let { s ->
                val album = s.obj("album") as? JsonObject
                val artists = (s.obj("artists") as? JsonArray)?.mapNotNull { (it as? JsonObject)?.str("name") }.orEmpty()
                Meta(s.str("name"), artists.joinToString(" / "), album?.str("name"), album?.str("picUrl"), s.str("duration")?.toLongOrNull()?.let { (it / 1000).toInt() })
            }
        }
        YoinMusicLinkKind.Album -> {
            val album = jsonOf("https://music.163.com/api/v1/album/${link.id}")?.obj("album") as? JsonObject
            album?.let { a -> Meta(a.str("name"), (a.obj("artist") as? JsonObject)?.str("name"), null, a.str("picUrl"), null) }
        }
        else -> null
    }

    private suspend fun jsonOf(url: String): JsonElement? {
        val reply = http.get(url).takeIf { it.status in 200..299 } ?: return null
        return runCatching { json.parseToJsonElement(reply.body) }.getOrNull()
    }

    private fun JsonElement.obj(key: String): JsonElement? = (this as? JsonObject)?.get(key)
    private fun JsonObject.str(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)

    companion object {
        const val MAX_HOPS = 5
    }
}

/** What reading a Navidrome share found (Android `NavidromeShares.read`). */
sealed interface InboxShareRead {
    data class Kept(val entry: InboxEntryRecord) : InboxShareRead

    /** Gone (404 / 410) or empty: the friend can share it again. */
    data object Expired : InboxShareRead

    /** The server couldn't be reached. */
    data object Failed : InboxShareRead
}

object InboxShares {
    /** The row's service name for a share (a product name). */
    const val SERVICE = "Navidrome"

    suspend fun read(http: InboxHttp, link: YoinNavidromeShareLink, now: Long, artistLine: (List<String>) -> String): InboxShareRead {
        val reply = runCatching { http.get(link.pageUrl) }.getOrNull() ?: return InboxShareRead.Failed
        if (reply.status == 404 || reply.status == 410) return InboxShareRead.Expired
        if (reply.status !in 200..299) return InboxShareRead.Failed
        val info = YoinNavidromeSharePage.decode(reply.body, link)?.takeIf { it.tracks.isNotEmpty() } ?: return InboxShareRead.Expired
        return InboxShareRead.Kept(keepOf(link, info, now, artistLine))
    }

    /**
     * [info] as an entry (Android `NavidromeShares.keepOf`): one track is a song, tracks all on one album that album, else a
     * playlist named by the share's description (else its page's title). Every track keeps its own stream.
     */
    fun keepOf(link: YoinNavidromeShareLink, info: YoinNavidromeShareInfo, now: Long, artistLine: (List<String>) -> String): InboxEntryRecord {
        val tracks = info.tracks
        val first = tracks.first()
        val artists = tracks.map { it.artist }.filter(String::isNotBlank)
        val songs = tracks.map { InboxSongRecord(it.title, it.artist, it.album, it.durationSec, audioUrl = link.streamUrl(it.token)) }
        val shared = InboxEntryRecord(
            kind = InboxEntries.KIND_PLAYLIST, title = "", artist = "", origin = InboxEntries.ORIGIN_SHARED,
            originService = SERVICE, addedAt = now, linkUrl = link.pageUrl, artworkUrl = info.imageUrl ?: link.coverUrl(first.token),
        )
        return when {
            tracks.size == 1 -> shared.copy(
                kind = InboxEntries.KIND_SONG, title = first.title, artist = first.artist, album = first.album,
                artworkUrl = link.coverUrl(first.token), durationSec = first.durationSec, audioUrl = link.streamUrl(first.token),
            )
            info.oneAlbum -> shared.copy(
                kind = InboxEntries.KIND_ALBUM, title = first.album.orEmpty(),
                artist = artists.distinct().singleOrNull() ?: artistLine(artists), songs = songs,
            )
            else -> shared.copy(title = info.description ?: info.title ?: link.shareId, artist = artistLine(artists), songs = songs)
        }
    }
}

/** A song list split from text, kept as a playlist entry (Android's text list: matched like a shared playlist). */
object InboxTextLists {
    fun entryOf(name: String, songs: List<YoinTextSong>, now: Long, artistLine: (List<String>) -> String): InboxEntryRecord =
        InboxEntryRecord(
            kind = InboxEntries.KIND_PLAYLIST, title = name.trim(), artist = artistLine(songs.mapNotNull { it.artist }),
            origin = InboxEntries.ORIGIN_TEXT, addedAt = now,
            songs = songs.map { InboxSongRecord(it.title, it.artist.orEmpty()) },
        )

    /** The byline of several artists: one, "A and B", "A, B and others" ([two], [more] the localized patterns). */
    fun artistLine(artists: List<String>, two: (String, String) -> String, more: (String, String) -> String): String {
        val distinct = artists.map(String::trim).filter(String::isNotEmpty).distinctBy { it.lowercase(Locale.ROOT) }
        return when (distinct.size) {
            0 -> ""
            1 -> distinct[0]
            2 -> two(distinct[0], distinct[1])
            else -> more(distinct[0], distinct[1])
        }
    }
}

/** What an audio file's tags say (Android `InboxAudioTags`); each null when the file doesn't say. */
class InboxAudioTags(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val durationSec: Int? = null,
    val picture: ByteArray? = null,
)

/** Reads a file's tags; never throws (a file it can't read has none). */
fun interface InboxAudioTagReader {
    fun read(file: Path): InboxAudioTags

    companion object {
        /** jaudiotagger (LGPL-2.1, the unmodified jar): ID3, MP4, Vorbis comments, FLAC, WAV / AIFF, WMA. */
        val Jaudiotagger = InboxAudioTagReader { file ->
            runCatching {
                quietJaudiotagger
                val audio = org.jaudiotagger.audio.AudioFileIO.read(file.toFile())
                val tag = audio.tag
                fun key(k: org.jaudiotagger.tag.FieldKey) = runCatching { tag?.getFirst(k) }.getOrNull()?.trim()?.takeIf(String::isNotEmpty)
                InboxAudioTags(
                    title = key(org.jaudiotagger.tag.FieldKey.TITLE),
                    artist = key(org.jaudiotagger.tag.FieldKey.ARTIST) ?: key(org.jaudiotagger.tag.FieldKey.ALBUM_ARTIST),
                    album = key(org.jaudiotagger.tag.FieldKey.ALBUM),
                    durationSec = runCatching { audio.audioHeader?.trackLength }.getOrNull()?.takeIf { it > 0 },
                    picture = runCatching { tag?.firstArtwork?.binaryData }.getOrNull()?.takeIf { it.isNotEmpty() },
                )
            }.getOrDefault(InboxAudioTags())
        }

        /** jaudiotagger logs every frame it reads at INFO; kept (a strong reference) at SEVERE. */
        private val quietJaudiotagger: java.util.logging.Logger by lazy {
            java.util.logging.Logger.getLogger("org.jaudiotagger").apply { level = java.util.logging.Level.SEVERE }
        }
    }
}

/**
 * Audio files from this computer kept in the Inbox (Android `InboxAudioFiles`): copied into Yoin's own folder so they play
 * at once, whatever account is in use; the title, artist, album, length and cover from the file's tags (else the title is
 * the file's name), the cover kept beside the copy. A copy whose entry has left the list is swept after [GRACE_MS] (the
 * archive's Undo has had its time).
 */
class InboxAudioFiles(private val dir: Path?, private val tags: InboxAudioTagReader = InboxAudioTagReader.Jaudiotagger) {
    /** The audio file kept, or why not. */
    sealed interface Imported {
        data class Kept(val entry: InboxEntryRecord) : Imported
        data object NotAudio : Imported
        data object TooLarge : Imported
        data object Failed : Imported
    }

    fun import(source: Path, now: Long): Imported {
        val name = source.fileName?.toString() ?: return Imported.Failed
        val format = formatOf(name) ?: return Imported.NotAudio
        val dir = dir ?: return Imported.Failed
        return runCatching {
            if (Files.size(source) > MAX_BYTES) return Imported.TooLarge
            Files.createDirectories(dir)
            val stem = UUID.randomUUID().toString()
            val copy = dir.resolve("$stem.$format")
            Files.copy(source, copy, StandardCopyOption.REPLACE_EXISTING)
            val read = tags.read(copy)
            val cover = read.picture?.let { bytes ->
                runCatching { dir.resolve("$stem.cover").also { Files.write(it, bytes) }.toUri().toString() }.getOrNull()
            }
            Imported.Kept(
                InboxEntryRecord(
                    kind = InboxEntries.KIND_SONG, title = read.title ?: nameOf(name) ?: format.uppercase(Locale.ROOT),
                    artist = read.artist.orEmpty(), album = read.album, durationSec = read.durationSec, artworkUrl = cover,
                    origin = InboxEntries.ORIGIN_FILE, addedAt = now, audioUrl = copy.toUri().toString(),
                    originService = format.uppercase(Locale.ROOT),
                ),
            )
        }.getOrElse { Imported.Failed }
    }

    /** Deletes kept copies and covers no entry refers to ([referenced]: the entries' audio and cover URLs), older than [graceMs]. */
    fun sweep(referenced: Set<String>, now: Long, graceMs: Long = GRACE_MS) {
        val dir = dir?.takeIf { Files.isDirectory(it) } ?: return
        runCatching {
            Files.list(dir).use { files ->
                files.filter { f ->
                    f.toUri().toString() !in referenced && now - Files.getLastModifiedTime(f).toMillis() > graceMs
                }.forEach { runCatching { Files.deleteIfExists(it) } }
            }
        }
    }

    /** Whether a kept copy is still there (a file: URL). */
    fun exists(audioUrl: String): Boolean = runCatching { Files.exists(Path.of(URI(audioUrl))) }.getOrDefault(false)

    companion object {
        const val GRACE_MS: Long = 30_000L
        const val MAX_BYTES: Long = 600L * 1024 * 1024

        /** The formats kept, by extension (what the desktop players decode). */
        val FORMATS = setOf("mp3", "m4a", "aac", "flac", "wav", "aif", "aiff", "ogg", "oga", "opus", "alac", "wma", "ape", "wv")

        fun formatOf(name: String): String? = name.substringAfterLast('.', "").lowercase(Locale.ROOT).takeIf { it in FORMATS }

        /** A file's name without its extension, as a title ("02 晴天.flac" → "02 晴天"; Android `InboxAudioFiles.nameOf`). */
        fun nameOf(fileName: String): String? =
            fileName.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.').trim().takeIf(String::isNotEmpty)
    }
}

/** The id an Inbox entry's own audio plays under: never a service's id, never scrobbled, never starred. */
object InboxAudio {
    const val ID_PREFIX = "inbox:"

    fun isInbox(trackId: String): Boolean = trackId.startsWith(ID_PREFIX)
}
