package com.gpo.yoin.desktop.offline

import com.gpo.yoin.desktop.player.TrackReplayGain
import com.gpo.yoin.shared.data.StreamQuality
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import kotlinx.serialization.Serializable

/*
 * Offline downloads and the audio cache on the desktop (Android `data/offline/OfflineModel.kt`, owner 2026-11-04):
 * a song, an album or a playlist kept on this computer until the listener removes it, played with no network, and the
 * songs played lately kept in a cache that drops the oldest first. Navidrome / Subsonic only: Spotify plays in its own
 * app, and Apple Music doesn't let an app keep its songs.
 *
 * Plain Kotlin: what is kept, under which key, and how the downloads read as albums and playlists.
 * [DesktopDownloads] does the work.
 */

/** Where a download is in its life. */
@Serializable
enum class DownloadState { QUEUED, DOWNLOADING, DONE, FAILED }

/** An album, a playlist, or a song on its own: what the listener chose to download. */
@Serializable
data class OfflineCollection(
    val kind: Kind,
    /** The album's or playlist's id; the song's own for [Kind.SONG]. */
    val id: String,
    val title: String,
    val subtitle: String? = null,
    /** The service's cover id (never a signed URL). */
    val coverRef: String? = null,
) {
    @Serializable
    enum class Kind { ALBUM, PLAYLIST, SONG }

    /** One entry per album, playlist or lone song (per account: songs carry the account). */
    val key: String get() = keyOf(kind, id)

    companion object {
        fun keyOf(kind: Kind, id: String) = "${kind.name.lowercase()}:$id"
    }
}

/** A song's ReplayGain as the server gave it at download (it applies to a transcode too). */
@Serializable
data class StoredGain(
    val trackGainDb: Float? = null,
    val albumGainDb: Float? = null,
    val trackPeak: Float? = null,
    val albumPeak: Float? = null,
) {
    fun toGain(): TrackReplayGain? = TrackReplayGain.of(trackGainDb, albumGainDb, trackPeak, albumPeak)

    companion object {
        fun of(g: TrackReplayGain?): StoredGain? = g?.let { StoredGain(it.trackGainDb, it.albumGainDb, it.trackPeak, it.albumPeak) }
    }
}

/**
 * One downloaded (or downloading) song: enough to list and play it with no network. It holds no credential: the stream
 * URL is signed by the account when the download runs, and the cover is built from [coverRef] when it's shown.
 */
@Serializable
data class DownloadedSong(
    /** [StreamKeys.song] of the song's stream: its server, its user and its id. */
    val key: String,
    val accountId: String,
    val songId: String,
    val title: String,
    val artist: String = "",
    val album: String? = null,
    val albumId: String? = null,
    val artistId: String? = null,
    val coverRef: String? = null,
    val durationMs: Long? = null,
    val number: Int? = null,
    val disc: Int? = null,
    /** The server's file: its suffix, type and bit rate (what the stream would be without a download). */
    val sourceSuffix: String? = null,
    val sourceContentType: String? = null,
    val sourceKbps: Int? = null,
    val replayGain: StoredGain? = null,
    /** The quality it was asked for ([StreamQuality] key). */
    val quality: String = DownloadSettings.DEFAULT_QUALITY.key,
    val state: DownloadState = DownloadState.QUEUED,
    /** The file's name in the downloads folder, once done. */
    val file: String? = null,
    /** The kept file's suffix (mp3 for a transcode), which the player opens it by. */
    val suffix: String? = null,
    val bytes: Long = 0,
    /** Every album, playlist or lone song that holds it; it goes when the last one does. */
    val collections: List<OfflineCollection> = emptyList(),
    /** Its place in each of [collections] (collection key → index), for playing a playlist in its order. */
    val positions: Map<String, Int> = emptyMap(),
    /** When it was asked for (ms), for listing the newest first. */
    val addedAt: Long = 0,
) {
    fun holds(collectionKey: String) = collections.any { it.key == collectionKey }
}

/** Settings › Downloads and storage, for this computer (Android keeps them per device too). */
@Serializable
data class DownloadSettings(
    /** Download quality ([StreamQuality] key): 320 kbps by default, as on Android. */
    val quality: String = DEFAULT_QUALITY.key,
    /** The audio cache's size, MB: the songs played least lately go first past it. */
    val cacheLimitMb: Int = DEFAULT_CACHE_MB,
) {
    val downloadQuality: StreamQuality get() = StreamQuality.fromKey(quality)?.takeIf { it != StreamQuality.Auto } ?: DEFAULT_QUALITY

    companion object {
        val DEFAULT_QUALITY: StreamQuality = StreamQuality.Kbps320

        /** Android's stream cache is 500 MB. */
        const val DEFAULT_CACHE_MB = 500

        /** The sizes Settings offers. */
        val CACHE_CHOICES_MB = listOf(250, 500, 1024, 2048, 5120)
    }
}

/** The downloads folder's index (`offline.json`). */
@Serializable
data class OfflineIndex(
    val version: Int = 1,
    val settings: DownloadSettings = DownloadSettings(),
    val songs: List<DownloadedSong> = emptyList(),
)

/** What a page's Download key and menu row show (Android `OfflineStatus`). */
sealed interface OfflineStatus {
    data object None : OfflineStatus

    /** [fraction]: 0…1 over the whole album or playlist, the songs under way counted by their bytes. */
    data class Downloading(val done: Int, val total: Int, val fraction: Float) : OfflineStatus

    data object Downloaded : OfflineStatus

    /** Every song ended, and some couldn't be downloaded. */
    data class Failed(val done: Int, val total: Int) : OfflineStatus
}

