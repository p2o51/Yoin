package com.gpo.yoin.ui.settings.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.sync.CloudScopeCounts
import com.gpo.yoin.data.sync.CloudSyncController
import com.gpo.yoin.data.transfer.RestoreReview
import com.gpo.yoin.data.transfer.ReviewRow
import com.gpo.yoin.data.transfer.ReviewStatus
import com.gpo.yoin.data.transfer.memories.ChoiceRecord
import com.gpo.yoin.data.transfer.memories.LeftRecord
import com.gpo.yoin.data.transfer.memories.MemorySource
import com.gpo.yoin.data.transfer.memories.MemoryTransfers
import com.gpo.yoin.data.transfer.memories.TransferParty
import com.gpo.yoin.data.transfer.memories.TransferPhase
import com.gpo.yoin.data.transfer.memories.TransferRecord
import com.gpo.yoin.data.transfer.memories.TransferRunState
import com.gpo.yoin.shared.portability.BackupFormat
import com.gpo.yoin.shared.portability.memories.TransferAccount
import com.gpo.yoin.util.runSuspendCatching
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where a transfer starts: any of these may be preset by the entry (account card, account page, re-sign-in). */
data class TransferArgs(
    val sourceProfileId: String? = null,
    val sourceCloudScope: String? = null,
    val targetProfileId: String? = null,
    /**
     * The cloud source's service, when the entry knows it (the previous account of a re-sign-in): used if the
     * replica doesn't describe [sourceCloudScope] yet.
     */
    val sourceProvider: String? = null,
)

/** The page: choose the two accounts, one tap, the run, what came of it; [Review] only for the unsure ones, after. */
enum class TransferStep { Loading, Choose, Running, Stopped, Done, Review }

/** One account the flow can copy from or into. [counts] when the cloud replica knows them. */
data class TransferAccountUi(
    val key: String,
    val source: MemorySource,
    val account: TransferAccount,
    val counts: CloudScopeCounts? = null,
    val cloudOnly: Boolean = false,
    val fromDevice: String? = null,
    val hint: String? = null,
)

data class TransferUiState(
    val step: TransferStep = TransferStep.Loading,
    val accounts: List<TransferAccountUi> = emptyList(),
    val sourceKey: String? = null,
    val targetKey: String? = null,
    /** Both accounts were preset: the page shows the pair instead of the lists to pick from. */
    val paired: Boolean = false,
    /** The run, or what came of it; null while choosing. */
    val run: TransferRunState? = null,
    /** What stays behind, as rows (position = index into the record's list): the unsure ones first. */
    val rows: List<ReviewRow> = emptyList(),
    val removeCard: Boolean = false,
    val cleaned: Boolean = false,
    /** Removing the source's cloud data right now. */
    val cleaning: Boolean = false,
    /** Done was confirmed: the card removal (if any) is running, the flow closes after it. */
    val finishing: Boolean = false,
    /** Cloud sync is on here: the done page offers removing the source's cloud data. */
    val cloudSyncOn: Boolean = false,
) {
    val source: TransferAccountUi? get() = accounts.firstOrNull { it.key == sourceKey }
    val target: TransferAccountUi? get() = accounts.firstOrNull { it.key == targetKey }
    val record: TransferRecord? get() = run?.record

    /** Profiles on this device other than the source. */
    val targets: List<TransferAccountUi>
        get() = accounts.filter { it.account.localProfileId != null && it.key != sourceKey }

    val canStart: Boolean get() = source != null && target != null

    /** Both accounts are on this device: the pair can go the other way too. */
    val canSwap: Boolean get() = source?.account?.localProfileId != null && target != null

    /** More accounts than the pair shown: others can be picked. */
    val hasOthers: Boolean get() = accounts.size > 2

    val picked: Int get() = rows.count { it.checked }

    /** Nothing is left in the source account: only then are its card and its cloud data offered for removal. */
    val allMoved: Boolean get() = record?.let { it.phase == TransferPhase.Done && it.stays == 0 && it.total > 0 } == true
}

