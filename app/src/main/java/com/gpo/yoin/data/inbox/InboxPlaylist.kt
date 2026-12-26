package com.gpo.yoin.data.inbox

import com.gpo.yoin.data.local.InboxPlaylistRow
import com.gpo.yoin.data.backup.BackupTrack
import com.gpo.yoin.data.backup.PlaylistBackupContent
import com.gpo.yoin.data.backup.PlaylistBackupRecord
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.openin.OpenInRouting
import com.gpo.yoin.data.openin.SharedPlaylist
import com.gpo.yoin.data.openin.SharedPlaylistReader
import com.gpo.yoin.data.openin.SharedPlaylistTrack
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/*
 * Shared playlists from services Yoin has no account for (YOI-63): a NetEase Cloud Music or QQ Music playlist, or a
 * NetEase radio program, kept in the Inbox as one [InboxKind.Playlist] entry whose songs are kept beside it
 * ([InboxPlaylist]), so the Inbox can show them and look for each in the listener's accounts the way a playlist
 * backup's restore does ([InboxPlaylist.toBackupRecord]).
 */

/**
 * One song of a kept playlist, in playlist order. Explicit @SerialName: the JSON lives in Room. A Spotify or Apple
 * Music playlist's songs also carry what [com.gpo.yoin.data.openin.SharedPlaylistTrack] says of them there.
 */
@Serializable
data class InboxPlaylistTrack(
    @SerialName("title") val title: String,
    @SerialName("artists") val artists: List<String> = emptyList(),
    @SerialName("album") val album: String? = null,
    @SerialName("durationSec") val durationSec: Int? = null,
    @SerialName("isrc") val isrc: String? = null,
    @SerialName("id") val id: String? = null,
    @SerialName("idProfile") val idProfile: String? = null,
    @SerialName("coverKey") val coverKey: String? = null,
) {
    /** This very song in [profile]'s account, where its id is known there: nothing to look for. */
    fun idIn(profile: Profile): MediaId? = id?.let(MediaId::parseOrNull)
        ?.takeIf { it.provider == profile.provider && (idProfile == null || idProfile == profile.id) }
}

/**
 * The songs kept with Inbox entry [entryId]. [owner] is the playlist's creator, or a program's radio; [totalTracks]
 * how many the service said it holds ([tracks] stops at [com.gpo.yoin.data.openin.SharedPlaylistReader.MAX_TRACKS]).
 */
data class InboxPlaylist(
    val entryId: String,
    val service: YoinMusicLinkService?,
    val owner: String?,
    val description: String?,
    val episode: Boolean,
    val totalTracks: Int,
    val tracks: List<InboxPlaylistTrack>,
    val readAt: Long,
) {
    /**
     * This playlist as a playlist backup reads (in memory, never stored): what the backup page and its restore sheet
     * show and look for in an account ([com.gpo.yoin.data.backup.PlaylistBackupService.match], title + artist +
     * album + length: these services give no ISRC). The songs' source ids are placeholders in [PROVIDER].
     */
    fun toBackupRecord(entry: InboxEntry): PlaylistBackupRecord = PlaylistBackupRecord(
        id = "$PROVIDER:${entry.id}",
        name = entry.title,
        sourceProvider = PROVIDER,
        sourceProfileLabel = owner.orEmpty(),
        sourcePlaylistId = entry.linkUrl.orEmpty(),
        sourceProfileId = null,
        playlistCreatedAt = null,
        firstBackedUpAt = readAt,
        lastBackedUpAt = readAt,
        lastChangedAt = readAt,
        sourceGoneAt = null,
        content = PlaylistBackupContent(
            description = description,
            tracks = tracks.mapIndexed { index, track ->
                BackupTrack(
                    title = track.title,
                    artists = track.artists,
                    album = track.album,
                    durationSec = track.durationSec,
                    isrc = track.isrc,
                    sourceTrackId = MediaId(PROVIDER, "${entry.id}:$index").toString(),
                )
            },
        ),
        restores = emptyList(),
        updatedAt = readAt,
    )

    companion object {
        /**
         * Whether an entry kept from [linkUrl] has songs Yoin reads and keeps ([ShareToInbox.playlistOf]): a NetEase /
         * QQ Music playlist or a NetEase radio program. Opening one shows its songs, not the service's page.
         */
        fun readsSongs(linkUrl: String?): Boolean {
            val link = linkUrl?.let(YoinMusicLinkParser::parse) ?: return false
            return SharedPlaylistReader.readsSongs(link)
        }

        /**
         * Whether an entry kept from [linkUrl] is a playlist whose songs are asked of the listener's account on its
         * service ([InboxLinkPlaylists]): Spotify, Apple Music. They may not be readable, so the entry is opened from
         * its link until they are kept ([InboxEntry.songsKept]).
         */
        fun asksAccount(linkUrl: String?): Boolean {
            val link = linkUrl?.let(YoinMusicLinkParser::parse) ?: return false
            return link.kind == YoinMusicLinkKind.Playlist && OpenInRouting.providerOf(link.service) != null
        }

        /** The placeholder provider of [toBackupRecord]'s ids: a shared playlist's songs, not any account's. */
        const val PROVIDER = "inbox-shared"
    }
}

