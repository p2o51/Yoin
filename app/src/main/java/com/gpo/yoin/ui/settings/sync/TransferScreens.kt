package com.gpo.yoin.ui.settings.sync

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.transfer.ReviewRow
import com.gpo.yoin.data.transfer.ReviewStatus
import com.gpo.yoin.data.transfer.memories.LeftRecord
import com.gpo.yoin.shared.portability.BackupFormat
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.MetaFlow
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.settings.SettingsGroup
import com.gpo.yoin.ui.settings.SettingsItem
import com.gpo.yoin.ui.settings.SettingsRowMinHeight
import com.gpo.yoin.ui.settings.SettingsSegments
import com.gpo.yoin.ui.settings.backup.CandidateRow
import com.gpo.yoin.ui.settings.backup.ReviewMark
import com.gpo.yoin.ui.settings.backup.SongLines
import com.gpo.yoin.ui.settings.backup.StatusPill
import com.gpo.yoin.ui.settings.settingsSegmentShape
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.tips.demoTarget

/** What the flow's pages call back into ([TransferViewModel]). */
data class TransferActions(
    val pickSource: (String) -> Unit = {},
    val pickTarget: (String) -> Unit = {},
    val pickOthers: () -> Unit = {},
    val swap: () -> Unit = {},
    val start: () -> Unit = {},
    val stop: () -> Unit = {},
    val resume: () -> Unit = {},
    val chooseAgain: () -> Unit = {},
    val review: () -> Unit = {},
    val setChecked: (Int, Boolean) -> Unit = { _, _ -> },
    val choose: (Int, Int) -> Unit = { _, _ -> },
    val copyPicked: () -> Unit = {},
    val setRemoveCard: (Boolean) -> Unit = {},
    val clean: () -> Unit = {},
    val finish: () -> Unit = {},
    val addAccount: () -> Unit = {},
)

@Composable
internal fun TransferFlow(
    state: TransferUiState,
    onBack: () -> Unit,
    actions: TransferActions,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    var confirmClean by rememberSaveable { mutableStateOf(false) }
    SyncPage(
        barTitle = stringResource(R.string.settings_xfer_title),
        onBack = onBack,
        close = state.step != TransferStep.Review,
        snackbarHostState = snackbarHostState,
        footer = footerFor(state, actions),
    ) {
        AnimatedContent(
            targetState = state.step,
            transitionSpec = {
                val forward = targetState.ordinal >= initialState.ordinal
                (
                    YoinMotion.slideInHorizontally(role = YoinMotionRole.Standard) { if (forward) it / 8 else -it / 8 } +
                        YoinMotion.fadeIn(role = YoinMotionRole.Standard)
                    ) togetherWith (
                    YoinMotion.slideOutHorizontally(role = YoinMotionRole.Standard) { if (forward) -it / 8 else it / 8 } +
                        YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                    )
            },
            label = "transferStep",
        ) { step ->
            Column(modifier = Modifier.fillMaxWidth()) {
                when (step) {
                    TransferStep.Loading -> ProgressHero(progress = null)
                    TransferStep.Choose -> ChooseStep(state, actions)
                    TransferStep.Running -> RunningStep(state)
                    TransferStep.Stopped -> StoppedStep(state)
                    TransferStep.Done -> DoneStep(state, actions, onClean = { confirmClean = true })
                    TransferStep.Review -> ReviewStep(state, actions)
                }
            }
        }
    }
    val record = state.record
    if (confirmClean && record != null) {
        val haptics = rememberYoinHaptics()
        AlertDialog(
            onDismissRequest = { confirmClean = false },
            title = { Text(stringResource(R.string.settings_xfer_clean_title, record.source.name)) },
            text = {
                Text(
                    stringResource(R.string.settings_xfer_clean_body, record.source.name, countsSentence(state.source?.counts), record.target.name),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.performReject()
                        confirmClean = false
                        actions.clean()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.handPointer(),
                ) { Text(stringResource(R.string.settings_xfer_clean_now)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClean = false }, modifier = Modifier.handPointer()) {
                    Text(stringResource(R.string.settings_xfer_clean_later))
                }
            },
        )
    }
}

