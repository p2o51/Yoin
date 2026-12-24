package com.gpo.yoin.ui.tips

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.sync.GoogleAccountUi
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.settings.sync.BackupPage
import com.gpo.yoin.ui.settings.sync.BackupUiState
import com.gpo.yoin.ui.settings.sync.CloudSyncContent
import com.gpo.yoin.ui.settings.sync.CloudSyncSamples
import com.gpo.yoin.ui.settings.sync.SyncRedoSamples
import com.gpo.yoin.ui.settings.sync.TransferActions
import com.gpo.yoin.ui.settings.sync.TransferFlow
import com.gpo.yoin.ui.settings.sync.TransferStep
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** Where the cloud sync demo is: the Cloud sync page, or a page pushed over it (the finished download, Transfer Memories). */
internal enum class CloudDemoPage { Sync, Exported, Transfer }

/**
 * Your data is yours: Settings › Sync & storage › Cloud sync, the real page, scrolled down to its 备份与迁移 group.
 * The dot downloads everything (the system's save sheet, kept plain, then the real "saved" page and its Done), then
 * opens Transfer Memories on its first step, picks the account they come from, goes on, and picks the one they go to.
 * Nothing is read or written: the pages show the samples the sync pages' previews use.
 */
@Composable
internal fun CloudExportTransferDemo(playing: Boolean) {
    var page by remember { mutableStateOf(CloudDemoPage.Sync) }
    var saving by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf(TransferStep.Source) }
    var source by remember { mutableStateOf<String?>(null) }
    var target by remember { mutableStateOf<String?>(null) }
    // At its end the page shows the whole group. The film starts a little above it.
    val scroll = rememberScrollState(Int.MAX_VALUE)
    val travel = with(LocalDensity.current) { ScrollTravel.toPx() }
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    LaunchedEffect(scroll, travel, reduced) {
        if (reduced) return@LaunchedEffect
        val end = snapshotFlow { scroll.maxValue }.first { it in 1 until Int.MAX_VALUE }
        scroll.scrollTo((end - travel).toInt())
    }
    // The system's sheet is gone before Yoin's page comes in.
    var saved by remember { mutableStateOf(false) }
    fun save() {
        saving = false
        saved = true
    }
    LaunchedEffect(saved) {
        if (!saved) return@LaunchedEffect
        delay(SheetGoneMs)
        page = CloudDemoPage.Exported
        saved = false
    }
    fun openTransfer() {
        step = TransferStep.Source
        source = null
        target = null
        page = CloudDemoPage.Transfer
    }
    // As TransferViewModel.back: the second step goes to the first, the first closes the flow.
    fun transferBack() {
        if (step == TransferStep.Target) step = TransferStep.Source else page = CloudDemoPage.Sync
    }
    fun transferNext() {
        if (step == TransferStep.Source && source != null) step = TransferStep.Target
    }
    DemoPhone(playing = playing, script = {
        page = CloudDemoPage.Sync
        saving = false
        saved = false
        scroll.scrollTo((scroll.maxValue - travel).toInt())
        delay(700)
        moveTo(0.5f, ScrollFromFy)
        dragPage(scroll, travel, to = ScrollFromFy - ScrollShare)
        delay(200)
        // Download everything: the system asks where to save it, then Yoin says it is saved.
        moveTo("sync-export", fx = 0.5f)
        delay(200)
        tap { saving = true }
        delay(300)
        moveTo("saveFile")
        delay(250)
        tap { save() }
        lift()
        delay(SheetGoneMs + 900)
        moveTo("syncPrimary")
        delay(150)
        tap { page = CloudDemoPage.Sync }
        lift()
        delay(300)
        // Transfer Memories: from this account, to that one.
        moveTo("sync-transfer", fx = 0.5f)
        delay(200)
        tap { openTransfer() }
        delay(400)
        moveTo("xferSource-$DemoSource", fx = 0.5f)
        delay(150)
        tap { source = DemoSource }
        delay(150)
        moveTo("syncPrimary")
        delay(150)
        tap { transferNext() }
        delay(300)
        moveTo("xferTarget-$DemoTarget", fx = 0.5f)
        delay(150)
        tap { target = DemoTarget }
        delay(1_000)
        // Back out: to the first step, then out of the flow, then up to where the film starts.
        moveTo("syncBack")
        delay(150)
        tap { transferBack() }
        delay(200)
        tap { transferBack() }
        delay(200)
        moveTo(0.5f, ScrollFromFy - ScrollShare)
        dragPage(scroll, -travel, to = ScrollFromFy)
    }) {
        DemoDetailHost {
            CloudDemoPages(
                page = page,
                scroll = scroll,
                step = step,
                source = source,
                target = target,
                onExport = { saving = true },
                onDone = { page = CloudDemoPage.Sync },
                onOpenTransfer = ::openTransfer,
                onTransferBack = ::transferBack,
                transferActions = TransferActions(
                    pickSource = { source = it },
                    pickTarget = { target = it },
                    next = ::transferNext,
                    changeSource = { step = TransferStep.Source },
                ),
            )
        }
        DemoSheet(open = saving, onDismiss = { saving = false }) { DemoSaveFile(onSave = ::save) }
    }
}

