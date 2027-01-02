package com.gpo.yoin.shared.portability.memories

import com.gpo.yoin.shared.sync.syncNowMillis
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Everything a run reads before it starts. */
class TransferInput(
    val source: TransferAccount,
    val target: TransferAccount,
    val items: MemoryItems,
    /** The source account's key as every device knows it, null when not known. */
    val sourceKey: String?,
    val ledger: Map<String, String>,
    val sink: TransferSink,
)

/** What a run needs of the app: an account's Memories, the services, and a word that the target changed. */
interface TransferBackend {
    /** Where [party]'s Memories are. Throws when its backup file is gone. */
    suspend fun sourceOf(party: TransferParty): MemorySource = party.memories

    /** @param sourceScope the scope a run that is going on was started under; null: as the account has it now. */
    suspend fun open(source: MemorySource, targetProfileId: String, sourceScope: String?): TransferInput

    /** [block] with the two services; null when the target's can't be built (signed out, credentials missing). */
    suspend fun <T> withCatalog(source: MemorySource, targetProfileId: String, block: suspend (TransferCatalog) -> T): T?

    /** Copies were written: Cloud sync may publish them. */
    fun onWritten()
}

/**
 * The transfer as the page and the notification show it. [waiting]: resting for now, goes on by itself. [settling]:
 * copying what the person just picked (a moment, no service asked).
 */
data class TransferRunState(
    val record: TransferRecord,
    val waiting: PauseReason? = null,
    val settling: Boolean = false,
) {
    val running: Boolean get() = record.phase == TransferPhase.Running
}

/** 转移 Memories, one run at a time, whether its page is open or not. */
interface MemoryTransfers {
    val state: StateFlow<TransferRunState?>

    /** Once per process: shows the last transfer again and goes on with one that was cut off. Call with the app in front. */
    suspend fun restore()

    fun start(source: TransferAccount, target: TransferAccount)

    /** [start] for an account of a backup file, where the app keeps one ([TransferParty.backup]). */
    fun startFromBackup(source: TransferAccount, target: TransferAccount) = start(source, target)

    /** Goes on where the last run was cut off or gave up. */
    fun resume()

    fun stop()

    /** Copies the Memories of what the person picked among the unsure ones (by [LeftRecord.key]). */
    fun settle(picks: Map<String, ChoiceRecord>)

    /** The end page was closed: nothing left to show. */
    fun dismiss()
}

/**
 * The one runner behind [MemoryTransfers] (YOI-248), for as long as the process lives; [onRunning] brings the service
 * that keeps it alive with the app away. Cut off all the same, [restore] goes on at the next start.
 */
