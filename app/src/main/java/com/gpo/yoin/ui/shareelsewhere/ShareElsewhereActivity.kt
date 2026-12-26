package com.gpo.yoin.ui.shareelsewhere

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.gpo.yoin.R
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereServices
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereSession
import com.gpo.yoin.data.shareelsewhere.ShareSubject
import com.gpo.yoin.data.shareelsewhere.shareRegion
import com.gpo.yoin.data.shareelsewhere.shareRegionStorefront
import com.gpo.yoin.enableYoinEdgeToEdge
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.ui.component.moving
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.theme.YoinTheme

/**
 * Long-press Share's panel (docs/share-elsewhere.md), a sheet of its own window so it can rise over any page
 * (a detail page, the shell, Now Playing) and outlive the track menu that opened it. Translucent, no window
 * animation: the sheet's own rise is the motion; the system back and a drag down close it the M3 way, and the
 * Activity finishes with it.
 */
class ShareElsewhereActivity : ComponentActivity() {
    private val model: ShareElsewhereViewModel by viewModels { ShareElsewhereViewModel.Factory }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableYoinEdgeToEdge()
        super.onCreate(savedInstanceState)
        val session = model.session(intent) ?: run {
            finish()
            return
        }
        setContent {
            YoinTheme {
                val state by session.state.collectAsState()
                val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                val windowInfo = LocalWindowInfo.current
                // The menu this was opened from goes once the panel is over it.
                LaunchedEffect(sheetState) {
                    snapshotFlow { runCatching { sheetState.requireOffset() }.getOrNull() }
                        .first { it != null && it <= windowInfo.containerSize.height * UP_TOP }
                    ShareElsewhere.onPanelUp()
                }
                var repick by rememberSaveable { mutableStateOf<String?>(null) }
                val actions = remember(session) {
                    actions(session, state.subject, onRepick = { repick = it.name })
                }
                YoinModalBottomSheet(
                    onDismissRequest = { finish() },
                    sheetState = sheetState,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    // The top is the content's own (ShareSheetTop): it clears the status bar only once the sheet
                    // reaches it. The navigation bar is padded inside the scroll, so the last row clears it.
                    contentWindowInsets = { BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Horizontal) },
                    dragHandle = null,
                ) {
                    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    val statusBar = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
                    ShareSheetTop(
                        clearancePx = { sheetTopClearancePx(statusBar, runCatching { sheetState.requireOffset() }.getOrNull()) },
                        modifier = Modifier.fillMaxHeight(SHEET_HEIGHT),
                    ) {
                        ShareElsewhereContent(state = state, actions = actions, bottomPadding = navBottom)
                    }
                }
                // A card's 搜索: a second sheet over the panel, for that service alone.
                val repickService = repick?.let { name -> YoinMusicLinkService.entries.firstOrNull { it.name == name } }
                if (repickService != null) {
                    val repickSheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                    val scope = rememberCoroutineScope()
                    YoinModalBottomSheet(
                        onDismissRequest = { repick = null },
                        sheetState = repickSheet,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        contentWindowInsets = { BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Horizontal) },
                        dragHandle = null,
                    ) {
                        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                        val statusBar = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
                        ShareSheetTop(
                            clearancePx = {
                                sheetTopClearancePx(statusBar, runCatching { repickSheet.requireOffset() }.getOrNull())
                            },
                        ) {
                            RepickContent(
                                service = repickService,
                                state = state,
                                onSearch = { query -> session.searchService(repickService, query) },
                                onPick = { candidate ->
                                    session.pick(repickService, candidate)
                                    scope.launch { repickSheet.hide() }.invokeOnCompletion { repick = null }
                                },
                                onRetry = { session.retry(repickService) },
                                bottomPadding = navBottom,
                                sheetMoving = { repickSheet.moving },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun finish() {
        super.finish()
        ShareElsewhere.onPanelUp()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    private fun actions(
        session: ShareElsewhereSession,
        subject: ShareSubject,
        onRepick: (YoinMusicLinkService) -> Unit,
    ) = ShareElsewhereActions(
        onShare = { candidate -> send(ShareElsewhereServices.shareText(candidate.title, candidate.artist, candidate.url)) },
        onShareAggregate = { url -> send(ShareElsewhereServices.shareText(subject.title, subject.artist, url)) },
        onCopy = { url -> copy(url) },
        onOpen = { url -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
        onRetry = session::retry,
        onSearch = session::search,
        onShareTextOnly = { send(ShareElsewhereServices.shareText(subject.title, subject.artist, null)) },
        onRepick = onRepick,
        onSearchService = session::searchService,
        onPick = session::pick,
    )

    private fun send(text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching { startActivity(Intent.createChooser(intent, null)) }
    }

    private fun copy(url: String) {
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.share_elsewhere_copy_link), url))
        // Android 13 and later confirm a copy themselves.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(this, R.string.share_elsewhere_copied, Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        const val SHEET_HEIGHT = 0.9f

        /** The sheet's top at this share of the window: over a song's menu, with little of its rise left. */
        const val UP_TOP = 0.3f
    }
}

/** Holds the open panel's searches across a rotation or a window resize. */
internal class ShareElsewhereViewModel(private val app: YoinApplication) : ViewModel() {
    private var session: ShareElsewhereSession? = null

    fun session(intent: Intent): ShareElsewhereSession? {
        session?.let { return it }
        val raw = intent.getStringExtra(ShareElsewhere.EXTRA_SUBJECT) ?: return null
        val subject = runCatching { ShareElsewhere.json.decodeFromString(ShareSubject.serializer(), raw) }.getOrNull()
            ?.takeIf { it.title.isNotBlank() }
            ?: return null
        val container = app.container
        val friends = container.friendsAppsStore.friendsApps.value
        return ShareElsewhereSession(
            subject = subject,
            services = ShareElsewhereServices.forSubject(subject, container.linkServiceSwitches.enabled(), friends),
            friends = friends.toSet(),
            searcher = container.shareElsewhereSearcher,
            aggregate = container.aggregateLinkClient,
            scope = viewModelScope,
            region = shareRegion(),
            storefront = shareRegionStorefront(),
        ).also {
            session = it
            it.start()
        }
    }

    override fun onCleared() {
        session?.close()
    }

    companion object {
        val Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
                val app = extras[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as YoinApplication
                return ShareElsewhereViewModel(app) as T
            }
        }
    }
}
