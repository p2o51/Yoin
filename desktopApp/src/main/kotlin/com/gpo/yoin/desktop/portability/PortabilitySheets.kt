package com.gpo.yoin.desktop.portability

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.res.*
import com.gpo.yoin.desktop.shell.RoundKey
import com.gpo.yoin.desktop.shell.YoinButton
import com.gpo.yoin.desktop.shell.YoinOutlinedButton
import com.gpo.yoin.desktop.shell.handCursor
import com.gpo.yoin.shared.portability.BackupFormat
import com.gpo.yoin.shared.portability.ImportAccountPlan
import com.gpo.yoin.shared.portability.ImportCounts
import com.gpo.yoin.shared.portability.ImportTarget
import com.gpo.yoin.shared.portability.memories.MatchStatus
import com.gpo.yoin.shared.portability.memories.TransferRules
import com.gpo.yoin.shared.sync.SyncKinds
import com.gpo.yoin.shared.transfer.ReviewRow
import com.gpo.yoin.shared.transfer.ReviewStatus
import com.gpo.yoin.shared.transfer.RestoreReview
import com.gpo.yoin.symbols.YoinSymbols
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

object PortabilityTags {
    const val SETTINGS_SECTION = "port.settings"
    const val EXPORT_ROW = "port.export"
    const val IMPORT_ROW = "port.import"
    const val TRANSFER_ROW = "port.transfer"
    const val BACKUP_SHEET = "port.backup"
    const val TRANSFER_SHEET = "port.transfer.sheet"
    const val CLOSE = "port.close"
    const val PRIMARY = "port.primary"
    const val SECONDARY = "port.secondary"
    const val STEP = "port.step"
    const val HEADLINE = "port.headline"
    const val CLEAN = "port.clean"
    const val REMOVE_CARD = "port.removeCard"
    fun account(key: String) = "port.account.$key"
    fun choice(scope: String, index: Int) = "port.choice.$scope.$index"
    fun row(position: Int) = "port.row.$position"
    fun candidate(position: Int, index: Int) = "port.candidate.$position.$index"
    fun filter(name: String) = "port.filter.$name"
}

// ---------------------------------------------------------------------------------------------------------- backup

/**
 * Download all data and Import from backup (Android `BackupPage`), as a sheet over Settings like Cloud sync's: what is
 * being written or read, the review of an import (where each account goes), and the outcome. Busy steps keep it open.
 */
@Composable
fun BackupSheet(app: YoinApp, flow: BackupFlow, maxHeight: Dp = 720.dp) {
    val state by flow.state.collectAsState()
    val title = when (state) {
        is BackupStep.Exporting, is BackupStep.Exported, is BackupStep.ExportFailed ->
            stringResource(if (app.portability.cloudSyncOn) Res.string.port_export_title else Res.string.port_export_title_local)
        else -> stringResource(Res.string.port_import_title)
    }
    val icon = when (state) {
        is BackupStep.Exporting, is BackupStep.Exported, is BackupStep.ExportFailed -> YoinSymbols.Download
        else -> YoinSymbols.Folder
    }
    SheetFrame(
        title = title,
        icon = icon,
        tag = PortabilityTags.BACKUP_SHEET,
        maxHeight = maxHeight,
        onClose = if (flow.busy) null else ({ app.overlay = null }),
        footer = backupFooter(app, flow, state),
    ) {
        when (val s = state) {
            BackupStep.Idle -> Busy()
            is BackupStep.Exporting -> {
                Headline(stringResource(Res.string.port_export_running), stringResource(if (s.fromCloud) Res.string.port_export_running_summary else Res.string.port_export_running_summary_local))
                Busy()
            }
            is BackupStep.Exported -> ExportedContent(s)
            is BackupStep.ExportFailed -> Outcome(YoinSymbols.Close, stringResource(Res.string.port_export_failed), stringResource(Res.string.port_export_failed_summary), failed = true)
            is BackupStep.Reading -> {
                Headline(stringResource(Res.string.port_import_reading), s.fileName)
                Busy()
            }
            is BackupStep.ReadFailed -> Outcome(
                YoinSymbols.Close,
                stringResource(
                    when (s.reason) {
                        BackupReadFailure.NotABackup -> Res.string.port_read_not_backup
                        BackupReadFailure.TooNew -> Res.string.port_read_too_new
                        BackupReadFailure.Checksum -> Res.string.port_read_checksum
                        BackupReadFailure.Unreadable -> Res.string.port_read_failed
                    },
                ),
                s.fileName,
                failed = true,
            )
            is BackupStep.Review -> ImportReview(s, flow)
            is BackupStep.Importing -> {
                Headline(stringResource(Res.string.port_import_running), mergeTarget(s.review.intoCloud))
                Busy()
            }
            is BackupStep.Imported -> ImportedContent(s)
            is BackupStep.ImportFailed -> Outcome(YoinSymbols.Close, stringResource(Res.string.port_import_failed), stringResource(Res.string.port_import_failed_summary), failed = true)
        }
    }
}

@Composable
private fun backupFooter(app: YoinApp, flow: BackupFlow, state: BackupStep): (@Composable RowScope.() -> Unit)? = when (state) {
    is BackupStep.Review -> {
        { Primary(stringResource(Res.string.port_import_confirm), enabled = state.canImport) { flow.confirmImport() } }
    }
    is BackupStep.Exported, is BackupStep.ExportFailed, is BackupStep.ReadFailed, is BackupStep.Imported, is BackupStep.ImportFailed -> {
        { Primary(stringResource(Res.string.port_done)) { app.overlay = null } }
    }
    else -> null
}

