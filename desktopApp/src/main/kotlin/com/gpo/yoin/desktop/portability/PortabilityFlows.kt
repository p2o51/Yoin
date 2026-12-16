package com.gpo.yoin.desktop.portability

import com.gpo.yoin.shared.portability.BackupFormat
import com.gpo.yoin.shared.portability.BackupReadException
import com.gpo.yoin.shared.portability.ExportSummary
import com.gpo.yoin.shared.portability.ImportAccountPlan
import com.gpo.yoin.shared.portability.ImportPlan
import com.gpo.yoin.shared.portability.ImportResult
import com.gpo.yoin.shared.portability.ImportTarget
import com.gpo.yoin.shared.portability.memories.MatchStatus
import com.gpo.yoin.shared.portability.memories.TransferAccount
import com.gpo.yoin.shared.portability.memories.TransferResult
import com.gpo.yoin.shared.portability.memories.TransferRules
import com.gpo.yoin.shared.transfer.ReviewRow
import java.nio.file.Files
import java.nio.file.Path
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Why a backup file couldn't be read (Android `BackupReadFailure`). */
enum class BackupReadFailure { NotABackup, TooNew, Checksum, Unreadable }

/**
 * Download all data and Import from backup, after the save / open dialog picked the file (Android `BackupUiState`):
 * export → [Exporting] → [Exported] | [ExportFailed]; import → [Reading] → [Review] (where each account goes) →
 * [Importing] → [Imported] | [ImportFailed].
 */
sealed interface BackupStep {
    data object Idle : BackupStep

    /** [fromCloud]: Cloud sync is on (the copy is the cloud's), else this computer's data. */
    data class Exporting(val fileName: String, val fromCloud: Boolean) : BackupStep

    data class Exported(val file: Path, val summary: ExportSummary, val bytes: Long?) : BackupStep

    data class ExportFailed(val fileName: String) : BackupStep

    data class Reading(val fileName: String) : BackupStep

    data class ReadFailed(val fileName: String, val reason: BackupReadFailure) : BackupStep

    /** [choices]: scope → where it goes, for every account of [plan] (defaults filled in). */
    data class Review(
        val fileName: String,
        val plan: ImportPlan,
        val choices: Map<String, ImportTarget>,
        /** Cloud sync is on here: "merge into Google Drive", else "into this computer". */
        val intoCloud: Boolean,
    ) : BackupStep {
        /** Something would be imported: an account not skipped, or global data. */
        val canImport: Boolean get() = choices.values.any { it != ImportTarget.Skip } || plan.globalCounts.values.sum() > 0
    }

    data class Importing(val review: Review) : BackupStep

    data class Imported(val review: Review, val result: ImportResult) : BackupStep

    data class ImportFailed(val review: Review) : BackupStep
}

/** The choices an account offers (Android `targetOptions`): its local profiles, cloud-only (when possible), skip; the same account: it or skip. */
fun ImportAccountPlan.targetOptions(): List<ImportTarget> = buildList {
    if (sameAccount) {
        add(target)
        add(ImportTarget.Skip)
        return@buildList
    }
    options.forEach { add(ImportTarget.IntoProfile(it.localProfileId)) }
    if (cloudOnlyPossible && !wasPurged) add(ImportTarget.CloudOnly)
    add(ImportTarget.Skip)
}