@Composable
private fun footerFor(state: TransferUiState, actions: TransferActions): (@Composable RowScope.() -> Unit)? = when (state.step) {
    TransferStep.Loading -> null
    TransferStep.Choose -> {
        {
            FlowButtons(
                primary = stringResource(R.string.settings_xfer_start),
                onPrimary = actions.start,
                primaryEnabled = state.canStart,
                secondary = if (state.paired && state.hasOthers) stringResource(R.string.settings_xfer_change) else null,
                onSecondary = actions.pickOthers,
            )
        }
    }
    TransferStep.Running -> if (state.run?.settling == true) {
        null
    } else {
        {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = actions.stop, modifier = Modifier.height(LocalFlowButtonHeight.current).handPointer()) {
                Text(stringResource(R.string.settings_xfer_stop))
            }
        }
    }
    TransferStep.Stopped -> {
        {
            FlowButtons(
                primary = stringResource(R.string.settings_xfer_resume),
                onPrimary = actions.resume,
                secondary = stringResource(R.string.settings_xfer_change),
                onSecondary = actions.chooseAgain,
            )
        }
    }
    TransferStep.Done -> {
        {
            FlowButtons(
                primary = stringResource(R.string.settings_sync_done),
                onPrimary = actions.finish,
                primaryEnabled = !state.finishing,
                secondary = if ((state.record?.notFound ?: 0) > 0) stringResource(R.string.settings_sync_try_again) else null,
                onSecondary = actions.resume,
            )
        }
    }
    TransferStep.Review -> {
        {
            FlowButtons(
                primary = stringResource(R.string.settings_xfer_start),
                onPrimary = actions.copyPicked,
                primaryEnabled = state.picked > 0,
                badge = state.picked.takeIf { it > 0 },
            )
        }
    }
}

/** The two accounts: as a pair when they are clear, else as two lists to pick from. */
@Composable
private fun ChooseStep(state: TransferUiState, actions: TransferActions) {
    val source = state.source
    val target = state.target
    Spacer(Modifier.height(8.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.paired && source != null && target != null) {
            PairCard(source, target, onSwap = actions.swap.takeIf { state.canSwap })
        } else {
            AccountLists(state, actions)
        }
        if (source != null) SyncNote(YoinSymbols.Info, stringResource(R.string.settings_xfer_copy_only, source.account.displayName))
    }
}