@Composable
private fun mergeTarget(intoCloud: Boolean): String =
    stringResource(Res.string.port_import_merge_into, stringResource(if (intoCloud) Res.string.port_google_drive else Res.string.port_import_this_device_inline))

@Composable
private fun ColumnScope.ExportedContent(state: BackupStep.Exported) {
    val manifest = state.summary.manifest
    val items = manifest.accounts.sumOf { a -> a.counts.values.sum() } + manifest.globalCounts.values.sum()
    Outcome(
        YoinSymbols.DownloadDone,
        stringResource(Res.string.port_export_saved),
        state.file.fileName.toString(),
        meta = listOfNotNull(
            state.bytes?.let(::sizeText),
            pluralStringResource(Res.plurals.port_count_accounts, manifest.accounts.size, manifest.accounts.size),
            pluralStringResource(Res.plurals.port_count_items, items, items),
        ).joinToString(" · "),
    )
    Group(stringResource(Res.string.port_export_contents)) {
        TreeRow(BackupFormat.MANIFEST_PATH, stringResource(Res.string.port_export_manifest), 0)
        TreeRow(BackupFormat.SNAPSHOT_PATH, stringResource(Res.string.port_export_data), 0)
        TreeRow(BackupFormat.READABLE_DIR, stringResource(Res.string.port_export_readable), 0, folder = true)
        manifest.accounts.mapNotNull { it.readableDir }.distinct().forEach { dir ->
            TreeRow(dir.removePrefix(BackupFormat.READABLE_DIR).trimEnd('/') + "/", null, 1, folder = true)
        }
    }
    Group(stringResource(Res.string.port_export_about)) {
        Line(YoinSymbols.CheckCircle, stringResource(Res.string.port_export_lossless), stringResource(Res.string.port_export_lossless_summary))
        Line(YoinSymbols.Article, stringResource(Res.string.port_export_offline), stringResource(Res.string.port_export_offline_summary))
        Line(YoinSymbols.Lock, stringResource(Res.string.port_export_private), stringResource(Res.string.port_export_private_summary))
    }
    if (state.summary.readFailures.isNotEmpty()) {
        Note(YoinSymbols.Info, stringResource(Res.string.port_export_read_failures, kindLabels(state.summary.readFailures)))
    }
}

/** "12.3 MB" / "840 KB" (a backup's size). */
internal fun sizeText(bytes: Long): String = when {
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "%d KB".format(bytes / 1_000)
    else -> "$bytes B"
}

