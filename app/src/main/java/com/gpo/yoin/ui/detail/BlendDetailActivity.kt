package com.gpo.yoin.ui.detail

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpo.yoin.YoinActivityRoot
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.enableYoinEdgeToEdge
import com.gpo.yoin.perf.YoinPerf
import com.gpo.yoin.player.continueon.ContinueOnWindows
import com.gpo.yoin.ui.blend.BlendDetailRoute
import com.gpo.yoin.ui.blend.BlendPageWindow
import com.gpo.yoin.ui.blend.BlendViewModel
import com.gpo.yoin.ui.blend.rememberBlendSongMenu
import com.gpo.yoin.ui.common.AppNotice
import com.gpo.yoin.ui.component.ShowAppNotices
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.experience.LocalShellChromeInsets
import com.gpo.yoin.ui.experience.TakeNowPlayingRequests
import com.gpo.yoin.ui.experience.installCoveredWindowAnimationGate
import com.gpo.yoin.ui.navigation.keyboard.PlaybackKeysActivity
import com.gpo.yoin.ui.nowplaying.NowPlayingAccessories
import com.gpo.yoin.ui.nowplaying.NowPlayingOverlayHost
import com.gpo.yoin.ui.nowplaying.NowPlayingViewModel
import com.gpo.yoin.ui.nowplaying.ProvideBarTransport
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingFrame
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * A Blend's page in a window of its own, opened and left as a playlist's is ([PlaylistDetailActivity]): the shell's
 * bar hands over to this window's, the page slides in over it, and back collapses it onto what it was opened from.
 */
class BlendDetailActivity : PlaybackKeysActivity() {
    private val detailLaunchGate = DetailActivityLaunchGate()

    // Off once the Blend is being deleted: that notice is the revealed window's.
    private val takesNotices = MutableStateFlow(true)

    override fun onResume() {
        super.onResume()
        detailLaunchGate.release()
    }

    private fun launchChildDetail(intent: Intent, fromNowPlaying: Boolean = false) {
        // The page's load starts at the tap, ahead of this gate (DetailPrefetch.kt).
        (application as YoinApplication).container.repository.prefetchDetail(intent)
        if (!detailLaunchGate.tryAcquire(lifecycle.currentState == Lifecycle.State.RESUMED)) return
        try {
            launchDetailFromDetail(this, intent, fromNowPlaying)
        } catch (error: RuntimeException) {
            detailLaunchGate.release()
            throw error
        }
    }

    // Continue On (Android 17): what another device gets when it takes this window's playback over.
    @androidx.annotation.RequiresApi(ContinueOnWindows.API)
    override fun onHandoffActivityDataRequested(
        handoffRequestInfo: android.app.HandoffActivityDataRequestInfo,
    ): android.app.HandoffActivityData = ContinueOnWindows.handoffData(this, handoffRequestInfo)

    @OptIn(ExperimentalSharedTransitionApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ContinueOnWindows.install(this)
        enableYoinEdgeToEdge()
        // A detail opened from this one covers it but keeps it alive (translucent): freeze its animations.
        installCoveredWindowAnimationGate(intent.detailWindowKey())
        applyDetailCloseTransition()
        val blendId = intent.getStringExtra(EXTRA_BLEND_ID)
        if (blendId.isNullOrBlank()) {
            finish()
            return
        }
        setContent {
            YoinActivityRoot {
                val app = LocalContext.current.applicationContext as YoinApplication
                val viewModel: BlendViewModel = viewModel(factory = BlendViewModel.Factory(blendId, app.container))
                val snackbarHostState = remember { SnackbarHostState() }
                ShowAppNotices(app.container.appNotices, snackbarHostState, takesNotices = takesNotices)

                val isPlaying by rememberDetailIsPlaying(app.container)
                val currentTrackId by rememberDetailCurrentTrackId(app.container)
                val nowPlayingViewModel: NowPlayingViewModel = viewModel(
                    factory = NowPlayingViewModel.Factory(app.container),
                )
                var nowPlayingOpen by rememberSaveable { mutableStateOf(false) }
                // The system media controls' tap, while this page is in front.
                TakeNowPlayingRequests(app.container.experienceSessionStore) { nowPlayingOpen = true }
                val miniPlayerState by rememberDetailMiniPlayerState(app.container)
                val miniPlayerProgress by rememberDetailMiniPlayerProgress(app.container)
                // The frame this window gives Now Playing (always full window), for the pill morph.
                val nowPlayingFrame = rememberNowPlayingFrame()

                // Now Playing in this window opens the page it names over this one, or reveals this one.
                fun openFromNowPlaying(kind: DetailPageKind, id: String) {
                    openFromHostedNowPlaying(
                        requested = kind,
                        requestedId = id,
                        shown = DetailPageKind.Blend,
                        shownIds = listOf(blendId),
                        onCollapse = { nowPlayingOpen = false },
                    ) {
                        YoinPerf.detailClick(kind.perfKind, id, via = "push")
                        launchChildDetail(kind.intent(this@BlendDetailActivity, id), fromNowPlaying = true)
                    }
                }

                val songMenu = rememberBlendSongMenu(
                    container = app.container,
                    covers = viewModel.coverResolver,
                    onMessage = nowPlayingViewModel::postMessage,
                    onAddToPlaylist = nowPlayingViewModel::requestAddTracksToPlaylist,
                    onGoToAlbum = { id ->
                        YoinPerf.detailClick("album", id, via = "push")
                        launchChildDetail(AlbumDetailActivity.intent(this@BlendDetailActivity, id))
                    },
                    onGoToArtist = { id ->
                        YoinPerf.detailClick("artist", id, via = "push")
                        launchChildDetail(ArtistDetailActivity.intent(this@BlendDetailActivity, id))
                    },
                )

                DetailNowPlayingWindow(nowPlayingFrame, nowPlayingOpen) { nowPlayingMorph ->
                    // The bar's playback keys (centred bar, Medium and Expanded windows).
                    ProvideBarTransport(nowPlayingViewModel, app.container.playbackManager) {
                        BlendDetailRoute(
                            viewModel = viewModel,
                            profileManager = app.container.profileManager,
                            currentTrackId = currentTrackId,
                            isPlaying = isPlaying,
                            onBackClick = { onBackPressedDispatcher.onBackPressed() },
                            onMessage = nowPlayingViewModel::postMessage,
                            onDeleted = { message ->
                                takesNotices.value = false
                                app.container.appNotices.post(AppNotice(message))
                            },
                            songMenu = songMenu,
                            window = BlendPageWindow(
                                onLeavePage = {
                                    // The covered shell bar is nav chrome again before the reveal.
                                    endShellHandoff()
                                    finish()
                                },
                                morphBarOnBack = intent.getBooleanExtra(DETAIL_EXTRA_FROM_SHELL, false) ||
                                    intent.getBooleanExtra(DETAIL_EXTRA_BAR_MORPH, false),
                                bridgeBackToShell = intent.getBooleanExtra(DETAIL_EXTRA_FROM_SHELL, false),
                                navSection = intent.detailOriginSection(),
                                enterBarHandoff = intent.getBooleanExtra(DETAIL_EXTRA_BAR_HANDOFF, false),
                                barExitsOnBack = intent.detailBarExitsOnBack(),
                            ),
                            miniPlayerState = miniPlayerState,
                            playbackProgress = miniPlayerProgress,
                            nowPlayingOpen = nowPlayingOpen,
                            onOpenNowPlaying = { nowPlayingOpen = true },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    NowPlayingOverlayHost(
                        viewModel = nowPlayingViewModel,
                        container = app.container,
                        expanded = nowPlayingOpen,
                        onExpandedChange = { nowPlayingOpen = it },
                        onAlbumClick = { id -> openFromNowPlaying(DetailPageKind.Album, id) },
                        onArtistClick = { id -> openFromNowPlaying(DetailPageKind.Artist, id) },
                        onPlaylistClick = { id -> openFromNowPlaying(DetailPageKind.Playlist, id) },
                        onBlendClick = { id -> openFromNowPlaying(DetailPageKind.Blend, id) },
                        // The pill on this page's bar grows into the player's cover.
                        sharedTransitionScope = nowPlayingMorph,
                    )
                    NowPlayingAccessories(
                        viewModel = nowPlayingViewModel,
                        container = app.container,
                    )

                    YoinSnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            // Clear of the window's bar, as the other detail pages' notices sit.
                            .padding(
                                bottom = LocalShellChromeInsets.current.calculateBottomPadding(),
                                start = 12.dp,
                                end = 12.dp,
                            ),
                    )
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        publishShellHandoffSettled()
    }

    override fun onDestroy() {
        super.onDestroy()
        retireShellHandoff()
    }

    companion object {
        internal const val EXTRA_BLEND_ID = "blendId"

        fun intent(context: Context, blendId: String): Intent =
            Intent(context, BlendDetailActivity::class.java)
                .putExtra(EXTRA_BLEND_ID, blendId)
    }
}
