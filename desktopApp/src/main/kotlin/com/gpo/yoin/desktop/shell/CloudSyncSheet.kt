package com.gpo.yoin.desktop.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.sync_read_only_win
import com.gpo.yoin.desktop.res.done
import com.gpo.yoin.desktop.res.sync_account_changed
import com.gpo.yoin.desktop.res.sync_account_duplicate
import com.gpo.yoin.desktop.res.sync_account_needs_identity
import com.gpo.yoin.desktop.res.sync_account_not_synced
import com.gpo.yoin.desktop.res.sync_account_reconnect
import com.gpo.yoin.desktop.res.sync_account_removed_from_cloud
import com.gpo.yoin.desktop.res.sync_account_syncing
import com.gpo.yoin.desktop.res.sync_benefit_notes
import com.gpo.yoin.desktop.res.sync_benefit_offline
import com.gpo.yoin.desktop.res.sync_cancel
import com.gpo.yoin.desktop.res.sync_copy_removed_body
import com.gpo.yoin.desktop.res.sync_device_last_synced
import com.gpo.yoin.desktop.res.sync_device_never
import com.gpo.yoin.desktop.res.sync_fresh_body
import com.gpo.yoin.desktop.res.sync_fresh_title
import com.gpo.yoin.desktop.res.sync_from_device
import com.gpo.yoin.desktop.res.sync_google_account
import com.gpo.yoin.desktop.res.sync_keep_before
import com.gpo.yoin.desktop.res.sync_know_drive
import com.gpo.yoin.desktop.res.sync_know_history
import com.gpo.yoin.desktop.res.sync_know_secrets
import com.gpo.yoin.desktop.res.sync_lead
import com.gpo.yoin.desktop.res.sync_link_to
import com.gpo.yoin.desktop.res.sync_read_only
import com.gpo.yoin.desktop.res.sync_reauth_body
import com.gpo.yoin.desktop.res.sync_reconnect
import com.gpo.yoin.desktop.res.sync_relative_days
import com.gpo.yoin.desktop.res.sync_relative_hours
import com.gpo.yoin.desktop.res.sync_relative_just_now
import com.gpo.yoin.desktop.res.sync_relative_minutes
import com.gpo.yoin.desktop.res.sync_relative_yesterday
import com.gpo.yoin.desktop.res.sync_reset_on_device
import com.gpo.yoin.desktop.res.sync_reset_other_device
import com.gpo.yoin.desktop.res.sync_resume
import com.gpo.yoin.desktop.res.sync_review_delete_all
import com.gpo.yoin.desktop.res.sync_review_restore
import com.gpo.yoin.desktop.res.sync_review_row_title
import com.gpo.yoin.desktop.res.sync_section_accounts
import com.gpo.yoin.desktop.res.sync_section_cloud_only
import com.gpo.yoin.desktop.res.sync_section_devices
import com.gpo.yoin.desktop.res.sync_section_good_to_know
import com.gpo.yoin.desktop.res.sync_section_what_you_get
import com.gpo.yoin.desktop.res.sync_sign_out
import com.gpo.yoin.desktop.res.sync_start_fresh
import com.gpo.yoin.desktop.res.sync_start_syncing
import com.gpo.yoin.desktop.res.sync_status_error
import com.gpo.yoin.desktop.res.sync_status_last_synced
import com.gpo.yoin.desktop.res.sync_status_not_yet
import com.gpo.yoin.desktop.res.sync_status_off
import com.gpo.yoin.desktop.res.sync_status_offline
import com.gpo.yoin.desktop.res.sync_status_paused
import com.gpo.yoin.desktop.res.sync_status_pending
import com.gpo.yoin.desktop.res.sync_status_removed
import com.gpo.yoin.desktop.res.sync_status_review
import com.gpo.yoin.desktop.res.sync_status_storage
import com.gpo.yoin.desktop.res.sync_status_syncing
import com.gpo.yoin.desktop.res.sync_status_up_to_date
import com.gpo.yoin.desktop.res.sync_status_update
import com.gpo.yoin.desktop.res.sync_summary_misconfigured
import com.gpo.yoin.desktop.res.sync_summary_off
import com.gpo.yoin.desktop.res.sync_summary_on
import com.gpo.yoin.desktop.res.sync_summary_reset_on
import com.gpo.yoin.desktop.res.sync_summary_reset_other
import com.gpo.yoin.desktop.res.sync_summary_synced
import com.gpo.yoin.desktop.res.sync_sync_now
import com.gpo.yoin.desktop.res.sync_this_device
import com.gpo.yoin.desktop.res.sync_title
import com.gpo.yoin.desktop.res.sync_turn_off_summary
import com.gpo.yoin.desktop.res.sync_turn_off_title
import com.gpo.yoin.desktop.res.sync_turn_on
import com.gpo.yoin.desktop.res.sync_upload_again
import com.gpo.yoin.desktop.res.sync_waiting_browser
import com.gpo.yoin.desktop.res.sync_what_accounts
import com.gpo.yoin.desktop.res.sync_what_album_notes
import com.gpo.yoin.desktop.res.sync_what_caches
import com.gpo.yoin.desktop.res.sync_what_client_id
import com.gpo.yoin.desktop.res.sync_what_history
import com.gpo.yoin.desktop.res.sync_what_kept
import com.gpo.yoin.desktop.res.sync_what_kept_body
import com.gpo.yoin.desktop.res.sync_what_notes
import com.gpo.yoin.desktop.res.sync_what_secrets
import com.gpo.yoin.desktop.res.sync_what_stays
import com.gpo.yoin.desktop.res.sync_what_syncs
import com.gpo.yoin.desktop.res.sync_what_title
import com.gpo.yoin.desktop.res.sync_what_ratings
import com.gpo.yoin.desktop.res.sync_what_memory_titles
import com.gpo.yoin.desktop.res.sync_what_home
import com.gpo.yoin.desktop.res.sync_what_shown
import com.gpo.yoin.desktop.res.sync_what_shown_body
import com.gpo.yoin.desktop.res.sync_what_language
import com.gpo.yoin.desktop.res.sync_remove_from_cloud
import com.gpo.yoin.desktop.res.sync_remove_title
import com.gpo.yoin.desktop.res.sync_remove_body
import com.gpo.yoin.desktop.res.sync_remove_confirm
import com.gpo.yoin.desktop.res.sync_removed
import com.gpo.yoin.desktop.res.sync_remove_device
import com.gpo.yoin.desktop.res.sync_remove_device_title
import com.gpo.yoin.desktop.res.sync_remove_device_body
import com.gpo.yoin.desktop.res.sync_device_removed
import com.gpo.yoin.desktop.res.sync_delete_title
import com.gpo.yoin.desktop.res.sync_delete_summary
import com.gpo.yoin.desktop.res.sync_delete_dialog_title
import com.gpo.yoin.desktop.res.sync_delete_dialog_body
import com.gpo.yoin.desktop.res.sync_delete_confirm
import com.gpo.yoin.desktop.res.sync_deleted
import com.gpo.yoin.desktop.sync.MacCloudSync
import com.gpo.yoin.desktop.portability.startTransfer
import com.gpo.yoin.desktop.res.port_xfer_from_cloud_key
import com.gpo.yoin.desktop.res.text_with_aside
import com.gpo.yoin.desktop.res.text_with_detail
import com.gpo.yoin.shared.sync.CloudSyncPhase
import com.gpo.yoin.shared.sync.CloudSyncState
import com.gpo.yoin.shared.sync.SyncAccountRow
import com.gpo.yoin.shared.sync.SyncAccountStatus
import com.gpo.yoin.symbols.YoinSymbols
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