@Composable
private fun TreeRow(name: String, note: String?, depth: Int, folder: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(start = 14.dp + 24.dp * depth, end = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (folder) YoinSymbols.Folder else YoinSymbols.Article, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(name, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurface)
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** Kinds as the person knows them ("Notes, Ratings"). */
@Composable
private fun kindLabels(kinds: Collection<String>): String = kinds.map { kind ->
    when (kind) {
        SyncKinds.SONG_NOTE, SyncKinds.ALBUM_NOTE -> Res.string.port_kind_notes
        SyncKinds.TRACK_RATING, SyncKinds.ALBUM_RATING -> Res.string.port_kind_ratings
        SyncKinds.ALBUM_REVIEW -> Res.string.port_kind_reviews
        SyncKinds.MEMORY_TITLE, SyncKinds.ALBUM_TITLE, SyncKinds.MEMORY_COPY -> Res.string.port_kind_titles
        else -> Res.string.port_kind_other
    }
}.distinct().map { stringResource(it) }.joinToString(", ")

@Composable
private fun ColumnScope.ImportReview(state: BackupStep.Review, flow: BackupFlow) {
    val manifest = state.plan.backup.manifest
    Headline(stringResource(Res.string.port_import_review), state.fileName)
    Group(stringResource(Res.string.port_import_info)) {
        Line(
            YoinSymbols.History,
            DateTimeFormatter.ofLocalizedDateTime(FormatStyle.LONG, FormatStyle.SHORT).format(Instant.ofEpochMilli(manifest.exportedAt).atZone(ZoneId.systemDefault())),
            stringResource(Res.string.port_import_exported),
        )
        Line(
            YoinSymbols.Cloud,
            stringResource(
                when (manifest.source.location) {
                    BackupFormat.LOCATION_GOOGLE_DRIVE -> Res.string.port_google_drive
                    BackupFormat.LOCATION_ICLOUD -> Res.string.port_icloud
                    else -> Res.string.port_import_this_device
                },
            ),
            manifest.source.deviceName,
        )
        Line(YoinSymbols.CheckCircle, stringResource(Res.string.port_import_verified), stringResource(Res.string.port_import_verified_summary))
    }
    Group(mergeTarget(state.intoCloud)) {
        state.plan.accounts.forEach { account ->
            ImportAccountRow(account, state.choices[account.account.scope] ?: account.target) { flow.choose(account.account.scope, it) }
        }
        if (state.plan.globalCounts.values.sum() > 0) {
            val c = state.plan.globalCounts
            Line(
                YoinSymbols.Library,
                stringResource(Res.string.port_import_global),
                listOf(
                    pluralStringResource(Res.plurals.port_count_backups, c[SyncKinds.PLAYLIST_BACKUP] ?: 0, c[SyncKinds.PLAYLIST_BACKUP] ?: 0),
                    pluralStringResource(Res.plurals.port_count_translations, c[SyncKinds.LYRICS_TRANSLATION] ?: 0, c[SyncKinds.LYRICS_TRANSLATION] ?: 0),
                    pluralStringResource(Res.plurals.port_count_about, c[SyncKinds.SONG_ABOUT] ?: 0, c[SyncKinds.SONG_ABOUT] ?: 0),
                ).joinToString(" · "),
            )
        }
    }
    Group(stringResource(Res.string.port_import_rules)) {
        Line(YoinSymbols.Note, stringResource(Res.string.port_import_rule_add), stringResource(Res.string.port_import_rule_add_summary))
        Line(YoinSymbols.Star, stringResource(Res.string.port_import_rule_rating), stringResource(Res.string.port_import_rule_rating_summary))
        Line(YoinSymbols.Reviews, stringResource(Res.string.port_import_rule_review), stringResource(Res.string.port_import_rule_review_summary))
    }
}

/** An account's live counts in a backup (Android `accountCountGroups`), "3 notes · 1 song rating". */
@Composable
private fun accountCounts(counts: Map<String, Int>): String {
    val notes = (counts[SyncKinds.SONG_NOTE] ?: 0) + (counts[SyncKinds.ALBUM_NOTE] ?: 0)
    val albums = maxOf(counts[SyncKinds.ALBUM_RATING] ?: 0, counts[SyncKinds.ALBUM_REVIEW] ?: 0)
    val songs = counts[SyncKinds.TRACK_RATING] ?: 0
    val titles = (counts[SyncKinds.MEMORY_TITLE] ?: 0) + (counts[SyncKinds.ALBUM_TITLE] ?: 0)
    return scopeCounts(ScopeCounts(notes, albums, songs, titles))
}

/** "3 notes · 2 album ratings & reviews" (Android `scopeStatGroups`): the kinds that have any; empty when none. */
@Composable
internal fun scopeCounts(c: ScopeCounts): String = listOfNotNull(
    c.notes.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.port_count_notes, it, it) },
    c.albums.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.port_count_albums, it, it) },
    c.songRatings.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.port_count_song_ratings, it, it) },
    c.titles.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.port_count_titles, it, it) },
).joinToString(" · ")

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ImportAccountRow(plan: ImportAccountPlan, choice: ImportTarget, onChoose: (ImportTarget) -> Unit) {
    val account = plan.account
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp).testTag(PortabilityTags.account(account.scope)), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(providerIcon(account.provider), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(account.displayName, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                val line = listOfNotNull(serviceName(account.provider), account.hint).distinct().joinToString(" · ")
                if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val counts = accountCounts(plan.counts)
                Text(counts.ifEmpty { stringResource(Res.string.port_no_data) }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (counts.isEmpty()) 0.6f else 1f))
                Text(
                    when {
                        plan.sameAccount && choice != ImportTarget.Skip -> stringResource(Res.string.port_import_same_account)
                        choice == ImportTarget.CloudOnly -> stringResource(Res.string.port_import_cloud_only_note)
                        else -> stringResource(Res.string.port_import_choose)
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
        }
        FlowRow(Modifier.padding(start = 32.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            plan.targetOptions().forEachIndexed { i, option ->
                Box(Modifier.testTag(PortabilityTags.choice(account.scope, i))) {
                    com.gpo.yoin.desktop.shell.Chip(
                        when (option) {
                            is ImportTarget.IntoProfile -> stringResource(Res.string.port_import_into_profile, plan.options.firstOrNull { it.localProfileId == option.localProfileId }?.displayName.orEmpty())
                            ImportTarget.CloudOnly -> stringResource(Res.string.port_import_keep_cloud)
                            ImportTarget.Skip -> stringResource(Res.string.port_import_skip)
                        },
                        option == choice,
                    ) { onChoose(option) }
                }
            }
        }
        if (plan.wasPurged) {
            Text(stringResource(Res.string.port_import_purged_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 32.dp))
        }
    }
}

@Composable
private fun ColumnScope.ImportedContent(state: BackupStep.Imported) {
    val result = state.result
    val all = result.byScope.values.fold(result.global) { acc: ImportCounts, c -> acc + c }
    val written = all.written + all.keptBoth
    val skipped = all.unchanged + all.keptLocal + all.tombstones + all.skipped
    val c = MaterialTheme.colorScheme
    Outcome(
        YoinSymbols.Check,
        stringResource(Res.string.port_import_done),
        if (state.review.intoCloud) stringResource(Res.string.port_import_done_summary, stringResource(Res.string.port_google_drive)) else stringResource(Res.string.port_import_done_summary_local),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            CountTile(written, stringResource(Res.string.port_import_written), c.primaryContainer, c.onPrimaryContainer)
            CountTile(skipped, stringResource(Res.string.port_import_skipped), c.surfaceContainerHighest, c.onSurface)
            if (result.cloudOnlyMerged > 0) CountTile(result.cloudOnlyMerged, stringResource(Res.string.port_import_cloud), c.surfaceContainerHighest, c.onSurface)
        }
    }
    val failed = all.failedKinds
    val refused = result.cloudOnlyRefused.map { scope -> state.review.plan.accounts.firstOrNull { it.account.scope == scope }?.account?.displayName ?: scope }
    if (failed.isNotEmpty()) Note(YoinSymbols.Error, stringResource(Res.string.port_import_failed_kinds, kindLabels(failed)))
    if (refused.isNotEmpty()) Note(YoinSymbols.Info, stringResource(Res.string.port_import_refused, refused.joinToString(", ")))
}

// -------------------------------------------------------------------------------------------------------- transfer

/**
 * Transfer Memories (Android `TransferFlow`): source → target → summary → matching → review → copy → done, one step at
 * a time with the step bar; Cancel (confirmed) drops matching or the review; the copy can't be stopped.
 */
