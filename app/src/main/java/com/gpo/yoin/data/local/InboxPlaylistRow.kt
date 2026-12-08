package com.gpo.yoin.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * The songs of a playlist kept in the Inbox from its link (YOI-63): a NetEase Cloud Music or QQ Music playlist, or a
 * NetEase radio program ([episode]). One row per [InboxEntryRow] of kind "playlist" whose service Yoin has no account
 * for, so the Inbox can show the songs and look for them in the listener's accounts. Local to this device only, like
 * the rest of the Inbox.
 *
 * No foreign key: an entry's row outlives its time in the list (evicted, archived), and its songs stay with it.
 */
@Entity(tableName = "inbox_playlists")
data class InboxPlaylistRow(
    @PrimaryKey val entryId: String,
    /** [com.gpo.yoin.shared.openin.YoinMusicLinkService.name] the playlist was read from. */
    val service: String,
    /** Its creator, or a program's radio. */
    val owner: String?,
    val description: String?,
    /** A NetEase radio program (节目), not a playlist. */
    val episode: Boolean,
    /** How many songs the service says it holds (more than [tracksJson] keeps for a very long one). */
    val totalTracks: Int,
    /** [com.gpo.yoin.data.inbox.InboxPlaylistTrack] list as JSON, in playlist order. */
    val tracksJson: String,
    val readAt: Long,
)