/** The Backup sheet's state (Android `BackupViewModel`). Once a write starts it finishes, sheet or not. */
class BackupFlow(private val ops: DesktopPortability, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<BackupStep>(BackupStep.Idle)
    val state: StateFlow<BackupStep> = _state.asStateFlow()

    /** Busy steps keep the sheet open: closing mid-write would leave a half file or a half import. */
    val busy: Boolean
        get() = when (_state.value) {
            is BackupStep.Exporting, is BackupStep.Reading, is BackupStep.Importing -> true
            else -> false
        }

    fun export(target: Path): Job? {
        if (_state.value != BackupStep.Idle) return null
        val name = target.fileName.toString()
        _state.value = BackupStep.Exporting(name, fromCloud = ops.cloudSyncOn)
        return scope.launch {
            _state.value = withContext(NonCancellable) {
                try {
                    val (summary, bytes) = ops.exportTo(target)
                    BackupStep.Exported(target, summary, bytes)
                } catch (_: Exception) {
                    BackupStep.ExportFailed(name)
                }
            }
        }
    }

    fun read(file: Path): Job? {
        if (_state.value != BackupStep.Idle) return null
        val name = file.fileName.toString()
        _state.value = BackupStep.Reading(name)
        return scope.launch {
            _state.value = try {
                val plan = ops.readBackup(file)
                BackupStep.Review(name, plan, plan.accounts.associate { it.account.scope to it.target }, intoCloud = ops.cloudSyncOn)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                BackupStep.ReadFailed(name, failureOf(error))
            }
        }
    }

    /** Where the account [scope] goes; ignored when [target] isn't one of its options. */
    fun choose(scope: String, target: ImportTarget) {
        val review = _state.value as? BackupStep.Review ?: return
        val account = review.plan.accounts.firstOrNull { it.account.scope == scope } ?: return
        if (target !in account.targetOptions()) return
        _state.value = review.copy(choices = review.choices + (scope to target))
    }

    fun confirmImport(): Job? {
        val review = _state.value as? BackupStep.Review ?: return null
        if (!review.canImport) return null
        _state.value = BackupStep.Importing(review)
        return scope.launch {
            _state.value = withContext(NonCancellable) {
                try {
                    BackupStep.Imported(review, ops.import(review.plan, review.choices))
                } catch (_: Exception) {
                    BackupStep.ImportFailed(review)
                }
            }
        }
    }

    private fun failureOf(error: Exception): BackupReadFailure = when (error) {
        is BackupReadException.NotABackup -> BackupReadFailure.NotABackup
        is BackupReadException.TooNew -> BackupReadFailure.TooNew
        is BackupReadException.ChecksumMismatch -> BackupReadFailure.Checksum
        else -> BackupReadFailure.Unreadable
    }

    companion object {
        /** The saved file's size for the summary, when it can be read. */
        fun sizeOf(file: Path): Long? = runCatching { Files.size(file) }.getOrNull()
    }
}

enum class TransferStep { Loading, Source, Target, Summary, Matching, Review, Copying, Done, Failed }

/** How the pair copies: same ids ([Direct]), mostly the same (Apple Music library songs, [Partial]) or [Match]. */
enum class TransferKind { Direct, Partial, Match }

enum class TransferFailure { ReadFailed, TargetUnreachable, RunFailed }

/** The pair's kind from the providers alone, for the target list's badge (Android `transferKindOf`). */
fun transferKindOf(source: TransferAccount, target: TransferAccount): TransferKind = when {
    source.provider != target.provider -> TransferKind.Match
    source.provider == TransferRules.PROVIDER_SPOTIFY -> TransferKind.Direct
    source.provider == TransferRules.PROVIDER_APPLE_MUSIC -> TransferKind.Partial
    source.provider == TransferRules.PROVIDER_SUBSONIC &&
        source.serverKey != null && source.serverKey.equals(target.serverKey, ignoreCase = true) -> TransferKind.Direct
    else -> TransferKind.Match
}

data class TransferState(
    val step: TransferStep = TransferStep.Loading,
    /** The step Back closes the flow from (the first one the entry didn't preset). */
    val firstStep: TransferStep = TransferStep.Source,
    val accounts: List<TransferSource> = emptyList(),
    val sourceKey: String? = null,
    val targetKey: String? = null,
    /** The plan without matching: what would be copied, what was copied before, what needs matching. */
    val draft: TransferDraft? = null,
    val draftLoading: Boolean = false,
    /** After matching: where each song and album goes, reviewed through [rows] (position = index into [tracks]). */
    val tracks: List<TransferTrackMatch> = emptyList(),
    val albums: List<TransferAlbumMatch> = emptyList(),
    val rows: List<ReviewRow> = emptyList(),
    val progressDone: Int = 0,
    val progressTotal: Int = 0,
    val result: TransferResult? = null,
    val removeCard: Boolean = false,
    val cleaned: Boolean = false,
    val cleaning: Boolean = false,
    val finishing: Boolean = false,
    val failure: TransferFailure? = null,
    /** Cloud sync is on here: the done page offers removing the source's cloud data. */
    val cloudSyncOn: Boolean = false,
) {
    val source: TransferSource? get() = accounts.firstOrNull { it.key == sourceKey }
    val target: TransferSource? get() = accounts.firstOrNull { it.key == targetKey }

    /** Accounts on this computer other than the source. */
    val targets: List<TransferSource> get() = accounts.filter { it.account.localProfileId != null && it.key != sourceKey }

    /** Whether the pair needs a matching pass (known once the draft is read). */
    val needsMatching: Boolean get() = draft?.needsMatching ?: true

    val totalItems: Int get() = draft?.totalItems ?: 0
    val remainingItems: Int get() = draft?.remainingItems ?: 0
    val directSongs: Int get() = draft?.directSongs ?: 0

    /** Songs whose data the run will copy: the direct ones plus the checked rows. */
    val songsToCopy: Int get() = directSongs + rows.count { it.checked }

    /** The review's copy key has something to copy: a song's data, or an album matched by its songs or a search. */
    val canCopyReviewed: Boolean
        get() = songsToCopy > 0 || albums.any { it.status == MatchStatus.Matched || it.status == MatchStatus.Picked } ||
            (draft?.reusedAlbums?.isNotEmpty() == true)

    /** Steps in this flow, for "Step n of m": the review only when something needs matching. */
    val stepCount: Int get() = if (draft != null && !needsMatching) 4 else 5

    fun stepIndex(at: TransferStep = step): Int = when (at) {
        TransferStep.Loading, TransferStep.Source -> 0
        TransferStep.Target -> 1
        TransferStep.Summary -> 2
        TransferStep.Matching, TransferStep.Review -> 3
        TransferStep.Copying, TransferStep.Done, TransferStep.Failed -> stepCount - 1
    }

    /** Steps where closing would drop work in progress (matching can be cancelled, copying can't). */
    val busy: Boolean get() = step == TransferStep.Matching || step == TransferStep.Copying || cleaning || finishing
}

