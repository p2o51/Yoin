package com.gpo.yoin.data.sync.backup

import android.content.Context
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.sync.CloudSyncManager
import com.gpo.yoin.data.sync.SyncDao
import com.gpo.yoin.data.sync.SyncDatabase
import com.gpo.yoin.data.sync.SyncFormat
import com.gpo.yoin.data.sync.SyncKinds
import com.gpo.yoin.data.sync.adapters.SharedPrefsSeamStyleGateway
import com.gpo.yoin.data.sync.adapters.YoinSyncAdapters
import com.gpo.yoin.data.sync.engine.toWire
import com.gpo.yoin.data.sync.identity.AccountFingerprints
import com.gpo.yoin.data.sync.identity.CloudAccountDescriptor
import com.gpo.yoin.data.transfer.memories.RoomTransferSink
import com.gpo.yoin.data.transfer.memories.ServiceTransferCatalog
import com.gpo.yoin.data.transfer.memories.SyncMetaTransferLedger
import com.gpo.yoin.data.transfer.memories.fromProfile
import com.gpo.yoin.data.transfer.memories.fromRecords
import com.gpo.yoin.shared.portability.BackupFormat
import com.gpo.yoin.shared.portability.BackupReadException
import com.gpo.yoin.shared.portability.BackupScopes
import com.gpo.yoin.shared.portability.BackupSource
import com.gpo.yoin.shared.portability.ExportSummary
import com.gpo.yoin.shared.portability.ImportPlan
import com.gpo.yoin.shared.portability.ImportResult
import com.gpo.yoin.shared.portability.ImportTarget
import com.gpo.yoin.shared.portability.ReadableAlbum
import com.gpo.yoin.shared.portability.ReadableLabels
import com.gpo.yoin.shared.portability.ReadableNames
import com.gpo.yoin.shared.portability.ReadableTrack
import com.gpo.yoin.shared.portability.memories.MemoryItems
import com.gpo.yoin.shared.portability.memories.MemorySource
import com.gpo.yoin.shared.portability.memories.TransferAccount
import com.gpo.yoin.shared.portability.memories.TransferBackend
import com.gpo.yoin.shared.portability.memories.TransferCatalog
import com.gpo.yoin.shared.portability.memories.TransferInput
import java.io.InputStream
import java.io.OutputStream
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the 设置 › 同步与备份 UI calls for backups and Memories transfers (docs/cloud-sync.md). Every
 * operation that touches the sync replica runs under the sync lock ([CloudSyncManager.withReplica]); writes
 * land in the domain and are published by Cloud sync like any local edit.
 */
