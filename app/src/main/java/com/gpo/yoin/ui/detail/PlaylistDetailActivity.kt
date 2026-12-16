package com.gpo.yoin.ui.detail

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpo.yoin.R
import com.gpo.yoin.data.source.WebLinkKind
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.YoinActivityRoot
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.enableYoinEdgeToEdge
import com.gpo.yoin.perf.YoinPerf
import com.gpo.yoin.player.continueon.ContinueOnWindows
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.ShowAppNotices
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.experience.LocalShellChromeInsets
import com.gpo.yoin.ui.experience.TakeNowPlayingRequests
import com.gpo.yoin.ui.experience.installCoveredWindowAnimationGate
import com.gpo.yoin.ui.navigation.trackCoverArtId
import com.gpo.yoin.ui.nowplaying.NowPlayingAccessories
import com.gpo.yoin.ui.nowplaying.NowPlayingOverlayHost
import com.gpo.yoin.ui.nowplaying.NowPlayingViewModel
import com.gpo.yoin.ui.nowplaying.ProvideBarTransport
import com.gpo.yoin.ui.nowplaying.ProvideBesidePanelWindowInfo
import com.gpo.yoin.ui.nowplaying.pageBesideNowPlayingPanel
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingFrame
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingPanelInset
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingPanelMotion
import com.gpo.yoin.ui.settings.backup.PlaylistBackupActivity
import com.gpo.yoin.ui.navigation.keyboard.PlaybackKeysActivity

/**
 * Standalone Activity for a playlist detail page. Unlike the shell-hosted
 * version, it owns its OWN [NowPlayingViewModel] + AddToPlaylist sheet +
 * snackbar (the shell's instances live in another window now). Delete leaves
 * at once through the page's normal back-collapse choreography; its outcome
 * is an app notice (AppNotices), shown by the window it reveals.
 */
