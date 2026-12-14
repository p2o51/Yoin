@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import com.gpo.yoin.YoinApplication
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/** A way into the Inbox opened from outside the sheet: the Inbox widget's three keys (YOI-63). */
enum class InboxLaunch {
    /** 粘贴链接: the clipboard read once Yoin is in front, then kept as a shared link is. */
    Paste,

    /** 识别歌曲: the sheet straight into listening (or the microphone's rationale). */
    Identify,

    /** 扫描专辑条码: Google's code scanner, its album in the sheet. */
    Scan,
    ;

    companion object {
        fun parse(name: String?): InboxLaunch? = entries.firstOrNull { it.name == name }
    }
}

/**
 * The one launch waiting for Library's Inbox to take it: MainActivity puts it here (a widget tap, cold or warm),
 * the Inbox slot takes it once composed and in front ([consume] makes sure only once, even across a recreated
 * shell). A newer launch replaces one not taken yet.
 */
class InboxLaunches {
    private val waiting = MutableStateFlow<InboxLaunch?>(null)

    val pending: StateFlow<InboxLaunch?> = waiting.asStateFlow()

    fun request(launch: InboxLaunch) {
        waiting.value = launch
    }

    /** Takes [launch] if it is still the one waiting; false when it was taken already or replaced. */
    fun consume(launch: InboxLaunch): Boolean = waiting.compareAndSet(launch, null)
}

/**
 * Library's Inbox taking the widget's launch: the Inbox chip on ([onShowInbox]), then — with Yoin resumed and its
 * window focused, so the clipboard can be read (Android lets only the app in focus read it) — the sheet opened on
 * that way in. Paste reads the clipboard here, once, as the sheet's own 粘贴链接 does on its tap.
 */
@Composable
internal fun TakeInboxLaunch(viewModel: InboxViewModel, onShowInbox: () -> Unit) {
    val context = LocalContext.current
    val launches = (context.applicationContext as? YoinApplication)?.container?.inboxLaunches ?: return
    val pending by launches.pending.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val window = LocalWindowInfo.current
    val showInbox by rememberUpdatedState(onShowInbox)
    LaunchedEffect(pending, lifecycle) {
        val launch = pending ?: return@LaunchedEffect
        showInbox()
        lifecycle.withResumed {}
        snapshotFlow { window.isWindowFocused }.first { it }
        if (!launches.consume(launch)) return@LaunchedEffect
        when (launch) {
            InboxLaunch.Paste -> {
                val text = readClipboardText(context)
                viewModel.openSheet()
                viewModel.pasteLink(text)
            }
            InboxLaunch.Identify -> viewModel.openToIdentify(
                micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED,
            )
            InboxLaunch.Scan -> {
                viewModel.openSheet()
                launchInboxBarcodeScan(context, viewModel::onBarcode)
            }
        }
    }
}