/** An album, playlist or lone song as the listener downloaded it, with how far its songs are. */
data class OfflineEntry(
    val collection: OfflineCollection,
    val total: Int,
    val done: Int,
    val failed: Int,
    val bytes: Long,
    val status: OfflineStatus,
    val addedAt: Long,
)

/** One account's downloads, read as the albums, playlists and songs the listener downloaded. */
class OfflineLibrary(val songs: List<DownloadedSong>, private val progress: Map<String, Float> = emptyMap()) {
    /** Newest first. */
    val entries: List<OfflineEntry> by lazy {
        val grouped = LinkedHashMap<String, MutableList<DownloadedSong>>()
        val collections = HashMap<String, OfflineCollection>()
        songs.forEach { song ->
            song.collections.forEach { c ->
                grouped.getOrPut(c.key) { mutableListOf() } += song
                collections[c.key] = c
            }
        }
        grouped.map { (key, members) ->
            OfflineEntry(
                collection = collections.getValue(key),
                total = members.size,
                done = members.count { it.state == DownloadState.DONE },
                failed = members.count { it.state == DownloadState.FAILED },
                bytes = members.sumOf { it.bytes },
                status = statusOf(members, progress),
                addedAt = members.maxOf { it.addedAt },
            )
        }.sortedByDescending { it.addedAt }
    }

    val bytes: Long get() = songs.sumOf { if (it.state == DownloadState.DONE) it.bytes else 0L }

    fun statusOf(collectionKey: String): OfflineStatus = statusOf(songs.filter { it.holds(collectionKey) }, progress)

    /** The song (by its id) is wholly on this computer. */
    fun isDownloaded(songId: String): Boolean = songs.any { it.songId == songId && it.state == DownloadState.DONE }

    /** The songs of [collectionKey] in its order (an album by disc and number, a playlist by its rows). */
    fun songsOf(collectionKey: String): List<DownloadedSong> = songs.filter { it.holds(collectionKey) }
        .sortedWith(compareBy({ it.positions[collectionKey] ?: Int.MAX_VALUE }, { it.disc ?: 1 }, { it.number ?: Int.MAX_VALUE }))

    companion object {
        fun statusOf(members: List<DownloadedSong>, progress: Map<String, Float> = emptyMap()): OfflineStatus {
            if (members.isEmpty()) return OfflineStatus.None
            val total = members.size
            val done = members.count { it.state == DownloadState.DONE }
            val failed = members.count { it.state == DownloadState.FAILED }
            return when {
                done == total -> OfflineStatus.Downloaded
                done + failed == total -> OfflineStatus.Failed(done, total)
                else -> {
                    val moving = members.filter { it.state == DownloadState.DOWNLOADING }.sumOf { (progress[it.key] ?: 0f).toDouble() }
                    OfflineStatus.Downloading(done, total, ((done + moving) / total).toFloat().coerceIn(0f, 1f))
                }
            }
        }
    }
}

/**
 * The keys a song is kept and found by, read from its signed `stream` URL (Android `OfflineKeys` /
 * `SubsonicCacheKey`): the server, the user and the song id — never the token or salt, which change every launch. A
 * download is found whatever the streaming quality is now; a cached stream is kept per transcode ([stream]).
 */
object StreamKeys {
    data class Parts(val base: String, val user: String, val id: String, val maxBitRate: String?, val format: String?)

    fun parts(url: String): Parts? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val path = uri.rawPath ?: return null
        val at = path.indexOf("/rest/")
        if (at < 0) return null
        if (path.substring(at + "/rest/".length).removeSuffix(".view") != "stream") return null
        val params = uri.rawQuery.orEmpty().split('&').mapNotNull { p ->
            val eq = p.indexOf('=')
            if (eq <= 0) null else p.substring(0, eq) to URLDecoder.decode(p.substring(eq + 1), Charsets.UTF_8)
        }.toMap()
        val id = params["id"]?.takeIf(String::isNotEmpty) ?: return null
        return Parts("$scheme://${uri.rawAuthority}${path.substring(0, at)}", params["u"].orEmpty(), id, params["maxBitRate"], params["format"])
    }

    /** The song on its server for its user: what a download is kept under. */
    fun song(url: String): String? = parts(url)?.let { "${it.base}|${it.user}|${it.id}" }

    /** [song] plus the transcode asked for: what the audio cache keeps a stream under. */
    fun stream(url: String): String? = parts(url)?.let { "${it.base}|${it.user}|${it.id}|${it.maxBitRate.orEmpty()}|${it.format.orEmpty()}" }

    /** A file name for [key]: no credential, nothing the file system minds. */
    fun fileName(key: String): String =
        MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
}

/** The suffix a kept file gets (the player opens a file by it): the transcode's format, else the server's suffix or type. */
internal fun keptSuffix(format: String?, suffix: String?, contentType: String?): String? {
    format?.lowercase()?.takeIf(::plainSuffix)?.let { return it }
    suffix?.trim()?.lowercase()?.removePrefix(".")?.takeIf(::plainSuffix)?.let { return it }
    return when (contentType?.substringBefore(';')?.trim()?.lowercase()) {
        "audio/mpeg", "audio/mp3" -> "mp3"
        "audio/flac", "audio/x-flac" -> "flac"
        "audio/mp4", "audio/m4a", "audio/x-m4a", "audio/aac" -> "m4a"
        "audio/ogg", "audio/vorbis" -> "ogg"
        "audio/opus" -> "opus"
        "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
        "audio/aiff", "audio/x-aiff" -> "aiff"
        else -> null
    }
}

private fun plainSuffix(s: String) = s.isNotEmpty() && s.length <= 5 && s.all { it in 'a'..'z' || it in '0'..'9' }
