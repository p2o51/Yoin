package com.gpo.yoin.ui.inbox.share

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.gpo.yoin.MainActivity
import com.gpo.yoin.YoinApplication
import android.net.Uri
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.inbox.image.sharedImageOf
import com.gpo.yoin.ui.inbox.image.InboxImageActivity
import android.provider.OpenableColumns
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxAudioFiles
import com.gpo.yoin.data.inbox.InboxPlaylistTrack
import com.gpo.yoin.data.inbox.ShareToInbox
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.data.openin.OpenInWay
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.enableYoinEdgeToEdge
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.inbox.InboxTextListActions
import com.gpo.yoin.ui.inbox.InboxTextListContent
import com.gpo.yoin.ui.inbox.InboxTextListDraft
import com.gpo.yoin.ui.inbox.InboxTextSongUi
import com.gpo.yoin.ui.inbox.openKeptElsewhere
import com.gpo.yoin.ui.inbox.textListDraft
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Share to Yoin (YOI-46): Yoin in another app's share sheet ("存入收件箱 / Save to Inbox"), for text with a music
 * link in it. Readwise-style "save for later": the link goes into the Inbox at once ([ShareToInbox]) and a small
 * sheet says so over the app it came from — no app shell, no Yoin opening. The sheet leaves on its own about
 * 2.5 s after it has settled and nothing touched it (longer under TalkBack), on a tap outside, a drag down, back,
 * or 完成 / Done; while the link is being read it stays until the read ends or 8 s pass. The work goes on in
 * the app's scope whatever the sheet does.
 *
 * Its own task, out of Recents, see-through (`Theme.Yoin.ShareSheet`: the sheet draws its scrim and rises on its
 * own spring), finished with the sheet. 在 Yoin 中打开 / Open in Yoin is the old share target's way: the link
 * opened in Yoin now ([open]: a song or album also searched; a playlist or artist never by its name). Back surface: a modal sheet over another app; back closes it.
 */