class MemoriesPortability(
    context: Context,
    private val db: YoinDatabase,
    private val profileManager: ProfileManager,
    private val cloudSync: CloudSyncManager,
    private val versionName: String,
    private val versionCode: Int,
    private val clock: () -> Long = System::currentTimeMillis,
    // A profile's key as every device knows it (what a mention's `acc` names); null when it has none.
    private val accountKey: suspend (profileId: String) -> String? = { null },
) : TransferBackend {
    private val appContext = context.applicationContext

    private suspend fun profiles(): List<Profile> = db.profileDao().getAll()

    private fun credentials(profile: Profile): ProfileCredentials? =
        runCatching { profileManager.decodeCredentials(profile) }.getOrNull()

    // ---- export

    /** `yoin-backup-YYYY-MM-DD.zip` for the SAF "create document" prompt. */
    fun backupFileName(now: Long = clock()): String = BackupFormat.fileName(now)

    /** Writes a full backup to [out] (the caller opens and closes the SAF stream). */
    suspend fun export(
        out: OutputStream,
        labels: ReadableLabels = ReadableLabels.forLocale(Locale.getDefault()),
        zone: ZoneId = ZoneId.systemDefault(),
    ): ExportSummary = withContext(Dispatchers.IO) {
        cloudSync.withReplica { replica ->
            val scratch = if (replica == null) SyncDatabase.inMemory(appContext) else null
            try {
                val adapters = replica?.adapters ?: YoinSyncAdapters.create(
                    db = db,
                    syncDb = scratch!!,
                    seam = SharedPrefsSeamStyleGateway(appContext),
                    decodeCredentials = ::credentials,
                    profiles = ::profiles,
                    clock = clock,
                )
                val deviceId = replica?.deviceId ?: exportDeviceId()
                val deviceName = replica?.deviceName ?: (android.os.Build.MODEL ?: "Android device")
                val content = SnapshotBuilder(
                    db = db,
                    adapters = adapters,
                    replica = replica?.db,
                    profiles = ::profiles,
                    decodeCredentials = ::credentials,
                    deviceId = deviceId,
                    deviceName = deviceName,
                    appVersionCode = versionCode,
                    clock = clock,
                ).build()
                val source = BackupSource(
                    location = if (replica?.enabled == true) BackupFormat.LOCATION_GOOGLE_DRIVE else BackupFormat.LOCATION_THIS_DEVICE,
                    deviceId = deviceId,
                    deviceName = deviceName,
                    appVersionName = versionName,
                    appVersionCode = versionCode,
                )
                BackupWriter(DomainReadableNames(db), labels, zone).write(content, source, out)
            } finally {
                scratch?.close()
            }
        }
    }

    // ---- import

    /** Reads and checks a backup and plans where each account goes. @throws BackupReadException */
    suspend fun readBackup(input: InputStream): ImportPlan = withContext(Dispatchers.IO) {
        val backup = BackupReader.read(input)
        cloudSync.withReplica { replica ->
            BackupImporter(db, emptyList(), ::profiles, ::credentials).plan(backup, replica?.db?.syncDao())
        }
    }

    /** Applies [plan] with the user's [choices] (scope -> target); importing the same file again changes nothing. */
    suspend fun import(plan: ImportPlan, choices: Map<String, ImportTarget> = emptyMap()): ImportResult =
        withContext(Dispatchers.IO) {
            val result = cloudSync.withReplica { replica ->
                val scratch = if (replica == null) SyncDatabase.inMemory(appContext) else null
                try {
                    importer(replica?.adapters, scratch).apply(plan, choices, replica?.db?.syncDao(), replica?.engine)
                } finally {
                    scratch?.close()
                }
            }
            if (result.changed) cloudSync.onLocalDataImported()
            result
        }

    private fun importer(adapters: List<com.gpo.yoin.data.sync.SyncAdapter>?, scratch: SyncDatabase?): BackupImporter {
        val list = adapters ?: YoinSyncAdapters.create(
            db = db,
            syncDb = requireNotNull(scratch),
            seam = SharedPrefsSeamStyleGateway(appContext),
            decodeCredentials = ::credentials,
            profiles = ::profiles,
            clock = clock,
        )
        return BackupImporter(db, list, ::profiles, ::credentials)
    }

    // ---- transfer Memories

    /** Accounts Memories can be copied from: this device's profiles, then accounts only in the cloud. */
    suspend fun transferSources(): List<Pair<MemorySource, TransferAccount>> = withContext(Dispatchers.IO) {
        cloudSync.withReplica { replica ->
            val dao = replica?.db?.syncDao()
            val local = profiles().sortedWith(compareBy(Profile::createdAt, Profile::id)).map { profile ->
                MemorySource.LocalProfile(profile.id) to accountOf(profile, dao)
            }
            val localScopes = local.map { it.second.scope }.toSet()
            val cloud = dao?.recordsOfKind(SyncKinds.ACCOUNT).orEmpty()
                .filter { !it.deleted && it.scope == SyncFormat.GLOBAL_SCOPE && it.key !in localScopes }
                .mapNotNull { CloudAccountDescriptor.fromRecord(it.toRecord()) }
                .map { MemorySource.CloudAccount(it.syncProfileId) to accountOf(it) }
            local + cloud
        }
    }

    /**
     * Everything a transfer reads before it starts, and where it writes: [source]'s Memories and the ledger under the
     * sync lock, the services only afterwards ([TransferBackend]).
     */
    override suspend fun open(source: MemorySource, targetProfileId: String, sourceScope: String?): TransferInput =
        withContext(Dispatchers.IO) {
            val key = when (source) {
                is MemorySource.LocalProfile -> accountKey(source.profileId)
                is MemorySource.CloudAccount -> source.syncProfileId
                is MemorySource.BackupAccount -> null
            }
            cloudSync.withReplica(createIfMissing = true) { replica ->
                val syncDb = requireNotNull(replica) { "No sync database" }.db
                val dao = syncDb.syncDao()
                val targetProfile = requireNotNull(profiles().firstOrNull { it.id == targetProfileId }) { "No such profile" }
                val (now, items) = read(source, dao)
                require(now.localProfileId != targetProfileId) { "Source and target are the same profile" }
                val target = accountOf(targetProfile, dao)
                val ledger = SyncMetaTransferLedger(syncDb)
                // An account gets another scope when it starts syncing: what was copied under the one before counts.
                val before = profiles().firstOrNull { it.id == now.localProfileId }?.let { AccountScopes.derived(it, credentials(it), dao) }
                val known = listOfNotNull(sourceScope, now.scope, before).distinct().map { it to ledger.read(it, targetProfileId) }
                val (scope, previous) = known.firstOrNull { it.second.isNotEmpty() } ?: known.first()
                val account = now.copy(scope = scope)
                TransferInput(
                    source = account,
                    target = target,
                    items = items,
                    sourceKey = key,
                    ledger = previous,
                    sink = RoomTransferSink(
                        db,
                        account,
                        target,
                        locked = { block ->
                            cloudSync.withReplica(createIfMissing = true) { block(SyncMetaTransferLedger(requireNotNull(it).db)) }
                        },
                        clock = clock,
                    ),
                )
            }
        }

    override suspend fun <T> withCatalog(source: MemorySource, targetProfileId: String, block: suspend (TransferCatalog) -> T): T? =
        profileManager.withSourceFor(targetProfileId) { target ->
            val sourceProfile = (source as? MemorySource.LocalProfile)?.profileId
            if (sourceProfile == null) {
                block(ServiceTransferCatalog(target, null))
            } else {
                // The source service only fills gaps (names, ISRC); missing is fine.
                profileManager.withSourceFor(sourceProfile) { from -> block(ServiceTransferCatalog(target, from)) }
                    ?: block(ServiceTransferCatalog(target, null))
            }
        }

    override fun onWritten() {
        cloudSync.onLocalDataImported()
    }

    private suspend fun read(source: MemorySource, dao: SyncDao?): Pair<TransferAccount, MemoryItems> = when (source) {
        is MemorySource.LocalProfile -> {
            val profile = requireNotNull(profiles().firstOrNull { it.id == source.profileId }) { "No such profile" }
            accountOf(profile, dao) to MemoryItems.fromProfile(db, profile.id)
        }
        is MemorySource.CloudAccount -> {
            val replica = requireNotNull(dao) { "Cloud sync has never run on this device" }
            val descriptor = replica.getRecord(SyncKinds.ACCOUNT, SyncFormat.GLOBAL_SCOPE, source.syncProfileId)
                ?.toRecord()?.let(CloudAccountDescriptor::fromRecord)
            val account = descriptor?.let(::accountOf) ?: TransferAccount(source.syncProfileId, "unknown", source.syncProfileId, null, null)
            account to MemoryItems.fromRecords(replica.recordsInScope(source.syncProfileId).map { it.toWire() }, source.syncProfileId)
        }
        is MemorySource.BackupAccount -> {
            val listed = source.backup.manifest.accounts.firstOrNull { it.scope == source.scope }
            TransferAccount(
                scope = source.scope,
                provider = listed?.provider ?: "unknown",
                displayName = listed?.displayName ?: source.scope,
                serverKey = serverKeyOf(listed?.hint),
                localProfileId = null,
            ) to MemoryItems.fromRecords(source.backup.snapshot.records, source.scope)
        }
    }

    private suspend fun accountOf(profile: Profile, dao: SyncDao?): TransferAccount {
        val credentials = credentials(profile)
        val hint = (credentials as? ProfileCredentials.Subsonic)?.let { AccountFingerprints.subsonicHint(it.serverUrl, it.username) }
        return TransferAccount(
            scope = AccountScopes.of(profile, credentials, dao),
            provider = profile.provider,
            displayName = profile.displayName,
            serverKey = serverKeyOf(hint),
            localProfileId = profile.id,
        )
    }

    private fun accountOf(descriptor: CloudAccountDescriptor) = TransferAccount(
        scope = descriptor.syncProfileId,
        provider = descriptor.provider,
        displayName = descriptor.displayName.ifBlank { descriptor.syncProfileId },
        serverKey = serverKeyOf(descriptor.hint),
        localProfileId = null,
    )

    private fun exportDeviceId(): String {
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY_DEVICE_ID, null)?.let { return it }
        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        prefs.edit().putString(KEY_DEVICE_ID, id).apply()
        return id
    }

    companion object {
        private const val PREFS = "yoin_backup"
        private const val KEY_DEVICE_ID = "device_id"

        /** "host[:port]" of a Subsonic "user @ host[:port]" hint. */
        fun serverKeyOf(hint: String?): String? = BackupScopes.serverKeyOf(hint)
    }
}