@Composable
fun TransferSheet(app: YoinApp, flow: TransferFlow, maxHeight: Dp = 720.dp) {
    val state by flow.state.collectAsState()
    var confirmCancel by remember { mutableStateOf(false) }
    var confirmClean by remember { mutableStateOf(false) }
    val sourceName = state.source?.account?.displayName.orEmpty()
    val targetName = state.target?.account?.displayName.orEmpty()
    val closeable = !state.busy
    SheetFrame(
        title = stringResource(Res.string.port_xfer_title),
        icon = YoinSymbols.Forward,
        tag = PortabilityTags.TRANSFER_SHEET,
        maxHeight = maxHeight,
        onClose = if (!closeable) null else ({ if (state.step == TransferStep.Done) flow.finish() else flow.cancel() }),
        onBack = if (state.step != state.firstStep && state.step in BACKABLE) ({ flow.back() }) else null,
        footer = transferFooter(state, flow, onCancel = { confirmCancel = true }),
    ) {
        if (state.step !in setOf(TransferStep.Done, TransferStep.Failed, TransferStep.Loading)) StepBar(state)
        when (state.step) {
            TransferStep.Loading -> Busy()
            TransferStep.Source -> SourceStep(state, flow)
            TransferStep.Target -> TargetStep(state, flow)
            TransferStep.Summary -> SummaryStep(state)
            TransferStep.Matching -> {
                Headline(stringResource(Res.string.port_xfer_matching_on, serviceName(state.target?.account?.provider) ?: targetName), stringResource(Res.string.port_xfer_progress, state.progressDone, state.progressTotal))
                Progress(if (state.progressTotal > 0) state.progressDone.toFloat() / state.progressTotal else 0f)
            }
            TransferStep.Review -> ReviewStep(state, flow)
            TransferStep.Copying -> {
                Headline(stringResource(Res.string.port_xfer_copying, targetName), null)
                Busy()
            }
            TransferStep.Done -> DoneStep(state, flow, onClean = { confirmClean = true })
            TransferStep.Failed -> Outcome(
                YoinSymbols.Close,
                when (state.failure) {
                    TransferFailure.ReadFailed -> stringResource(Res.string.port_xfer_read_failed, sourceName)
                    TransferFailure.TargetUnreachable -> stringResource(Res.string.port_xfer_target_unreachable, targetName)
                    else -> stringResource(Res.string.port_xfer_run_failed)
                },
                null,
                failed = true,
            )
        }
    }
    val cancelTitle = stringResource(Res.string.port_xfer_cancel_title)
    val cancelBody = stringResource(Res.string.port_xfer_cancel_body)
    val cancelConfirm = stringResource(Res.string.port_xfer_cancel_confirm)
    val cancelKeep = stringResource(Res.string.port_xfer_cancel_keep)
    if (confirmCancel) {
        confirmCancel = false
        app.dialog = com.gpo.yoin.desktop.app.ConfirmSpec(
            title = cancelTitle, body = cancelBody, confirm = cancelConfirm, cancel = cancelKeep, icon = YoinSymbols.Close,
            onConfirm = { flow.cancel() },
        )
    }
    val cleanTitle = stringResource(Res.string.port_xfer_clean_title, sourceName)
    val cleanBody = stringResource(Res.string.port_xfer_clean_body, sourceName, state.source?.counts?.let { scopeCounts(it) }.orEmpty().ifEmpty { stringResource(Res.string.port_kind_other) }, targetName)
    val cleanNow = stringResource(Res.string.port_xfer_clean_now)
    val cleanLater = stringResource(Res.string.port_xfer_clean_later)
    if (confirmClean) {
        confirmClean = false
        app.dialog = com.gpo.yoin.desktop.app.ConfirmSpec(
            title = cleanTitle, body = cleanBody, confirm = cleanNow, cancel = cleanLater, icon = YoinSymbols.DeleteSweep, objectTitle = sourceName,
            onConfirm = { flow.cleanSource() },
        )
    }
}

private val BACKABLE = setOf(TransferStep.Target, TransferStep.Summary, TransferStep.Review)

@Composable
private fun transferFooter(state: TransferState, flow: TransferFlow, onCancel: () -> Unit): (@Composable RowScope.() -> Unit)? = when (state.step) {
    TransferStep.Source -> {
        { Primary(stringResource(Res.string.port_xfer_next), enabled = state.sourceKey != null) { flow.next() } }
    }
    TransferStep.Target -> {
        { Primary(stringResource(Res.string.port_xfer_next), enabled = state.targetKey != null) { flow.next() } }
    }
    TransferStep.Summary -> {
        {
            val ready = state.draft != null && !state.draftLoading
            if (ready && state.remainingItems == 0) {
                Primary(stringResource(Res.string.port_xfer_nothing_new), enabled = false) {}
            } else {
                Primary(
                    stringResource(if (state.needsMatching) Res.string.port_xfer_start_match else Res.string.port_xfer_start_copy),
                    enabled = ready,
                    badge = state.remainingItems.takeIf { ready },
                ) { flow.start() }
            }
        }
    }
    TransferStep.Matching -> {
        { Secondary(stringResource(Res.string.port_xfer_cancel), onCancel) }
    }
    TransferStep.Review -> {
        {
            Secondary(stringResource(Res.string.port_xfer_cancel), onCancel)
            Primary(stringResource(Res.string.port_xfer_start_copy), enabled = state.canCopyReviewed, badge = state.songsToCopy.takeIf { it > 0 }) { flow.copyReviewed() }
        }
    }
    TransferStep.Done -> {
        { Primary(stringResource(Res.string.port_done), enabled = !state.finishing) { flow.finish() } }
    }
    TransferStep.Failed -> {
        { Primary(stringResource(Res.string.port_done)) { flow.cancel() } }
    }
    else -> null
}

