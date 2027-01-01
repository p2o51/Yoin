package com.gpo.yoin.desktop.portability

import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.StoreData
import com.gpo.yoin.desktop.data.TrackAlbumLinkRecord
import com.gpo.yoin.desktop.data.androidAlbumId
import com.gpo.yoin.desktop.data.androidSongId
import com.gpo.yoin.desktop.data.provider
import com.gpo.yoin.desktop.notes.mentionAccountKey
import com.gpo.yoin.desktop.sync.MacCloudSync
import com.gpo.yoin.desktop.sync.MacSyncDomain
import com.gpo.yoin.desktop.sync.NoteKeys
import com.gpo.yoin.desktop.sync.macSyncAdapters
import com.gpo.yoin.shared.portability.BackupDomain
import com.gpo.yoin.shared.portability.BackupExport
import com.gpo.yoin.shared.portability.BackupFormat
import com.gpo.yoin.shared.portability.BackupMerger
import com.gpo.yoin.shared.portability.BackupReplica
import com.gpo.yoin.shared.portability.BackupScopes
import com.gpo.yoin.shared.portability.BackupSource
import com.gpo.yoin.shared.portability.BackupTrackAlbumLink
import com.gpo.yoin.shared.portability.ExportSummary
import com.gpo.yoin.shared.portability.ImportPlan
import com.gpo.yoin.shared.portability.ImportPlanner
import com.gpo.yoin.shared.portability.ImportResult
import com.gpo.yoin.shared.portability.ImportTarget
import com.gpo.yoin.shared.portability.ParsedBackup
import com.gpo.yoin.shared.portability.ReadableAlbum
import com.gpo.yoin.shared.portability.ReadableLabels
import com.gpo.yoin.shared.portability.ReadableNames
import com.gpo.yoin.shared.portability.ReadableTrack
import com.gpo.yoin.shared.portability.SnapshotAssembler
import com.gpo.yoin.shared.portability.StoreBackupReplica
import com.gpo.yoin.shared.portability.YoinTrackAlbumLinkStore
import com.gpo.yoin.shared.portability.memories.AlbumPick
import com.gpo.yoin.shared.portability.memories.AlbumTarget
import com.gpo.yoin.shared.portability.memories.MatchStatus
import com.gpo.yoin.shared.portability.memories.MemoryItems
import com.gpo.yoin.shared.portability.memories.MemoryTransferApplier
import com.gpo.yoin.shared.portability.memories.SourceRef
import com.gpo.yoin.shared.portability.memories.SourceTrackFacts
import com.gpo.yoin.shared.portability.memories.SyncDomainTransferStore
import com.gpo.yoin.shared.portability.memories.SyncStoreTransferLedger
import com.gpo.yoin.shared.portability.memories.TargetRef
import com.gpo.yoin.shared.portability.memories.TrackPick
import com.gpo.yoin.shared.portability.memories.TrackTarget
import com.gpo.yoin.shared.portability.memories.TransferAccount
import com.gpo.yoin.shared.portability.memories.TransferAccounts
import com.gpo.yoin.shared.portability.memories.TransferCounts
import com.gpo.yoin.shared.portability.memories.TransferLedger
import com.gpo.yoin.shared.portability.memories.TransferResult
import com.gpo.yoin.shared.portability.memories.TransferRules
import com.gpo.yoin.shared.portability.memories.TransferStores
import com.gpo.yoin.shared.portability.memories.fromDomain
import com.gpo.yoin.shared.portability.memories.withFacts
import com.gpo.yoin.shared.sync.InMemorySyncStore
import com.gpo.yoin.shared.sync.SyncAdapter
import com.gpo.yoin.shared.sync.SyncFormat
import com.gpo.yoin.shared.sync.SyncKinds
import com.gpo.yoin.shared.sync.SyncStore
import com.gpo.yoin.shared.sync.engine.SyncEngine
import com.gpo.yoin.shared.sync.identity.CloudAccountDescriptor
import com.gpo.yoin.shared.sync.identity.SyncProfile
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Settings › Backup and migration on the desktop (Android's `MemoriesPortability`, iOS `Portability`): "Download all
 * data" (one zip: manifest, lossless snapshot, readable Markdown), "Import from backup" (plan, then merge with the user's
 * choices) and "Transfer Memories" (copy one account's Memories into another, matching songs and albums where their ids
 * differ). Every rule — the format, what a backup holds, how an import merges, what a transfer copies and how it records
 * a run — is :shared's `portability/`; this class reads and writes the zip, hands :shared the Mac's stores (the same
 * [macSyncAdapters] Cloud sync uses, so a backup holds and an import writes exactly what sync would), and holds the sync
 * lock while the replica is in use ([MacCloudSync.withReplica]).
 *
 * Imports and transfers land in the store like any edit; Cloud sync publishes them (at once when it is on).
 */
