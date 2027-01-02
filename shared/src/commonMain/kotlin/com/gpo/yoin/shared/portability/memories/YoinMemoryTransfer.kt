package com.gpo.yoin.shared.portability.memories

import com.gpo.yoin.shared.portability.ParsedBackup
import com.gpo.yoin.shared.portability.StoreBackupReplica
import com.gpo.yoin.shared.portability.YoinTrackAlbumLinkStore
import com.gpo.yoin.shared.sync.CloudSyncKit
import com.gpo.yoin.shared.sync.adapters.SyncDomain
import com.gpo.yoin.shared.sync.syncNowMillis
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * What one question to a service came to, as Swift says it: what was found (empty: the service answered and has
 * nothing), or why it couldn't answer, which is never taken for "not found" ([TransferCatalog]).
 */
class YoinTransferAnswer private constructor(
    val tracks: List<FoundTrack> = emptyList(),
    val albums: List<FoundAlbum> = emptyList(),
    val artists: List<FoundArtist> = emptyList(),
    val pause: TransferPause? = null,
) {
    companion object {
        fun tracks(found: List<FoundTrack>) = YoinTransferAnswer(tracks = found)

        fun albums(found: List<FoundAlbum>) = YoinTransferAnswer(albums = found)

        fun artists(found: List<FoundArtist>) = YoinTransferAnswer(artists = found)

        /** @param retryAfterMs how long the service asked to be left alone; 0 when it didn't say. */
        fun pause(reason: PauseReason, retryAfterMs: Long) = YoinTransferAnswer(pause = TransferPause(reason, retryAfterMs.takeIf { it > 0 }))
    }
}

/** The two accounts' services for one run ([TransferCatalog], in Swift). Nothing here throws: see [YoinTransferAnswer]. */
interface YoinTransferServices {
    /** The source's own song with its ISRC; nothing when the source isn't on this device. */
    suspend fun describeTrack(ref: SourceRef): YoinTransferAnswer

    suspend fun describeAlbum(ref: SourceRef): YoinTransferAnswer

    /** The target's songs with one of [isrcs], each with its [FoundTrack.isrc]; nothing when it has no such lookup. */
    suspend fun tracksByIsrc(isrcs: List<String>): YoinTransferAnswer

    suspend fun searchTracks(query: String): YoinTransferAnswer

    suspend fun searchAlbums(query: String): YoinTransferAnswer

    suspend fun searchArtists(query: String): YoinTransferAnswer

    /** The run is over. */
    fun close()
}

/** What a transfer asks of the iOS app. Called on the main thread. */
interface YoinTransferApp {
    /** The text [writeRecord] was last given ([TransferRecord]); null when there is none. */
    fun readRecord(): String?

    /** Keeps [json] on this device only (it names accounts); null: nothing to keep any more. */
    fun writeRecord(json: String?)

    /** The profile's key as every device knows it (`MentionAccountKeys`). */
    fun accountKey(profileId: String): String?

    /** The backup file kept for the run ([YoinMemoryTransfer.startFromBackup]), read; null when there is none. */
    suspend fun backup(): ParsedBackup?

    /** What this device's plays know about the profile's songs. */
    fun trackFacts(profileId: String): Map<SourceRef, SourceTrackFacts>

    /** [sourceProfileId] is null for an account that isn't on this device. Null: the target's service can't be opened. */
    fun services(targetProfileId: String, sourceProfileId: String?): YoinTransferServices?

    /** A run started: keep the app alive for it, and show it outside the app. */
    fun onRunning()

    /** Copies were written: Cloud sync may publish them. */
    fun onWritten()
}

/**
 * 转移 Memories on iOS (YOI-248): [MemoryTransferRunner] over the app's stores and Cloud sync's replica, one for as
 * long as the app lives. All on the main thread, where those stores are read and written; only the questions to the
 * services run elsewhere, as Swift sees fit.
 *
 * @param kit Cloud sync as the app runs it; null (the DEBUG demo): the ledger lasts as long as this object.
 */