/** What stayed behind as review rows: the unsure ones with their offers, unchecked, then what wasn't found. */
internal fun leftRowsOf(left: List<LeftRecord>): List<ReviewRow> = left.mapIndexed { index, item ->
    ReviewRow(
        position = index,
        status = if (item.choices.isEmpty()) ReviewStatus.NotFound else ReviewStatus.Uncertain,
        candidates = item.choices.map { it.toTrack() },
        chosen = 0,
        checked = false,
    )
}.sortedBy { it.status == ReviewStatus.NotFound }

private fun ChoiceRecord.toTrack() = Track(
    id = MediaId(provider, id),
    title = title,
    artist = artist,
    artistId = null,
    album = album,
    albumId = null,
    coverArt = null,
    durationSec = durationSec,
    trackNumber = null,
    year = null,
    genre = null,
    userRating = null,
)

sealed interface TransferEvent {
    /** The flow is over: close, after [cardRemoved] (the account's name) is said. */
    data class Finished(val cardRemoved: String?) : TransferEvent

    data class Cleaned(val sourceName: String, val ok: Boolean) : TransferEvent
}

/**
 * 转移 Memories (YOI-248): choose two accounts, one tap, and the run does the rest ([MemoryTransfers], which lives
 * on without this page). Opened while one runs, or with a result not yet closed, the page shows that.
 */