/** A finger drags [scroll]'s page by [by] px, up to the height [to] of the screen: the page follows it one to one. */
private suspend fun DemoFinger.dragPage(scroll: ScrollState, by: Float, to: Float) {
    val from = scroll.value
    drag(x.value, to, ScrollMs) { t -> scroll.dispatchRawDelta(from + by * t - scroll.value) }
}

/** Cloud sync, with the page of [page] pushed over it as Settings pushes its pages. */
@Composable
private fun CloudDemoPages(
    page: CloudDemoPage,
    scroll: ScrollState,
    step: TransferStep,
    source: String?,
    target: String?,
    onExport: () -> Unit,
    onDone: () -> Unit,
    onOpenTransfer: () -> Unit,
    onTransferBack: () -> Unit,
    transferActions: TransferActions,
) {
    DemoPagePush(
        opened = page == CloudDemoPage.Transfer,
        page = {
            TransferFlow(
                state = remember(step, source, target) { demoTransfer(step, source, target) },
                onBack = onTransferBack,
                actions = transferActions,
            )
        },
        under = {
            DemoPagePush(
                opened = page == CloudDemoPage.Exported,
                page = {
                    BackupPage(
                        state = remember { BackupUiState.Exported(DemoBackupFile, demoExportSummary(), DemoBackupBytes) },
                        onBack = onDone,
                        onChoose = { _, _ -> },
                        onConfirmImport = {},
                        onDone = onDone,
                    )
                },
                under = {
                    CloudSyncContent(
                        state = remember { demoCloudSync() },
                        onBackClick = {},
                        now = DemoNow,
                        summary = CloudSyncSamples.summary,
                        files = remember { CloudSyncSamples.files(DemoNow) },
                        onExport = onExport,
                        onTransfer = { onOpenTransfer() },
                        scroll = scroll,
                        asksBeforeRemoving = false,
                    )
                },
            )
        },
    )
}

/** The system's save sheet down to what matters: the folder, the file's name and Save. */
@Composable
private fun DemoSaveFile(onSave: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, top = 8.dp, end = 24.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(imageVector = YoinSymbols.Folder, contentDescription = null, tint = scheme.onSurfaceVariant)
            Text(
                text = stringResource(R.string.settings_downloads_title),
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface,
            )
        }
        Surface(color = scheme.surfaceContainerHighest, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Text(
                text = DemoBackupFile,
                style = MaterialTheme.typography.bodyLarge,
                color = scheme.onSurface,
                modifier = Modifier.padding(16.dp),
            )
        }
        YoinButton(onClick = onSave, modifier = Modifier.align(Alignment.End).demoTarget("saveFile").handPointer()) {
            Text(stringResource(R.string.np_share_save))
        }
    }
}

/** Cloud sync on, with the three accounts of this device in it and nothing left to settle. */
private fun demoCloudSync() = CloudSyncSamples.proto(DemoNow).copy(
    account = GoogleAccountUi(email = "mika@example.com", displayName = "Mika"),
    accounts = CloudSyncSamples.protoAccounts.take(3),
    cloudOnlyAccounts = emptyList(),
)

/** Transfer Memories on [step], between the same three accounts. */
private fun demoTransfer(step: TransferStep, source: String?, target: String?) =
    SyncRedoSamples.transfer(step, sourceKey = source, targetKey = target).let { state ->
        // Gone back a step, the flow keeps the account picked.
        state.copy(accounts = state.accounts.filterNot { it.cloudOnly }, targetKey = target, draft = null)
    }

/** What the download holds: the same three accounts again (the previews' has two that are only in the cloud). */
private fun demoExportSummary() = SyncRedoSamples.exportSummary().let { summary ->
    val accounts = summary.manifest.accounts.map { account ->
        when (account.provider) {
            MediaId.PROVIDER_SPOTIFY ->
                account.copy(scope = "sp-mika", displayName = "Mika", onDevice = true, readableDir = "readable/spotify-mika/")
            MediaId.PROVIDER_APPLE_MUSIC -> account.copy(scope = "am-cn", onDevice = true, readableDir = "readable/applemusic/")
            else -> account
        }
    }
    summary.copy(manifest = summary.manifest.copy(accounts = accounts))
}

private const val DemoBackupFile = "yoin-backup-2026-11-23.zip"
private const val DemoBackupBytes = 486 * 1024L

/** The day of [DemoBackupFile]. */
private const val DemoNow = 1_795_402_800_000L

/** The accounts the dot picks (the samples' keys). */
private const val DemoSource = "local:nav"
private const val DemoTarget = "local:sp"

/** How far the page scrolls to its group, the same as a share of the phone's 643dp, and how long it takes. */
private val ScrollTravel = 270.dp
private const val ScrollShare = 0.42f
private const val ScrollFromFy = 0.78f
private const val ScrollMs = 700

/** How long the save sheet takes to go down. */
private const val SheetGoneMs = 300L

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun CloudExportTransferDemoPreview() {
    YoinTheme { Box(Modifier.padding(16.dp)) { CloudExportTransferDemo(playing = false) } }
}