class YoinMemoryTransfer internal constructor(
    domain: SyncDomain,
    links: YoinTrackAlbumLinkStore,
    kit: CloudSyncKit?,
    app: YoinTransferApp,
    clock: () -> Long,
    dispatcher: CoroutineDispatcher,
) {
    constructor(domain: SyncDomain, links: YoinTrackAlbumLinkStore, kit: CloudSyncKit?, app: YoinTransferApp) :
        this(domain, links, kit, app, ::syncNowMillis, Dispatchers.Main)

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val backend = StoredTransferBackend(Device(domain, links, kit, app), clock)
    private val runner: MemoryTransfers = MemoryTransferRunner(
        scope = scope,
        backend = { backend },
        store = Records(app),
        onRunning = app::onRunning,
        clock = clock,
        io = dispatcher,
        dispatcher = dispatcher,
    )

    /** Called with every new [state], on the main thread. */
    var onStateChange: ((TransferRunState?) -> Unit)? = null

    val state: TransferRunState? get() = runner.state.value

    init {
        scope.launch { runner.state.collect { onStateChange?.invoke(it) } }
    }

    /** @see MemoryTransfers.restore */
    fun restore() {
        scope.launch { runner.restore() }
    }

    fun start(source: TransferAccount, target: TransferAccount) = runner.start(source, target)

    /** [source] is an account of the file [YoinTransferApp.backup] reads, until the record is gone. */
    fun startFromBackup(source: TransferAccount, target: TransferAccount) = runner.startFromBackup(source, target)

    fun resume() = runner.resume()

    fun stop() = runner.stop()

    /** [picks]: what the person chose, by [LeftRecord.key]. */
    fun settle(picks: Map<String, ChoiceRecord>) = runner.settle(picks)

    fun dismiss() = runner.dismiss()

    private class Records(private val app: YoinTransferApp) : TransferRecordStore {
        override fun read(): TransferRecord? = app.readRecord()?.let { runCatching { TransferRecord.fromJson(it) }.getOrNull() }

        override fun write(record: TransferRecord?) = app.writeRecord(record?.toJson())
    }

    private class Device(
        private val domain: SyncDomain,
        private val links: YoinTrackAlbumLinkStore,
        private val kit: CloudSyncKit?,
        private val app: YoinTransferApp,
    ) : TransferDevice {
        private val ledger = kit?.let { SyncStoreTransferLedger(it.store) } ?: InMemoryTransferLedger()

        override suspend fun <T> withStores(block: suspend (TransferStores) -> T): T {
            if (kit == null) return block(TransferStores(domain, links, null, ledger))
            kit.core.beginExclusive()
            try {
                return block(TransferStores(domain, links, StoreBackupReplica(kit.store, null), ledger))
            } finally {
                kit.core.endExclusive()
                kit.flush()
            }
        }

        override suspend fun trackFacts(profileId: String) = app.trackFacts(profileId)

        override suspend fun accountKey(profileId: String) = app.accountKey(profileId)

        override suspend fun backup() = app.backup()

        override suspend fun <T> withCatalog(source: MemorySource, targetProfileId: String, block: suspend (TransferCatalog) -> T): T? {
            val services = app.services(targetProfileId, (source as? MemorySource.LocalProfile)?.profileId) ?: return null
            try {
                return block(ServicesCatalog(services))
            } finally {
                services.close()
            }
        }

        override fun onWritten() = app.onWritten()
    }
}

/** [TransferCatalog] over Swift's answers. */
internal class ServicesCatalog(private val services: YoinTransferServices) : TransferCatalog {
    private fun YoinTransferAnswer.orPause(): YoinTransferAnswer = also { answer -> answer.pause?.let { throw TransferPause(it.reason, it.retryAfterMs) } }

    override suspend fun describeTrack(ref: SourceRef) = services.describeTrack(ref).orPause().tracks.firstOrNull()

    override suspend fun describeAlbum(ref: SourceRef) = services.describeAlbum(ref).orPause().albums.firstOrNull()

    override suspend fun tracksByIsrc(isrcs: List<String>): Map<String, List<FoundTrack>> {
        val found = services.tracksByIsrc(isrcs).orPause().tracks
        return isrcs.associateWith { code -> found.filter { it.isrc.equals(code, ignoreCase = true) } }.filterValues { it.isNotEmpty() }
    }

    override suspend fun searchTracks(query: String) = services.searchTracks(query).orPause().tracks

    override suspend fun searchAlbums(query: String) = services.searchAlbums(query).orPause().albums

    override suspend fun searchArtists(query: String) = services.searchArtists(query).orPause().artists
}
