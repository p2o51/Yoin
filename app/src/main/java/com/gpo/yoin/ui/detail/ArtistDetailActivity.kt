package com.gpo.yoin.ui.detail

import com.gpo.yoin.ui.shareelsewhere.ShareElsewhere
import com.gpo.yoin.player.continueon.ContinueOnWindows
import com.gpo.yoin.ui.experience.TakeNowPlayingRequests
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpo.yoin.R
import com.gpo.yoin.YoinActivityRoot
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.WebLinkKind
import com.gpo.yoin.enableYoinEdgeToEdge
import com.gpo.yoin.perf.YoinPerf
import com.gpo.yoin.ui.experience.installCoveredWindowAnimationGate
import com.gpo.yoin.ui.nowplaying.NowPlayingAccessories
import com.gpo.yoin.ui.nowplaying.NowPlayingOverlayHost
import com.gpo.yoin.ui.nowplaying.NowPlayingViewModel
import com.gpo.yoin.ui.nowplaying.ProvideBarTransport
import com.gpo.yoin.ui.nowplaying.ProvideBesidePanelWindowInfo
import com.gpo.yoin.ui.nowplaying.pageBesideNowPlayingPanel
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingFrame
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingPanelInset
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingPanelMotion
import com.gpo.yoin.ui.navigation.keyboard.PlaybackKeysActivity

/**
 * Standalone Activity for an artist detail page. Opening an album from here
 * launches [AlbumDetailActivity] as another Activity, so each hop gets the
 * device-native cross-Activity predictive back.
 */