/** How a finished flow tells the app: a toast for a done copy (card removed or not), nothing when cancelled. */
sealed interface TransferFinish {
    data class Copied(val sourceName: String) : TransferFinish

    data class CardRemoved(val sourceName: String) : TransferFinish
}

/**
 * Transfer Memories, one step at a time (Android `TransferViewModel`): source → target → summary → matching → review
 * → copy → done. Copy, never move: nothing is written before the copy step, and the copy finishes even if the sheet
 * goes. [onFinished] closes the sheet (with a toast for a done copy); [onMessage] shows the clean-up's outcome.
 */
class TransferFlow(
    private val ops: DesktopPortability,
    private val scope: CoroutineScope,
    /** Preset source: a cloud-only account (Cloud sync's "Transfer Memories" key). */
    private val presetCloudScope: String? = null,
    private val onFinished: (TransferFinish?) -> Unit = {},
    private val onMessage: (cleaned: Boolean, sourceName: String) -> Unit = { _, _ -> },
) {
    private val _state = MutableStateFlow(TransferState())
    val state: StateFlow<TransferState> = _state.asStateFlow()
    private var job: Job? = null

    fun load(): Job = scope.launch {
        val accounts = try {
            ops.transferSources()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        val preset = presetCloudScope?.let { "cloud:$it" }?.takeIf { key -> accounts.any { it.key == key } }
        val first = if (preset == null) TransferStep.Source else TransferStep.Target
        _state.value = TransferState(step = first, firstStep = first, accounts = accounts, sourceKey = preset, cloudSyncOn = ops.cloudSyncOn)
    }

    fun pickSource(key: String) = _state.update { s ->
        if (s.step != TransferStep.Source || s.accounts.none { it.key == key }) s else s.copy(sourceKey = key, targetKey = s.targetKey?.takeIf { it != key }, draft = null)
    }

    fun pickTarget(key: String) = _state.update { s ->
        if (s.step != TransferStep.Target || s.targets.none { it.key == key }) s else s.copy(targetKey = key, draft = null)
    }

    fun next() {
        val s = _state.value
        when (s.step) {
            TransferStep.Source -> if (s.sourceKey != null) _state.value = s.copy(step = TransferStep.Target)
            TransferStep.Target -> if (s.targetKey != null) {
                _state.value = s.copy(step = TransferStep.Summary)
                loadDraft()
            }
            else -> Unit
        }
    }

    /** From the target step: choose the source again. */
    fun changeSource() = _state.update { it.copy(step = TransferStep.Source, firstStep = TransferStep.Source) }

    /** Back inside the flow; false = close the flow. Busy steps stay (true). */
    fun back(): Boolean {
        val s = _state.value
        return when (s.step) {
            TransferStep.Loading -> false
            TransferStep.Matching, TransferStep.Copying -> true
            TransferStep.Done -> {
                finish()
                true
            }
            TransferStep.Failed -> false
            else -> {
                if (s.step == s.firstStep) return false
                val previous = when (s.step) {
                    TransferStep.Target -> TransferStep.Source
                    TransferStep.Summary -> TransferStep.Target
                    TransferStep.Review -> TransferStep.Summary
                    else -> s.firstStep
                }
                job?.cancel()
                _state.value = s.copy(step = previous, draftLoading = false)
                true
            }
        }
    }

    private fun loadDraft() {
        val s = _state.value
        val source = s.source ?: return
        val targetId = s.target?.account?.localProfileId ?: return
        job?.cancel()
        _state.value = s.copy(draft = null, draftLoading = true)
        job = scope.launch {
            try {
                val draft = ops.planTransfer(source, targetId)
                _state.update { if (it.step == TransferStep.Summary) it.copy(draft = draft, draftLoading = false) else it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _state.update { it.copy(draftLoading = false, step = TransferStep.Failed, failure = TransferFailure.ReadFailed) }
            }
        }
    }

    /** The summary's key: match (when needed) or copy straight away. */
    fun start() {
        val s = _state.value
        val draft = s.draft ?: return
        if (s.step != TransferStep.Summary || s.remainingItems == 0) return
        if (!s.needsMatching) {
            copy(draft, draft.reusedTracks, draft.reusedAlbums)
            return
        }
        val targetId = s.target?.account?.localProfileId ?: return
        val total = draft.tracksToMatch.size + draft.albumsToMatch.size
        _state.value = s.copy(step = TransferStep.Matching, progressDone = 0, progressTotal = total)
        job = scope.launch {
            val catalog = if (total > 0) ops.catalogFor(targetId) else null
            try {
                if (total > 0 && catalog == null) {
                    _state.update { if (it.step == TransferStep.Matching) it.copy(step = TransferStep.Failed, failure = TransferFailure.TargetUnreachable) else it }
                    return@launch
                }
                val (tracks, albums) = TransferMatching.match(draft, catalog) { done, all ->
                    _state.update { if (it.step == TransferStep.Matching) it.copy(progressDone = done, progressTotal = all) else it }
                }
                _state.update {
                    if (it.step != TransferStep.Matching) it else it.copy(step = TransferStep.Review, tracks = tracks, albums = albums, rows = TransferMatching.reviewRows(tracks))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _state.update { it.copy(step = TransferStep.Failed, failure = TransferFailure.TargetUnreachable) }
            } finally {
                catalog?.close()
            }
        }
    }

    /** Matching or the review dropped: nothing was written. */
    fun cancel() {
        val s = _state.value
        if (s.step == TransferStep.Copying || s.step == TransferStep.Done) return
        job?.cancel()
        onFinished(null)
    }

    fun setChecked(position: Int, checked: Boolean) = updateRows { rows ->
        rows.map { if (it.position == position && it.checkable) it.copy(checked = checked) else it }
    }

    /** Picking a candidate is consent: the row is checked. */
    fun choose(position: Int, index: Int) = updateRows { rows ->
        rows.map { if (it.position == position && index in it.candidates.indices) it.copy(chosen = index, checked = true) else it }
    }

    private fun updateRows(change: (List<ReviewRow>) -> List<ReviewRow>) =
        _state.update { if (it.step == TransferStep.Review) it.copy(rows = change(it.rows)) else it }

    /** The review's key. */
    fun copyReviewed() {
        val s = _state.value
        val draft = s.draft ?: return
        if (s.step != TransferStep.Review || !s.canCopyReviewed) return
        copy(draft, TransferMatching.trackPicks(s.tracks, s.rows), TransferMatching.albumPicks(s.albums, draft))
    }

    private fun copy(draft: TransferDraft, tracks: List<com.gpo.yoin.shared.portability.memories.TrackPick>, albums: List<com.gpo.yoin.shared.portability.memories.AlbumPick>) {
        _state.update { it.copy(step = TransferStep.Copying) }
        job = scope.launch {
            // Once copying starts it finishes, sheet or not.
            val result = withContext(NonCancellable) {
                try {
                    ops.runTransfer(draft, tracks, albums)
                } catch (_: Exception) {
                    null
                }
            }
            _state.update {
                if (result == null) it.copy(step = TransferStep.Failed, failure = TransferFailure.RunFailed) else it.copy(step = TransferStep.Done, result = result)
            }
        }
    }

    fun setRemoveCard(remove: Boolean) = _state.update { if (it.source?.account?.localProfileId != null) it.copy(removeCard = remove) else it }

    /** The done page's "Remove original cloud data", after its confirm. */
    fun cleanSource(): Job? {
        val s = _state.value
        val source = s.source ?: return null
        val scopeId = source.account.scope
        if (s.cleaned || s.cleaning || !BackupFormat.isSyncScope(scopeId)) return null
        _state.update { it.copy(cleaning = true) }
        return scope.launch {
            val ok = try {
                ops.removeFromCloud(scopeId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            _state.update { it.copy(cleaning = false, cleaned = it.cleaned || ok) }
            onMessage(ok, source.account.displayName)
        }
    }

    /** Done: remove the source's card if asked, then close. Runs once, however often Done or Esc is pressed. */
    fun finish() {
        val s = _state.value
        if (s.finishing) return
        _state.value = s.copy(finishing = true)
        val source = s.source
        val profileId = source?.account?.localProfileId
        val removed = if (s.step == TransferStep.Done && s.removeCard && profileId != null) runCatching { ops.removeAccountCard(profileId) }.isSuccess else false
        val name = source?.account?.displayName.orEmpty()
        onFinished(
            when {
                s.step != TransferStep.Done -> null
                removed -> TransferFinish.CardRemoved(name)
                else -> TransferFinish.Copied(name)
            },
        )
    }
}
