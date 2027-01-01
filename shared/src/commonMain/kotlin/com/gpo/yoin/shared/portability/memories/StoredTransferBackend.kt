package com.gpo.yoin.shared.portability.memories

import com.gpo.yoin.shared.portability.BackupReplica
import com.gpo.yoin.shared.portability.BackupScopes
import com.gpo.yoin.shared.portability.ImportPlanner
import com.gpo.yoin.shared.portability.ParsedBackup
import com.gpo.yoin.shared.portability.YoinTrackAlbumLinkStore
import com.gpo.yoin.shared.sync.SyncFormat
import com.gpo.yoin.shared.sync.SyncKinds
import com.gpo.yoin.shared.sync.adapters.SyncDomain
import com.gpo.yoin.shared.sync.identity.CloudAccountDescriptor
import com.gpo.yoin.shared.sync.identity.SyncProfile

/** A device's Memories as a transfer finds them, for as long as the sync lock is held. */
class TransferStores(
    val domain: SyncDomain,
    val links: YoinTrackAlbumLinkStore,
    /** Null when Cloud sync never ran on this device. */
    val replica: BackupReplica?,
    val ledger: TransferLedger,
)

/** What a transfer asks of an app that keeps its Memories in a [SyncDomain] (iOS, the desktop). */
interface TransferDevice {
    /** [block] under the sync lock; what it wrote is on disk afterwards. */
    suspend fun <T> withStores(block: suspend (TransferStores) -> T): T

    /** What this device's plays know about a profile's songs. */
    suspend fun trackFacts(profileId: String): Map<SourceRef, SourceTrackFacts>

    /** The profile's key as every device knows it (a mention's account), null when not known. */
    suspend fun accountKey(profileId: String): String?

    /** The backup file the app keeps for a run from one; null when there is none. */
    suspend fun backup(): ParsedBackup? = null

    /** @see TransferBackend.withCatalog */
    suspend fun <T> withCatalog(source: MemorySource, targetProfileId: String, block: suspend (TransferCatalog) -> T): T?

    /** @see TransferBackend.onWritten */
    fun onWritten()
}

/** [TransferBackend] over a [TransferDevice]: what Android's `MemoriesPortability` does on Room. */
class StoredTransferBackend(private val device: TransferDevice, private val clock: () -> Long) : TransferBackend {
    override suspend fun sourceOf(party: TransferParty): MemorySource =
        if (party.backup) MemorySource.BackupAccount(requireNotNull(device.backup()) { "The backup file is gone" }, party.scope) else party.memories

    override suspend fun open(source: MemorySource, targetProfileId: String, sourceScope: String?): TransferInput {
        val local = (source as? MemorySource.LocalProfile)?.profileId
        val key = when (source) {
            is MemorySource.LocalProfile -> device.accountKey(source.profileId)
            is MemorySource.CloudAccount -> source.syncProfileId
            is MemorySource.BackupAccount -> null
        }
        val facts = local?.let { device.trackFacts(it) }.orEmpty()
        return device.withStores { stores ->
            require(local != targetProfileId) { "Source and target are the same profile" }
            val target = TransferAccounts.of(stores.profile(targetProfileId), stores.replica)
            val (now, items) = read(source, stores, facts)
            // An account gets another scope when it starts syncing: what was copied under the one before counts.
            val before = local?.let { BackupScopes.derived(stores.profile(it)) }
            val known = listOfNotNull(sourceScope, now.scope, before).distinct().map { it to stores.ledger.read(it, targetProfileId) }
            val (scope, ledger) = known.firstOrNull { it.second.isNotEmpty() } ?: known.first()
            val account = now.copy(scope = scope)
            TransferInput(account, target, items, key, ledger, StoredTransferSink(device, stores.links, account, target, clock))
        }
    }

    override suspend fun <T> withCatalog(source: MemorySource, targetProfileId: String, block: suspend (TransferCatalog) -> T): T? =
        device.withCatalog(source, targetProfileId, block)

    override fun onWritten() = device.onWritten()

    private fun TransferStores.profile(id: String): SyncProfile =
        requireNotNull(domain.profiles().firstOrNull { it.id == id }) { "No such profile" }