/** Names for readable backups from Yoin's own plays and album notes (no network). */
class DomainReadableNames(private val db: YoinDatabase) : ReadableNames {
    private val albums = HashMap<String, Map<Pair<String, String>, ReadableAlbum>>()
    private val tracks = HashMap<String, Map<Pair<String, String>, ReadableTrack>>()

    override suspend fun album(localProfileId: String?, provider: String, albumId: String): ReadableAlbum? {
        val profileId = localProfileId ?: return null
        val known = albums.getOrPut(profileId) {
            db.syncDomainDao().playedAlbumsForProfile(profileId).associate {
                (it.provider to com.gpo.yoin.data.model.MediaId.storedRawId(it.provider, it.albumId)) to
                    ReadableAlbum(it.albumName, it.artist.takeIf(String::isNotBlank))
            }
        }
        return known[provider to albumId]
    }

    override suspend fun track(localProfileId: String?, provider: String, trackId: String): ReadableTrack? {
        val profileId = localProfileId ?: return null
        val known = tracks.getOrPut(profileId) {
            db.syncDomainDao().playedTracksForProfile(profileId).associate {
                (it.provider to it.songId) to ReadableTrack(
                    it.title,
                    it.artist.takeIf(String::isNotBlank),
                    it.albumId.takeIf(String::isNotBlank)?.let { id -> com.gpo.yoin.data.model.MediaId.storedRawId(it.provider, id) },
                )
            }
        }
        return known[provider to trackId]
    }
}