@Composable
private fun AccountLists(state: TransferUiState, actions: TransferActions) {
    Column(verticalArrangement = Arrangement.spacedBy(SyncGroupGap)) {
        SettingsGroup(title = stringResource(R.string.settings_xfer_source_group)) {
            state.accounts.forEach { account ->
                item(key = account.key, paintsOwnSegment = true) {
                    AccountPick(
                        account = account,
                        selected = state.sourceKey == account.key,
                        onClick = { actions.pickSource(account.key) },
                        modifier = Modifier.demoTarget("xferSource-${account.key}"),
                    )
                }
            }
        }
        SettingsGroup(title = stringResource(R.string.settings_xfer_target_group)) {
            state.targets.forEach { account ->
                item(key = account.key, paintsOwnSegment = true) {
                    AccountPick(
                        account = account,
                        selected = state.targetKey == account.key,
                        onClick = { actions.pickTarget(account.key) },
                        modifier = Modifier.demoTarget("xferTarget-${account.key}"),
                    )
                }
            }
            item(key = "add") {
                SettingsItem(
                    icon = YoinSymbols.PersonAdd,
                    title = stringResource(R.string.settings_xfer_add_account),
                    summary = stringResource(R.string.settings_xfer_add_account_summary),
                    onClick = actions.addAccount,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PairCard(source: TransferAccountUi, target: TransferAccountUi, onSwap: (() -> Unit)?) {
    val haptics = rememberYoinHaptics()
    SettingsSegments {
        item {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Level with the two accounts' marks, whatever is written under them.
                Row(verticalAlignment = Alignment.Top) {
                    PairSide(source, Modifier.weight(1f))
                    if (onSwap != null) {
                        FilledTonalIconButton(
                            onClick = {
                                haptics.performSegmentTick()
                                onSwap()
                            },
                            shapes = IconButtonDefaults.shapes(),
                            modifier = Modifier.padding(top = 2.dp).seamDissolve().handPointer(),
                        ) { Icon(YoinSymbols.Forward, contentDescription = stringResource(R.string.settings_xfer_swap)) }
                    } else {
                        Icon(YoinSymbols.Forward, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp).size(28.dp))
                    }
                    PairSide(target, Modifier.weight(1f))
                }
                val stats = source.counts?.let { scopeStatGroups(it) }.orEmpty()
                if (stats.isNotEmpty()) MetaFlow(groups = stats, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun PairSide(account: TransferAccountUi, modifier: Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AccountGlyph(account.account.provider, size = 52.dp)
        Text(
            account.account.displayName,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.seamFade(),
        )
        val service = serviceNameOf(account.account.provider)
        // No "Apple Music / Apple Music": the service only when the name doesn't already say it.
        val subtitle = when {
            account.cloudOnly -> stringResource(R.string.settings_sync_cloud_only)
            account.hint != null -> account.hint
            account.account.displayName.equals(service, ignoreCase = true) -> null
            else -> service
        }
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.seamFade(),
            )
        }
    }
}

/** A radio row for an account: glyph, name (仅在云端), service line and counts. */
@Composable
private fun AccountPick(
    account: TransferAccountUi,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    val container by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.secondaryContainer else com.gpo.yoin.ui.settings.settingsSurfaces().row,
        YoinMotion.effectsSpring(),
        label = "accountPick",
    )
    Surface(
        onClick = {
            haptics.performSegmentTick()
            onClick()
        },
        shape = com.gpo.yoin.ui.settings.LocalSettingsRowShape.current,
        color = container,
        modifier = modifier
            .fillMaxWidth()
            .semantics { role = Role.RadioButton }
            .handPointer(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = SettingsRowMinHeight)
                .padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AccountGlyph(account.account.provider)
            Column(modifier = Modifier.weight(1f).seamFade(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TitleWithPill(
                    title = account.account.displayName,
                    pill = if (account.cloudOnly) {
                        { SyncPill(stringResource(R.string.settings_sync_cloud_only)) }
                    } else {
                        null
                    },
                )
                val line = accountLineGroups(account.account.provider, account.account.displayName, account.hint, account.fromDevice)
                if (line.isNotEmpty()) MetaLine(groups = line, style = MaterialTheme.typography.bodyMedium)
                account.counts?.let { counts ->
                    val stats = scopeStatGroups(counts)
                    if (stats.isEmpty()) {
                        Text(
                            stringResource(R.string.settings_sync_no_data),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        )
                    } else {
                        MetaFlow(groups = stats, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            RadioDot(selected)
        }
    }
}

@Composable
private fun RadioDot(selected: Boolean) {
    val colors = MaterialTheme.colorScheme
    val ring by animateColorAsState(if (selected) colors.primary else colors.outline, YoinMotion.effectsSpring(), label = "radioRing")
    Box(
        modifier = Modifier
            .size(22.dp)
            .background(ring, CircleShape)
            .padding(2.dp)
            .background(if (selected) colors.secondaryContainer else colors.surfaceBright, CircleShape)
            .padding(4.dp)
            .background(if (selected) colors.primary else Color.Transparent, CircleShape),
    )
}

@Composable
private fun serviceNameOf(provider: String?): String =
    provider?.let(::identityOf)?.let { stringResource(it.nameRes) } ?: provider.orEmpty()

@Composable
private fun ServiceLine(provider: String, text: String) {
    // The glyph breaks up with the line; its words lift out of the dots and fade.
    Row(
        modifier = Modifier.seamDissolve(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AccountGlyph(provider)
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.seamFade(),
        )
    }
}

/** The run: how far it is, where to, and why it rests when it does. The page can be left. */
@Composable
private fun RunningStep(state: TransferUiState) {
    val run = state.run ?: return
    val record = run.record
    val known = record.total > 0 && !run.settling
    ProgressHero(
        progress = if (known) record.done.toFloat() / record.total else null,
        count = if (known) stringResource(R.string.settings_xfer_progress, record.done, record.total) else null,
        caption = { ServiceLine(record.target.provider, stringResource(R.string.settings_xfer_running, record.target.name)) },
        belowCaption = {
            if (!run.settling) {
                Text(
                    run.waiting?.let { waitingText(it, record.target.name) } ?: stringResource(R.string.settings_xfer_leave),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.seamFade(),
                )
            }
        },
    )
}

@Composable
private fun StoppedStep(state: TransferUiState) {
    val record = state.record ?: return
    OutcomeHero(
        icon = YoinSymbols.PauseFilled,
        title = stringResource(R.string.settings_xfer_stopped),
        body = stoppedText(record),
        extra = {
            if (record.total > 0) {
                Text(
                    stringResource(R.string.settings_xfer_progress, record.done, record.total),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.seamFade(),
                )
            }
        },
    )
}

/** What came of it: n transferred, m stay; the unsure ones open their review from here. */
@Composable
private fun DoneStep(state: TransferUiState, actions: TransferActions, onClean: () -> Unit) {
    val record = state.record ?: return
    Column(verticalArrangement = Arrangement.spacedBy(SyncGroupGap)) {
        OutcomeHero(icon = YoinSymbols.Check, title = doneTitle(record), body = doneBody(record))
        if (record.left.isNotEmpty()) {
            SettingsSegments {
                if (record.unsure > 0) {
                    item(key = "toCheck") {
                        SettingsItem(
                            icon = YoinSymbols.Search,
                            title = stringResource(R.string.playlist_restore_to_check),
                            summary = stringResource(R.string.settings_xfer_choose_match),
                            onClick = actions.review,
                            trailing = { LeftCount(record.unsure) },
                            modifier = Modifier.demoTarget("xferReview"),
                        )
                    }
                }
                if (record.notFound > 0) {
                    item(key = "notFound") {
                        SettingsItem(
                            icon = YoinSymbols.MusicNote,
                            title = stringResource(R.string.playlist_restore_not_found),
                            onClick = actions.review,
                            trailing = { LeftCount(record.notFound) },
                        )
                    }
                }
            }
        }
        val local = state.allMoved && record.source.profileId != null
        val cleanable = state.allMoved && state.cloudSyncOn && !state.cleaned && !state.cleaning &&
            BackupFormat.isSyncScope(record.source.scope)
        SettingsSegments {
            if (local) {
                item(key = "card") {
                    SettingsItem(
                        icon = YoinSymbols.Person,
                        title = stringResource(R.string.settings_xfer_remove_card),
                        summary = stringResource(R.string.settings_xfer_remove_card_summary),
                        onClick = { actions.setRemoveCard(!state.removeCard) },
                        trailing = {
                            Switch(checked = state.removeCard, onCheckedChange = { actions.setRemoveCard(it) }, modifier = Modifier.handPointer())
                        },
                    )
                }
            }
            if (cleanable) {
                item(key = "clean") {
                    SettingsItem(
                        icon = YoinSymbols.DeleteSweep,
                        title = stringResource(R.string.settings_xfer_clean),
                        summary = stringResource(R.string.settings_xfer_clean_summary, record.target.name, record.source.name),
                        onClick = onClean,
                        trailing = { Chevron() },
                    )
                }
            }
        }
    }
}

@Composable
private fun LeftCount(count: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetaLine(
            groups = listOf(stat(count, R.plurals.settings_sync_unit_count)),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.seamFade(),
        )
        Chevron()
    }
}

/** The songs and albums that stayed: the unsure ones with what the target offers, then what wasn't found. */
@Composable
private fun ReviewStep(state: TransferUiState, actions: TransferActions) {
    val record = state.record ?: return
    val haptics = rememberYoinHaptics()
    // Thousands may have stayed: rows come in portions.
    var limit by rememberSaveable { mutableStateOf(ReviewPortion) }
    val (unsure, missing) = state.rows.partition { it.status == ReviewStatus.Uncertain }
    val shownMissing = missing.take((limit - unsure.size).coerceAtLeast(0))

    @Composable
    fun rows(rows: List<ReviewRow>) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            rows.forEachIndexed { index, row ->
                val item = record.left.getOrNull(row.position) ?: return@forEachIndexed
                key(item.key) {
                    TransferReviewRow(
                        row = row,
                        item = item,
                        shapeIndex = index,
                        shapeCount = rows.size,
                        onCheck = { checked ->
                            haptics.performClick()
                            actions.setChecked(row.position, checked)
                        },
                        onChoose = { candidate ->
                            haptics.performClick()
                            actions.choose(row.position, candidate)
                        },
                    )
                }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(SyncGroupGap)) {
        if (unsure.isNotEmpty()) {
            LeftGroup(R.string.playlist_restore_to_check, unsure.size) { rows(unsure.take(limit)) }
        }
        if (shownMissing.isNotEmpty()) {
            LeftGroup(R.string.playlist_restore_not_found, missing.size) { rows(shownMissing) }
        }
        if (state.rows.size > limit) {
            TextButton(onClick = { limit += ReviewPortion }, modifier = Modifier.align(Alignment.CenterHorizontally).handPointer()) {
                Text(stringResource(R.string.settings_xfer_more))
            }
        }
    }
}

@Composable
private fun LeftGroup(title: Int, count: Int, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.seamFade(),
            )
            Text(
                formatCount(count),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.seamFade(),
            )
        }
        content()
    }
}

private const val ReviewPortion = 60

/** One song or album that stayed, as playlist restore draws its rows (mark, name, what the target offers). */
@Composable
private fun TransferReviewRow(
    row: ReviewRow,
    item: LeftRecord,
    shapeIndex: Int,
    shapeCount: Int,
    onCheck: (Boolean) -> Unit,
    onChoose: (Int) -> Unit,
) {
    var open by rememberSaveable(row.position) { mutableStateOf(false) }
    val uncertain = row.status == ReviewStatus.Uncertain
    val notFound = row.status == ReviewStatus.NotFound
    val title = item.title?.takeIf(String::isNotBlank) ?: stringResource(R.string.settings_sync_unknown_song)
    val artist = item.artist.orEmpty()
    Surface(
        shape = settingsSegmentShape(shapeIndex, shapeCount),
        color = com.gpo.yoin.ui.settings.settingsSurfaces().row,
        modifier = Modifier.fillMaxWidth().seamDissolve(),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 72.dp)
                    .handPointer(enabled = !notFound)
                    .clickable(enabled = !notFound) { if (uncertain) open = !open else onCheck(!row.checked) }
                    .padding(start = 12.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                ReviewMark(status = row.status, checked = row.checked, enabled = row.checkable, onToggle = { onCheck(!row.checked) })
                Column(modifier = Modifier.weight(1f).seamFade()) {
                    SongLines(title = title, artist = artist, dimmed = notFound)
                    if (uncertain) {
                        Text(
                            text = if (row.checked) "→ ${row.choice?.title.orEmpty()}" else stringResource(R.string.settings_xfer_choose_match), // i18n-allow: sample data or a symbol around data
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (item.album) {
                    StatusPill(
                        text = stringResource(R.string.library_kind_album),
                        container = MaterialTheme.colorScheme.surfaceContainerHighest,
                        content = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            AnimatedVisibility(
                visible = uncertain && open,
                enter = expandVertically(YoinMotion.spatialSpring(), expandFrom = Alignment.Top) + YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                exit = shrinkVertically(YoinMotion.spatialSpring(), shrinkTowards = Alignment.Top) + YoinMotion.fadeOut(role = YoinMotionRole.Standard),
            ) {
                Column(
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    row.candidates.forEachIndexed { index, candidate ->
                        CandidateRow(
                            candidate = candidate,
                            selected = row.checked && row.chosen == index,
                            enabled = true,
                            shape = settingsSegmentShape(index, row.candidates.size),
                            onClick = { onChoose(index) },
                        )
                    }
                }
            }
        }
    }
}