    private suspend fun read(
        source: MemorySource,
        stores: TransferStores,
        facts: Map<SourceRef, SourceTrackFacts>,
    ): Pair<TransferAccount, MemoryItems> = when (source) {
        is MemorySource.LocalProfile ->
            TransferAccounts.of(stores.profile(source.profileId), stores.replica) to
                MemoryItems.fromDomain(stores.domain, stores.links, source.profileId).withFacts(facts)
        is MemorySource.CloudAccount -> {
            val replica = requireNotNull(stores.replica) { "Cloud sync has never run on this device" }
            val account = replica.recordsOfKind(SyncKinds.ACCOUNT)
                .firstOrNull { !it.deleted && it.scope == SyncFormat.GLOBAL_SCOPE && it.key == source.syncProfileId }
                ?.let { record -> record.payload?.let { CloudAccountDescriptor.fromPayload(record.key, it) } }
            TransferAccounts.of(requireNotNull(account) { "No such account in the cloud" }) to
                MemoryItems.fromRecords(replica.recordsInScope(source.syncProfileId), source.syncProfileId)
        }
        is MemorySource.BackupAccount -> {
            val account = ImportPlanner.accountsOf(source.backup).firstOrNull { it.scope == source.scope }
            requireNotNull(account) { "No such account in the backup" }
            TransferAccount(account.scope, account.provider, account.displayName, BackupScopes.serverKeyOf(account.hint), null) to
                MemoryItems.fromRecords(source.backup.snapshot.records, source.scope)
        }
    }
}

/** Accounts as a transfer names them. */
object TransferAccounts {
    suspend fun of(profile: SyncProfile, replica: BackupReplica?) = TransferAccount(
        scope = BackupScopes.of(profile, replica),
        provider = profile.provider,
        displayName = profile.displayName,
        serverKey = BackupScopes.serverKeyOf(BackupScopes.subsonicHint(profile)),
        localProfileId = profile.id,
    )

    fun of(descriptor: CloudAccountDescriptor) = TransferAccount(
        scope = descriptor.syncProfileId,
        provider = descriptor.provider,
        displayName = descriptor.displayName.ifBlank { descriptor.syncProfileId },
        serverKey = BackupScopes.serverKeyOf(descriptor.hint),
        localProfileId = null,
    )
}

/** With what this device's plays know: the songs' [facts], and the names of the albums they are on. */
fun MemoryItems.withFacts(facts: Map<SourceRef, SourceTrackFacts>): MemoryItems {
    if (facts.isEmpty()) return this
    val albums = LinkedHashMap<SourceRef, SourceAlbumFacts>()
    for ((ref, song) in facts) {
        val id = song.albumId?.takeIf(String::isNotBlank) ?: continue
        val name = song.album?.takeIf(String::isNotBlank) ?: continue
        val album = SourceRef(ref.provider, id)
        if (album !in albums) albums[album] = SourceAlbumFacts(name, song.artist)
    }
    return copy(trackFacts = facts + trackFacts, albumFacts = albums + albumFacts)
}

/**
 * A run's portions in the shared stores, each under the sync lock with its ledger entries stored right behind it. A
 * portion cut off half way is written again by the next run: copies have the same ids, so nothing doubles.
 */
private class StoredTransferSink(
    private val device: TransferDevice,
    private val links: YoinTrackAlbumLinkStore,
    private val source: TransferAccount,
    private val target: TransferAccount,
    private val clock: () -> Long,
) : TransferSink {
    private val profileId = requireNotNull(target.localProfileId) { "Memories are copied into a local profile" }

    override suspend fun write(
        items: MemoryItems,
        tracks: List<TrackPick>,
        albums: List<AlbumPick>,
        ledger: Map<String, String>,
        mentions: TransferMentions,
        settled: Map<String, String>,
    ): Map<String, String> = stored(ledger) { applier ->
        applier.applyPart(source, target, items, tracks, albums, ledger, mentions, clock).ledgerEntries + settled
    }

    override suspend fun relink(items: MemoryItems, ledger: Map<String, String>, mentions: TransferMentions): Map<String, String> =
        stored(ledger) { it.relink(source, target, items, ledger, mentions).ledgerEntries }

    override suspend fun albumOf(track: TargetRef): String? = links.link(profileId, track.provider, track.id)?.albumId

    private suspend fun stored(ledger: Map<String, String>, write: suspend (MemoryTransferApplier) -> Map<String, String>): Map<String, String> =
        device.withStores { stores ->
            write(MemoryTransferApplier(SyncDomainTransferStore(stores.domain, stores.links)))
                .filter { (key, value) -> ledger[key] != value }
                .also { stores.ledger.write(source.scope, profileId, it) }
        }
}
