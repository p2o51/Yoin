@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.navigation

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.perf.YoinPerf
import com.gpo.yoin.ui.blend.BlendDetailRoute
import com.gpo.yoin.ui.blend.BlendViewModel
import com.gpo.yoin.ui.detail.DetailHostMode
import com.gpo.yoin.ui.detail.DetailNowPlayingWindow
import com.gpo.yoin.ui.detail.LocalDetailHostMode
import com.gpo.yoin.ui.detail.prefetchAlbumDetail
import com.gpo.yoin.ui.detail.prefetchArtistDetail
import com.gpo.yoin.ui.detail.prefetchPlaylistDetail
import com.gpo.yoin.ui.detail.rememberDetailMiniPlayerProgress
import com.gpo.yoin.ui.detail.rememberDetailMiniPlayerState
import com.gpo.yoin.ui.experience.TakeNowPlayingRequests
import com.gpo.yoin.ui.nowplaying.NowPlayingOverlayHost
import com.gpo.yoin.ui.nowplaying.NowPlayingViewModel
import com.gpo.yoin.ui.nowplaying.ProvideBesidePanelWindowInfo
import com.gpo.yoin.ui.nowplaying.pageBesideNowPlayingPanel
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingFrame
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingPanelInset
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingPanelMotion
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Full-screen Blend detail entry hosted directly inside `YoinNavHost`'s Navigation 3 `NavDisplay`.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Nav3BlendDetailEntry(
    route: YoinRoute.Blend,
    app: YoinApplication,
    nowPlayingViewModel: NowPlayingViewModel,
    isTop: Boolean,
    onBack: () -> Unit,
    onPushAlbum: (String) -> Unit,
    onPushArtist: (String) -> Unit,
    onPushPlaylist: (String) -> Unit,
    onPushBlend: (String) -> Unit,
) {
    val blendId = route.blendId
    val viewModel: BlendViewModel = viewModel(
        factory = BlendViewModel.Factory(blendId, app.container),
    )
    val currentTrackIdSeed = remember(app) {
        app.container.playbackManager.playbackState.value.currentTrack?.id?.toString()
    }
    val currentTrackId by remember(app) {
        app.container.playbackManager.playbackState
            .map { state -> state.currentTrack?.id?.toString() }
            .distinctUntilChanged()
    }.collectAsState(initial = currentTrackIdSeed)

    var nowPlayingOpen by rememberSaveable { mutableStateOf(false) }
    if (isTop) {
        TakeNowPlayingRequests(app.container.experienceSessionStore) { nowPlayingOpen = true }
    }

    val miniPlayerState by rememberDetailMiniPlayerState(app.container)
    val miniPlayerProgress by rememberDetailMiniPlayerProgress(app.container)
    val nowPlayingFrame = rememberNowPlayingFrame(nowPlayingViewModel)
    val nowPlayingPanelMotion = rememberNowPlayingPanelMotion()
    val nowPlayingPanel = rememberNowPlayingPanelInset(nowPlayingFrame, nowPlayingOpen, nowPlayingPanelMotion)

    CompositionLocalProvider(LocalDetailHostMode provides DetailHostMode.Nav3) {
        Box(modifier = Modifier.fillMaxSize().nav3SlideEdgeShadow()) {
            DetailNowPlayingWindow(nowPlayingFrame, nowPlayingOpen) { nowPlayingMorph ->
                ProvideBesidePanelWindowInfo(nowPlayingPanel) {
                    BlendDetailRoute(
                        viewModel = viewModel,
                        profileManager = app.container.profileManager,
                        currentTrackId = currentTrackId,
                        onBackClick = onBack,
                        onMessage = nowPlayingViewModel::postMessage,
                        miniPlayerState = miniPlayerState,
                        playbackProgress = miniPlayerProgress,
                        nowPlayingOpen = nowPlayingOpen,
                        onOpenNowPlaying = { nowPlayingOpen = true },
                        modifier = Modifier
                            .fillMaxSize()
                            .pageBesideNowPlayingPanel(nowPlayingPanel),
                    )
                }

                NowPlayingOverlayHost(
                    viewModel = nowPlayingViewModel,
                    container = app.container,
                    expanded = nowPlayingOpen,
                    onExpandedChange = { nowPlayingOpen = it },
                    onAlbumClick = { id ->
                        nowPlayingOpen = false
                        app.container.repository.prefetchAlbumDetail(id)
                        YoinPerf.detailClick("album", id, via = "nav3")
                        onPushAlbum(id)
                    },
                    onArtistClick = { id ->
                        nowPlayingOpen = false
                        app.container.repository.prefetchArtistDetail(id)
                        YoinPerf.detailClick("artist", id, via = "nav3")
                        onPushArtist(id)
                    },
                    onPlaylistClick = { id ->
                        nowPlayingOpen = false
                        app.container.repository.prefetchPlaylistDetail(id)
                        YoinPerf.detailClick("playlist", id, via = "nav3")
                        onPushPlaylist(id)
                    },
                    onBlendClick = { targetBlendId ->
                        if (targetBlendId == blendId) {
                            if (nowPlayingFrame.panelAvailable) {
                                nowPlayingViewModel.setMediumFullscreen(false)
                            } else {
                                nowPlayingOpen = false
                            }
                        } else {
                            nowPlayingOpen = false
                            onPushBlend(targetBlendId)
                        }
                    },
                    panelMotion = nowPlayingPanelMotion,
                    sharedTransitionScope = nowPlayingMorph,
                )
            }
        }
    }
}
