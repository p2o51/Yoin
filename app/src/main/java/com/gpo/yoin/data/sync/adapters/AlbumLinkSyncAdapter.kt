package com.gpo.yoin.data.sync.adapters

import androidx.room.withTransaction
import com.gpo.yoin.data.local.AlbumLink
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.sync.ApplyOutcome
import com.gpo.yoin.data.sync.ConflictPolicy
import com.gpo.yoin.data.sync.DomainRow
import com.gpo.yoin.data.sync.FileClass
import com.gpo.yoin.data.sync.SkipReason
import com.gpo.yoin.data.sync.SyncAdapter
import com.gpo.yoin.data.sync.SyncKinds
import com.gpo.yoin.shared.albumlink.AlbumLinkSync
import kotlinx.serialization.json.JsonObject

/**
 * `album_links` <-> [SyncKinds.ALBUM_LINK] (album links, 2026-11-29). One record per pair, key =
 * provider␟albumIdA␟albumIdB, payload and key from :shared [AlbumLinkSync] (the codec iOS and HarmonyOS will adopt).
 * Rows are never deleted: an unlink is the pair's `removed` state, a "not the same" its `dismissed` state, each an
 * ordinary last-writer-wins value like a cleared track score ([TrackRatingSyncAdapter]), so deletes never
 * propagate. `updatedAt` is synced (the payload's value is written as is). A row in a state this build doesn't
 * know (a newer client's) is left out of readAll and skipped on apply, never rewritten.
 *
 * iOS applies the same records through :shared's AlbumLinkSyncAdapter. Engines without an adapter (HarmonyOS, older
 * builds) carry the records opaquely and republish them.
 */
class AlbumLinkSyncAdapter(private val db: YoinDatabase) : SyncAdapter {
    override val kind = SyncKinds.ALBUM_LINK
    override val kindVersion = AlbumLinkSync.KIND_VERSION
    override val fileClass = FileClass.STATE
    override val perAccount = true
    override val propagatesDeletes = false
    override val conflictPolicy = ConflictPolicy.LWW

    private val dao get() = db.syncDomainDao()

    override suspend fun readAll(localProfileId: String?): List<DomainRow> {
        val profileId = requireNotNull(localProfileId) { "album_link is per-account" }
        return dao.albumLinksForProfile(profileId).mapNotNull { row ->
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
        return db.withTransaction {
            val parts = AlbumLinkSync.keyParts(key)
                ?: return@withTransaction ApplyOutcome.Skipped(SkipReason.UNSUPPORTED, null)
            val (provider, a, b) = parts
            val existing = dao.albumLink(profileId, provider, a, b)
            val currentHash = existing?.let(::projection).hashOrNull()
            val edge = AlbumLinkSync.parse(payload)
                ?.takeIf { it.provider == provider && it.albumIdA == a && it.albumIdB == b }
                ?: return@withTransaction ApplyOutcome.Skipped(SkipReason.UNSUPPORTED, currentHash)
            if (existing != null && existing.toEdge() == null) {
                // A newer client's state: not ours to overwrite.
                return@withTransaction ApplyOutcome.Skipped(SkipReason.UNSUPPORTED, currentHash)
            }
            if (currentHash != expectedLocalHash) {
                return@withTransaction ApplyOutcome.Skipped(SkipReason.CHANGED_LOCALLY, currentHash)
            }
            dao.writeAlbumLink(AlbumLink.of(profileId, edge))
            ApplyOutcome.Applied(dao.albumLink(profileId, provider, a, b)?.let(::projection).hashOrNull())
        }
    }

    /**
     * Album links never make tombstones ([propagatesDeletes] is false: an unlink is a state). A stray one from
     * another engine removes nothing: a pair's row is the decision the hint remembers.
     */
    override suspend fun delete(localProfileId: String?, key: String, expectedLocalHash: String?): ApplyOutcome {
        val profileId = requireNotNull(localProfileId) { "album_link is per-account" }
        val (provider, a, b) = AlbumLinkSync.keyParts(key) ?: return ApplyOutcome.Applied(null)
        val current = dao.albumLink(profileId, provider, a, b) ?: return ApplyOutcome.Applied(null)
        return ApplyOutcome.Skipped(SkipReason.POLICY, projection(current).hashOrNull())
    }

    private fun projection(row: AlbumLink): JsonObject? = row.toEdge()?.let(AlbumLinkSync::payload)
}