class TransferViewModel(
    private val ops: MemoriesOps,
    private val controller: CloudSyncController,
    private val transfers: MemoryTransfers,
    private val args: TransferArgs = TransferArgs(),
) : ViewModel() {
    private val _state = MutableStateFlow(TransferUiState())
    val state: StateFlow<TransferUiState> = _state.asStateFlow()

    private val _events = Channel<TransferEvent>(Channel.BUFFERED)
    val events: Flow<TransferEvent> = _events.receiveAsFlow()

    private var accountsRead = false

    init {
        viewModelScope.launch {
            transfers.restore()
            // The result of another pair doesn't stand in the way of the one the entry asks for.
            transfers.state.value?.let { if (!it.running && !it.settling && !isPreset(it.record.source)) transfers.dismiss() }
            launch { transfers.state.collect(::show) }
            loadAccounts()
        }
    }

    private fun isPreset(source: TransferParty): Boolean = when {
        args.sourceProfileId != null -> source.profileId == args.sourceProfileId
        args.sourceCloudScope != null -> source.scope == args.sourceCloudScope
        else -> true
    }

    private fun show(run: TransferRunState?) = _state.update { state ->
        // Closing: the page keeps what it showed.
        if (state.finishing) return@update state
        val left = run?.record?.left.orEmpty()
        val same = left == state.record?.left
        val step = when {
            run == null -> if (accountsRead) TransferStep.Choose else TransferStep.Loading
            run.running || run.settling -> TransferStep.Running
            run.record.phase == TransferPhase.Stopped -> TransferStep.Stopped
            state.step == TransferStep.Review && same -> TransferStep.Review
            else -> TransferStep.Done
        }
        val rows = when {
            step != TransferStep.Done && step != TransferStep.Review -> emptyList()
            same && state.rows.isNotEmpty() -> state.rows
            else -> leftRowsOf(left)
        }
        state.copy(step = step, run = run, rows = rows)
    }

    private suspend fun loadAccounts() {
        val sources = try {
            ops.transferSources()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        // Counts come from the cloud replica: only meaningful while Cloud sync is on here.
        val summary = if (controller.state.value.enabled) {
            runSuspendCatching { controller.cloudDataSummary() }.getOrNull()
        } else {
            null
        }
        val cloudRows = controller.state.value.cloudOnlyAccounts.associateBy { it.syncProfileId }
        val accounts = sources.map { (source, account) ->
            val cloud = (source as? MemorySource.CloudAccount)?.let { cloudRows[it.syncProfileId] }
            TransferAccountUi(
                key = keyOf(source),
                source = source,
                account = account,
                counts = summary?.scopes?.get(account.scope) ?: summary?.let { CloudScopeCounts() }
                    ?.takeIf { BackupFormat.isSyncScope(account.scope) },
                cloudOnly = source is MemorySource.CloudAccount,
                fromDevice = cloud?.fromDeviceName,
                hint = cloud?.hint,
            )
        }.toMutableList()
        // A preset cloud source the list doesn't name (its descriptor not in the replica yet): read it anyway.
        args.sourceCloudScope?.let { scope ->
            if (accounts.none { it.key == cloudKey(scope) }) {
                accounts += TransferAccountUi(
                    key = cloudKey(scope),
                    source = MemorySource.CloudAccount(scope),
                    account = TransferAccount(
                        scope,
                        args.sourceProvider ?: cloudRows[scope]?.provider ?: UNKNOWN_PROVIDER,
                        cloudRows[scope]?.displayName ?: scope,
                        null,
                        null,
                    ),
                    counts = summary?.scopes?.get(scope),
                    cloudOnly = true,
                )
            }
        }
        accountsRead = true
        val (source, target) = preset(accounts, ops.activeProfileId())
        _state.update { state ->
            state.copy(
                step = if (state.step == TransferStep.Loading) TransferStep.Choose else state.step,
                accounts = accounts,
                sourceKey = source,
                targetKey = target,
                paired = source != null && target != null,
                cloudSyncOn = controller.state.value.enabled,
            )
        }
    }

    /** What the entry asks for, completed where only one answer fits; the account in use is where Memories go. */
    private fun preset(accounts: List<TransferAccountUi>, active: String?): Pair<String?, String?> {
        fun valid(key: String?) = key?.takeIf { wanted -> accounts.any { it.key == wanted } }
        val local = accounts.filter { it.account.localProfileId != null }
        val source = valid(args.sourceProfileId?.let(::localKey) ?: args.sourceCloudScope?.let(::cloudKey))
        val asked = valid(args.targetProfileId?.let(::localKey))?.takeIf { it != source }
        val others = local.filter { it.key != source }
        val target = asked
            ?: others.singleOrNull()?.key
            ?: others.firstOrNull { it.account.localProfileId == active }?.key
            ?: others.firstOrNull()?.key.takeIf { accounts.size == 2 }
        return (source ?: accounts.filter { it.key != target }.singleOrNull()?.key.takeIf { target != null }) to target
    }

    fun pickSource(key: String) = choosing { state ->
        state.copy(sourceKey = key, targetKey = state.targetKey?.takeIf { it != key })
    }

    fun pickTarget(key: String) = choosing { state ->
        if (state.targets.none { it.key == key }) state else state.copy(targetKey = key)
    }

    /** The pair the other way round. */
    fun swap() = choosing { state ->
        if (state.canSwap) state.copy(sourceKey = state.targetKey, targetKey = state.sourceKey) else state
    }

    /** Other accounts than the preset pair. */
    fun pickOthers() = choosing { it.copy(paired = false) }

    private fun choosing(change: (TransferUiState) -> TransferUiState) =
        _state.update { if (it.step == TransferStep.Choose) change(it) else it }

    fun start() {
        val state = _state.value
        if (state.step != TransferStep.Choose) return
        transfers.start(state.source?.account ?: return, state.target?.account ?: return)
    }

    fun stop() = transfers.stop()

    /** Goes on where it stopped; after a finished run, looks again for what stayed. */
    fun resume() = transfers.resume()

    /** A stopped run given up: choose again. What was copied stays. */
    fun chooseAgain() {
        val record = _state.value.record ?: return
        _state.update { state ->
            fun keyOf(party: TransferParty) = state.accounts.firstOrNull {
                if (party.profileId != null) it.account.localProfileId == party.profileId else it.account.scope == party.scope
            }?.key
            val source = keyOf(record.source) ?: state.sourceKey
            val target = keyOf(record.target) ?: state.targetKey
            state.copy(sourceKey = source, targetKey = target, paired = source != null && target != null && !state.hasOthers)
        }
        transfers.dismiss()
    }

    fun review() = _state.update { if (it.step == TransferStep.Done) it.copy(step = TransferStep.Review) else it }

    fun setChecked(position: Int, checked: Boolean) = updateRows { RestoreReview.setChecked(it, position, checked) }

    /** Picking a candidate is consent: the row is checked. */
    fun choose(position: Int, index: Int) = updateRows { RestoreReview.choose(it, position, index) }

    private fun updateRows(change: (List<ReviewRow>) -> List<ReviewRow>) {
        _state.update { if (it.step == TransferStep.Review) it.copy(rows = change(it.rows)) else it }
    }

    /** The review's button: what was picked is copied now, the rest stays. */
    fun copyPicked() {
        val state = _state.value
        val left = state.record?.left ?: return
        if (state.step != TransferStep.Review || state.picked == 0) return
        transfers.settle(
            state.rows.filter { it.checked }.mapNotNull { row ->
                val item = left.getOrNull(row.position) ?: return@mapNotNull null
                item.choices.getOrNull(row.chosen)?.let { item.key to it }
            }.toMap(),
        )
    }

    /** Back inside the flow; false = close the page (a run goes on without it). */
    fun back(): Boolean {
        val state = _state.value
        if (state.finishing) return true
        if (state.step == TransferStep.Review) {
            _state.value = state.copy(step = TransferStep.Done)
            return true
        }
        // Nothing left to decide: the result has been seen. With unsure ones it waits for the next visit.
        if (state.step == TransferStep.Done && state.record?.unsure == 0) {
            _state.value = state.copy(finishing = true)
            transfers.dismiss()
        }
        return false
    }

    fun setRemoveCard(remove: Boolean) {
        _state.update { if (it.record?.source?.profileId != null) it.copy(removeCard = remove) else it }
    }

    /** The done page's "remove the original's cloud data", after its confirmation. */
    fun cleanSource() {
        val state = _state.value
        val source = state.record?.source ?: return
        if (state.cleaned || state.cleaning || !BackupFormat.isSyncScope(source.scope)) return
        _state.update { it.copy(cleaning = true) }
        viewModelScope.launch {
            val ok = runSuspendCatching { controller.removeAccountFromCloud(source.scope) }
                .getOrElse { Result.failure(it) }
                .isSuccess
            _state.update { it.copy(cleaning = false, cleaned = it.cleaned || ok) }
            _events.trySend(TransferEvent.Cleaned(source.name, ok))
        }
    }

    /** Done: remove the source's card if asked, then close. Runs once, however often it is pressed. */
    fun finish() {
        val state = _state.value
        if (state.finishing) return
        _state.value = state.copy(finishing = true)
        val source = state.record?.source
        viewModelScope.launch {
            val profileId = source?.profileId?.takeIf { state.removeCard && state.allMoved }
            val removed = profileId != null &&
                withContext(NonCancellable) { runSuspendCatching { ops.removeProfile(profileId) }.isSuccess }
            _events.trySend(TransferEvent.Finished(source?.name.takeIf { removed }))
            transfers.dismiss()
        }
    }

    companion object {
        private const val UNKNOWN_PROVIDER = "unknown"

        fun localKey(profileId: String) = "local:$profileId"

        fun cloudKey(scope: String) = "cloud:$scope"

        fun keyOf(source: MemorySource): String = when (source) {
            is MemorySource.LocalProfile -> localKey(source.profileId)
            is MemorySource.CloudAccount -> cloudKey(source.syncProfileId)
            is MemorySource.BackupAccount -> "backup:${source.scope}"
        }
    }

    class Factory(
        private val ops: MemoriesOps,
        private val controller: CloudSyncController,
        private val transfers: MemoryTransfers,
        private val args: TransferArgs,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = TransferViewModel(ops, controller, transfers, args) as T
    }
}
