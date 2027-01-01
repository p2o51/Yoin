package com.gpo.yoin.data.transfer.memories

import androidx.room.withTransaction
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.shared.portability.memories.AlbumPick
import com.gpo.yoin.shared.portability.memories.MemoryItems
import com.gpo.yoin.shared.portability.memories.MemoryTransferApplier
import com.gpo.yoin.shared.portability.memories.TargetRef
import com.gpo.yoin.shared.portability.memories.TrackPick
import com.gpo.yoin.shared.portability.memories.TransferAccount
import com.gpo.yoin.shared.portability.memories.TransferLedger
import com.gpo.yoin.shared.portability.memories.TransferMentions
import com.gpo.yoin.shared.portability.memories.TransferSink

/**
 * A run's portions in Room: each one transaction, its ledger entries stored right after it, so a run that is cut
 * off goes on behind the last portion. Written into the domain like any edit, so Cloud sync publishes the copies as
 * the target's own; nothing is pushed to the services or NeoDB ([RoomTransferStore]).
 *
 * @param locked runs a write under the sync lock with that replica's ledger.
 */
internal class RoomTransferSink(
    private val db: YoinDatabase,
    private val source: TransferAccount,
    private val target: TransferAccount,
    private val locked: suspend (block: suspend (TransferLedger) -> Map<String, String>) -> Map<String, String>,
    private val clock: () -> Long,
) : TransferSink {
    private val profileId = requireNotNull(target.localProfileId) { "Memories are copied into a local profile" }
    private val applier = MemoryTransferApplier(RoomTransferStore(db))

    override suspend fun write(
        items: MemoryItems,
        tracks: List<TrackPick>,
        albums: List<AlbumPick>,
        ledger: Map<String, String>,
        mentions: TransferMentions,
        settled: Map<String, String>,
    ): Map<String, String> = stored(ledger) {
        db.withTransaction { applier.applyPart(source, target, items, tracks, albums, ledger, mentions, clock).ledgerEntries } + settled
    }

    override suspend fun relink(items: MemoryItems, ledger: Map<String, String>, mentions: TransferMentions): Map<String, String> =
        stored(ledger) { db.withTransaction { applier.relink(source, target, items, ledger, mentions).ledgerEntries } }

    override suspend fun albumOf(track: TargetRef): String? = db.syncDomainDao().trackAlbumLink(profileId, track.provider, track.id)?.albumId

    private suspend fun stored(ledger: Map<String, String>, write: suspend () -> Map<String, String>): Map<String, String> =
        locked { store ->
            write().filter { (key, value) -> ledger[key] != value }.also { store.write(source.scope, profileId, it) }
        }
}
