package com.gpo.yoin.ui.inbox.image

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.MainActivity
import com.gpo.yoin.YoinActivityRoot
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.openin.OpenInRouting
import com.gpo.yoin.data.openin.OpenInWay
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.enableYoinEdgeToEdge
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.addpanel.AddPanelSymbols
import com.gpo.yoin.ui.common.AppNotice
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.ShowAppNotices
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.component.showYoinSnackbar
import com.gpo.yoin.ui.detail.AlbumDetailActivity
import com.gpo.yoin.ui.detail.ArtistDetailActivity
import com.gpo.yoin.ui.detail.DetailActivityLaunchGate
import com.gpo.yoin.ui.detail.DetailPageFrame
import com.gpo.yoin.ui.detail.TrackMenuHost
import com.gpo.yoin.ui.detail.TrackMenuRow
import com.gpo.yoin.ui.detail.TrackMenuSheet
import com.gpo.yoin.ui.detail.applyDetailCloseTransition
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.inbox.image.sharedImageOf
import com.gpo.yoin.ui.detail.detailShareText
import com.gpo.yoin.ui.detail.detailWindowKey
import com.gpo.yoin.ui.detail.launchDetailFromDetail
import com.gpo.yoin.ui.detail.openInLinkLabel
import com.gpo.yoin.ui.detail.prefetchDetail
import com.gpo.yoin.ui.experience.installCoveredWindowAnimationGate
import com.gpo.yoin.ui.inbox.openLinkOutside
import com.gpo.yoin.ui.inbox.readClipboardText
import com.gpo.yoin.ui.library.EntityRow
import com.gpo.yoin.ui.settings.SettingsActivity
import com.gpo.yoin.ui.settings.service.ServiceSetupContract
import com.gpo.yoin.ui.settings.service.ServiceSetupRequest
import com.gpo.yoin.ui.settings.service.SetupService
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Leaves once the notice [shown] holds is gone, unless what was [archived] was brought back by it. */
internal suspend fun leaveOnceRead(shown: SnackbarHostState, archived: () -> Boolean, leave: () -> Unit) {
    withTimeoutOrNull(NOTICE_COMES_MS) { snapshotFlow { shown.currentSnackbarData }.first { it != null } }
    snapshotFlow { shown.currentSnackbarData }.first { it == null }
    // Its Undo runs right after it has gone.
    delay(NOTICE_DONE_MS)
    if (archived()) leave()
}

private const val NOTICE_COMES_MS = 2_000L
private const val NOTICE_DONE_MS = 150L