internal object InboxPlaylistCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
    private val TRACKS = ListSerializer(InboxPlaylistTrack.serializer())

    fun toRow(entryId: String, playlist: SharedPlaylist, now: Long): InboxPlaylistRow = InboxPlaylistRow(
        entryId = entryId,
        service = playlist.service.name,
        owner = playlist.owner,
        description = playlist.description,
        episode = playlist.episode,
        totalTracks = maxOf(playlist.totalTracks, playlist.tracks.size),
        tracksJson = json.encodeToString(TRACKS, playlist.tracks.map(::track)),
        readAt = now,
    )

    /** A list split from text ([InboxOrigin.Text]): no service, no owner. */
    fun textRow(entryId: String, tracks: List<InboxPlaylistTrack>, now: Long): InboxPlaylistRow = InboxPlaylistRow(
        entryId = entryId,
        service = TEXT_SERVICE,
        owner = null,
        description = null,
        episode = false,
        totalTracks = tracks.size,
        tracksJson = json.encodeToString(TRACKS, tracks),
        readAt = now,
    )

    /** [InboxPlaylistRow.service] of a list split from text (no [YoinMusicLinkService] has this name). */
    const val TEXT_SERVICE = "text"

    /** The songs of a share that carries its own audio (a Navidrome share of several tracks, Inbox phase 2). */
    fun originalRow(entryId: String, tracks: List<InboxPlaylistTrack>, now: Long): InboxPlaylistRow = InboxPlaylistRow(
        entryId = entryId,
        service = ORIGINAL_SERVICE,
        owner = null,
        description = null,
        episode = false,
        totalTracks = tracks.size,
        tracksJson = json.encodeToString(TRACKS, tracks),
        readAt = now,
    )

    /** [InboxPlaylistRow.service] of a share's songs ([originalRow]; no [YoinMusicLinkService] has this name). */
    const val ORIGINAL_SERVICE = "navidrome"

    /** Null when the row's JSON can't be read (a newer, incompatible shape). */
    fun fromRow(row: InboxPlaylistRow): InboxPlaylist? = runCatching {
        InboxPlaylist(
            entryId = row.entryId,
            service = YoinMusicLinkService.entries.firstOrNull { it.name == row.service },
            owner = row.owner,
            description = row.description,
            episode = row.episode,
            totalTracks = row.totalTracks,
            tracks = json.decodeFromString(TRACKS, row.tracksJson),
            readAt = row.readAt,
        )
    }.getOrNull()

    private fun track(track: SharedPlaylistTrack) = InboxPlaylistTrack(
        title = track.title,
        artists = track.artists,
        album = track.album,
        durationSec = track.durationSec,
        isrc = track.isrc,
        id = track.id?.toString(),
        idProfile = track.idProfile,
        coverKey = track.coverKey,
    )
}

/**
 * The playlist this entry's link names, where [profile] is on its service and can save it to the library as it is
 * ([Capability.PLAYLIST_SAVE]): the original, its songs read or not.
 */
fun InboxEntry.originalOn(profile: Profile): MediaId? {
    if (kind != InboxKind.Playlist || Capability.PLAYLIST_SAVE !in ServiceFeatureCatalog.forProvider(profile.provider).capabilities) return null
    val link = linkUrl?.let(YoinMusicLinkParser::parse)?.takeIf { it.kind == YoinMusicLinkKind.Playlist } ?: return null
    return OpenInRouting.providerOf(link.service)?.takeIf { it == profile.provider }?.let { MediaId(it, link.id) }
}