/** Progress segments and "Step n of m: name". */
@Composable
private fun StepBar(state: TransferState) {
    val index = state.stepIndex()
    val count = state.stepCount
    val names = buildList {
        add(Res.string.port_xfer_step_source)
        add(Res.string.port_xfer_step_target)
        add(Res.string.port_xfer_step_summary)
        if (count == 5) add(Res.string.port_xfer_step_review)
        add(Res.string.port_xfer_step_copy)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            repeat(count) { i ->
                val color by animateColorAsState(if (i <= index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, YoinMotion.defaultEffectsSpec())
                Box(Modifier.weight(1f).height(4.dp).background(color, CircleShape))
            }
        }
        Text(
            stringResource(Res.string.port_xfer_step, index + 1, count, stringResource(names[index.coerceIn(0, names.lastIndex)])),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag(PortabilityTags.STEP),
        )
    }
}

@Composable
private fun ColumnScope.SourceStep(state: TransferState, flow: TransferFlow) {
    Headline(stringResource(Res.string.port_xfer_head_source), null)
    Group(stringResource(Res.string.port_xfer_source_group)) {
        state.accounts.forEach { a -> AccountPick(a, state.sourceKey == a.key, onClick = { flow.pickSource(a.key) }) }
    }
}

@Composable
private fun ColumnScope.TargetStep(state: TransferState, flow: TransferFlow) {
    val source = state.source ?: return
    Headline(stringResource(Res.string.port_xfer_head_target), null)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .handCursor().clickable { flow.changeSource() }.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(providerIcon(source.account.provider), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(stringResource(Res.string.port_xfer_from, source.account.displayName), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            source.counts?.let { scopeCounts(it) }?.takeIf(String::isNotEmpty)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Text(stringResource(Res.string.port_xfer_change), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
    Group(stringResource(Res.string.port_xfer_target_group)) {
        state.targets.forEach { a -> AccountPick(a, state.targetKey == a.key, onClick = { flow.pickTarget(a.key) }, badge = transferKindOf(source.account, a.account)) }
        Line(YoinSymbols.Person, stringResource(Res.string.port_xfer_add_account_summary), null, muted = true)
    }
    if (state.targets.isEmpty()) Note(YoinSymbols.Info, stringResource(Res.string.port_xfer_no_targets))
    if (source.cloudOnly) Note(YoinSymbols.Info, stringResource(Res.string.port_xfer_cloud_note, source.account.displayName))
}

/** A radio row for an account: icon, name (Cloud only / the pair's badge), service line, counts. */
@Composable
private fun AccountPick(account: TransferSource, selected: Boolean, onClick: () -> Unit, badge: TransferKind? = null) {
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) c.secondaryContainer else Color.Transparent, YoinMotion.fastEffectsSpec())
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp).clip(RoundedCornerShape(14.dp)).background(bg)
            .handCursor().clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 10.dp).testTag(PortabilityTags.account(account.key)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(providerIcon(account.account.provider), null, Modifier.size(20.dp), tint = c.primary)
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(account.account.displayName, style = MaterialTheme.typography.bodyLarge, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                when {
                    account.cloudOnly -> Pill(stringResource(Res.string.port_cloud_only), c.surfaceContainerHigh, c.onSurfaceVariant)
                    badge != null -> when (badge) {
                        TransferKind.Direct -> Pill(stringResource(Res.string.port_xfer_badge_direct), c.primaryContainer, c.onPrimaryContainer)
                        TransferKind.Partial -> Pill(stringResource(Res.string.port_xfer_badge_partial), c.secondaryContainer, c.onSecondaryContainer)
                        TransferKind.Match -> Pill(stringResource(Res.string.port_xfer_badge_match), c.surfaceContainerHigh, c.onSurfaceVariant)
                    }
                }
            }
            val line = listOfNotNull(serviceName(account.account.provider), account.hint, account.fromDevice?.let { stringResource(Res.string.port_from_device, it) })
                .filter { !it.equals(account.account.displayName, ignoreCase = true) }.distinct().joinToString(" · ")
            if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            account.counts?.let { counts ->
                val text = scopeCounts(counts)
                Text(text.ifEmpty { stringResource(Res.string.port_no_data) }, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant.copy(alpha = if (text.isEmpty()) 0.6f else 1f))
            }
        }
        RadioDot(selected)
    }
}

@Composable
private fun RadioDot(selected: Boolean) {
    val c = MaterialTheme.colorScheme
    val ring by animateColorAsState(if (selected) c.primary else c.outline, YoinMotion.fastEffectsSpec())
    Box(
        Modifier.padding(start = 8.dp).size(20.dp).background(ring, CircleShape).padding(2.dp)
            .background(if (selected) c.secondaryContainer else c.surfaceContainerHighest, CircleShape).padding(4.dp)
            .background(if (selected) c.primary else Color.Transparent, CircleShape),
    )
}