class DesktopPortability(
    private val store: LocalStore,
    private val sync: MacCloudSync?,
    /** A catalog over an account's music service for matching (null when it can't be opened: signed out, no secret). */
    private val catalogFor: (accountId: String) -> MemoryCatalog? = { null },
    /** Settings' Sign out for an account (the transfer's "Remove original account card"). */
    private val removeAccount: (accountId: String) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val language: () -> String = { Locale.getDefault().language },
    private val appVersionName: String = com.gpo.yoin.desktop.about.BuildInfo.version,
    private val appVersionCode: Int = MacCloudSync.VERSION_CODE,
) {
    val domain: MacSyncDomain = sync?.domain ?: MacSyncDomain(store)
    val links: YoinTrackAlbumLinkStore = MacTrackAlbumLinks(store)

    /** Cloud sync is on here: an export is the cloud's copy, an import merges into Google Drive too. */
    val cloudSyncOn: Boolean get() = sync?.state?.value?.enabled == true

    /** `yoin-backup-YYYY-MM-DD.zip` for the save dialog. */
    fun backupFileName(now: Long = clock()): String = BackupFormat.fileName(now, zone().id)

    // ------------------------------------------------------------------ export

    /** Writes a full backup to [out] (the caller owns the stream). */
    suspend fun export(out: OutputStream): ExportSummary = withContext(Dispatchers.IO) {
        withReplica(createIfMissing = false) { ctx ->
            val now = clock()
            val content = SnapshotAssembler(ctx.adapters, ctx.backupReplica(now), backupDomain, ctx.deviceId, ctx.deviceName, appVersionCode)
                .build(domain.profiles(), now)
            val source = BackupSource(
                location = if (ctx.enabled) BackupFormat.LOCATION_GOOGLE_DRIVE else BackupFormat.LOCATION_THIS_DEVICE,
                deviceId = ctx.deviceId,
                deviceName = ctx.deviceName,
                appVersionName = appVersionName,
                appVersionCode = appVersionCode,
            )
            val files = BackupExport.files(content, source, KnownNames(store.data.value), ReadableLabels.forLanguage(language()), zone().id)
            DesktopBackupZip.write(files, out)
            files.summary
        }
    }

    /**
     * Writes a full backup to [target]: into a temporary file beside it first, moved into place only once complete, so a
     * failed export never leaves a half file under the chosen name. The summary and the file's size.
     */
    suspend fun exportTo(target: Path): Pair<ExportSummary, Long> = withContext(Dispatchers.IO) {
        val dir = target.toAbsolutePath().parent ?: error("No folder")
        val temp = Files.createTempFile(dir, ".yoin-backup-", ".part")
        try {
            val summary = Files.newOutputStream(temp).use { out -> export(out).also { out.flush() } }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            summary to Files.size(target)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    // ------------------------------------------------------------------ import

    /** Reads and checks a backup and plans where each account goes. @throws com.gpo.yoin.shared.portability.BackupReadException */
    suspend fun readBackup(input: InputStream): ImportPlan = withContext(Dispatchers.IO) {
        val backup = DesktopBackupZip.read(input)
        plan(backup)
    }

    suspend fun readBackup(file: Path): ImportPlan = withContext(Dispatchers.IO) { Files.newInputStream(file).use { readBackup(it) } }

    suspend fun plan(backup: ParsedBackup): ImportPlan =
        withReplica(createIfMissing = false) { ctx -> ImportPlanner.plan(backup, domain.profiles(), ctx.backupReplica(clock())) }

    /**
     * Applies [plan] with the user's [choices] (scope → target, defaults for the rest) and the backup's global data;
     * importing the same file again changes nothing.
     */
    suspend fun import(plan: ImportPlan, choices: Map<String, ImportTarget>): ImportResult = withContext(Dispatchers.IO) {
        val result = withReplica(createIfMissing = false) { ctx ->
            BackupMerger(ctx.adapters, backupDomain).apply(plan, choices, domain.profiles(), ctx.backupReplica(clock()), importGlobal = true)
        }
        if (result.changed) sync?.localDataImported()
        result
    }

    // ------------------------------------------------------------------ transfer Memories

    /** Where Memories can come from: this computer's accounts (oldest first), then accounts only in the cloud. */
    suspend fun transferSources(): List<TransferSource> = withContext(Dispatchers.IO) {
        withReplica(createIfMissing = false) { ctx ->
            val replica = ctx.backupReplica(clock())
            val local = domain.profiles().sortedWith(compareBy(SyncProfile::createdAt, SyncProfile::id)).map { profile ->
                val account = TransferAccounts.of(profile, replica)
                TransferSource(
                    TransferSourceKind.LOCAL,
                    account,
                    ScopeCounts.of(MemoryItems.fromDomain(domain, links, profile.id)),
                    hint = BackupScopes.subsonicHint(profile),
                )
            }
            val localScopes = local.map { it.account.scope }.toSet()
            val cloud = replica?.recordsOfKind(SyncKinds.ACCOUNT).orEmpty()
                .filter { !it.deleted && it.scope == SyncFormat.GLOBAL_SCOPE && it.key !in localScopes && it.payload != null }
                .mapNotNull { CloudAccountDescriptor.fromPayload(it.key, it.payload!!) }
                .map { d ->
                    val items = MemoryItems.fromRecords(replica!!.recordsInScope(d.syncProfileId), d.syncProfileId)
                    TransferSource(TransferSourceKind.CLOUD, TransferAccounts.of(d), ScopeCounts.of(items), hint = d.hint, fromDevice = d.deviceName)
                }
            local + cloud
        }
    }

    /** What a copy from [source] into the local account [targetProfileId] needs, before matching. */
    suspend fun planTransfer(source: TransferSource, targetProfileId: String): TransferDraft = withContext(Dispatchers.IO) {
        withReplica(createIfMissing = true) { ctx ->
            val replica = ctx.backupReplica(clock())
            val target = TransferAccounts.of(requireNotNull(domain.profiles().firstOrNull { it.id == targetProfileId }) { "No such account" }, replica)
            require(source.account.localProfileId != targetProfileId) { "Source and target are the same account" }
            val items = when (source.kind) {
                TransferSourceKind.LOCAL -> localItems(requireNotNull(source.account.localProfileId))
                TransferSourceKind.CLOUD -> MemoryItems.fromRecords(
                    requireNotNull(replica) { "Cloud sync has never run here" }.recordsInScope(source.account.scope),
                    source.account.scope,
                )
            }
            draftOf(source.account, items, target, ledger(ctx).read(source.account.scope, targetProfileId))
        }
    }

    /** A catalog over [targetProfileId]'s service for matching; null when it can't be opened here. */
    fun catalogFor(targetProfileId: String): MemoryCatalog? = catalogFor.invoke(targetProfileId)

    /**
     * Copies [draft] into its target with the matches [tracks] / [albums] (reused ones included; a song or album left out,
     * unsure or unmatched isn't copied and is retried next time), and records the run in the ledger.
     */
    suspend fun runTransfer(draft: TransferDraft, tracks: List<TrackPick>, albums: List<AlbumPick>): TransferResult = withContext(Dispatchers.IO) {
        val result = withReplica(createIfMissing = true) { ctx ->
            val outcome = MemoryTransferApplier(SyncDomainTransferStore(domain, links))
                .apply(draft.source, draft.target, draft.items, tracks, albums, draft.ledger) { clock() }
            ledger(ctx).write(draft.source.scope, requireNotNull(draft.target.localProfileId), outcome.ledgerEntries)
            outcome.result
        }
        if (result.copied.total + result.updated.total > 0) sync?.localDataImported()
        result
    }

    /** The done page's "Remove original account card": Settings' Sign out for that account. */
    fun removeAccountCard(accountId: String) = removeAccount(accountId)

    /** The done page's "Remove original cloud data" (Cloud sync's Remove from cloud). True when done. */
    suspend fun removeFromCloud(scope: String): Boolean = sync?.removeAccountFromCloud(scope) == true

    // ------------------------------------------------------------------ helpers

    private class Ctx(
        val store: SyncStore?,
        val adapters: List<SyncAdapter>,
        val deviceId: String,
        val deviceName: String,
        val enabled: Boolean,
    ) {
        fun backupReplica(now: Long): BackupReplica? =
            store?.let { StoreBackupReplica(it, SyncEngine(it, adapters, deviceId, { deviceName }, { now })) }
    }

    private suspend fun <T> withReplica(createIfMissing: Boolean, block: suspend (Ctx) -> T): T {
        val s = sync ?: return block(Ctx(null, macSyncAdapters(store, domain, InMemorySyncStore()), localDeviceId, LOCAL_DEVICE_NAME, false))
        return s.withReplica(createIfMissing) { r ->
            val adapters = macSyncAdapters(store, domain, r.store ?: InMemorySyncStore())
            block(Ctx(r.store, adapters, r.deviceId, r.deviceName, r.enabled))
        }
    }

    /** The replica's ledger (shared with Android over Cloud sync) together with the one in store.json. */
    private fun ledger(ctx: Ctx): TransferLedger {
        val local = StoreTransferLedger(store)
        val synced = ctx.store?.let(::SyncStoreTransferLedger) ?: return local
        return object : TransferLedger {
            override suspend fun read(srcScope: String, dstProfileId: String) =
                local.read(srcScope, dstProfileId) + synced.read(srcScope, dstProfileId)

            override suspend fun write(srcScope: String, dstProfileId: String, entries: Map<String, String>) {
                synced.write(srcScope, dstProfileId, entries)
                local.write(srcScope, dstProfileId, entries)
            }
        }
    }

    private val backupDomain = object : BackupDomain {
        override suspend fun trackAlbumLinks(localProfileId: String) = links.links(localProfileId)

        override suspend fun trackAlbumLink(localProfileId: String, provider: String, trackId: String) = links.link(localProfileId, provider, trackId)

        override suspend fun putTrackAlbumLink(localProfileId: String, link: BackupTrackAlbumLink) {
            check(links.putLink(localProfileId, link)) { "Couldn't keep a track album link" }
        }

        override suspend fun songNoteOwner(id: String): String? = domain.note(id)?.profileId

        override suspend fun albumNoteOwner(id: String): String? = domain.albumNote(id)?.profileId
    }

    /** An account's Memories from the store, with what this computer's plays know about them. */
    private fun localItems(profileId: String): MemoryItems = MemoryItems.fromDomain(domain, links, profileId).withFacts(trackFacts(profileId))

    /** What this computer's plays know about an account's songs (title, artist, album, length): what matching searches with. */
    internal fun trackFacts(profileId: String): Map<SourceRef, SourceTrackFacts> {
        val facts = LinkedHashMap<SourceRef, SourceTrackFacts>()
        store.data.value.plays.filter { it.accountId == profileId }.forEach { play ->
            val t = play.track
            facts.putIfAbsent(
                SourceRef(t.source.provider(), androidSongId(t.source, t.id)),
                SourceTrackFacts(
                    t.title,
                    t.artist,
                    t.album,
                    t.albumId?.takeIf(String::isNotBlank)?.let { androidAlbumId(t.source, it) },
                    t.durationMs?.let { (it / 1000).toInt() },
                ),
            )
        }
        return facts
    }

    /** This computer's stores and the transfer ledger, under the sync lock. */
    internal suspend fun <T> withStores(block: suspend (TransferStores) -> T): T = withReplica(createIfMissing = true) { ctx ->
        block(TransferStores(domain, links, ctx.backupReplica(clock()), ledger(ctx)))
    }

    /** An account's key as every device knows it ([mentionAccountKey]). */
    internal suspend fun accountKey(accountId: String): String? =
        store.data.value.accounts.firstOrNull { it.id == accountId }?.let { mentionAccountKey(it, sync?.activeBindingId(accountId)) }

    /** Copies were written: Cloud sync publishes them when it is on. */
    internal fun onTransferred() {
        sync?.localDataImported()
    }

    /** The plan before matching (iOS `YoinBackup.planTransfer`): pending items, what needs a match, what earlier runs left. */
    private fun draftOf(source: TransferAccount, items: MemoryItems, target: TransferAccount, ledger: Map<String, String>): TransferDraft {
        val pending = TransferRules.pendingItems(items, ledger)
        val (tracks, albums) = TransferRules.needsMatching(source, target, pending)
        val reusedTracks = tracks.mapNotNull { ref ->
            reused(ledger[TransferRules.trackKey(ref)])?.let { (status, to) ->
                val facts = items.trackFacts[ref]
                TrackPick(ref, status, TrackTarget(to.provider, to.id, facts?.title, facts?.artist, null, null))
            }
        }
        val reusedAlbums = albums.mapNotNull { ref ->
            reused(ledger[TransferRules.albumKey(ref)])?.let { (status, to) ->
                val facts = items.albumFacts[ref]
                AlbumPick(ref, status, AlbumTarget(to.provider, to.id, facts?.name.orEmpty(), facts?.artist))
            }
        }
        val trackRefs = reusedTracks.map { it.source }.toSet()
        val albumRefs = reusedAlbums.map { it.source }.toSet()
        return TransferDraft(
            source = source,
            target = target,
            items = items,
            tracksToMatch = tracks.filter { it !in trackRefs }.map { ref -> trackToMatch(ref, items) },
            albumsToMatch = albums.filter { it !in albumRefs }.map { ref -> AlbumToMatch(ref, items.albumFacts[ref]?.name, items.albumFacts[ref]?.artist) },
            reusedTracks = reusedTracks,
            reusedAlbums = reusedAlbums,
            previouslyCopied = TransferRules.countItems(items) - TransferRules.countItems(pending),
            toCopy = TransferRules.mappableCounts(source, target, pending, { it in trackRefs }, { it in albumRefs }),
            directSongs = pending.tracks.count { it !in tracks },
            ledger = ledger,
        )
    }

    private fun reused(earlier: String?): Pair<MatchStatus, TargetRef>? {
        earlier ?: return null
        val status = when {
            earlier.startsWith(TransferLedger.CHOSEN) -> MatchStatus.Picked
            earlier.startsWith(TransferLedger.MATCHED) -> MatchStatus.Matched
            else -> return null
        }
        return TransferRules.parseTarget(earlier.substringAfter('|'))?.let { status to it }
    }

    private fun trackToMatch(ref: SourceRef, items: MemoryItems): TrackToMatch {
        val facts = items.trackFacts[ref]
        val note = items.songNotes.firstOrNull { it.track == ref && it.title.isNotBlank() }
        return TrackToMatch(
            source = ref,
            title = facts?.title ?: note?.title,
            artist = facts?.artist?.takeIf(String::isNotBlank) ?: note?.artist?.takeIf(String::isNotBlank),
            album = facts?.album,
            albumId = facts?.albumId ?: TransferRules.linkedAlbum(ref, items),
            durationSec = facts?.durationSec,
        )
    }

    private companion object {
        val localDeviceId: String = "desktop-" + UUID.randomUUID().toString().replace("-", "").take(12)
        const val LOCAL_DEVICE_NAME = "Desktop"
    }
}

/** Where a transfer's Memories come from. */
enum class TransferSourceKind { LOCAL, CLOUD }

/** Notes, album ratings & reviews, song ratings and Memories titles an account has in the cloud (Android `CloudScopeCounts`). */
data class ScopeCounts(val notes: Int = 0, val albums: Int = 0, val songRatings: Int = 0, val titles: Int = 0) {
    val isEmpty: Boolean get() = notes + albums + songRatings + titles == 0

    companion object {
        fun of(items: MemoryItems) = ScopeCounts(
            notes = items.songNotes.size + items.albumNotes.size,
            albums = (items.albumRatings.map { it.album } + items.albumReviews.map { it.album }).toSet().size,
            songRatings = items.trackRatings.size,
            titles = items.albumTitles.size + items.memoryTitles.size,
        )
    }
}

/** One account a transfer can copy from (or, a local one, into). [counts] when the cloud replica knows them. */
data class TransferSource(
    val kind: TransferSourceKind,
    val account: TransferAccount,
    val counts: ScopeCounts? = null,
    val hint: String? = null,
    val fromDevice: String? = null,
) {
    val key: String get() = if (kind == TransferSourceKind.LOCAL) "local:${account.localProfileId}" else "cloud:${account.scope}"
    val cloudOnly: Boolean get() = kind == TransferSourceKind.CLOUD
}

/** What is known about a source song that needs a counterpart on the target. */
data class TrackToMatch(val source: SourceRef, val title: String?, val artist: String?, val album: String?, val albumId: String?, val durationSec: Int?)

/** A source album that needs a counterpart on the target. */
data class AlbumToMatch(val source: SourceRef, val name: String?, val artist: String?)

/**
 * A transfer before matching (iOS `YoinTransferPlan`): what will be copied ([items], minus what an earlier run copied),
 * which songs and albums need a counterpart, the matches earlier runs left ([reusedTracks] / [reusedAlbums]).
 */
class TransferDraft(
    val source: TransferAccount,
    val target: TransferAccount,
    val items: MemoryItems,
    val tracksToMatch: List<TrackToMatch>,
    val albumsToMatch: List<AlbumToMatch>,
    val reusedTracks: List<TrackPick>,
    val reusedAlbums: List<AlbumPick>,
    val previouslyCopied: Int,
    val toCopy: TransferCounts,
    /** Songs whose ids carry over as they are and still have something to copy. */
    val directSongs: Int,
    internal val ledger: Map<String, String>,
) {
    /** Songs or albums of this pair need a counterpart on the target (else the copy is direct). */
    val needsMatching: Boolean
        get() = tracksToMatch.isNotEmpty() || albumsToMatch.isNotEmpty() || reusedTracks.isNotEmpty() || reusedAlbums.isNotEmpty()

    val totalItems: Int get() = TransferRules.countItems(items)
    val remainingItems: Int get() = (totalItems - previouslyCopied).coerceAtLeast(0)
}

/**
 * `track_album_links` on the desktop: the links a backup or a transfer brought ([StoreData.trackAlbumLinks]), then what
 * this computer's own plays know (a play's song and album, `play`), as Android's table holds both.
 */
class MacTrackAlbumLinks(private val store: LocalStore) : YoinTrackAlbumLinkStore {
    override fun links(profileId: String): List<BackupTrackAlbumLink> {
        val d = store.data.value
        val kept = d.trackAlbumLinks.filter { it.accountId == profileId }.map { it.toLink() }
        val known = kept.mapTo(HashSet()) { it.provider to it.trackId }
        return kept + played(d, profileId).filter { (it.provider to it.trackId) !in known }
    }

    override fun link(profileId: String, provider: String, trackId: String): BackupTrackAlbumLink? {
        val d = store.data.value
        d.trackAlbumLinks.firstOrNull { it.accountId == profileId && it.provider == provider && it.trackId == trackId }?.let { return it.toLink() }
        return played(d, profileId).firstOrNull { it.provider == provider && it.trackId == trackId }
    }

    override fun putLink(profileId: String, link: BackupTrackAlbumLink): Boolean {
        val record = TrackAlbumLinkRecord(profileId, link.provider, link.trackId, link.albumId, link.source, link.updatedAt)
        store.update { d ->
            d.copy(trackAlbumLinks = d.trackAlbumLinks.filterNot { it.accountId == profileId && it.provider == link.provider && it.trackId == link.trackId } + record)
        }
        return true
    }

    private fun TrackAlbumLinkRecord.toLink() = BackupTrackAlbumLink(provider, trackId, albumId, source, updatedAt)

    /** The newest play of each song of [profileId] with an album, as a `play` link (Android's play-learned rows). */
    private fun played(d: StoreData, profileId: String): List<BackupTrackAlbumLink> {
        val seen = HashSet<Pair<String, String>>()
        return d.plays.filter { it.accountId == profileId }.mapNotNull { play ->
            val t = play.track
            val albumId = t.albumId?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val provider = t.source.provider()
            val trackId = androidSongId(t.source, t.id)
            if (!seen.add(provider to trackId)) return@mapNotNull null
            BackupTrackAlbumLink(provider, trackId, androidAlbumId(t.source, albumId), BackupTrackAlbumLink.SOURCE_PLAY, play.playedAt)
        }
    }
}

/**
 * Names for the readable Markdown (Android `DomainReadableNames`): songs and albums from this computer's plays, albums
 * also from their notes, per account. No network.
 */
internal class KnownNames(private val d: StoreData) : ReadableNames {
    private val albums = HashMap<List<String>, ReadableAlbum>()
    private val tracks = HashMap<List<String>, ReadableTrack>()

    init {
        d.plays.forEach { play ->
            val account = play.accountId ?: return@forEach
            val t = play.track
            val provider = t.source.provider()
            val albumId = t.albumId?.takeIf(String::isNotBlank)?.let { androidAlbumId(t.source, it) }
            tracks.putIfAbsent(listOf(account, provider, androidSongId(t.source, t.id)), ReadableTrack(t.title, t.artist.takeIf(String::isNotBlank), albumId))
            if (albumId != null && !t.album.isNullOrBlank()) {
                albums.putIfAbsent(listOf(account, provider, albumId), ReadableAlbum(t.album, t.artist.takeIf(String::isNotBlank)))
            }
        }
        d.albumNotes.forEach { (key, notes) ->
            val ref = NoteKeys.parseAlbum(key) ?: return@forEach
            notes.forEach { n ->
                val account = n.accountId ?: return@forEach
                val name = n.title?.takeIf(String::isNotBlank) ?: return@forEach
                albums.putIfAbsent(listOf(account, ref.provider, ref.id), ReadableAlbum(name, n.artist?.takeIf(String::isNotBlank)))
            }
        }
    }

    override suspend fun album(localProfileId: String?, provider: String, albumId: String): ReadableAlbum? =
        localProfileId?.let { albums[listOf(it, provider, albumId)] }

    override suspend fun track(localProfileId: String?, provider: String, trackId: String): ReadableTrack? =
        localProfileId?.let { tracks[listOf(it, provider, trackId)] }
}

/** Transfer Memories' ledger in store.json ([com.gpo.yoin.desktop.data.StoreData.transferLedger]). */
internal class StoreTransferLedger(private val store: LocalStore) : TransferLedger {
    override suspend fun read(srcScope: String, dstProfileId: String): Map<String, String> =
        store.data.value.transferLedger[TransferLedger.metaPrefix(srcScope, dstProfileId)].orEmpty()

    override suspend fun write(srcScope: String, dstProfileId: String, entries: Map<String, String>) {
        if (entries.isEmpty()) return
        val key = TransferLedger.metaPrefix(srcScope, dstProfileId)
        store.update { d -> d.copy(transferLedger = d.transferLedger + (key to d.transferLedger[key].orEmpty() + entries)) }
    }
}