/**
 * An Inbox picture, opened (YOI-97): its songs, the words on it, Google Lens and the picture itself ([InboxImageScreen]). Its own window over
 * the app, as the Inbox's playlist page is; back finishes it.
 *
 * Back surface: full-screen destination; native cross-Activity predictive back ([FromWall]: the detail pages' own).
 * The menus, 分词, a song being put right and the playlists take back first.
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
                    LaunchedEffect(viewModel) {
                        viewModel.leave.collect {
                            // Opened from another app's share: under it there is no window of Yoin's to show the Undo.
                            if (!overWall && isTaskRoot) leaveOnceRead(snackbar, viewModel::archived, onBack) else onBack()
                        }
                    }
                    // Reconnect that didn't fix the account in use: its own page, as Home's Reconnect opens it. Back here,
                    // the names are looked for again (a renewed sign-in tries the look-ups no account answered).
                    LaunchedEffect(viewModel) {
                        viewModel.openAccount.collect { profile ->
                            if (profile == null) {
                                startActivity(SettingsActivity.intent(context))
                                return@collect
                            }
                            val service = ProviderKind.fromKey(profile.provider)?.let(SetupService::forProvider) ?: return@collect
                            runCatching {
                                startActivity(ServiceSetupContract().createIntent(context, ServiceSetupRequest(service, profileId = profile.id)))
                            }.onFailure { if (it !is ActivityNotFoundException) throw it }
                        }
                    }
                    // 全部添加到播放列表: what went where, with Undo, as everywhere.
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
                    // only then), and what was copied there offered to the list. Only what was copied there: the clip has
                    // to be younger than the leaving.
                    var awaitingLens by rememberSaveable { mutableStateOf(false) }
                    var leftAt by rememberSaveable { mutableLongStateOf(0L) }
                    val windowInfo = LocalWindowInfo.current
                    // Yoin's own prompt for a link in the clipboard keeps out of it: the page takes the link.
                    val prompts = container.clipboardLinkWatcher
                    DisposableEffect(prompts) { onDispose { prompts.backOnPage(took = false) } }
                    LaunchedEffect(awaitingLens) {
                        if (!awaitingLens) return@LaunchedEffect
                        prompts.leaveToPage()
                        snapshotFlow { windowInfo.isWindowFocused }.first { !it }
                        snapshotFlow { windowInfo.isWindowFocused }.first { it }
                        awaitingLens = false
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        val copied = (clipboard?.primaryClipDescription?.timestamp ?: 0L) >= leftAt
                        prompts.backOnPage(took = copied)
                        if (copied) viewModel.onClipboard(readClipboardText(context)) else prompts.onShellFocused()
                    }
                    val scope = rememberCoroutineScope()
                    // The picture on its way to another app: one tap, one copy.
                    val handing = remember { arrayOfNulls<Job>(1) }
                    fun handOver(intent: suspend (File) -> Intent?, onOpen: () -> Unit = {}) {
                        val path = viewModel.state.value.picture?.filePath
                        if (path == null || handing[0]?.isActive == true) return
                        handing[0] = scope.launch {
                            val out = intent(File(path))
                            if (out != null && open(out)) onOpen() else container.appNotices.post(AppNotice(UiText.Res(R.string.inbox_image_lens_failed)))
                        }
                    }
                    // The song whose menu is open.
                    var menuKey by rememberSaveable { mutableStateOf<String?>(null) }
                    // The text or link whose menu is.
                    var copiedId by rememberSaveable { mutableStateOf<String?>(null) }
                    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(InboxImages.MAX_PER_SHARE)) { uris ->
                        viewModel.addPictures(uris.map { sharedImageOf(contentResolver, it) })
                    }
                    val does = remember(viewModel, container) {
                        fun say(text: Int) = container.appNotices.post(AppNotice(UiText.Res(text)))
                        ImageMenuDoes(
                            copy = { text ->
                                context.getSystemService(ClipboardManager::class.java)
                                    ?.setPrimaryClip(ClipData.newPlainText(getString(R.string.inbox_image_copy_text), text))
                                // Android 13+ says "copied" itself.
                                if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) say(R.string.inbox_image_copied)
                            },
                            google = { words ->
                                // The words chosen, as a web search in the browser.
                                val uri = GOOGLE_SEARCH.toUri().buildUpon().appendQueryParameter("q", words).build()
                                if (!open(Intent(Intent.ACTION_VIEW, uri))) say(R.string.inbox_image_google_failed)
                            },
                            savePicture = {
                                val shown = viewModel.state.value.picture
                                scope.launch {
                                    val saved = shown != null && PictureOut.save(applicationContext, File(shown.filePath), shown.mimeType)
                                    say(if (saved) R.string.inbox_image_picture_saved else R.string.inbox_image_picture_save_failed)
                                }
                            },
                            addPictures = { runCatching { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
                            sharePicture = { handOver({ PictureOut.shareIntent(context, entryId, it) }) },
                        )
                    }
                    Box(Modifier.fillMaxSize()) {
                        InboxImageScreen(
                            state = state,
                            actions = viewModel,
                            onBack = onBack,
                            onLens = {
                                handOver({ GoogleLens.intentFor(context, entryId, it, getString(R.string.inbox_image_lens_chooser)) }) {
                                    leftAt = System.currentTimeMillis()
                                    awaitingLens = true
                                }
                            },
                            does = does,
                            onSongMenu = { menuKey = it },
                            onLink = { id -> state.copied.firstOrNull { it.id == id }?.let { openCopied(container, it) } },
                            onLinkMenu = { copiedId = it },
                        )
                        CopiedMenu(container, viewModel, state, copiedId) { copiedId = null }
                        ImageTextSheet(state.split, viewModel)
                        SongMenu(container, viewModel, state, menuKey) { menuKey = null }
                        YoinSnackbarHost(
                            hostState = snackbar,
                            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 96.dp),
                        )
                    }
                }
            }
        }
    }

    /** Started; false: nothing here takes it. */
    private fun open(intent: Intent): Boolean = runCatching { startActivity(intent) }
        .onFailure { if (it !is ActivityNotFoundException && it !is SecurityException) throw it }
        .isSuccess

    private val childGate = DetailActivityLaunchGate()

    /** An album or an artist over this page. */
    private fun openChild(intent: Intent) {
        (application as YoinApplication).container.repository.prefetchDetail(intent)
        if (!childGate.tryAcquire(lifecycle.currentState == Lifecycle.State.RESUMED)) return
        try {
            launchDetailFromDetail(this, intent, fromNowPlaying = false)
        } catch (error: RuntimeException) {
            childGate.release()
            throw error
        }
    }

    override fun onResume() {
        super.onResume()
        childGate.release()
    }

    /**
     * What a copied link leads to (YOI-226). An album or an artist of the account in use opens over this page; else it goes
     * the way every kept link does, in the shell; and what nothing in Yoin opens, outside.
     */
    private fun openCopied(container: AppContainer, thing: ImageCopiedUi) {
        val url = thing.url ?: return
        val link = YoinMusicLinkParser.parse(url)
        if (link == null) {
            openLinkOutside(url)
            return
        }
        val own = container.profileManager.activeSource.value?.id?.takeIf { it == OpenInRouting.providerOf(link.service) }
        if (own != null && !link.needsRedirectResolution) {
            val id = MediaId(own, link.id).toString()
            when (thing.kind) {
                ImageCopiedKind.Album -> return openChild(AlbumDetailActivity.intent(this, id))
                ImageCopiedKind.Artist -> return openChild(ArtistDetailActivity.intent(this, id))
                else -> Unit
            }
        }
        lifecycleScope.launch {
            when (val way = container.openInCoordinator.openKept(link)) {
                is OpenInWay.External -> openLinkOutside(way.url)
                // Its songs would need a place in the Inbox: it is only a link here.
                OpenInWay.SharedPlaylist -> openLinkOutside(url)
                is OpenInWay.Hit, OpenInWay.Routed -> MainActivity.bringToFrontForOpenIn(this@InboxImageActivity)
            }
        }
    }

    /** The menu of a text or a link beside the songs. */
    @Composable
    private fun CopiedMenu(container: AppContainer, viewModel: InboxImageViewModel, state: InboxImageScreenState, id: String?, onClose: () -> Unit) {
        val thing = id?.let { k -> state.copied.firstOrNull { it.id == k } }
        val url = thing?.url
        val rows = listOfNotNull(
            if (thing?.saveIn == null) null else EntityRow(stringResource(R.string.inbox_image_save), YoinSymbols.LibraryAdd) { viewModel.saveAlbum(thing.id) },
            if (url == null || thing.kind == ImageCopiedKind.Other) {
                null
            } else {
                EntityRow(stringResource(R.string.inbox_menu_add), YoinSymbols.WatchLater) {
                    container.backgroundScope.launch {
                        val kept = container.shareToInbox.share(url).first { it != ShareToInboxState.Saving } as? ShareToInboxState.Kept ?: return@launch
                        val said = if (kept.alreadyListed) R.string.inbox_quick_add_moved else R.string.inbox_quick_add_added
                        container.appNotices.post(AppNotice(UiText.Res(said)))
                    }
                }
            },
            if (url == null) {
                null
            } else {
                EntityRow(stringResource(R.string.track_menu_share), YoinSymbols.Share) {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, detailShareText(thing.name, url))
                    open(Intent.createChooser(send, null))
                }
            },
            openInLinkLabel(url)?.let { label -> EntityRow(label, YoinSymbols.Launch) { openLinkOutside(url.orEmpty()) } },
        )
        ImageCopiedMenu(
            thing = thing,
            rows = rows,
            remove = EntityRow(stringResource(R.string.inbox_image_remove), YoinSymbols.Delete) { thing?.let { viewModel.removeCopied(it.id) } },
            onClose = onClose,
        )
    }

    /** A found song's menu, the app's own, with what this page adds to it: another song for it, or none. */
    @Composable
    private fun SongMenu(container: AppContainer, viewModel: InboxImageViewModel, state: InboxImageScreenState, key: String?, onClose: () -> Unit) {
        val song = key?.let { k -> state.songs.firstOrNull { it.key == k } } ?: return
        val track = remember(key) { viewModel.trackOf(key) } ?: return
        val active by container.profileManager.activeProfileId.collectAsState()
        val otherAccount = state.source != active
        TrackMenuSheet(
            songId = track.id.toString(),
            onDismissRequest = onClose,
            host = TrackMenuHost(
                container = container,
                trackFor = { id -> track.takeIf { it.id.toString() == id } },
                onMessage = { container.appNotices.post(AppNotice(UiText.Raw(it))) },
                onAddToPlaylist = if (state.canAddAll) ({ viewModel.openPlaylists(song.key) }) else null,
                onGoToAlbum = { openChild(AlbumDetailActivity.intent(this, it)) },
                onGoToArtist = { openChild(ArtistDetailActivity.intent(this, it)) },
                otherAccount = otherAccount,
            ),
            beforeOpenIn = listOf(TrackMenuRow(stringResource(R.string.inbox_image_swap), AddPanelSymbols.Swap) { viewModel.openWords(song.key) }),
            lastRows = listOf(TrackMenuRow(stringResource(R.string.inbox_image_remove), YoinSymbols.Delete) { viewModel.remove(song.key) }),
        )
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