class ShareToInboxActivity : ComponentActivity() {
    private val model: ShareToInboxViewModel by viewModels { ShareToInboxViewModel.Factory }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableYoinEdgeToEdge()
        super.onCreate(savedInstanceState)
        val files = sharedFiles(intent)
        val text = if (files.isEmpty()) sharedText(intent) else null
        // Brought back after the process went (the share was already kept then), or nothing to read: no sheet.
        val state = model.session ?: when {
            savedInstanceState != null -> null
            text != null -> model.start(text)
            files.isNotEmpty() -> startFiles(files)
            else -> null
        }
        if (state == null) {
            finish()
            return
        }
        show(state)
    }

    // A second share while the sheet is still up (its own single task): that one is shown instead.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val files = sharedFiles(intent)
        val text = if (files.isEmpty()) sharedText(intent) else null
        if (text != null) {
            setIntent(intent)
            show(model.start(text, again = true))
            return
        }
        if (files.isEmpty()) return
        setIntent(intent)
        show(startFiles(files, again = true))
    }

    /**
     * Files are read through the grant the share came with, and that grant lasts only as long as this activity: the
     * copy into the app must be done before it finishes ([finishWhenCopied]).
     */
    private var copying: StateFlow<ShareToInboxState>? = null

    private var finishing = false

    /** Pictures (YOI-97) go in as image entries; anything else as audio. */
    private fun startFiles(files: List<Uri>, again: Boolean = false): StateFlow<ShareToInboxState> =
        startFilesNow(files, again).also { copying = it }

    private fun startFilesNow(files: List<Uri>, again: Boolean): StateFlow<ShareToInboxState> {
        val images = files.filter { isImage(it) }
        return if (images.isNotEmpty()) {
            model.startImages(images.map { sharedImageOf(contentResolver, it, intent?.type) }, sourceAppName(), again)
        } else {
            model.startFiles(files.map(::sharedAudioOf), sourceAppName())
        }
    }

    private fun isImage(uri: Uri): Boolean {
        val type = runCatching { contentResolver.getType(uri) }.getOrNull() ?: intent?.type
        return type?.startsWith("image/") == true
    }

    /** A shared file as the Inbox reads it: its name, type and size from the provider, opened on demand. */
    private fun sharedAudioOf(uri: Uri): InboxAudioFiles.SharedAudio {
        val resolver = contentResolver
        var name: String? = null
        var size: Long? = null
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    name = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let(cursor::getString)
                    size = cursor.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !cursor.isNull(it) }?.let(cursor::getLong)
                }
            }
        }
        return InboxAudioFiles.SharedAudio(
            name = name ?: uri.lastPathSegment,
            mimeType = runCatching { resolver.getType(uri) }.getOrNull() ?: intent?.type,
            sizeBytes = size,
            open = { resolver.openInputStream(uri) },
        )
    }

    /** The app the files came from, as it names itself ("微信"); null for a file manager or when unknown. */
    private fun sourceAppName(): String? {
        val pkg = referrer?.takeIf { it.scheme == "android-app" }?.host ?: callingPackage ?: return null
        if (pkg == packageName || pkg in FILE_MANAGERS) return null
        return runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        }.getOrNull()?.takeIf(String::isNotBlank)
    }

    private fun show(state: StateFlow<ShareToInboxState>) {
        setContent {
            YoinTheme {
                androidx.compose.runtime.key(state) {
                    ShareToInboxHost(
                        state = state,
                        onOpen = { shown -> open(shown) },
                        onFinished = ::finishWhenCopied,
                        onKeepText = ::keepText,
                    )
                }
            }
        }
    }

    private var opening = false

    /**
     * Shared text that reads as a song list (#yoin:#120): its ticked songs kept as one playlist entry, then matched
     * in each account in the background (the app's scope: the sheet is already leaving).
     */
    private fun keepText(draft: InboxTextListDraft, name: String, artistLine: String) {
        val tracks = draft.songs.filter { it.picked }.map { InboxPlaylistTrack(title = it.title, artists = listOfNotNull(it.artist)) }
        if (tracks.isEmpty()) return
        val container = (application as YoinApplication).container
        container.backgroundScope.launch {
            val kept = container.inboxCoordinator.repository.keepTextPlaylist(name = name, artistLine = artistLine, tracks = tracks)
            container.inboxPlaylistMatcher.enqueue(kept.entry.id)
        }
    }

    /**
     * 在 Yoin 中打开: a kept link through Open in Yoin's routing for kept links ([Dependencies.openKept]). What opens
     * in Yoin brings Yoin forward; a NetEase / QQ Music playlist no account opens shows the Inbox's page of its
     * songs; a playlist or artist nothing in Yoin opens goes to its own app (or the browser), Yoin left where it is.
     */
    @VisibleForTesting
    internal fun open(state: ShareToInboxState) {
        if (opening) return
        val hooks = dependencies()
        when (state) {
            is ShareToInboxState.Kept -> {
                // A picture (YOI-97): it opens on its own page, where its songs are.
                if (state.kind == InboxKind.Image) {
                    startActivity(InboxImageActivity.intent(this, state.entryId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    finish()
                    return
                }
                // Audio of its own (a Navidrome share, a file): no link Yoin opens; Yoin comes forward to it.
                val link = state.link ?: run {
                    MainActivity.bringForward(this)
                    finish()
                    return
                }
                opening = true
                lifecycleScope.launch {
                    val way = hooks.openKept(link, state.metadata)
                    if (way !is OpenInWay.External) MainActivity.bringForward(this@ShareToInboxActivity)
                    openKeptElsewhere(way, state.entryId)
                    finish()
                }
                return
            }
            is ShareToInboxState.NoLink -> hooks.openText(state.text)
            is ShareToInboxState.Refused -> {
                finish()
                return
            }
            ShareToInboxState.Saving -> return
        }
        MainActivity.bringForward(this)
        finish()
    }

    /**
     * The sheet is done. Shared files still being copied in (the sheet dismissed at once, a large picture): the
     * window goes now, out of the way, but the activity — and with it the share's grant to read them — stays until
     * the copy is done ([COPY_WAIT_MS] at most).
     */
    private fun finishWhenCopied() {
        val session = copying
        if (session == null || session.value != ShareToInboxState.Saving) {
            finish()
            return
        }
        if (finishing) return
        finishing = true
        moveTaskToBack(true)
        lifecycleScope.launch {
            withTimeoutOrNull(COPY_WAIT_MS) { session.first { it != ShareToInboxState.Saving } }
            finish()
        }
    }

    override fun finish() {
        super.finish()
        // The sheet's own fall is the motion: no window animation on top of it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    /** What the sheet reaches: the app's share-to-Inbox and Open in Yoin; tests put fakes in. */
    internal class Dependencies(
        val share: (String) -> StateFlow<ShareToInboxState>,
        val shareFiles: (List<InboxAudioFiles.SharedAudio>, String?) -> StateFlow<ShareToInboxState> = { _, _ ->
            MutableStateFlow(ShareToInboxState.Refused("", ShareToInboxState.Refused.Reason.FileUnreadable))
        },
        val shareImages: (List<InboxImages.SharedImage>, String?) -> StateFlow<ShareToInboxState> = { _, _ ->
            MutableStateFlow(ShareToInboxState.Refused("", ShareToInboxState.Refused.Reason.FileUnreadable))
        },
        val openKept: suspend (YoinMusicLink, MusicLinkMetadata?) -> OpenInWay,
        val openText: (String) -> Unit,
    )

    private fun dependencies(): Dependencies = testDependencies ?: (application as YoinApplication).container.let { container ->
        Dependencies(
            share = container.shareToInbox::share,
            openKept = container.openInCoordinator::openKept,
            openText = container.openInCoordinator::openShared,
        )
    }

    internal companion object {
        @VisibleForTesting
        @Volatile
        var testDependencies: Dependencies? = null

        /** The longest the activity outlives its sheet for shared files still being copied in. */
        const val COPY_WAIT_MS = 60_000L

        /** Settled and untouched this long, the sheet goes (TalkBack asks for longer: the system's own time). */
        const val IDLE_DISMISS_MS = 2_500L

        /** No link found: a little longer to read why and choose Search. */
        const val NO_LINK_DISMISS_MS = 5_000L

        /** The longest the sheet waits for the link to be read before it counts as settled. */
        const val READ_WAIT_MS = 8_000L

        /** File managers: a file shared from one says only "file", not the app's name. */
        private val FILE_MANAGERS = setOf(
            "com.google.android.documentsui",
            "com.android.documentsui",
            "com.google.android.apps.nbu.files",
        )

        /** Files shared in: none when the share is text (some apps add the link as a stream too). */
        fun sharedFiles(intent: Intent?): List<Uri> =
            if (intent?.type?.startsWith("text/") == true) emptyList() else sharedAudio(intent)

        /** Streams shared in ([Intent.ACTION_SEND] or [Intent.ACTION_SEND_MULTIPLE]). */
        fun sharedAudio(intent: Intent?): List<Uri> {
            val send = intent?.takeIf { it.action == Intent.ACTION_SEND || it.action == Intent.ACTION_SEND_MULTIPLE } ?: return emptyList()
            val streams = buildList {
                if (send.action == Intent.ACTION_SEND) {
                    send.streamExtra()?.let(::add)
                } else {
                    addAll(send.streamExtras())
                }
                val clip = send.clipData
                if (clip != null) for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let(::add)
            }
            return streams.filter { it.scheme == "content" || it.scheme == "file" }.distinct()
        }

        private fun Intent.streamExtra(): Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(Intent.EXTRA_STREAM)
        }

        private fun Intent.streamExtras(): List<Uri> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            @Suppress("DEPRECATION")
            getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        }

        /**
         * The text shared, the subject after it: some apps put the title in one and the link in the other. The
         * clip's text when there is no extra text.
         */
        fun sharedText(intent: Intent?): String? {
            val send = intent?.takeIf { it.action == Intent.ACTION_SEND } ?: return null
            val text = send.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                ?: send.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
            val subject = send.getStringExtra(Intent.EXTRA_SUBJECT)
            return listOfNotNull(text, subject)
                .map(String::trim)
                .filter(String::isNotEmpty)
                .distinct()
                .joinToString("\n")
                .takeIf(String::isNotEmpty)
        }
    }

    /** Holds the share's state across a configuration change; the work itself is the app's ([ShareToInbox]). */
    internal class ShareToInboxViewModel(private val app: YoinApplication) : ViewModel() {
        var session: StateFlow<ShareToInboxState>? = null
            private set

        fun start(text: String, again: Boolean = false): StateFlow<ShareToInboxState> {
            if (!again) session?.let { return it }
            val share = testDependencies?.share ?: app.container.shareToInbox::share
            return share(text).also { session = it }
        }

        /** Audio files shared in from [appName] (null: a file manager, or not known). */
        fun startFiles(files: List<InboxAudioFiles.SharedAudio>, appName: String?): StateFlow<ShareToInboxState> {
            testDependencies?.let { return it.shareFiles(files, appName).also { flow -> session = flow } }
            val label = appName?.let { app.getString(R.string.inbox_original_file_from, it) }
                ?: app.getString(R.string.inbox_original_file)
            return app.container.shareToInbox.shareFiles(files, appName, label).also { session = it }
        }

        /** Pictures shared in from [appName] (YOI-97). */
        fun startImages(images: List<InboxImages.SharedImage>, appName: String?, again: Boolean): StateFlow<ShareToInboxState> {
            if (!again) session?.let { return it }
            testDependencies?.let { return it.shareImages(images, appName).also { flow -> session = flow } }
            return app.container.shareToInbox.shareImages(images, appName, appName).also { session = it }
        }

        companion object {
            val Factory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
                    val app = extras[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as YoinApplication
                    return ShareToInboxViewModel(app) as T
                }
            }
        }
    }
}