object CloudSyncTags {
    const val SHEET = "sync-sheet"
    const val TURN_ON = "sync-turn-on"
    const val WAITING = "sync-waiting"
    const val CANCEL = "sync-cancel"
    const val MESSAGE = "sync-message"
    const val STATUS = "sync-status"
    const val LAST_SYNCED = "sync-last-synced"
    const val SYNC_NOW = "sync-now"
    const val READ_ONLY = "sync-read-only"
    const val EMAIL = "sync-email"
    const val SIGN_OUT = "sync-sign-out"
    const val SIGN_IN_AGAIN = "sync-sign-in-again"
    const val UPLOAD_AGAIN = "sync-upload-again"
    const val TURN_OFF = "sync-turn-off"
    const val SETTINGS_ROW = "sync-settings-row"
    fun account(id: String) = "sync-account-$id"
    fun accountStatus(id: String) = "sync-account-status-$id"
    fun startSyncing(id: String) = "sync-start-$id"
    fun device(id: String) = "sync-device-$id"
    fun startFresh(id: String) = "sync-fresh-$id"
    fun removeAccount(id: String) = "sync-remove-account-$id"
    fun removeDevice(id: String) = "sync-remove-device-$id"
    fun transfer(id: String) = "sync-transfer-$id"
    const val DELETE_CLOUD = "sync-delete-cloud"
}

