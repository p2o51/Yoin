package com.gpo.yoin.ui.inbox

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * The Inbox rows' actions on an entry's own audio, wired to [viewModel] (Inbox phase 2): 下载到手机文件 asks the
 * system's file picker where to save (Storage Access Framework, no permission), 打开原链接 opens the share's page
 * outside Yoin.
 */
@Composable
internal fun rememberInboxOriginalActions(viewModel: InboxViewModel): InboxOriginalActions {
    val context = LocalContext.current
    var saving by rememberSaveable { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(InboxPlayback.DOWNLOAD_MIME)) { uri ->
        val entryId = saving
        saving = null
        if (uri != null && entryId != null) viewModel.download(entryId, uri)
    }
    LaunchedEffect(viewModel) {
        viewModel.downloads.collect { request ->
            saving = request.entryId
            runCatching { save.launch(request.fileName) }.onFailure { saving = null }
        }
    }
    LaunchedEffect(viewModel, context) {
        viewModel.externalLinks.collect { url ->
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: ActivityNotFoundException) {
                // No browser: nothing to open it in.
            }
        }
    }
    val recognition by viewModel.fileRecognition.collectAsState()
    return remember(viewModel) {
        InboxOriginalActions(
            play = viewModel::play,
            playOriginal = viewModel::playOriginal,
            playOn = viewModel::playOn,
            rename = viewModel::rename,
            download = viewModel::requestDownload,
            openLink = viewModel::openOriginalLink,
            recognize = if (viewModel.canRecognizeFiles) viewModel::recognizeFile else null,
            // Read where the panel draws, so it alone follows the recognition.
            recognition = { id -> recognition[id] },
        )
    }
}