/**
 * The sheet over the see-through window, and its leaving: [ShareToInboxActivity.IDLE_DISMISS_MS] after it settles
 * with no touch (a touch starts the wait again), a tap outside, a drag down, back, Done.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShareToInboxHost(
    state: StateFlow<ShareToInboxState>,
    onOpen: (ShareToInboxState) -> Unit,
    onFinished: () -> Unit,
    onKeepText: (InboxTextListDraft, name: String, artistLine: String) -> Unit = { _, _, _ -> },
) {
    val shown by state.collectAsState()
    // Text with no link that reads as a song list (#yoin:#120): its confirm page, which waits for the listener.
    val noLinkText = (shown as? ShareToInboxState.NoLink)?.text
    var textList by remember(noLinkText) { mutableStateOf(noLinkText?.let(::textListDraft)) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var leaving by remember { mutableStateOf(false) }
    val leave: () -> Unit = {
        if (!leaving) {
            leaving = true
            scope.launch { sheetState.hide() }.invokeOnCompletion { onFinished() }
        }
    }
    var touches by remember { mutableIntStateOf(0) }
    if (textList == null) LeaveWhenIdle(shown = shown, touches = touches, leave = leave)
    val reduced = rememberReducedMotion()
    YoinModalBottomSheet(
        onDismissRequest = onFinished,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = { BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) },
    ) {
        val draft = textList
        if (draft != null) {
            fun change(songs: (List<InboxTextSongUi>) -> List<InboxTextSongUi>) {
                textList = draft.copy(songs = songs(draft.songs))
            }
            InboxTextListContent(
                draft = draft,
                actions = InboxTextListActions(
                    toggle = { i -> change { l -> l.mapIndexed { j, s -> if (j == i) s.copy(picked = !s.picked) else s } } },
                    swap = { i -> change { l -> l.mapIndexed { j, s -> if (j == i) s.swappedSong() else s } } },
                    swapAll = { change { l -> l.map { it.swappedSong() } } },
                    save = { name, artistLine ->
                        onKeepText(draft, name, artistLine)
                        leave()
                    },
                ),
                modifier = Modifier.navigationBarsPadding().padding(bottom = 16.dp),
            )
            return@YoinModalBottomSheet
        }
        ShareToInboxSheetContent(
            state = shown,
            onOpen = { onOpen(shown) },
            onDone = leave,
            reducedMotion = reduced,
            modifier = Modifier
                .navigationBarsPadding()
                // Any touch on the sheet is the listener still here: the idle wait starts over.
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial)
                            touches++
                        }
                    }
                },
        )
    }
}

/**
 * The receipt's leaving, shared by the share sheet and the Inbox's own "+" sheet after a pasted link (YOI-63):
 * [leave] runs [ShareToInboxActivity.IDLE_DISMISS_MS] after [shown] has settled (the link read, or
 * [ShareToInboxActivity.READ_WAIT_MS] gone by) with no touch — [touches] going up starts the wait again — and
 * longer where TalkBack asks for it (the system's recommended timeout).
 */
