package com.gpo.yoin.ui.inbox.image

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpo.yoin.R
import com.gpo.yoin.YoinActivityRoot
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.enableYoinEdgeToEdge
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.AppNotice
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.ShowAppNotices
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.component.showYoinSnackbar
import com.gpo.yoin.ui.detail.DetailPageFrame
import com.gpo.yoin.ui.detail.applyDetailCloseTransition
import com.gpo.yoin.ui.detail.detailWindowKey
import com.gpo.yoin.ui.detail.launchDetailFromDetail
import com.gpo.yoin.ui.experience.installCoveredWindowAnimationGate
import com.gpo.yoin.ui.nowplaying.PlaylistPickerSheet
import com.gpo.yoin.ui.settings.service.ServiceSetupContract
import com.gpo.yoin.ui.settings.service.ServiceSetupRequest
import com.gpo.yoin.ui.settings.service.SetupService
import java.io.File
import kotlinx.coroutines.flow.first

/**
 * An Inbox picture, opened (YOI-97): its songs, 选词搜索 and Google Lens ([InboxImageScreen]). Its own window over
 * the app, as the Inbox's playlist page is; back finishes it.
 *
 * Back surface: full-screen destination; native cross-Activity predictive back ([FromWall]: the detail pages' own).
 * 改 and 选词搜索 take back first.
 */
open class InboxImageActivity : ComponentActivity() {
    /** The wall is under it, its piece there: what leaves here leaves there. */
    protected open val overWall: Boolean get() = false

    /** What the page comes and goes in; [content] is given the way back. */
    @Composable
    protected open fun Frame(content: @Composable (onBack: () -> Unit) -> Unit) = content(::finish)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableYoinEdgeToEdge()
        val entryId = intent.getStringExtra(EXTRA_ENTRY_ID)
        if (entryId.isNullOrBlank()) {
            finish()
            return
        }
        val container = (application as YoinApplication).container
        setContent {
            YoinActivityRoot {
                Frame { onBack ->
                    val context = LocalContext.current
                    val viewModel: InboxImageViewModel = viewModel(factory = InboxImageViewModel.Factory(container, entryId, overWall))
                    val state by viewModel.state.collectAsState()
                    val snackbar = remember { SnackbarHostState() }
                    ShowAppNotices(container.appNotices, snackbar)
                    LaunchedEffect(viewModel) { viewModel.leave.collect { onBack() } }
                    // Reconnect that didn't fix the account in use: its own page, as Home's Reconnect opens it. Back here,
                    // the names are looked for again (a renewed sign-in tries the look-ups no account answered).
                    LaunchedEffect(viewModel) {
                        viewModel.openAccount.collect { profile ->
                            val service = ProviderKind.fromKey(profile.provider)?.let(SetupService::forProvider) ?: return@collect
                            runCatching {
                                startActivity(ServiceSetupContract().createIntent(context, ServiceSetupRequest(service, profileId = profile.id)))
                            }.onFailure { if (it !is ActivityNotFoundException) throw it }
                        }
                    }
                    // 全部收进歌单 (YOI-97): the Add to playlist sheet's Done says what it did, with Undo, as everywhere.
                    val undoLabel = stringResource(R.string.np_msg_playlist_undo)
                    LaunchedEffect(viewModel) {
                        viewModel.playlistNotices.collect { notice ->
                            val result = snackbar.showYoinSnackbar(
                                message = notice.text.asString(context),
                                actionLabel = notice.undo?.let { undoLabel },
                                icon = YoinSymbols.Playlist,
                                duration = if (notice.undo != null) SnackbarDuration.Long else SnackbarDuration.Short,
                            )
                            if (result == SnackbarResult.ActionPerformed) notice.undo?.invoke()
                        }
                    }
                    // Back from Google Lens: the clipboard read once, when the window has focus again (Android reads it
                    // only then), and what was copied there offered as a search.
                    var awaitingLens by rememberSaveable { mutableStateOf(false) }
                    val windowInfo = LocalWindowInfo.current
                    LaunchedEffect(awaitingLens) {
                        if (!awaitingLens) return@LaunchedEffect
                        snapshotFlow { windowInfo.isWindowFocused }.first { !it }
                        snapshotFlow { windowInfo.isWindowFocused }.first { it }
                        awaitingLens = false
                        viewModel.onClipboard(readClipboardText(context))
                    }
                    Box(Modifier.fillMaxSize()) {
                        InboxImageScreen(
                            state = state,
                            actions = viewModel,
                            onBack = onBack,
                            onLens = {
                                val path = state.filePath ?: return@InboxImageScreen
                                val lens = GoogleLens.intentFor(context, File(path), state.mimeType, getString(R.string.inbox_image_lens_chooser))
                                val started = lens != null && runCatching { startActivity(lens) }
                                    .onFailure { if (it !is ActivityNotFoundException && it !is SecurityException) throw it }
                                    .isSuccess
                                if (started) {
                                    awaitingLens = true
                                } else {
                                    container.appNotices.post(AppNotice(UiText.Res(R.string.inbox_image_lens_failed)))
                                }
                            },
                            onGoogle = { words ->
                                // 「Google 搜索」: the words picked, as a web search in the browser.
                                val uri = Uri.parse(GOOGLE_SEARCH).buildUpon().appendQueryParameter("q", words).build()
                                val opened = runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                                    .onFailure { if (it !is ActivityNotFoundException && it !is SecurityException) throw it }
                                    .isSuccess
                                if (!opened) container.appNotices.post(AppNotice(UiText.Res(R.string.inbox_image_google_failed)))
                            },
                            onCopy = { text ->
                                context.getSystemService(ClipboardManager::class.java)
                                    ?.setPrimaryClip(ClipData.newPlainText(getString(R.string.inbox_image_copy_text), text))
                                // Android 13+ says "copied" itself.
                                if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
                                    container.appNotices.post(AppNotice(UiText.Res(R.string.inbox_image_copied)))
                                }
                            },
                        )
                        val picker by viewModel.playlistPicker.collectAsState()
                        val pickerActions = viewModel.playlistPickerActions
                        val pickerState = picker
                        if (pickerState != null && pickerActions != null) PlaylistPickerSheet(pickerState, pickerActions)
                        YoinSnackbarHost(
                            hostState = snackbar,
                            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 96.dp),
                        )
                    }
                }
            }
        }
    }

    private fun readClipboardText(context: Context): String? {
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
        return runCatching {
            clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        }.getOrNull()
    }

    companion object {
        private const val EXTRA_ENTRY_ID = "inbox_entry_id"
        private const val GOOGLE_SEARCH = "https://www.google.com/search"

        fun intent(context: Context, entryId: String): Intent =
            Intent(context, InboxImageActivity::class.java).putExtra(EXTRA_ENTRY_ID, entryId)

        /** The same page grown out of its print on the Inbox's wall ([launchDetailFromDetail]). */
        fun fromWall(context: Context, entryId: String): Intent = intent(context, entryId).setClass(context, FromWall::class.java)
    }

    /** Over the page it was opened from, which stays drawn under it: it grows out of its piece there, and goes back. */
    class FromWall : InboxImageActivity() {
        override val overWall get() = true

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            installCoveredWindowAnimationGate(intent.detailWindowKey())
            applyDetailCloseTransition()
        }

        @Composable
        override fun Frame(content: @Composable (onBack: () -> Unit) -> Unit) = DetailPageFrame(onLeave = ::finish, content = content)
    }
}
