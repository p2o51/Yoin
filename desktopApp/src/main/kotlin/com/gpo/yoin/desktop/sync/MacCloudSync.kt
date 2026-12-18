package com.gpo.yoin.desktop.sync

import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.SecretStore
import com.gpo.yoin.shared.sync.CloudSyncCore
import com.gpo.yoin.shared.sync.CloudSyncState
import com.gpo.yoin.shared.sync.InMemorySyncStore
import com.gpo.yoin.shared.sync.SyncAdapter
import com.gpo.yoin.shared.sync.SyncBackupFile
import com.gpo.yoin.shared.sync.SyncBackupSink
import com.gpo.yoin.shared.sync.SyncStore
import com.gpo.yoin.shared.sync.SyncTransportException
import com.gpo.yoin.shared.sync.adapters.AccountDescriptorSyncAdapter
import com.gpo.yoin.shared.sync.adapters.AlbumNoteSyncAdapter
import com.gpo.yoin.shared.sync.adapters.AlbumRatingSyncAdapter
import com.gpo.yoin.shared.sync.adapters.AlbumReviewSyncAdapter
import com.gpo.yoin.shared.sync.adapters.AlbumTitleSyncAdapter
import com.gpo.yoin.shared.sync.adapters.MemoryCopySyncAdapter
import com.gpo.yoin.shared.sync.adapters.MemoryTitleSyncAdapter
import com.gpo.yoin.shared.sync.adapters.HomeLayoutSyncAdapter
import com.gpo.yoin.shared.sync.adapters.SettingsSyncAdapter
import com.gpo.yoin.shared.sync.adapters.SongNoteSyncAdapter
import com.gpo.yoin.shared.sync.adapters.TrackRatingSyncAdapter
import com.gpo.yoin.shared.sync.drive.DriveAppDataClient
import com.gpo.yoin.shared.sync.SyncKinds
import com.gpo.yoin.shared.sync.SyncFormat
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * Cloud sync on the Mac (docs/mac-ui.md "Cloud sync"): the shared engine (`CloudSyncCore`,
 * the same files, merge and conflict rules as Android and iOS in the same Google Drive appDataFolder) over
 * [MacSyncDomain], with Google sign-in ([GoogleSignIn] / [GoogleTokens]), the sync store's file, the backups of the
 * Drive folder, and when cycles run (Android's triggers: the window coming forward, at most once a minute; 8 s after
 * a local change; the window going to the background with changes waiting; Sync now).
 *
 * Like iOS, a new device's first pull is read-only: nothing is written to Drive until every file of the other devices
 * has been read, mapped into this Mac's store and the whole folder backed up under [backupDir]. Only the kinds the
 * Mac keeps get adapters (scores, song and album notes, album scores and reviews, the Spotify Client ID, account
 * descriptors, each account's Home layout, and the phone's album About to show read only); every other kind is carried unchanged.
 */