class ArtistDetailActivity : PlaybackKeysActivity() {
    private val detailLaunchGate = DetailActivityLaunchGate()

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
        val artistId = intent.getStringExtra(EXTRA_ARTIST_ID)
        if (artistId.isNullOrBlank()) {
            finish()
            return
        }
        setContent {
            YoinActivityRoot {
                val context = LocalContext.current
                val app = context.applicationContext as YoinApplication
                val viewModel: ArtistDetailViewModel = viewModel(
                    factory = ArtistDetailViewModel.Factory(artistId, app.container),
                )
                val uiState by viewModel.uiState.collectAsState()
                val isPlaying by rememberDetailIsPlaying(app.container)

                // A "Most Played" row plays the user's own most-played songs
                // from that row on (the list the page shows, in its order).
                fun playMostPlayed(startIndex: Int) {
                    val tracks = viewModel.getMostPlayedTracks()
                    if (tracks.isEmpty()) return
                    app.container.profileManager.activeSource.value?.let { source ->
                        app.container.playbackManager.play(
                            tracks = tracks,
                            startIndex = startIndex.coerceIn(0, tracks.lastIndex),
                            source = source,
                            activityContext = viewModel.playbackContext(),
                        )
                    }
                }

                // Plays made while this page was covered show up in Most Played
                // when the user comes back to it.
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshPersonal() }

                // Now Playing is hosted IN THIS window: the pill opens it in
                // place and back collapses it back onto this page — no shell
                // relaunch, no home cameo, and the back stack stays truthful.
                val nowPlayingViewModel: NowPlayingViewModel = viewModel(
                    factory = NowPlayingViewModel.Factory(app.container),
                )
                var nowPlayingOpen by rememberSaveable { mutableStateOf(false) }
                // The system media controls' tap, while this page is in front.
                TakeNowPlayingRequests(app.container.experienceSessionStore) { nowPlayingOpen = true }

                val miniPlayerState by rememberDetailMiniPlayerState(app.container)
                val miniPlayerProgress by rememberDetailMiniPlayerProgress(app.container)
                // A Medium window opens Now Playing as a side panel: the page
                // gives up its width and reads as a handset (断点交接 §3.4).
                val nowPlayingFrame = rememberNowPlayingFrame(nowPlayingViewModel)
                val nowPlayingPanelMotion = rememberNowPlayingPanelMotion()
                val nowPlayingPanel = rememberNowPlayingPanelInset(nowPlayingFrame, nowPlayingOpen, nowPlayingPanelMotion)

                // Now Playing in this window opens the page it names over this one. When it
                // names this page (this artist's "Playing from"), the page is revealed instead.
                fun openFromNowPlaying(kind: DetailPageKind, id: String) {
                    openFromHostedNowPlaying(
                        requested = kind,
                        requestedId = id,
                        shown = DetailPageKind.Artist,
                        shownIds = listOf(artistId, (uiState as? ArtistDetailUiState.Content)?.artistId),
                        panelAvailable = nowPlayingFrame.panelAvailable,
                        onStepBackToPanel = { nowPlayingViewModel.setMediumFullscreen(false) },
                        onCollapse = { nowPlayingOpen = false }
                    ) {
                        YoinPerf.detailClick(kind.perfKind, id, via = "push")
                        launchChildDetail(kind.intent(this@ArtistDetailActivity, id), fromNowPlaying = true)
                    }
                }

                // ▾: Add to queue, Open in Spotify / Apple Music; Share carries the link.
                val webLink = rememberDetailWebLink(app.container, WebLinkKind.Artist, artistId)
                val menu = rememberDetailMenu(
                    container = app.container,
                    link = webLink,
                    provider = MediaId.parseOrNull(artistId)?.provider,
                    tracks = { viewModel.getAllTracks() },
                    onMessage = nowPlayingViewModel::postMessage,
                    onAddToPlaylist = null,
                    onAddToInbox = artistInboxAdd(app.container, artistId),
                )

                DetailNowPlayingWindow(nowPlayingFrame, nowPlayingOpen) { nowPlayingMorph ->
                // The bar's playback keys (centred bar, Medium and Expanded windows).
                ProvideBarTransport(nowPlayingViewModel, app.container.playbackManager) {
                ProvideBesidePanelWindowInfo(nowPlayingPanel) {
                ArtistDetailScreen(
                    uiState = uiState,
                    // Toolbar arrow routes through the dispatcher so it plays the
                    // SAME commit choreography as a system back (card collapse +
                    // bar scrub + content fade in DetailPredictiveBackCollapse's
                    // no-gesture path) — one back language per page class.
                    onBackClick = { onBackPressedDispatcher.onBackPressed() },
                    onLeavePage = {
                        // Pre-morph the covered shell bar to nav chrome so the reveal
                        // after the dissolve matches the scrubbed detail bar.
                        endShellHandoff()
                        finish()
                    },
                    morphBarOnBack = intent.getBooleanExtra(DETAIL_EXTRA_FROM_SHELL, false) ||
                        intent.getBooleanExtra(DETAIL_EXTRA_BAR_MORPH, false),
                    bridgeBackToShell = intent.getBooleanExtra(DETAIL_EXTRA_FROM_SHELL, false),
                    navSection = intent.detailOriginSection(),
                    enterBarHandoff = intent.getBooleanExtra(DETAIL_EXTRA_BAR_HANDOFF, false),
                    barExitsOnBack = intent.detailBarExitsOnBack(),
                    onAlbumClick = { albumId ->
                        YoinPerf.detailClick("album", albumId, via = "push")
                        launchChildDetail(
                            AlbumDetailActivity.intent(this@ArtistDetailActivity, albumId),
                        )
                    },
                    onRetry = viewModel::retry,
                    onToggleFollow = viewModel::toggleFollow,
                    onPlay = { viewModel.playArtist(app.container, shuffle = false) },
                    onShuffle = { viewModel.playArtist(app.container, shuffle = true) },
                    menu = menu,
                    onMostPlayedClick = { index -> playMostPlayed(index) },
                    onShare = {
                        val title = (uiState as? ArtistDetailUiState.Content)?.artistName
                            ?: context.getString(R.string.detail_share_artist)
                        val text = detailShareText(title, webLink)
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, text)
                        }
                        context.startActivity(Intent.createChooser(send, null))
                    },
                    onShareElsewhere = (uiState as? ArtistDetailUiState.Content)?.let { content ->
                        {
                            ShareElsewhere.open(
                                context,
                                ShareElsewhere.artistSubject(context, app.container, artistId, content.artistName, content.heroUrl, webLink),
                            )
                        }
                    },
                    isPlaying = isPlaying,
                    onOpenNowPlaying = { nowPlayingOpen = true },
                    nowPlayingOpen = nowPlayingOpen,

                    miniPlayerState = miniPlayerState,
                    playbackProgress = miniPlayerProgress,
                    modifier = Modifier
                        .fillMaxSize()
                        .pageBesideNowPlayingPanel(nowPlayingPanel),
                )
                }
                }

                NowPlayingOverlayHost(

                    viewModel = nowPlayingViewModel,
                    container = app.container,
                    expanded = nowPlayingOpen,
                    onExpandedChange = { nowPlayingOpen = it },
                    onAlbumClick = { id -> openFromNowPlaying(DetailPageKind.Album, id) },
                    onArtistClick = { id -> openFromNowPlaying(DetailPageKind.Artist, id) },
                    onPlaylistClick = { id -> openFromNowPlaying(DetailPageKind.Playlist, id) },
                    onBlendClick = { blendId ->
                        nowPlayingOpen = false
                        com.gpo.yoin.ui.blend.openBlendFromDetailActivity(
                            this@ArtistDetailActivity,
                            app.container,
                            blendId,
                        )
                    },
                    panelMotion = nowPlayingPanelMotion,
                    // The pill on this page's bar grows into the player's cover.
                    sharedTransitionScope = nowPlayingMorph,
                )
                NowPlayingAccessories(
                    viewModel = nowPlayingViewModel,
                    container = app.container,
                    // This window's one snackbar: it shows the app's notices too.
                    showAppNotices = true,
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
        internal const val EXTRA_ARTIST_ID = "artistId"

        fun intent(context: Context, artistId: String): Intent =
            Intent(context, ArtistDetailActivity::class.java)
                .putExtra(EXTRA_ARTIST_ID, artistId)
    }
}
