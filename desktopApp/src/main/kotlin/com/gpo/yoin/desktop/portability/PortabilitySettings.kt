package com.gpo.yoin.desktop.portability

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Overlay
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.ported.theme.YoinContainerShapes
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.port_export_title
import com.gpo.yoin.desktop.res.port_export_title_local
import com.gpo.yoin.desktop.res.port_import_title
import com.gpo.yoin.desktop.res.port_open_dialog
import com.gpo.yoin.desktop.res.port_save_dialog
import com.gpo.yoin.desktop.res.port_section
import com.gpo.yoin.desktop.res.port_xfer_card_removed
import com.gpo.yoin.desktop.res.port_xfer_clean_failed
import com.gpo.yoin.desktop.res.port_xfer_cleaned
import com.gpo.yoin.desktop.res.port_xfer_finished
import com.gpo.yoin.desktop.res.port_xfer_title
import com.gpo.yoin.desktop.shell.SectionTitle
import com.gpo.yoin.desktop.shell.handCursor
import com.gpo.yoin.symbols.YoinSymbols
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * The system's file dialogs for a backup: Save (in Downloads, `yoin-backup-YYYY-MM-DD.zip`) and Open (zip files). Tests
 * replace [chooseSave] / [chooseOpen] so nothing native opens.
 */
object PortabilityFiles {
    var chooseSave: suspend (suggestedName: String, title: String) -> Path? = { name, title -> withContext(Dispatchers.Swing) { saveDialog(name, title) } }
    var chooseOpen: suspend (title: String) -> Path? = { title -> withContext(Dispatchers.Swing) { openDialog(title) } }

    private fun startDir(): File {
        val home = File(System.getProperty("user.home"))
        return File(home, "Downloads").takeIf { it.isDirectory } ?: home
    }

    private fun saveDialog(suggestedName: String, title: String): Path? {
        val dialog = FileDialog(null as Frame?, title, FileDialog.SAVE)
        dialog.directory = startDir().absolutePath
        dialog.file = suggestedName
        dialog.isVisible = true
        val name = dialog.file ?: return null
        val named = if (name.lowercase().endsWith(".zip")) name else "$name.zip"
        return File(dialog.directory, named).toPath()
    }

    private fun openDialog(title: String): Path? {
        val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
        dialog.directory = startDir().absolutePath
        // Windows' dialog reads the pattern; macOS's the filter.
        dialog.file = "*.zip"
        dialog.setFilenameFilter { _, n -> n.lowercase().endsWith(".zip") }
        dialog.isVisible = true
        val name = dialog.file ?: return null
        return File(dialog.directory, name).toPath()
    }
}

/** Download all data: the save dialog, then the Backup sheet writing the file. */
suspend fun YoinApp.startExport() {
    val target = PortabilityFiles.chooseSave(portability.backupFileName(), getString(Res.string.port_save_dialog)) ?: return
    val flow = BackupFlow(portability, backgroundScope)
    flow.export(target)
    overlay = Overlay.Backup(flow)
}

/** Import from backup: the open dialog, then the Backup sheet reading and reviewing it. */
suspend fun YoinApp.startImport() {
    val file = PortabilityFiles.chooseOpen(getString(Res.string.port_open_dialog)) ?: return
    val flow = BackupFlow(portability, backgroundScope)
    flow.read(file)
    overlay = Overlay.Backup(flow)
}

/** Transfer Memories (optionally from an account only in the cloud: Cloud sync's key on its row). */
fun YoinApp.startTransfer(cloudScope: String? = null) {
    val app = this
    lateinit var flow: TransferFlow
    flow = TransferFlow(
        portability, backgroundScope, cloudScope,
        onFinished = { finish ->
            if ((app.overlay as? Overlay.Transfer)?.flow === flow) app.overlay = null
            if (finish != null) {
                backgroundScope.launch(Dispatchers.Main) {
                    app.showSnack(
                        when (finish) {
                            is TransferFinish.Copied -> getString(Res.string.port_xfer_finished, finish.sourceName)
                            is TransferFinish.CardRemoved -> getString(Res.string.port_xfer_card_removed, finish.sourceName)
                        },
                    )
                }
            }
        },
        onMessage = { cleaned, name ->
            backgroundScope.launch(Dispatchers.Main) {
                app.showSnack(getString(if (cleaned) Res.string.port_xfer_cleaned else Res.string.port_xfer_clean_failed, name))
            }
        },
    )
    flow.load()
    overlay = Overlay.Transfer(flow)
}

/**
 * Settings › Backup and migration (Android Cloud sync's 备份与迁移 group): Download all (cloud) data, Import from backup,
 * Transfer Memories. Shown whether or not Cloud sync is on, as on Android; with sync off the export is this computer's data.
 * Its one-time tip (Android's CloudExportTransfer Home tip) rings the section the first time Settings shows it.
 */
@Composable
fun BackupSettingsSection(app: YoinApp) {
    val scope = rememberCoroutineScope()
    val syncOn = app.cloudSync?.let { sync -> sync.state.collectAsState().value.enabled } == true
    SectionTitle(stringResource(Res.string.port_section))
    Column(
        Modifier.fillMaxWidth().testTag(PortabilityTags.SETTINGS_SECTION),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
    ) {
        EntryRow(
            YoinSymbols.Download,
            stringResource(if (syncOn) Res.string.port_export_title else Res.string.port_export_title_local),
            PortabilityTags.EXPORT_ROW,
        ) { scope.launch { app.startExport() } }
        EntryRow(YoinSymbols.Folder, stringResource(Res.string.port_import_title), PortabilityTags.IMPORT_ROW) {
            scope.launch { app.startImport() }
        }
        EntryRow(YoinSymbols.Forward, stringResource(Res.string.port_xfer_title), PortabilityTags.TRANSFER_ROW) {
            app.startTransfer()
        }
    }
}

@Composable
private fun EntryRow(icon: ImageVector, title: String, tag: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(YoinContainerShapes.Card).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .handCursor().clickable(onClick = onClick).testTag(tag).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(
            title,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f).padding(start = 14.dp),
        )
        Icon(YoinSymbols.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