class MacCloudSync(
    private val store: LocalStore,
    secrets: SecretStore,
    private val scope: CoroutineScope,
    openUrl: (String) -> Unit,
    /** Where the sync store (`yoin-sync.json`) lives; null keeps it in memory (tests). */
    private val syncDir: Path?,
    /** Where the first pull backs up the Drive folder (a dated folder per backup); null = a temp folder. */
    private val backupDir: Path?,
    oauth: GoogleOAuthClient = GoogleAuthConfig.defaultClient(),
    driveBase: String? = GoogleAuthConfig.driveBase(),
    /** How other devices list this one in Settings › Sync (Windows says Windows, not Mac). */
    private val deviceName: String = if (com.gpo.yoin.desktop.DesktopOs.isWindows) "Windows PC" else "Mac",
    clock: () -> Long = System::currentTimeMillis,
    private val debounceMs: Long = CloudSyncCore.LOCAL_DEBOUNCE_MS,
    /** The browser comes back through a loopback listener (off the Mac) rather than the URL scheme. */
    loopback: Boolean = GoogleAuthConfig.usesLoopback,
) {
    val tokens = GoogleTokens(secrets, oauth, now = clock)
    val signIn = GoogleSignIn(oauth, openUrl, loopback)
    val domain = MacSyncDomain(store)

    private val syncStore = InMemorySyncStore().also { s -> load()?.let(s::restore) }

    val core = CloudSyncCore(
        store = syncStore,
        adapters = ::adapters,
        profiles = { domain.profiles() },
        tokens = tokens,
        transportFactory = { provider ->
            DriveAppDataClient(
                tokens = provider,
                apiBase = driveBase?.let { it + "drive/v3/" } ?: DriveAppDataClient.DEFAULT_API_BASE,
                uploadBase = driveBase?.let { it + "upload/drive/v3/" } ?: DriveAppDataClient.DEFAULT_UPLOAD_BASE,
                userAgent = "Yoin-${if (com.gpo.yoin.desktop.DesktopOs.isWindows) "Windows" else "macOS"}/$VERSION_CODE (gzip)",
            )
        },
        deviceName = { deviceName },
        versionCode = VERSION_CODE,
        clock = clock,
        persist = ::persist,
        readOnlyFirstPull = true,
        backupSink = BackupFolder(backupDir),
    )

    val state: StateFlow<CloudSyncState> get() = core.state

    private val _working = MutableStateFlow(false)

    /** An action (turn on, sign in, Sync now…) is running. */
    val working: StateFlow<Boolean> = _working.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)

    /** The last action's message for the sheet (a failed sign-in, Drive refusing the account); null when fine. */
    val message: StateFlow<String?> = _message.asStateFlow()

    private var debounce: Job? = null
    private var started = false

    /** At launch: read the store, then a foreground cycle when sync is on. Does nothing on the network when it's off. */
    fun start() {
        if (started) return
        started = true
        // Scores, notes, Home layouts, album scores / reviews, accounts, the Spotify Client ID and the translation
        // language changing on this Mac:
        // capture and upload 8 s later.
        store.data.map { d -> listOf(d.localRatings, d.notes, d.albumNotes, d.settings.spotifyClientId, d.settings.translationLanguage, d.accounts, d.homeLayouts, d.albumRatings, d.albumMemoryTitles) }
            .distinctUntilChanged().drop(1)
            .onEach { localChanged() }
            .launchIn(scope)
        scope.launch {
            quietly { core.initialize() }
            quietly { core.onForeground() }
        }
    }

    // ------------------------------------------------------------------ actions

    /**
     * Turn on (or reconnect) Google Drive: sign in with Google in the browser (drive.appdata only), then the first
     * (read-only) pull. With a Google sign-in still kept on this Mac (turned off here, not signed out) and no
     * [forceSignIn], it is used without the browser.
     */
    suspend fun turnOn(forceSignIn: Boolean = false) = action {
        val token = if (!forceSignIn && tokens.signedIn) {
            runCatching { tokens.token() }.getOrNull()
        } else {
            null
        } ?: when (val r = signIn.signIn()) {
            GoogleSignIn.Result.Cancelled -> return@action
            is GoogleSignIn.Result.Failed -> {
                _message.value = r.message
                return@action
            }
            is GoogleSignIn.Result.Success -> {
                if (!tokens.signedIn(r.tokens, previousRefresh = tokens.refreshToken())) {
                    _message.value = if (r.tokens.refreshToken == null) "Google didn't return a sign-in Yoin can keep. Try again." else "Couldn't save the Google sign-in in the Keychain."
                    return@action
                }
                r.tokens.accessToken
            }
        }
        core.enable(token)?.let { _message.value = it }
    }

    fun cancelSignIn() = signIn.cancel()

    suspend fun syncNow() = action { core.syncNow() }

    /** This Mac only: stop syncing; this Mac's data, its sync copy, the Drive data and the Google sign-in stay. */
    suspend fun turnOff() = action { core.turnOff() }

    /** Turn off and forget the Google sign-in on this Mac (the Keychain item). The Drive data stays. */
    suspend fun signOut() = action {
        core.turnOff()
        tokens.signOut()
    }

    suspend fun startSyncing(localProfileId: String) = action { core.startSyncingAccount(localProfileId) }

    suspend fun link(localProfileId: String, syncProfileId: String) = action { core.linkAccount(localProfileId, syncProfileId) }

    suspend fun keepAsBefore(localProfileId: String) = action { core.keepAccountAsBefore(localProfileId) }

    suspend fun startFresh(localProfileId: String) = action {
        val notUploaded = core.startFreshAccount(localProfileId)
        if (notUploaded > 0) _message.value = "$notUploaded changes of the previous account aren't uploaded yet. Try again once they are."
    }

    suspend fun resumeAccount(localProfileId: String) = action { core.resumeAccountSync(localProfileId) }

    suspend fun resolveReview(restore: Boolean) = action { core.resolveReview(restore) }

    suspend fun uploadAgain() = action { core.uploadAgain() }

    // ------------------------------------------------------------------ cloud data (Android's 云端数据 / 管理)

    /**
     * Delete cloud data (Android `deleteCloudData`): every device's Yoin files in Drive go, after the whole folder is
     * backed up here; every device turns sync off. Data on this Mac stays. True when done.
     */
    suspend fun deleteCloudData(): Boolean = outcome { core.deleteCloudData() }

    /**
     * Remove from cloud (Android `removeAccountFromCloud`): one music account's synced data leaves Drive on every device
     * (a purge marker), and it stops syncing; its data on this Mac stays. True when done.
     */
    suspend fun removeAccountFromCloud(syncProfileId: String): Boolean = outcome { core.removeAccountFromCloud(syncProfileId) }

    /**
     * Remove from sync (Android `removeDevice`): another device's copy in Drive goes; it uploads again if it still syncs.
     * This device can't be removed this way. True when the call ran.
     */
    suspend fun removeDevice(deviceId: String): Boolean {
        if (state.value.devices.any { it.deviceId == deviceId && it.isThisDevice }) return false
        return outcome { core.removeDevice(deviceId); null }
    }

    /** Runs a core call that answers null on success or a message; the message goes to the sheet. */
    private suspend fun outcome(body: suspend () -> String?): Boolean {
        var ok = false
        action {
            val failure = body()
            if (failure != null) _message.value = failure else ok = true
        }
        return ok
    }

    /** [localProfileId]'s active sync binding id (Android `AccountKeys`: what a mention's `acc` names), or null. */
    suspend fun activeBindingId(localProfileId: String): String? = runCatching {
        syncStore.bindingFor(localProfileId)?.takeIf { it.state == com.gpo.yoin.shared.sync.SyncBindingEntity.STATE_ACTIVE }?.syncProfileId
    }.getOrNull()

    // ------------------------------------------------------------------ backups and Memories transfers

    /** How this computer names itself in Drive and in a backup's source ("Mac", "Windows PC"). */
    val thisDeviceName: String get() = deviceName

    /**
     * [block] with this computer's sync replica under the sync lock (Android `CloudSyncManager.withReplica`, iOS
     * `withBackup`): no cycle runs meanwhile, and the store file then the sync file are written once it is done. Its
     * store is null when Cloud sync never ran here (nothing synced, sync off) unless [createIfMissing] (a transfer's
     * ledger lives in it).
     */
    internal suspend fun <T> withReplica(createIfMissing: Boolean = false, block: suspend (Replica) -> T): T {
        val deviceId = core.beginExclusive()
        try {
            val used = state.value.enabled || syncStore.allRecords().isNotEmpty()
            return block(Replica(syncStore.takeIf { used || createIfMissing }, deviceId, deviceName, state.value.enabled))
        } finally {
            // Writes the store file, then the sync file (the core's persist).
            core.endExclusive()
        }
    }

    /** The replica a backup or transfer reads and merges into (null: never used), this device's id and name, sync on or off. */
    internal class Replica(val store: SyncStore?, val deviceId: String, val deviceName: String, val enabled: Boolean)

    /** A backup import or Memories transfer wrote data: publish it now when sync is on (Android `onLocalDataImported`). */
    fun localDataImported() {
        if (!state.value.enabled) return
        scope.launch { quietly { core.syncNow() } }
    }

    /** `com.googleusercontent.apps.…:/oauthredirect` came back from the browser. True when it was Google's. */
    fun handleCallback(uri: String): Boolean = signIn.handleCallback(uri)

    // ------------------------------------------------------------------ triggers

    /** The window came forward: a cycle, at most once a minute (the core throttles). */
    fun foreground() {
        scope.launch { quietly { core.onForeground() } }
    }

    /** The window went to the background: upload what's waiting. */
    fun background() {
        scope.launch { quietly { core.onBackground() } }
    }

    /** Android's LOCAL_DEBOUNCE_MS: capture and upload a while after the last local edit. */
    fun localChanged() {
        if (!state.value.enabled) return
        debounce?.cancel()
        debounce = scope.launch {
            delay(debounceMs)
            quietly { core.localChanged() }
        }
    }

    private suspend fun action(body: suspend () -> Unit) {
        _message.value = null
        _working.value = true
        try {
            body()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncTransportException) {
            _message.value = e.message
        } catch (e: Exception) {
            _message.value = e.message ?: e.toString()
        } finally {
            _working.value = false
        }
    }

    private suspend fun quietly(body: suspend () -> Unit) {
        try {
            body()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            System.err.println("yoin.sync: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    // ------------------------------------------------------------------ adapters and files

    /** The kinds the Mac keeps (see [MacSyncDomain]); the rest is carried. */
    private fun adapters(syncDb: SyncStore): List<SyncAdapter> = macSyncAdapters(store, domain, syncDb)

    /** The kinds this Mac has an adapter for (what Settings › Cloud sync › What syncs describes, [MacSyncKinds]). */
    fun adapterKinds(): List<String> = adapters(InMemorySyncStore()).map { it.kind }

    private val file: Path? get() = syncDir?.resolve("yoin-sync.json")

    private fun load(): String? = runCatching { file?.takeIf(Files::exists)?.let(Files::readString) }.getOrNull()

    /**
     * After every operation: the store file first (rows sync wrote), then the sync file — so the sync file never
     * records an apply whose row isn't on disk yet. The sync file stays dirty until it is written.
     */
    @Synchronized
    private fun persist() {
        // The store didn't reach the disk: the sync file stays as it was (it would record applies the store lacks).
        if (!store.flush()) return
        if (!syncStore.isDirty) return
        val f = file ?: return syncStore.markClean()
        runCatching {
            com.gpo.yoin.desktop.data.AtomicFiles.write(f, syncStore.snapshotJson().toByteArray(Charsets.UTF_8))
            syncStore.markClean()
        }.onFailure { com.gpo.yoin.desktop.app.CrashLog.warn("sync", "sync file not written: ${it::class.java.simpleName}: ${it.message}") }
    }

    companion object {
        const val VERSION_CODE = 1

        /** ~/Library/Application Support/Yoin Desktop/sync (next to store.json). */
        fun defaultSyncDir(): Path = LocalStore.defaultFile().parent.resolve("sync")

        fun defaultBackupDir(): Path = LocalStore.defaultFile().parent.resolve("sync-backups")
    }
}

/**
 * The kinds the Mac keeps (see [MacSyncDomain]) as cloud sync's adapters over [store]; every other kind is carried. Cloud
 * sync and backups / Memories transfers ([com.gpo.yoin.desktop.portability.DesktopPortability]) use the same list, so a
 * backup holds and an import writes exactly what sync would.
 */
internal fun macSyncAdapters(store: LocalStore, domain: MacSyncDomain, syncDb: SyncStore): List<SyncAdapter> = listOf(
    SongNoteSyncAdapter(domain),
    AlbumNoteSyncAdapter(domain),
    TrackRatingSyncAdapter(domain),
    MacSettingsSyncAdapter(
        SettingsSyncAdapter(domain) { key ->
            syncDb.getLocalState(SyncKinds.SETTING, SyncFormat.GLOBAL_SCOPE, key)?.localHash != null
        },
    ),
    AccountDescriptorSyncAdapter(syncDb) { domain.profiles() },
    // The phone's album About, kept to show (read only) on the scrapbook.
    MacAlbumAboutSyncAdapter(store, domain),
    // Each account's Home sections, order and switches (Edit Home), both ways.
    HomeLayoutSyncAdapter(domain),
    // Your album scores and reviews (the album page's Rate and comment), both ways: two kinds over one row.
    AlbumRatingSyncAdapter(domain),
    AlbumReviewSyncAdapter(domain),
    // Memories (Mac 0.8 WP16): your album titles both ways; the phone's AI mood line and title, kept to show.
    AlbumTitleSyncAdapter(domain),
    MemoryCopySyncAdapter(domain),
    MemoryTitleSyncAdapter(domain),
    // Album links (the album page's Link to… and hint), both ways; the phone's song About, kept to show and share.
    com.gpo.yoin.shared.sync.adapters.AlbumLinkSyncAdapter(domain),
    MacSongAboutSyncAdapter(store, domain),
)


/**
 * `<dir>/<yyyyMMdd-HHmmss-SSS>/`: every appDataFolder file's raw bytes under its Drive name (id appended when names
 * repeat) plus manifest.json — iOS's BackupFolder, written before this Mac first writes to Drive.
 */
private class BackupFolder(private val dir: Path?) : SyncBackupSink {
    override fun save(files: List<SyncBackupFile>, manifestJson: String): String? = runCatching {
        val root = dir ?: Files.createTempDirectory("yoin-sync-backup")
        val name = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"))
        val folder = root.resolve(name)
        Files.createDirectories(folder)
        runCatching { Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwx------")) }
        val used = HashSet<String>()
        files.forEach { f ->
            val bytes = f.bytes ?: return@forEach
            var fileName = f.name.ifEmpty { f.id }.replace('/', '_')
            if (!used.add(fileName)) fileName += "." + f.id
            Files.write(folder.resolve(fileName), bytes)
        }
        Files.writeString(folder.resolve("manifest.json"), manifestJson)
        name
    }.getOrNull()
}

/**
 * What Settings › Cloud sync › What syncs says, by kind ([SyncKinds]): [bothWays] are written on the Mac and synced both
 * ways; [shownOnly] come from the phone and are kept to show (and relayed), never written here; every other kind is
 * carried in this Mac's copy unchanged. Together the first two are exactly [MacCloudSync.adapterKinds] (MacSyncKindsTest).
 */
object MacSyncKinds {
    val bothWays: Set<String> = setOf(
        SyncKinds.SONG_NOTE, SyncKinds.ALBUM_NOTE,
        SyncKinds.TRACK_RATING, SyncKinds.ALBUM_RATING, SyncKinds.ALBUM_REVIEW,
        SyncKinds.ALBUM_TITLE, SyncKinds.HOME_LAYOUT, SyncKinds.ALBUM_LINK,
        // Of the settings, the Spotify Client ID and the translation language (MacSettingsSyncAdapter).
        SyncKinds.SETTING, SyncKinds.ACCOUNT,
    )
    val shownOnly: Set<String> = setOf(SyncKinds.ALBUM_ABOUT, SyncKinds.MEMORY_COPY, SyncKinds.MEMORY_TITLE, SyncKinds.SONG_ABOUT)
}
