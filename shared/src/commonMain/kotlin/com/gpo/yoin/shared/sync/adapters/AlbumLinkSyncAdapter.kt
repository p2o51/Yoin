package com.gpo.yoin.shared.sync.adapters

import com.gpo.yoin.shared.albumlink.AlbumLinkEdge
import com.gpo.yoin.shared.albumlink.AlbumLinkState
import com.gpo.yoin.shared.albumlink.AlbumLinkSync
import com.gpo.yoin.shared.sync.ApplyOutcome
import com.gpo.yoin.shared.sync.ConflictPolicy
import com.gpo.yoin.shared.sync.DomainRow
import com.gpo.yoin.shared.sync.FileClass
import com.gpo.yoin.shared.sync.SkipReason
import com.gpo.yoin.shared.sync.SyncAdapter
import com.gpo.yoin.shared.sync.SyncKinds
import kotlinx.serialization.json.JsonObject

/**
 * `album_links` <-> [SyncKinds.ALBUM_LINK] (album links, 2026-11-29): a port of Android's AlbumLinkSyncAdapter
 * (PR #389), rule for rule, so the records Android and iOS write are the same. Key and payload come from
 * [AlbumLinkSync]; one record per pair, per account, in the state file. Rows are never deleted (an unlink is the
 * pair's `removed` state, a "not the same" its `dismissed` state; each an ordinary last-writer-wins value), so
 * deletes never propagate and a stray tombstone removes nothing. `updatedAt` travels in the payload and is written
 * as is. A local row in a state this build doesn't know (a newer client's) is left out of readAll and never
 * overwritten on apply; a record in such a state is skipped (the engine keeps it in the replica and republishes it).
 */
class AlbumLinkSyncAdapter(private val domain: SyncDomain) : SyncAdapter {
    override val kind = SyncKinds.ALBUM_LINK
    override val kindVersion = AlbumLinkSync.KIND_VERSION
    override val fileClass = FileClass.STATE
    override val perAccount = true
    override val propagatesDeletes = false
    override val conflictPolicy = ConflictPolicy.LWW

    override suspend fun readAll(localProfileId: String?): List<DomainRow> {
        val profileId = requireNotNull(localProfileId) { "album_link is per-account" }
        return domain.albumLinks(profileId).mapNotNull { row ->
            val edge = row.toEdge() ?: return@mapNotNull null
            DomainRow(key = AlbumLinkSync.key(edge), projection = AlbumLinkSync.payload(edge), rowTs = edge.updatedAt)
        }
    }

    override fun project(payload: JsonObject): JsonObject? = AlbumLinkSync.parse(payload)?.let(AlbumLinkSync::payload)

    override suspend fun apply(
        localProfileId: String?,
        key: String,
        payload: JsonObject,
        versionTs: Long,
        expectedLocalHash: String?,
    ): ApplyOutcome {
        val profileId = requireNotNull(localProfileId) { "album_link is per-account" }
        val (provider, a, b) = AlbumLinkSync.keyParts(key)
            ?: return ApplyOutcome.Skipped(SkipReason.UNSUPPORTED, null)
        val existing = domain.albumLink(profileId, provider, a, b)
        val currentHash = existing?.let(::projection).hashOrNull()
        val edge = AlbumLinkSync.parse(payload)
            ?.takeIf { it.provider == provider && it.albumIdA == a && it.albumIdB == b }
            ?: return ApplyOutcome.Skipped(SkipReason.UNSUPPORTED, currentHash)
        // A newer client's state: not ours to overwrite.
        if (existing != null && existing.toEdge() == null) return ApplyOutcome.Skipped(SkipReason.UNSUPPORTED, currentHash)
        if (currentHash != expectedLocalHash) return ApplyOutcome.Skipped(SkipReason.CHANGED_LOCALLY, currentHash)
        domain.putAlbumLink(profileId, edge.toRow()).orFailWrite("putAlbumLink")
        return ApplyOutcome.Applied(domain.albumLink(profileId, provider, a, b)?.let(::projection).hashOrNull())
    }

    /** Album links never make tombstones; a stray one from another engine removes nothing (the pair is a decision). */
    override suspend fun delete(localProfileId: String?, key: String, expectedLocalHash: String?): ApplyOutcome {
        val profileId = requireNotNull(localProfileId) { "album_link is per-account" }
        val (provider, a, b) = AlbumLinkSync.keyParts(key) ?: return ApplyOutcome.Applied(null)
        val current = domain.albumLink(profileId, provider, a, b) ?: return ApplyOutcome.Applied(null)
        return ApplyOutcome.Skipped(SkipReason.POLICY, projection(current).hashOrNull())
    }

    private fun projection(row: AlbumLinkRow): JsonObject? = row.toEdge()?.let(AlbumLinkSync::payload)

    private fun AlbumLinkRow.toEdge(): AlbumLinkEdge? {
        val state = AlbumLinkState.fromWire(state) ?: return null
        if (provider.isEmpty() || albumIdA.isEmpty() || albumIdB.isEmpty() || albumIdA >= albumIdB) return null
        return AlbumLinkEdge(provider, albumIdA, albumIdB, state, updatedAt)
    }

    private fun AlbumLinkEdge.toRow() = AlbumLinkRow(provider, albumIdA, albumIdB, state.wire, updatedAt)
}
