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

/** A way into the Inbox opened from outside the sheet: the Inbox widget's three keys (YOI-63, YOI-146). */
enum class InboxLaunch {
    /** 图像: the sheet open and the camera up (a photo read for a code, then kept). */
    Camera,

    /** 听歌识曲: the sheet straight into listening (or the microphone's rationale). */
    Identify,

    /**
     * 链接和文本: the clipboard read once Yoin is in front and handed in as the sheet's 粘贴 does; nothing on it, the
     * field ready to type into.
     */
    Text,
    ;

    companion object {
        /** A key pinned before YOI-146 still sends its old name until the launcher redraws it. */
        private val legacy = mapOf("Paste" to Text, "Scan" to Camera)

        fun parse(name: String?): InboxLaunch? = entries.firstOrNull { it.name == name } ?: legacy[name]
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
 * that way in. Text reads the clipboard here, once, as the sheet's own 粘贴 does on its tap; Camera opens the camera
 * app over the sheet ([onTakePhoto]).
 */
@Composable
internal fun TakeInboxLaunch(viewModel: InboxViewModel, onShowInbox: () -> Unit, onTakePhoto: () -> Unit) {
    val context = LocalContext.current
    val launches = (context.applicationContext as? YoinApplication)?.container?.inboxLaunches ?: return
    val pending by launches.pending.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val window = LocalWindowInfo.current
    val showInbox by rememberUpdatedState(onShowInbox)
    val takePhoto by rememberUpdatedState(onTakePhoto)
    LaunchedEffect(pending, lifecycle) {
        val launch = pending ?: return@LaunchedEffect
        showInbox()
        lifecycle.withResumed {}
        snapshotFlow { window.isWindowFocused }.first { it }
        if (!launches.consume(launch)) return@LaunchedEffect
        when (launch) {
            InboxLaunch.Text -> {
                val text = readClipboardText(context)
                viewModel.openSheet()
                viewModel.pasteLink(text)
            }
            InboxLaunch.Identify -> viewModel.openToIdentify(
                micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED,
            )
            InboxLaunch.Camera -> {
                viewModel.openSheet()
                takePhoto()
            }
        }
    }
}
