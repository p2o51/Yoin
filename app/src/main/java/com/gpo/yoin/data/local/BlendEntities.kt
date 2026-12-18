package com.gpo.yoin.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A user-curated cross-source Blend (YOI-137): ordered blocks of single tracks and followed
 * playlists drawn from Apple Music and self-hosted Subsonic / Navidrome accounts.
 */
@Entity(tableName = "blends")
data class BlendEntity(
    @PrimaryKey val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val lastRefreshedAt: Long,
)

/**
 * One ordered block inside a [BlendEntity]: either a single track (`kind = "TRACK"`) or a
 * followed source playlist (`kind = "PLAYLIST"`).
 *
 * Cross-platform/sync identity uses [provider] + stable [accountKey] (`AccountKeys.of(profile)`),
 * with [localProfileId] as a fast device-local hint and [accountDisplayName] as a display snapshot.
 */
@Entity(
    tableName = "blend_blocks",
    foreignKeys = [
        ForeignKey(
            entity = BlendEntity::class,
            parentColumns = ["id"],
            childColumns = ["blendId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["blendId", "position"]),
    ],
)
data class BlendBlockEntity(
    @PrimaryKey val id: String,
    val blendId: String,
    val position: Int,
    val kind: String,
    val provider: String,
    val accountKey: String?,
    val localProfileId: String,
    val accountDisplayName: String,
    val sourceId: String,
    val title: String,
    val subtitle: String?,
    val artist: String?,
    val album: String?,
    val albumId: String?,
    val artistId: String?,
    val coverArt: String?,
    val durationSec: Int?,
    val extrasJson: String?,
    val lastSyncedAt: Long,
) {
    companion object {
        const val KIND_TRACK = "TRACK"
        const val KIND_PLAYLIST = "PLAYLIST"
    }
}

/**
 * Snapshot of one track belonging to a followed `PLAYLIST` [BlendBlockEntity].
 * [isHidden] marks tracks the listener chose to skip/hide inside this Blend without mutating
 * the source playlist; refreshes preserve [isHidden] by [sourceTrackId].
 */
@Entity(
    tableName = "blend_block_tracks",
    foreignKeys = [
        ForeignKey(
            entity = BlendBlockEntity::class,
            parentColumns = ["id"],
            childColumns = ["blockId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["blockId", "position"]),
    ],
)
data class BlendBlockTrackEntity(
    @PrimaryKey val id: String,
    val blockId: String,
    val position: Int,
    val sourceTrackId: String,
    val title: String,
    val artist: String,
    val album: String?,
    val albumId: String?,
    val artistId: String?,
    val coverArt: String?,
    val durationSec: Int?,
    val extrasJson: String?,
    val isHidden: Boolean,
)
