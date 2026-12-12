package com.gpo.yoin.data.inbox

import android.net.Uri
import com.gpo.yoin.data.local.InboxOriginalRow
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.shared.openin.YoinNavidromeShareLink
import com.gpo.yoin.shared.openin.YoinNavidromeShareParser
import java.io.File
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/*
 * Inbox phase 2, the "temporary source" (Rebecca's plan): the Inbox holds things that flow through; the library is
 * what the listener keeps. An entry can carry audio of its own, playable before it is kept anywhere: a friend's
 * Navidrome public share, or an audio file shared in from WeChat or Files. That audio plays as temporary tracks
 * ([com.gpo.yoin.data.model.Track.isTemporary]): in the queue beside any other song, on the lock screen, with lyrics
 * looked up by title and artist, but never in listening history, stats, recently played or taste, and never rated
 * or noted until it is kept in a library.
 */

/** One track of an entry's own audio. [source] is a share track's token, or a file's name in the Inbox folder. */
@Serializable
data class InboxOriginalTrack(
    @SerialName("title") val title: String,
    @SerialName("artist") val artist: String = "",
    @SerialName("album") val album: String? = null,
    @SerialName("durationSec") val durationSec: Int? = null,
    @SerialName("source") val source: String,
)

/** The audio entry [entryId] carries itself. */
data class InboxOriginal(
    val entryId: String,
    val type: Type,
    val pageUrl: String?,
    val tracks: List<InboxOriginalTrack>,
    val coverUrl: String?,
    val downloadable: Boolean,
    val format: String?,
    val appName: String?,
    val filePath: String?,
    val sizeBytes: Long?,
    val expired: Boolean,
    val readAt: Long,
) {
    enum class Type(val token: String) {
        NavidromeShare(InboxOriginalRow.TYPE_NAVIDROME_SHARE),
        File(InboxOriginalRow.TYPE_FILE),
        ;

        companion object {
            fun of(token: String): Type = entries.firstOrNull { it.token == token } ?: File
        }
    }

    /** The share it plays from; null for a file. */
    val share: YoinNavidromeShareLink? get() = pageUrl?.let(YoinNavidromeShareParser::parse)

    /** The server a share is on ("music.example.com"); null for a file. */
    val host: String? get() = share?.host

    /** It can play now: a share not known to be gone, a file still in the Inbox folder. */
    val playable: Boolean
        get() = tracks.isNotEmpty() && when (type) {
            Type.NavidromeShare -> !expired && share != null
            Type.File -> filePath != null && File(filePath).exists()
        }

    /** Track [index]'s stream: a share's stream URL, a file's file: URI; null when there's none. */
    fun streamOf(index: Int): String? {
        val track = tracks.getOrNull(index) ?: return null
        return when (type) {
            Type.NavidromeShare -> share?.streamUrl(track.source)
            Type.File -> filePath?.let { Uri.fromFile(File(it)).toString() }
        }
    }

    /** Track [index]'s cover: a share track's own, else the share's or the file's. */
    fun coverOf(index: Int): String? = when (type) {
        Type.NavidromeShare -> tracks.getOrNull(index)?.let { share?.coverUrl(it.source) } ?: coverUrl
        Type.File -> coverUrl
    }
}

internal object InboxOriginalCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val TRACKS = ListSerializer(InboxOriginalTrack.serializer())

    fun encodeTracks(tracks: List<InboxOriginalTrack>): String = json.encodeToString(TRACKS, tracks)

    fun toRow(original: InboxOriginal, expiredAt: Long? = null): InboxOriginalRow = InboxOriginalRow(
        entryId = original.entryId,
        type = original.type.token,
        pageUrl = original.pageUrl,
        tracksJson = encodeTracks(original.tracks),
        coverUrl = original.coverUrl,
        downloadable = original.downloadable,
        format = original.format,
        appName = original.appName,
        filePath = original.filePath,
        sizeBytes = original.sizeBytes,
        expiredAt = expiredAt ?: original.readAt.takeIf { original.expired },
        readAt = original.readAt,
    )

    /** Null when the row's JSON can't be read (a newer, incompatible shape). */
    fun fromRow(row: InboxOriginalRow): InboxOriginal? = runCatching {
        InboxOriginal(
            entryId = row.entryId,
            type = InboxOriginal.Type.of(row.type),
            pageUrl = row.pageUrl,
            tracks = json.decodeFromString(TRACKS, row.tracksJson),
            coverUrl = row.coverUrl,
            downloadable = row.downloadable,
            format = row.format,
            appName = row.appName,
            filePath = row.filePath,
            sizeBytes = row.sizeBytes,
            expired = row.expiredAt != null,
            readAt = row.readAt,
        )
    }.getOrNull()
}

/** Temporary tracks from an entry's own audio ([Track.isTemporary]). */
object InboxTemporaryTracks {

    /**
     * [original]'s tracks as the player takes them, in order. A single song takes [entry]'s title and artist (a
     * file renamed in the Inbox plays under its new name); a share of several keeps each track's own. [from] is how
     * Now Playing names where it came from ("Navidrome 分享", "微信文件").
     */
    fun of(entry: InboxEntry, original: InboxOriginal, from: String?): List<Track> {
        val single = original.tracks.size == 1
        return original.tracks.mapIndexedNotNull { index, track ->
            val stream = original.streamOf(index) ?: return@mapIndexedNotNull null
            val cover = original.coverOf(index) ?: entry.artworkUrl
            Track(
                id = MediaId(MediaId.PROVIDER_INBOX, "${entry.id}:$index"),
                title = if (single) entry.title.ifBlank { track.title } else track.title,
                artist = if (single) entry.artist.ifBlank { track.artist } else track.artist,
                artistId = null,
                album = track.album ?: entry.album,
                albumId = null,
                coverArt = cover?.let(CoverRef::Url),
                durationSec = track.durationSec,
                trackNumber = null,
                year = null,
                genre = null,
                userRating = null,
                extras = buildMap {
                    put(Track.EXTRA_INBOX_STREAM, stream)
                    put(Track.EXTRA_INBOX_ENTRY, entry.id)
                    put(Track.EXTRA_INBOX_ORIGINAL, original.type.token)
                    from?.let { put(Track.EXTRA_INBOX_FROM, it) }
                },
            )
        }
    }

    /** The Inbox entry a temporary track plays from; null for any other track. */
    fun entryIdOf(track: Track?): String? = track?.takeIf { it.isTemporary }?.extras?.get(Track.EXTRA_INBOX_ENTRY)
}