@Composable
internal fun LeaveWhenIdle(shown: ShareToInboxState, touches: Int, leave: () -> Unit) {
    var waitedOut by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(ShareToInboxActivity.READ_WAIT_MS)
        waitedOut = true
    }
    val settled = when (shown) {
        ShareToInboxState.Saving -> waitedOut
        is ShareToInboxState.NoLink, is ShareToInboxState.Refused -> true
        is ShareToInboxState.Kept -> !shown.resolving || waitedOut
    }
    val accessibility = LocalAccessibilityManager.current
    val idle = if (shown is ShareToInboxState.NoLink || shown is ShareToInboxState.Refused) ShareToInboxActivity.NO_LINK_DISMISS_MS else ShareToInboxActivity.IDLE_DISMISS_MS
    val timeout = accessibility?.calculateRecommendedTimeoutMillis(
        idle,
        containsIcons = true,
        containsText = true,
        containsControls = true,
    ) ?: idle
    val currentLeave by rememberUpdatedState(leave)
    LaunchedEffect(settled, touches, timeout) {
        if (!settled) return@LaunchedEffect
        delay(timeout)
        currentLeave()
    }
}

/** Battery saver or low RAM (the reduced motion profile), or the system's "remove animations". */
@Composable
private fun rememberReducedMotion(): Boolean {
    val profile = LocalMotionProfile.current
    val scale = rememberCoroutineScope().coroutineContext[androidx.compose.ui.MotionDurationScale]
    return profile == MotionProfile.AdaptiveReduced || scale?.scaleFactor == 0f
}

/** A fixed state, for previews, renders and tests. */
internal fun fixedShareState(state: ShareToInboxState): StateFlow<ShareToInboxState> = MutableStateFlow(state)

private fun InboxTextSongUi.swappedSong() = if (artist == null) this else copy(title = artist, artist = title)