@Composable
private fun Pill(text: String, container: Color, content: Color) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = content, maxLines = 1,
        modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(container).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun ColumnScope.SummaryStep(state: TransferState) {
    val source = state.source ?: return
    val target = state.target ?: return
    Headline(stringResource(Res.string.port_xfer_summary_title), null)
    val draft = state.draft
    if (draft == null) {
        Busy()
        return
    }
    val items = draft.items
    val kind = when {
        !state.needsMatching -> TransferKind.Direct
        state.directSongs > 0 -> TransferKind.Partial
        else -> TransferKind.Match
    }
    PairCard(source, target)
    if (draft.previouslyCopied > 0) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.secondaryContainer).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(YoinSymbols.History, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Column(Modifier.padding(start = 12.dp)) {
                Text(stringResource(Res.string.port_xfer_skip_title, "%,d".format(draft.previouslyCopied)), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                Text(stringResource(if (state.remainingItems > 0) Res.string.port_xfer_skip_some else Res.string.port_xfer_skip_all), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
    }
    Group(stringResource(Res.string.port_xfer_what), trailing = stringResource(Res.string.port_xfer_total, "%,d".format(state.totalItems))) {
        CountRow(YoinSymbols.Note, stringResource(Res.string.port_xfer_row_notes), items.songNotes.size + items.albumNotes.size, Res.plurals.port_unit_count)
        CountRow(YoinSymbols.Star, stringResource(Res.string.port_xfer_row_song_ratings), items.trackRatings.size, Res.plurals.port_unit_count)
        CountRow(YoinSymbols.Reviews, stringResource(Res.string.port_xfer_row_albums), (items.albumRatings.map { it.album } + items.albumReviews.map { it.album }).toSet().size, Res.plurals.port_unit_count)
        CountRow(YoinSymbols.Edit, stringResource(Res.string.port_xfer_row_custom_titles), items.albumTitles.size, Res.plurals.port_unit_titles)
        CountRow(YoinSymbols.Sparkle, stringResource(Res.string.port_xfer_row_ai_titles), maxOf(items.memoryTitles.size, items.memoryCopies.size), Res.plurals.port_unit_titles)
        CountRow(YoinSymbols.Album, stringResource(Res.string.port_xfer_row_links), items.tracks.size, Res.plurals.port_unit_songs, stringResource(Res.string.port_xfer_row_links_summary))
    }
    Group(stringResource(Res.string.port_xfer_matching)) {
        when (kind) {
            TransferKind.Direct -> Line(YoinSymbols.CheckCircle, stringResource(Res.string.port_xfer_method_direct), stringResource(Res.string.port_xfer_method_direct_summary, serviceName(source.account.provider) ?: source.account.displayName))
            TransferKind.Partial -> Line(
                YoinSymbols.CheckCircle,
                stringResource(Res.string.port_xfer_method_partial),
                stringResource(Res.string.port_xfer_direct_songs, "%,d".format(state.directSongs)) + " · " +
                    stringResource(Res.string.port_xfer_match_songs, "%,d".format(draft.tracksToMatch.size)) + "\n" + stringResource(Res.string.port_xfer_method_partial_summary),
            )
            TransferKind.Match -> Line(YoinSymbols.Search, stringResource(Res.string.port_xfer_method_match), stringResource(Res.string.port_xfer_method_match_summary, source.account.displayName))
        }
    }
    Group(stringResource(Res.string.port_xfer_duplicates)) {
        Line(YoinSymbols.Note, stringResource(Res.string.port_xfer_dup_notes), stringResource(Res.string.port_xfer_dup_notes_summary))
        Line(YoinSymbols.Star, stringResource(Res.string.port_xfer_dup_ratings), null)
        Line(YoinSymbols.Reviews, stringResource(Res.string.port_xfer_dup_reviews), stringResource(Res.string.port_xfer_dup_reviews_summary, source.account.displayName))
    }
    Note(YoinSymbols.Info, stringResource(Res.string.port_xfer_copy_only, source.account.displayName))
}

@Composable
private fun CountRow(icon: ImageVector, title: String, count: Int, unit: PluralStringResource, summary: String? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            summary?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Text(pluralStringResource(unit, count, count), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PairCard(source: TransferSource, target: TransferSource) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 14.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PairSide(source, Modifier.weight(1f))
        Icon(YoinSymbols.Forward, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
        PairSide(target, Modifier.weight(1f))
    }
}

@Composable
private fun PairSide(account: TransferSource, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(providerIcon(account.account.provider), null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Text(account.account.displayName, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
        val service = serviceName(account.account.provider)
        val subtitle = when {
            account.cloudOnly -> stringResource(Res.string.port_cloud_only)
            account.hint != null -> account.hint
            service != null && account.account.displayName.equals(service, ignoreCase = true) -> null
            else -> service
        }
        subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
    }
}

private enum class ReviewFilter { All, ToCheck, NotFound }

@Composable
private fun ColumnScope.ReviewStep(state: TransferState, flow: TransferFlow) {
    val source = state.source ?: return
    val target = state.target ?: return
    var filter by remember { mutableStateOf(ReviewFilter.All) }
    val rows = state.rows
    val summary = RestoreReview.summary(rows)
    val shown = when (filter) {
        ReviewFilter.All -> rows
        ReviewFilter.ToCheck -> rows.filter { it.status == ReviewStatus.Uncertain }
        ReviewFilter.NotFound -> rows.filter { it.status == ReviewStatus.NotFound }
    }
    Headline(
        target.account.displayName,
        if (state.directSongs > 0 && source.account.provider == target.account.provider) {
            stringResource(Res.string.port_xfer_review_partial_lead, state.directSongs, rows.size)
        } else {
            stringResource(Res.string.port_xfer_review_lead, source.account.displayName, rows.size, serviceName(target.account.provider) ?: target.account.displayName)
        },
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            ReviewFilter.All to (stringResource(Res.string.port_xfer_filter_all) to rows.size),
            ReviewFilter.ToCheck to (stringResource(Res.string.port_xfer_filter_to_check) to summary.toCheck),
            ReviewFilter.NotFound to (stringResource(Res.string.port_xfer_filter_not_found) to summary.notFound),
        ).forEach { (option, label) ->
            Box(Modifier.testTag(PortabilityTags.filter(option.name))) {
                com.gpo.yoin.desktop.shell.Chip("${label.first} ${label.second}", filter == option) { filter = option }
            }
        }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(vertical = 4.dp)) {
        shown.forEach { row -> androidx.compose.runtime.key(row.position) { ReviewLine(row, state.tracks.getOrNull(row.position), flow) } }
    }
    if (state.albums.isNotEmpty()) {
        val matched = state.albums.count { it.status == MatchStatus.Matched || it.status == MatchStatus.Picked }
        Note(YoinSymbols.Album, stringResource(Res.string.port_xfer_albums_note, state.albums.size, matched, state.albums.size - matched, source.account.displayName))
    }
    Note(YoinSymbols.Info, stringResource(Res.string.port_xfer_left_note, source.account.displayName))
}

/** One song of the review: its mark, the song, what the target offers (candidates open under an unsure one). */
@Composable
private fun ReviewLine(row: ReviewRow, match: TransferTrackMatch?, flow: TransferFlow) {
    var open by remember(row.position) { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    val uncertain = row.status == ReviewStatus.Uncertain
    val notFound = row.status == ReviewStatus.NotFound
    val title = match?.sourceTrack?.title?.takeIf(String::isNotBlank) ?: stringResource(Res.string.port_unknown_song)
    val artist = match?.sourceTrack?.artist.orEmpty()
    Column(Modifier.fillMaxWidth().animateContentSize(YoinMotion.spatialSpring())) {
        Row(
            Modifier.fillMaxWidth().handCursor(!notFound).clickable(enabled = !notFound) { if (uncertain) open = !open else flow.setChecked(row.position, !row.checked) }
                .padding(horizontal = 14.dp, vertical = 8.dp).testTag(PortabilityTags.row(row.position)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CheckMark(row.checked, enabled = row.checkable, uncertain = uncertain) { flow.setChecked(row.position, !row.checked) }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = if (notFound) c.onSurfaceVariant else c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (artist.isNotBlank()) Text(artist, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (uncertain) {
                    Text(
                        if (row.checked) "→ ${row.choice?.title.orEmpty()}" else stringResource(Res.string.port_xfer_choose_match),
                        style = MaterialTheme.typography.bodySmall, color = c.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            when (row.status) {
                ReviewStatus.Matched, ReviewStatus.Picked -> (row.choice?.durationSec ?: match?.sourceTrack?.durationSec)?.let { s ->
                    Text("%d:%02d".format(s / 60, s % 60), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                }
                ReviewStatus.Uncertain -> Pill(stringResource(Res.string.port_xfer_filter_to_check), c.tertiaryContainer, c.onTertiaryContainer)
                ReviewStatus.NotFound -> Pill(stringResource(Res.string.port_xfer_stays), c.surfaceContainerHigh, c.onSurfaceVariant)
            }
        }
        if (uncertain && open) {
            Column(Modifier.padding(start = 46.dp, end = 14.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                row.candidates.forEachIndexed { i, candidate ->
                    val selected = row.checked && row.chosen == i
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (selected) c.secondaryContainer else c.surfaceContainerHigh)
                            .handCursor().clickable { flow.choose(row.position, i) }.padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag(PortabilityTags.candidate(row.position, i)),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(candidate.title.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(candidate.artist, candidate.album).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        candidate.durationSec?.let { s -> Text("%d:%02d".format(s / 60, s % 60), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CheckMark(checked: Boolean, enabled: Boolean, uncertain: Boolean = false, onToggle: () -> Unit) {
    val c = MaterialTheme.colorScheme
    // Android ReviewMark's fills (primary / tertiaryContainer when unsure / surfaceContainerHighest); unchecked also gets
    // the outline so it reads on the review card's lilac in light.
    val bg by animateColorAsState(
        when {
            checked -> c.primary
            uncertain -> c.tertiaryContainer
            enabled -> c.surfaceContainerHighest
            else -> c.surfaceContainer
        },
        YoinMotion.fastEffectsSpec(),
    )
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier.size(22.dp).clip(shape).background(bg)
            .then(if (checked) Modifier else Modifier.border(1.5.dp, if (enabled) c.outline else c.outlineVariant, shape))
            .handCursor(enabled).clickable(enabled = enabled, onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Icon(YoinSymbols.Check, null, Modifier.size(16.dp), tint = c.onPrimary)
    }
}

@Composable
private fun ColumnScope.DoneStep(state: TransferState, flow: TransferFlow, onClean: () -> Unit) {
    val result = state.result ?: return
    val source = state.source ?: return
    val target = state.target ?: return
    val c = MaterialTheme.colorScheme
    Outcome(
        YoinSymbols.Check,
        stringResource(Res.string.port_xfer_done_title, target.account.displayName),
        stringResource(Res.string.port_xfer_done_kept, source.account.displayName),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            CountTile(result.copied.total + result.updated.total, stringResource(Res.string.port_xfer_tile_copied), c.primaryContainer, c.onPrimaryContainer)
            CountTile(result.skippedPreviously + result.kept.total, stringResource(Res.string.port_xfer_tile_skipped), c.surfaceContainerHighest, c.onSurface)
            CountTile(result.unmatched.total, stringResource(Res.string.port_xfer_tile_left), c.surfaceContainerHighest, c.onSurface)
        }
    }
    val local = source.account.localProfileId != null
    val cleanable = state.cloudSyncOn && !state.cleaned && !state.cleaning && BackupFormat.isSyncScope(source.account.scope)
    if (local || cleanable) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surfaceContainerHighest).padding(vertical = 4.dp)) {
            if (local) {
                Row(
                    Modifier.fillMaxWidth().handCursor().clickable { flow.setRemoveCard(!state.removeCard) }.padding(horizontal = 14.dp, vertical = 8.dp).testTag(PortabilityTags.REMOVE_CARD),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(YoinSymbols.Person, null, Modifier.size(20.dp), tint = c.primary)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(stringResource(Res.string.port_xfer_remove_card), style = MaterialTheme.typography.bodyLarge, color = c.onSurface)
                        Text(stringResource(Res.string.port_xfer_remove_card_summary), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    }
                    Switch(checked = state.removeCard, onCheckedChange = { flow.setRemoveCard(it) }, modifier = Modifier.handCursor())
                }
            }
            if (cleanable) {
                Row(
                    Modifier.fillMaxWidth().handCursor().clickable(onClick = onClean).padding(horizontal = 14.dp, vertical = 8.dp).testTag(PortabilityTags.CLEAN),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(YoinSymbols.DeleteSweep, null, Modifier.size(20.dp), tint = c.error)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(stringResource(Res.string.port_xfer_clean), style = MaterialTheme.typography.bodyLarge, color = c.error)
                        Text(stringResource(Res.string.port_xfer_clean_summary, target.account.displayName, source.account.displayName), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    }
                    Icon(YoinSymbols.ChevronRight, null, Modifier.size(20.dp), tint = c.onSurfaceVariant)
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------ pieces

/** The sheet: icon, title, close key (absent while busy), Back (within a flow), the scrolling body, the footer keys. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SheetFrame(
    title: String,
    icon: ImageVector,
    tag: String,
    maxHeight: Dp,
    onClose: (() -> Unit)?,
    onBack: (() -> Unit)? = null,
    footer: (@Composable RowScope.() -> Unit)?,
    body: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 12.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (com.gpo.yoin.desktop.theme.LocalYoinDark.current) 0.55f else 0.45f)),
        modifier = Modifier.width(560.dp).heightIn(max = maxHeight).testTag(tag),
    ) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    RoundKey(YoinSymbols.Back, stringResource(Res.string.port_back), onBack, size = 40.dp)
                } else {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                        Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
                Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).padding(start = 14.dp))
                if (onClose != null) {
                    RoundKey(YoinSymbols.Close, stringResource(Res.string.port_close), onClose, keys = "Esc", modifier = Modifier.testTag(PortabilityTags.CLOSE))
                }
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).animateContentSize(YoinMotion.spatialSpring()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = body,
            )
            if (footer != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically, content = footer)
            }
        }
    }
}

@Composable
private fun Primary(text: String, enabled: Boolean = true, badge: Int? = null, onClick: () -> Unit) {
    YoinButton(onClick = onClick, enabled = enabled, modifier = Modifier.handCursor(enabled).testTag(PortabilityTags.PRIMARY)) {
        Text(text)
        if (badge != null) {
            Text(
                "%,d".format(badge), style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.2f)).padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
    }
}

@Composable
private fun Secondary(text: String, onClick: () -> Unit) {
    YoinOutlinedButton(onClick = onClick, modifier = Modifier.handCursor().testTag(PortabilityTags.SECONDARY)) { Text(text) }
}

@Composable
private fun Headline(text: String, lead: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.testTag(PortabilityTags.HEADLINE))
        lead?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Busy() {
    Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(48.dp)) }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Progress(fraction: Float) {
    LinearWavyProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp))
}

/** A step's outcome: a round icon, the title, the line under it, optional tiles. */
@Composable
private fun Outcome(icon: ImageVector, title: String, body: String?, failed: Boolean = false, meta: String? = null, extra: (@Composable ColumnScope.() -> Unit)? = null) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(if (failed) c.errorContainer else c.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (failed) c.onErrorContainer else c.onPrimaryContainer)
        }
        Spacer(Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), color = c.onSurface, modifier = Modifier.testTag(PortabilityTags.HEADLINE))
        body?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
        meta?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = c.onSurface) }
        extra?.invoke(this)
    }
}

@Composable
private fun RowScope.CountTile(count: Int, label: String, container: Color, content: Color) {
    Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(container).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text("%,d".format(count), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold), color = content)
        Text(label, style = MaterialTheme.typography.bodySmall, color = content)
    }
}

@Composable
private fun Group(title: String, trailing: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            trailing?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(vertical = 6.dp), content = content)
    }
}

@Composable
private fun Line(icon: ImageVector, title: String, summary: String?, muted: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, style = if (muted) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge, color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
            summary?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun Note(icon: ImageVector, text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 10.dp))
    }
}

/** A service's icon: Navidrome / Subsonic, Apple Music, Spotify (one glyph each for now: the note), else a person. */
private fun providerIcon(provider: String): ImageVector = when (provider) {
    TransferRules.PROVIDER_SUBSONIC, TransferRules.PROVIDER_APPLE_MUSIC, TransferRules.PROVIDER_SPOTIFY -> YoinSymbols.MusicNote
    else -> YoinSymbols.Person
}

/** A service's name for its provider ("Navidrome / Subsonic" is the Mac's word for Subsonic). */
private fun serviceName(provider: String?): String? = when (provider) {
    TransferRules.PROVIDER_SUBSONIC -> "Subsonic"
    TransferRules.PROVIDER_APPLE_MUSIC -> "Apple Music"
    TransferRules.PROVIDER_SPOTIFY -> "Spotify"
    else -> null
}
