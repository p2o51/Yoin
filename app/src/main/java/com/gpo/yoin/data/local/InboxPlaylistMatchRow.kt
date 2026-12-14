package com.gpo.yoin.data.local

import androidx.room.Entity

/**
 * Per-account auto-match results for a shared playlist kept in the Inbox (NetEase / QQ Music):
 * one row per (entryId, profileId), storing how many tracks have been checked so far and the
 * matched / picked / unmatched / removed outcome for each checked track in playlist order.
 * Local to this device only, like the rest of the Inbox.
 */
@Entity(
    tableName = "inbox_playlist_matches",
    primaryKeys = ["entryId", "profileId"],
)
data class InboxPlaylistMatchRow(
    val entryId: String,
    val profileId: String,
    /** [com.gpo.yoin.data.model.MediaId.provider] of [profileId]. */
    val provider: String,
    /** Number of tracks from the playlist already checked on this profile (0..totalTracks). */
    val checkedCount: Int,
    /** Total tracks in the playlist snapshot when matched. */
    val totalTracks: Int,
    /** JSON list of [com.gpo.yoin.data.inbox.InboxPlaylistTrackMatch], keyed by track position. */
    val tracksJson: String,
    /** True when all tracks (or auto cap / continued run) have been checked up to [totalTracks]. */
    val completed: Boolean,
    val updatedAt: Long,
)
