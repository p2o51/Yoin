package com.gpo.yoin.data.local

import androidx.room.Entity
import androidx.room.Index
import com.gpo.yoin.shared.albumlink.AlbumLinkEdge
import com.gpo.yoin.shared.albumlink.AlbumLinkState

/**
 * Two album ids the listener said are, or aren't, the same release (album links, owner 2026-11-29; rules in
 * :shared `com.gpo.yoin.shared.albumlink.AlbumLinks`). One row per pair, ids in order ([albumIdA] < [albumIdB]),
 * per account. [state] is [AlbumLinkState.wire]: `linked`, `removed` (unlinked: kept as a tombstone so the unlink
 * syncs) or `dismissed` (the scrapbook's hint answered "not the same"). Rows are never deleted. A layer over the
 * records: no score, note or play is ever rewritten by a link. Synced as `album_link` (AlbumLinkSyncAdapter).
 */
@Entity(
    tableName = "album_links",
    primaryKeys = ["profileId", "provider", "albumIdA", "albumIdB"],
    indices = [Index(value = ["profileId", "provider", "albumIdB"])],
)
data class AlbumLink(
    val profileId: String,
    val provider: String,
    val albumIdA: String,
    val albumIdB: String,
    val state: String,
    val updatedAt: Long,
) {
    /** The pair as the shared rules read it; null for a state this build doesn't know. */
    fun toEdge(): AlbumLinkEdge? =
        AlbumLinkState.fromWire(state)?.let { AlbumLinkEdge(provider, albumIdA, albumIdB, it, updatedAt) }

    companion object {
        fun of(profileId: String, edge: AlbumLinkEdge) = AlbumLink(
            profileId = profileId,
            provider = edge.provider,
            albumIdA = edge.albumIdA,
            albumIdB = edge.albumIdB,
            state = edge.state.wire,
            updatedAt = edge.updatedAt,
        )
    }
}