/**
 * Settings › Cloud sync (Android's `CloudSyncScreen`, its copy): off — what you get, storage and privacy, Turn on with
 * Google (the browser signs in and comes back); on — where sync stands and when it last ran, Sync now, the Google
 * account (Sign out), each music account and how it syncs, accounts only in Drive, the devices, what syncs on the Mac,
 * Turn off on this device.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CloudSyncSheet(app: YoinApp, sync: MacCloudSync, maxHeight: Dp = 720.dp) {
    val state by sync.state.collectAsState()
    val working by sync.working.collectAsState()
    val message by sync.message.collectAsState()
    val scope = rememberCoroutineScope()
    val now = rememberNow()
    Surface(
        shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 12.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (com.gpo.yoin.desktop.theme.LocalYoinDark.current) 0.55f else 0.45f)),
        modifier = Modifier.width(560.dp).heightIn(max = maxHeight).testTag(CloudSyncTags.SHEET),
    ) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(YoinSymbols.Cloud, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(stringResource(Res.string.sync_title), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(Res.string.sync_lead), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                RoundKey(YoinSymbols.Close, stringResource(Res.string.done), { sync.cancelSignIn(); app.overlay = null }, keys = "Esc")
            }
            // The body scrolls; Turn on and the last message stay in view under it.
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).animateContentSize(YoinMotion.spatialSpring()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (!state.enabled) OffContent(state) else OnContent(app, state, working, now, sync)
            }
            if (!state.enabled) {
                TurnOnRow(working, onTurnOn = { scope.launch { sync.turnOn() } }, onCancel = sync::cancelSignIn)
            }
            AnimatedVisibility(message != null, enter = fadeIn(YoinMotion.defaultEffectsSpec()), exit = fadeOut(YoinMotion.fastEffectsSpec())) {
                Text(message.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag(CloudSyncTags.MESSAGE))
            }
        }
    }
}

@Composable
private fun ColumnScope.OffContent(state: CloudSyncState) {
    (state.phase as? CloudSyncPhase.ResetElsewhere)?.let { reset ->
        Text(
            reset.deviceName?.let { stringResource(Res.string.sync_reset_on_device, it) } ?: stringResource(Res.string.sync_reset_other_device),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
        )
    }
    Group(Res.string.sync_section_what_you_get) {
        Line(YoinSymbols.Note, stringResource(Res.string.sync_benefit_notes))
        Line(YoinSymbols.CloudOffline, stringResource(Res.string.sync_benefit_offline))
    }
    Group(Res.string.sync_section_good_to_know) {
        Line(YoinSymbols.Cloud, stringResource(Res.string.sync_know_drive))
        Line(YoinSymbols.Lock, stringResource(Res.string.sync_know_secrets))
        Line(YoinSymbols.History, stringResource(Res.string.sync_know_history))
    }
    WhatSyncs()
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TurnOnRow(working: Boolean, onTurnOn: () -> Unit, onCancel: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        YoinButton(onClick = onTurnOn, enabled = !working, modifier = Modifier.handCursor(!working).testTag(CloudSyncTags.TURN_ON)) {
            Text(stringResource(Res.string.sync_turn_on))
        }
        if (working) {
            LoadingIndicator(Modifier.padding(start = 12.dp).size(32.dp))
            Text(
                stringResource(Res.string.sync_waiting_browser), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp).testTag(CloudSyncTags.WAITING),
            )
            TextButton(onClick = onCancel, modifier = Modifier.handCursor().testTag(CloudSyncTags.CANCEL)) { Text(stringResource(Res.string.sync_cancel)) }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ColumnScope.OnContent(app: YoinApp, state: CloudSyncState, working: Boolean, now: Long, sync: MacCloudSync) {
    val scope = rememberCoroutineScope()
    // Where sync stands (Android's status line) and when it last ran.
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(statusText(state), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.testTag(CloudSyncTags.STATUS))
                val last = state.lastSyncAt
                Text(
                    if (last != null) stringResource(Res.string.sync_status_last_synced, relativeTime(last, now)) else stringResource(Res.string.sync_status_not_yet),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag(CloudSyncTags.LAST_SYNCED),
                )
            }
            if (working || state.phase == CloudSyncPhase.Syncing) LoadingIndicator(Modifier.padding(end = 8.dp).size(28.dp))
            YoinTonalButton(onClick = { scope.launch { sync.syncNow() } }, enabled = !working, modifier = Modifier.handCursor(!working).testTag(CloudSyncTags.SYNC_NOW)) {
                Icon(YoinSymbols.Refresh, null, Modifier.size(18.dp))
                Text(stringResource(Res.string.sync_sync_now), modifier = Modifier.padding(start = 8.dp))
            }
        }
        if (state.readOnly) {
            Text(stringResource(com.gpo.yoin.desktop.shell.osRes(Res.string.sync_read_only, Res.string.sync_read_only_win)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag(CloudSyncTags.READ_ONLY))
        }
        when (val phase = state.phase) {
            CloudSyncPhase.NeedsReauth -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.sync_reauth_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                YoinButton(onClick = { scope.launch { sync.turnOn(forceSignIn = true) } }, enabled = !working, modifier = Modifier.handCursor(!working).testTag(CloudSyncTags.SIGN_IN_AGAIN)) {
                    Text(stringResource(Res.string.sync_reconnect))
                }
            }
            CloudSyncPhase.CloudCopyRemoved -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.sync_copy_removed_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                YoinButton(onClick = { scope.launch { sync.uploadAgain() } }, enabled = !working, modifier = Modifier.handCursor(!working).testTag(CloudSyncTags.UPLOAD_AGAIN)) {
                    Text(stringResource(Res.string.sync_upload_again))
                }
            }
            is CloudSyncPhase.NeedsReview -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(Res.string.text_with_aside, pluralStringResource(Res.plurals.sync_review_row_title, phase.count, phase.count), phase.accountName), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    YoinTonalButton(onClick = { scope.launch { sync.resolveReview(restore = true) } }, enabled = !working, modifier = Modifier.handCursor(!working)) { Text(stringResource(Res.string.sync_review_restore)) }
                    YoinOutlinedButton(onClick = { scope.launch { sync.resolveReview(restore = false) } }, enabled = !working, modifier = Modifier.handCursor(!working)) { Text(stringResource(Res.string.sync_review_delete_all)) }
                }
            }
            is CloudSyncPhase.Error -> Text(phase.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            else -> Unit
        }
    }

    // The Google account.
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(YoinSymbols.Person, null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(stringResource(Res.string.sync_google_account), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(state.account?.email ?: state.account?.displayName ?: "—", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.testTag(CloudSyncTags.EMAIL))
        }
        TextButton(onClick = { scope.launch { sync.signOut() } }, enabled = !working, modifier = Modifier.handCursor(!working).testTag(CloudSyncTags.SIGN_OUT)) {
            Icon(YoinSymbols.Logout, null, Modifier.size(18.dp))
            Text(stringResource(Res.string.sync_sign_out), modifier = Modifier.padding(start = 6.dp))
        }
    }

    if (state.accounts.isNotEmpty()) {
        Group(Res.string.sync_section_accounts) {
            state.accounts.forEach { row -> AccountRow(app, row, working, sync) }
        }
    }
    if (state.cloudOnlyAccounts.isNotEmpty()) {
        Group(Res.string.sync_section_cloud_only) {
            state.cloudOnlyAccounts.forEach { c ->
                val detail = listOfNotNull(c.hint, c.fromDeviceName?.let { stringResource(Res.string.sync_from_device, it) }).joinToString(" · ")
                TwoLine(YoinSymbols.Cloud, c.displayName, detail.ifEmpty { null }) {
                    // Android's cloud-only account › 转移 Memories: copy its Memories into an account here.
                    TextButton(
                        onClick = { app.startTransfer(c.syncProfileId) },
                        enabled = !working,
                        modifier = Modifier.handCursor(!working).testTag(CloudSyncTags.transfer(c.syncProfileId)),
                    ) { Text(stringResource(Res.string.port_xfer_from_cloud_key)) }
                    RemoveFromCloudKey(app, sync, c.syncProfileId, c.displayName, working)
                }
            }
        }
    }
    if (state.devices.isNotEmpty()) {
        Group(Res.string.sync_section_devices) {
            state.devices.forEach { d ->
                val last = d.lastSyncAt?.let { stringResource(Res.string.sync_device_last_synced, relativeTime(it, now)) } ?: stringResource(Res.string.sync_device_never)
                TwoLine(
                    if (d.isThisDevice) YoinSymbols.Computer else YoinSymbols.Devices, d.name,
                    if (d.isThisDevice) stringResource(Res.string.text_with_detail, stringResource(Res.string.sync_this_device), last) else last,
                    Modifier.testTag(CloudSyncTags.device(d.deviceId)),
                    // Another device's copy can be removed (Android 从同步中移除); this one's can't.
                    trailing = if (d.isThisDevice) null else ({ RemoveDeviceKey(app, sync, d.deviceId, d.name, working) }),
                )
            }
        }
    }
    WhatSyncs()
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(Res.string.sync_turn_off_title), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(stringResource(Res.string.sync_turn_off_summary), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        YoinOutlinedButton(onClick = { scope.launch { sync.turnOff() } }, enabled = !working, modifier = Modifier.handCursor(!working).testTag(CloudSyncTags.TURN_OFF)) {
            Text(stringResource(Res.string.sync_status_off))
        }
    }
    DeleteCloudDataRow(app, sync, working)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AccountRow(app: YoinApp, row: SyncAccountRow, working: Boolean, sync: MacCloudSync) {
    val scope = rememberCoroutineScope()
    val freshTitle = stringResource(Res.string.sync_fresh_title)
    val freshBody = stringResource(Res.string.sync_fresh_body, row.displayName)
    val freshLabel = stringResource(Res.string.sync_start_fresh)
    val cancelLabel = stringResource(Res.string.sync_cancel)
    val status = row.status
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp).testTag(CloudSyncTags.account(row.localProfileId))) {
        Text(row.displayName, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Text(
            when (status) {
                SyncAccountStatus.Syncing -> stringResource(Res.string.sync_account_syncing)
                SyncAccountStatus.NeedsIdentity -> stringResource(Res.string.sync_account_needs_identity)
                SyncAccountStatus.NeedsReconnect -> stringResource(Res.string.sync_account_reconnect)
                is SyncAccountStatus.DuplicateOf -> stringResource(Res.string.sync_account_duplicate, status.otherDisplayName)
                is SyncAccountStatus.NotSynced -> stringResource(Res.string.sync_account_not_synced)
                SyncAccountStatus.AccountChanged -> stringResource(Res.string.sync_account_changed)
                SyncAccountStatus.RemovedFromCloud -> stringResource(Res.string.sync_account_removed_from_cloud)
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (status == SyncAccountStatus.Syncing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(CloudSyncTags.accountStatus(row.localProfileId)),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (status) {
                is SyncAccountStatus.NotSynced -> {
                    TextButton(onClick = { scope.launch { sync.startSyncing(row.localProfileId) } }, enabled = !working, modifier = Modifier.handCursor(!working).testTag(CloudSyncTags.startSyncing(row.localProfileId))) {
                        Text(stringResource(Res.string.sync_start_syncing))
                    }
                    status.linkCandidates.forEach { c ->
                        TextButton(onClick = { scope.launch { sync.link(row.localProfileId, c.syncProfileId) } }, enabled = !working, modifier = Modifier.handCursor(!working)) {
                            Text(stringResource(Res.string.sync_link_to, c.displayName))
                        }
                    }
                }
                SyncAccountStatus.AccountChanged -> {
                    TextButton(onClick = { scope.launch { sync.keepAsBefore(row.localProfileId) } }, enabled = !working, modifier = Modifier.handCursor(!working)) { Text(stringResource(Res.string.sync_keep_before)) }
                    TextButton(
                        onClick = {
                            app.dialog = com.gpo.yoin.desktop.app.ConfirmSpec(
                                title = freshTitle, body = freshBody, confirm = freshLabel, cancel = cancelLabel,
                                icon = YoinSymbols.Refresh,
                                objectTitle = row.displayName,
                                onConfirm = { scope.launch { sync.startFresh(row.localProfileId) } },
                            )
                        },
                        enabled = !working,
                        modifier = Modifier.handCursor(!working).testTag(CloudSyncTags.startFresh(row.localProfileId)),
                    ) { Text(freshLabel) }
                }
                SyncAccountStatus.RemovedFromCloud ->
                    TextButton(onClick = { scope.launch { sync.resumeAccount(row.localProfileId) } }, enabled = !working, modifier = Modifier.handCursor(!working)) { Text(stringResource(Res.string.sync_resume)) }
                else -> Unit
            }
            // An account in the cloud can be taken out of it (Android's account menu › 从云端移除…).
            val cloudId = row.syncProfileId
            if (cloudId != null && status != SyncAccountStatus.RemovedFromCloud && status !is SyncAccountStatus.NotSynced) {
                RemoveFromCloudKey(app, sync, cloudId, row.displayName, working, Modifier.testTag(CloudSyncTags.removeAccount(row.localProfileId)))
            }
        }
    }
}

/**
 * What syncs on the Mac, what it only shows, what Drive keeps for the phone, and what never leaves (Android's "What syncs"
 * page, the Mac's kinds). Each line is a kind [MacCloudSync] has an adapter for ([MacSyncKinds], kept true by
 * MacSyncKindsTest): both ways, then the phone's kept to show; every other kind is carried unchanged.
 */