class PlaylistDetailActivity : PlaybackKeysActivity() {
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
        val playlistId = intent.getStringExtra(EXTRA_PLAYLIST_ID)
        if (playlistId.isNullOrBlank()) {
            finish()
            return
        }
        setContent {
            YoinActivityRoot {
                val context = LocalContext.current
                val app = context.applicationContext as YoinApplication
                val viewModel: PlaylistDetailViewModel = viewModel(
                    factory = PlaylistDetailViewModel.Factory(playlistId, app.container),
                )
                val uiState by viewModel.uiState.collectAsState()
                val notedSongIds by viewModel.notedSongIds.collectAsState()
                // As on the album and artist pages: Spotify and Apple Music have a public page to send.
                val webLink = rememberDetailWebLink(app.container, WebLinkKind.Playlist, playlistId)
                val sharePlaylist = rememberDetailShare(app.container, WebLinkKind.Playlist, playlistId, webLink)
                val backingUp by viewModel.backingUp.collectAsState()
                val snackbarHostState = remember { SnackbarHostState() }
                val isPlaying by rememberDetailIsPlaying(app.container)

                // The app's notices while this page is in front; not once Delete
                // closes it: the deletion's notice is the revealed window's.
                ShowAppNotices(app.container.appNotices, snackbarHostState, takesNotices = viewModel.takesNotices)
                // Rename/remove outcomes surface as snackbars.
                LaunchedEffect(viewModel) {
                    viewModel.messages.collect { message ->
                        snackbarHostState.showSnackbar(message.asString(context), duration = SnackbarDuration.Short)
                    }
                }
                // A backup made: View opens it.
                val viewBackupLabel = stringResource(R.string.detail_playlist_backup_view)
                LaunchedEffect(viewModel) {
                    viewModel.backedUp.collect { done ->
                        val result = snackbarHostState.showSnackbar(
                            message = done.message.asString(context),
                            actionLabel = viewBackupLabel,
                            // Long enough to reach View (a short one went before the thumb got there on the tablet).
                            duration = SnackbarDuration.Long,
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            context.startActivity(PlaylistBackupActivity.intent(context, done.backupId))
                        }
                    }
                }
                // Shared play path: optional shuffle, with a stable playlist
                // ActivityContext. The cover is the playlist's OWN art —
                // a track cover only when the playlist has none — so the Home
                // activity card wears the playlist's face, not the first song's.
                // explicitStart = false for Play / Shuffle: they pick no song, so
                // an Apple Music import first in line gives way to the next that plays.
                fun playFrom(startIndex: Int, shuffle: Boolean, explicitStart: Boolean = true) {
                    val ordered = viewModel.getPlaylistSongs()
                    if (ordered.isEmpty()) return
                    val tracks = if (shuffle) ordered.shuffled() else ordered
                    val activityContext = (uiState as? PlaylistDetailUiState.Content)?.let { content ->
                        ActivityContext.Playlist(
                            playlistId = playlistId,
                            playlistName = content.playlistName,
                            owner = content.owner.takeIf { it.isNotBlank() },
                            coverArtId = viewModel.getPlaylistCoverArtKey()
                                ?: ordered.firstNotNullOfOrNull(::trackCoverArtId),
                        )
                    } ?: ActivityContext.None
                    app.container.profileManager.activeSource.value?.let { source ->
                        app.container.playbackManager.play(
                            tracks = tracks,
                            startIndex = startIndex.coerceIn(0, tracks.lastIndex),
                            source = source,
                            activityContext = activityContext,
                            shuffled = shuffle,
                            explicitStart = explicitStart,
                        )
                    }
                }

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
                // names this page (this playlist's "Playing from"), the page is revealed instead.
                fun openFromNowPlaying(kind: DetailPageKind, id: String) {
                    openFromHostedNowPlaying(
                        requested = kind,
                        requestedId = id,
                        shown = DetailPageKind.Playlist,
                        shownIds = listOf(playlistId, (uiState as? PlaylistDetailUiState.Content)?.playlistId),
                        panelAvailable = nowPlayingFrame.panelAvailable,
                        onStepBackToPanel = { nowPlayingViewModel.setMediumFullscreen(false) },
                        onCollapse = { nowPlayingOpen = false }
                    ) {
                        YoinPerf.detailClick(kind.perfKind, id, via = "push")
                        launchChildDetail(kind.intent(this@PlaylistDetailActivity, id), fromNowPlaying = true)
                    }
                }

                // A song row's long-press sheet: songs come from many albums, so it opens each one's
                // album and artist over this page.
                val trackMenu = remember(app.container, nowPlayingViewModel) {
                    TrackMenuHost(
                        container = app.container,
                        trackFor = { id -> viewModel.getPlaylistSongs().firstOrNull { it.id.toString() == id } },
                        onMessage = nowPlayingViewModel::postMessage,
                        onAddToPlaylist = nowPlayingViewModel::requestAddTracksToPlaylist,
                        onGoToAlbum = { id ->
                            YoinPerf.detailClick("album", id, via = "push")
                            launchChildDetail(AlbumDetailActivity.intent(this@PlaylistDetailActivity, id))
                        },
                        onGoToArtist = { id ->
                            YoinPerf.detailClick("artist", id, via = "push")
                            launchChildDetail(ArtistDetailActivity.intent(this@PlaylistDetailActivity, id))
                        },
                    )
                }

                DetailNowPlayingWindow(nowPlayingFrame, nowPlayingOpen) { nowPlayingMorph ->
                    // The bar's playback keys (centred bar, Medium and Expanded windows).
                    ProvideBarTransport(nowPlayingViewModel, app.container.playbackManager) {
                    val blendEnabled by app.container.blendLabsStore.enabled.collectAsState()
                    val addToBlendAction: (() -> Unit)? = viewModel.getPlaylist()?.takeIf { playlist ->
                        com.gpo.yoin.ui.blend.canAddToBlend(blendEnabled, playlist.id.provider)
                    }?.let { playlist ->
                        {
                            app.container.blendQuickAdd.requestPlaylist(
                                playlist = playlist,
                                profileId = app.container.profileManager.activeProfileId.value,
                            )
                        }
                    }
                    ProvideBesidePanelWindowInfo(nowPlayingPanel) {
                        PlaylistDetailScreen(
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
                            leavePageRequests = viewModel.deleted,
                            morphBarOnBack = intent.getBooleanExtra(DETAIL_EXTRA_FROM_SHELL, false) ||
                                intent.getBooleanExtra(DETAIL_EXTRA_BAR_MORPH, false),
                            bridgeBackToShell = intent.getBooleanExtra(DETAIL_EXTRA_FROM_SHELL, false),
                            navSection = intent.detailOriginSection(),
                            enterBarHandoff = intent.getBooleanExtra(DETAIL_EXTRA_BAR_HANDOFF, false),
                            barExitsOnBack = intent.detailBarExitsOnBack(),
                            onPlayAllClick = { playFrom(startIndex = 0, shuffle = false, explicitStart = false) },
                            onShufflePlay = { playFrom(startIndex = 0, shuffle = true, explicitStart = false) },
                            onSongClick = { songId ->
                                val index = viewModel.getPlaylistSongs()
                                    .indexOfFirst { it.id.toString() == songId }
                                    .coerceAtLeast(0)
                                playFrom(startIndex = index, shuffle = false)
                            },
                            onRetry = viewModel::retry,
                            onRename = viewModel::rename,
                            onDelete = viewModel::delete,
                            onBackUp = viewModel::backUp.takeIf { viewModel.canBackUp },
                            backingUp = backingUp,
                            onAddToBlend = addToBlendAction,
                            offline = rememberOfflineToggle(
                                container = app.container,
                                collection = playlistOfflineCollection(
                                    uiState as? PlaylistDetailUiState.Content,
                                    viewModel.getPlaylistCoverArtKey()
                                        ?: viewModel.getPlaylistSongs().firstNotNullOfOrNull {
                                            CoverRef.toStorageKey(it.coverArt)
                                        },
                                ),
                                tracks = { viewModel.getPlaylistSongs() },
                                onMessage = nowPlayingViewModel::postMessage,
                            ),
                            onShare = {
                                sharePlaylist(
                                    (uiState as? PlaylistDetailUiState.Content)?.playlistName
                                        ?: context.getString(R.string.detail_share_playlist),
                                )
                            },
                            isPlaying = isPlaying,
                            onOpenNowPlaying = { nowPlayingOpen = true },
                            nowPlayingOpen = nowPlayingOpen,

                            miniPlayerState = miniPlayerState,
                            playbackProgress = miniPlayerProgress,
                            notedSongIds = notedSongIds,
                            trackMenu = trackMenu,
                            onRemoveSong = viewModel::removeTrack,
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
                            this@PlaylistDetailActivity,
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
                )

                    YoinSnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            // Clear of the window's bar (its reserve), as the album and
                            // artist pages' notices sit (NowPlayingAccessories).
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
        internal const val EXTRA_PLAYLIST_ID = "playlistId"

        fun intent(context: Context, playlistId: String): Intent =
            Intent(context, PlaylistDetailActivity::class.java)
                .putExtra(EXTRA_PLAYLIST_ID, playlistId)
    }
}