class MemoryTransferRunner(
    private val scope: CoroutineScope,
    private val backend: () -> TransferBackend,
    private val store: TransferRecordStore,
    private val onRunning: () -> Unit = {},
    /** Returns once the accounts are up: a run going on at the app's start would find them signed out. */
    private val ready: suspend () -> Unit = {},
    private val clock: () -> Long = ::syncNowMillis,
    /** Reads and writes the files and the database. */
    private val io: CoroutineDispatcher,
    /** One thread: a run keeps its matches in plain maps. */
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
) : MemoryTransfers {
    private val _state = MutableStateFlow<TransferRunState?>(null)
    override val state: StateFlow<TransferRunState?> = _state.asStateFlow()

    private var job: Job? = null
    private val restoring = Mutex()
    private var restored = false

    private val running get() = _state.value?.let { it.running || it.settling } == true

    override suspend fun restore() {
        restoring.withLock {
            if (restored) return
            restored = true
            val record = withContext(io) { store.read() } ?: return
            if (_state.compareAndSet(null, TransferRunState(record)) && record.phase == TransferPhase.Running) launchRun(record)
        }
    }

    override fun start(source: TransferAccount, target: TransferAccount) {
        if (running) return
        launchRun(TransferRecord(TransferParty.of(source), TransferParty.of(target)))
    }

    override fun startFromBackup(source: TransferAccount, target: TransferAccount) {
        if (running) return
        launchRun(TransferRecord(TransferParty.of(source, backup = true), TransferParty.of(target)))
    }

    override fun resume() {
        val record = _state.value?.record ?: return
        if (running) return
        // A new look at what wasn't found before, except right after a stop: that run wasn't through yet.
        val left = if (record.phase == TransferPhase.Stopped) record.left else emptyList()
        launchRun(record.copy(phase = TransferPhase.Running, stoppedBy = null, left = left))
    }

    override fun stop() {
        if (running) job?.cancel()
    }

    override fun dismiss() {
        if (running) return
        _state.value = null
        scope.launch(io) { store.write(null) }
    }

    override fun settle(picks: Map<String, ChoiceRecord>) {
        val record = _state.value?.record ?: return
        if (running || picks.isEmpty()) return
        val chosen: Map<LeftItem, LeftChoice> = record.left.filter { it.key in picks }
            .associate { it.toItem() to picks.getValue(it.key).toChoice() }
        launchWork(record, TransferRunState(record, settling = true)) { _, input, report ->
            runOf(input, NoCatalog, record, report).settle(chosen)
        }
    }

    private fun launchRun(from: TransferRecord) {
        val record = from.copy(phase = TransferPhase.Running, stoppedBy = null)
        launchWork(record, TransferRunState(record)) { memories, input, report ->
            backend().withCatalog(memories, requireNotNull(record.target.profileId)) { catalog ->
                runOf(input, catalog, record, report).run()
            } ?: throw TransferStopped(PauseReason.SignedOut)
        }
        onRunning()
    }

    private fun runOf(input: TransferInput, catalog: TransferCatalog, record: TransferRecord, report: suspend (TransferProgress) -> Unit) =
        TransferRun(
            source = input.source,
            target = input.target,
            items = input.items,
            sourceKey = input.sourceKey,
            ledger = input.ledger,
            catalog = catalog,
            sink = input.sink,
            clock = clock,
            seen = record.left.map(LeftRecord::toItem),
            onProgress = report,
        )

    private fun launchWork(
        from: TransferRecord,
        shown: TransferRunState,
        work: suspend (MemorySource, TransferInput, suspend (TransferProgress) -> Unit) -> TransferProgress,
    ) {
        val before = job
        _state.value = shown
        job = scope.launch(dispatcher) {
            before?.join()
            var record = from
            save(record)
            val (phase, reason) = try {
                ready()
                val memories = withContext(io) { backend().sourceOf(record.source) }
                val input = withContext(io) { backend().open(memories, requireNotNull(record.target.profileId), record.source.scope) }
                record = record.copy(
                    source = TransferParty.of(input.source, record.source.backup),
                    target = TransferParty.of(input.target),
                )
                val end = work(memories, input) { progress ->
                    val written = progress.moved != record.moved || progress.left.size != record.left.size
                    record = record.with(progress)
                    _state.value = shown.copy(record = record, waiting = progress.waiting)
                    if (written) save(record)
                }
                record = record.with(end)
                TransferPhase.Done to null
            } catch (stopped: TransferStopped) {
                TransferPhase.Stopped to stopped.reason
            } catch (_: CancellationException) {
                TransferPhase.Stopped to null
            } catch (_: Exception) {
                // The database or the account failed: what was copied stays, "Continue" goes on from there.
                TransferPhase.Stopped to null
            }
            record = record.copy(phase = phase, stoppedBy = reason)
            withContext(NonCancellable) { save(record) }
            _state.value = TransferRunState(record)
            runCatching { backend().onWritten() }
        }
    }

    private suspend fun save(record: TransferRecord) = withContext(io) { store.write(record) }

    /** Picks need no search. */
    private object NoCatalog : TransferCatalog {
        override suspend fun searchTracks(query: String) = emptyList<FoundTrack>()

        override suspend fun searchAlbums(query: String) = emptyList<FoundAlbum>()
    }
}
