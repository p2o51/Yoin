package com.gpo.yoin.data.blend

import com.gpo.yoin.data.local.BlendBlockEntity
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track

enum class BlendBlockKind(val storageValue: String) {
    TRACK(BlendBlockEntity.KIND_TRACK),
    PLAYLIST(BlendBlockEntity.KIND_PLAYLIST),
    ;

    companion object {
        fun fromStorage(raw: String): BlendBlockKind = when (raw) {
            BlendBlockEntity.KIND_PLAYLIST -> PLAYLIST
            else -> TRACK
        }
    }
}

/** Why a Blend block or its tracks cannot currently play; tracks remain visible and grayed out. */
enum class BlendUnavailableReason {
    /** Source account was removed from this device and no matching synced accountKey exists. */
    PROFILE_MISSING,

    /** Source provider is not supported by Blend playback (e.g. Spotify). */
    UNSUPPORTED_PROVIDER,
}

sealed interface BlendAddResult {
    data class Added(val blockId: String, val trackCount: Int) : BlendAddResult

    data class UnsupportedProvider(val provider: String) : BlendAddResult

    data class Failed(val message: String) : BlendAddResult
}

/** Cover artwork reference scoped to its owning source account (for Blend collages and lists). */
data class BlendCoverRef(
    val provider: String,
    val profileId: String?,
    val coverRef: CoverRef,
)

/** Summary row for the Library › Blend tab list. */
data class BlendSummary(
    val id: String,
    val title: String,
    val blockCount: Int,
    val trackCount: Int,
    val coverRefs: List<BlendCoverRef>,
    val providers: Set<String>,
    val createdAt: Long,
    val updatedAt: Long,
    val lastRefreshedAt: Long,
)

/** One track inside a followed `PLAYLIST` block. */
data class BlendTrackItem(
    val id: String,
    val blockId: String,
    val position: Int,
    val track: Track,
    val isHidden: Boolean,
    val resolvedProfileId: String?,
    val provider: String,
    val accountDisplayName: String,
    val unavailableReason: BlendUnavailableReason?,
) {
    val isPlayable: Boolean
        get() = !isHidden && unavailableReason == null && resolvedProfileId != null
}

/** One resolved block inside a Blend detail view. */
data class BlendBlockDetail(
    val id: String,
    val blendId: String,
    val position: Int,
    val kind: BlendBlockKind,
    val provider: String,
    val accountKey: String?,
    val localProfileId: String,
    val resolvedProfileId: String?,
    val accountDisplayName: String,
    val sourceId: String,
    val title: String,
    val subtitle: String?,
    val coverArt: CoverRef?,
    val durationSec: Int?,
    /** Non-null when [kind] == [BlendBlockKind.TRACK]. */
    val track: Track?,
    /** Track snapshot when [kind] == [BlendBlockKind.PLAYLIST]; empty for [BlendBlockKind.TRACK]. */
    val tracks: List<BlendTrackItem>,
    val lastSyncedAt: Long,
    val unavailableReason: BlendUnavailableReason?,
) {
    val isAvailable: Boolean
        get() = unavailableReason == null && resolvedProfileId != null

    val visibleTrackCount: Int
        get() = when (kind) {
            BlendBlockKind.TRACK -> 1
            BlendBlockKind.PLAYLIST -> tracks.count { !it.isHidden }
        }
}

/** Complete resolved Blend for detail UI and playback flattening. */
data class BlendDetail(
    val id: String,
    val title: String,
    val blocks: List<BlendBlockDetail>,
    val createdAt: Long,
    val updatedAt: Long,
    val lastRefreshedAt: Long,
) {
    val playableTrackCount: Int
        get() = blocks.sumOf { block ->
            if (!block.isAvailable) {
                0
            } else {
                when (block.kind) {
                    BlendBlockKind.TRACK -> 1
                    BlendBlockKind.PLAYLIST -> block.tracks.count { it.isPlayable }
                }
            }
        }
}

/**
 * One flattened playable track entry fed to Blend playback, carrying its owning profile identity
 * so playback, history, scrobbling, favorites, ratings, and notes never mutate `activeProfileId`.
 */
data class BlendQueueEntry(
    val entryId: String,
    val blendId: String,
    val blockId: String,
    val profileId: String,
    val provider: String,
    val accountDisplayName: String,
    val track: Track,
)

data class BlendRefreshSummary(
    val checked: Int,
    val updated: Int,
    val skipped: Int,
)

object BlendProviders {
    val SUPPORTED: Set<String> = setOf(
        MediaId.PROVIDER_APPLE_MUSIC,
        MediaId.PROVIDER_SUBSONIC,
    )

    fun isSupported(provider: String): Boolean = provider in SUPPORTED
}