@Composable
private fun WhatSyncs() {
    Group(Res.string.sync_what_title) {
        Text(stringResource(Res.string.sync_what_syncs), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
        Line(YoinSymbols.Note, stringResource(Res.string.sync_what_notes))
        Line(YoinSymbols.Album, stringResource(Res.string.sync_what_album_notes))
        Line(YoinSymbols.Star, stringResource(Res.string.sync_what_ratings))
        Line(YoinSymbols.Memory, stringResource(Res.string.sync_what_memory_titles))
        Line(YoinSymbols.Home, stringResource(Res.string.sync_what_home))
        Line(YoinSymbols.Translate, stringResource(Res.string.sync_what_language))
        Line(YoinSymbols.Info, stringResource(Res.string.sync_what_client_id))
        Line(YoinSymbols.Person, stringResource(Res.string.sync_what_accounts))
        Text(stringResource(Res.string.sync_what_shown), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
        Line(YoinSymbols.Smartphone, stringResource(Res.string.sync_what_shown_body))
        Text(stringResource(Res.string.sync_what_kept), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
        Line(YoinSymbols.Cloud, stringResource(Res.string.sync_what_kept_body))
        Text(stringResource(Res.string.sync_what_stays), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
        Line(YoinSymbols.History, stringResource(Res.string.sync_what_history))
        Line(YoinSymbols.Lock, stringResource(Res.string.sync_what_secrets))
        Line(YoinSymbols.CloudOffline, stringResource(Res.string.sync_what_caches))
    }
}

@Composable
private fun Group(title: org.jetbrains.compose.resources.StringResource, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(vertical = 6.dp), content = content)
    }
}

@Composable
private fun Line(icon: ImageVector, text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun TwoLine(icon: ImageVector, title: String, detail: String?, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        trailing?.invoke()
    }
}

/**
 * Remove from cloud… (Android `CloudDataViewModel.removeAccount`, its confirm): one account's synced data leaves Drive on
 * every device; it stops syncing; this device keeps its data. Confirmed first: it is undone only by syncing again.
 */
@Composable
private fun RemoveFromCloudKey(app: YoinApp, sync: MacCloudSync, syncProfileId: String, name: String, working: Boolean, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val title = stringResource(Res.string.sync_remove_title, name)
    val body = stringResource(Res.string.sync_remove_body)
    val confirm = stringResource(Res.string.sync_remove_confirm)
    val cancel = stringResource(Res.string.sync_cancel)
    val done = stringResource(Res.string.sync_removed, name)
    TextButton(
        onClick = {
            app.dialog = com.gpo.yoin.desktop.app.ConfirmSpec(
                title = title, body = body, confirm = confirm, cancel = cancel, icon = YoinSymbols.Delete, objectTitle = name,
                onConfirm = { scope.launch { if (sync.removeAccountFromCloud(syncProfileId)) app.showSnack(done) } },
            )
        },
        enabled = !working,
        modifier = modifier.handCursor(!working),
    ) { Text(stringResource(Res.string.sync_remove_from_cloud), color = MaterialTheme.colorScheme.error) }
}

/** Remove from sync… on another device (Android 从同步中移除, its confirm): its copy in Drive goes; it uploads again if alive. */
@Composable
private fun RemoveDeviceKey(app: YoinApp, sync: MacCloudSync, deviceId: String, name: String, working: Boolean) {
    val scope = rememberCoroutineScope()
    val title = stringResource(Res.string.sync_remove_device_title, name)
    val body = stringResource(Res.string.sync_remove_device_body)
    val confirm = stringResource(Res.string.sync_remove_confirm)
    val cancel = stringResource(Res.string.sync_cancel)
    val done = stringResource(Res.string.sync_device_removed, name)
    TextButton(
        onClick = {
            app.dialog = com.gpo.yoin.desktop.app.ConfirmSpec(
                title = title, body = body, confirm = confirm, cancel = cancel, icon = YoinSymbols.Delete, objectTitle = name,
                onConfirm = { scope.launch { if (sync.removeDevice(deviceId)) app.showSnack(done) } },
            )
        },
        enabled = !working,
        modifier = Modifier.handCursor(!working).testTag(CloudSyncTags.removeDevice(deviceId)),
    ) { Text(stringResource(Res.string.sync_remove_device), color = MaterialTheme.colorScheme.error) }
}

/**
 * Delete cloud data… (Android's 管理 › 删除云端数据…, its confirm): Yoin's files in Drive go for every device, which all turn
 * sync off; the folder is backed up on this computer first; data on this device stays.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DeleteCloudDataRow(app: YoinApp, sync: MacCloudSync, working: Boolean) {
    val scope = rememberCoroutineScope()
    val title = stringResource(Res.string.sync_delete_dialog_title)
    val body = stringResource(Res.string.sync_delete_dialog_body)
    val confirm = stringResource(Res.string.sync_delete_confirm)
    val cancel = stringResource(Res.string.sync_cancel)
    val done = stringResource(Res.string.sync_deleted)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(Res.string.sync_delete_title), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
            Text(stringResource(Res.string.sync_delete_summary), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        YoinOutlinedButton(
            onClick = {
                app.dialog = com.gpo.yoin.desktop.app.ConfirmSpec(
                    title = title, body = body, confirm = confirm, cancel = cancel, icon = YoinSymbols.Delete,
                    onConfirm = { scope.launch { if (sync.deleteCloudData()) app.showSnack(done) } },
                )
            },
            enabled = !working,
            modifier = Modifier.handCursor(!working).testTag(CloudSyncTags.DELETE_CLOUD),
        ) { Text(stringResource(Res.string.sync_delete_confirm), color = MaterialTheme.colorScheme.error) }
    }
}

/** Android's page status line (`CloudSyncTexts` status_*). */
@Composable
fun statusText(state: CloudSyncState): String = stringResource(
    when (state.phase) {
        CloudSyncPhase.Off, is CloudSyncPhase.ResetElsewhere, is CloudSyncPhase.Misconfigured, is CloudSyncPhase.Unavailable -> Res.string.sync_status_off
        CloudSyncPhase.Syncing -> Res.string.sync_status_syncing
        CloudSyncPhase.UpToDate -> if (state.pendingChanges) Res.string.sync_status_pending else Res.string.sync_status_up_to_date
        CloudSyncPhase.Offline -> Res.string.sync_status_offline
        CloudSyncPhase.NeedsReauth, is CloudSyncPhase.MigratedElsewhere -> Res.string.sync_status_paused
        CloudSyncPhase.StorageFull -> Res.string.sync_status_storage
        is CloudSyncPhase.NeedsReview -> Res.string.sync_status_review
        CloudSyncPhase.CloudCopyRemoved -> Res.string.sync_status_removed
        is CloudSyncPhase.UpdateRequired -> Res.string.sync_status_update
        is CloudSyncPhase.Error -> Res.string.sync_status_error
    },
)

/** The Settings row's line (Android `cloudSyncEntrySummary`, first line + detail joined). */
@Composable
fun cloudSyncSummary(state: CloudSyncState, now: Long): String = when (val phase = state.phase) {
    CloudSyncPhase.Off -> stringResource(Res.string.sync_summary_off)
    is CloudSyncPhase.ResetElsewhere -> phase.deviceName?.let { stringResource(Res.string.sync_summary_reset_on, it) } ?: stringResource(Res.string.sync_summary_reset_other)
    is CloudSyncPhase.Misconfigured, is CloudSyncPhase.Unavailable -> stringResource(Res.string.sync_summary_misconfigured)
    CloudSyncPhase.UpToDate -> when {
        state.pendingChanges -> stringResource(Res.string.sync_status_pending)
        state.lastSyncAt != null -> stringResource(Res.string.text_with_detail, stringResource(Res.string.sync_summary_on), stringResource(Res.string.sync_summary_synced, relativeTime(state.lastSyncAt!!, now)))
        else -> stringResource(Res.string.sync_summary_on)
    }
    else -> statusText(state)
}.let { line -> state.account?.email?.takeIf { state.enabled }?.let { stringResource(Res.string.text_with_aside, line, it) } ?: line }

/** "just now" / "2 min ago" / "3 hr ago" / "yesterday" / "4 days ago" / a date (Android `formatRelativeTime`). */
@Composable
fun relativeTime(thenMs: Long, nowMs: Long): String {
    val elapsed = (nowMs - thenMs).coerceAtLeast(0L)
    val minute = 60_000L
    val hour = 60 * minute
    val day = 24 * hour
    return when {
        elapsed < minute -> stringResource(Res.string.sync_relative_just_now)
        elapsed < hour -> (elapsed / minute).toInt().let { pluralStringResource(Res.plurals.sync_relative_minutes, it, it) }
        elapsed < day -> (elapsed / hour).toInt().let { pluralStringResource(Res.plurals.sync_relative_hours, it, it) }
        elapsed < 2 * day -> stringResource(Res.string.sync_relative_yesterday)
        elapsed < 7 * day -> (elapsed / day).toInt().let { pluralStringResource(Res.plurals.sync_relative_days, it, it) }
        else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(Instant.ofEpochMilli(thenMs).atZone(ZoneId.systemDefault()))
    }
}

/** The clock for relative times, ticking every 30 s while shown. */
@Composable
fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    return now
}
