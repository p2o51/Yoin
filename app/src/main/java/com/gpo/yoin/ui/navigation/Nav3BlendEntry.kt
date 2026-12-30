@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.navigation

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.perf.YoinPerf
import com.gpo.yoin.ui.blend.BlendDetailRoute
import com.gpo.yoin.ui.blend.BlendViewModel
import com.gpo.yoin.ui.blend.rememberBlendSongMenu
import com.gpo.yoin.ui.detail.DetailHostMode
import com.gpo.yoin.ui.detail.DetailNowPlayingWindow
import com.gpo.yoin.ui.detail.LocalDetailHostMode
import com.gpo.yoin.ui.detail.prefetchAlbumDetail
import com.gpo.yoin.ui.detail.prefetchArtistDetail
import com.gpo.yoin.ui.detail.prefetchPlaylistDetail
import com.gpo.yoin.ui.detail.rememberDetailCurrentTrackId
import com.gpo.yoin.ui.detail.rememberDetailIsPlaying
import com.gpo.yoin.ui.detail.rememberDetailMiniPlayerProgress
import com.gpo.yoin.ui.detail.rememberDetailMiniPlayerState
import com.gpo.yoin.ui.experience.TakeNowPlayingRequests
import com.gpo.yoin.ui.nowplaying.NowPlayingOverlayHost
import com.gpo.yoin.ui.nowplaying.NowPlayingViewModel
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingFrame

/** A Blend's page on the shell's own stack, for the Nav3 detail pages' flag; otherwise it is BlendDetailActivity. */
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
    val currentTrackId by rememberDetailCurrentTrackId(app.container)
    val isPlaying by rememberDetailIsPlaying(app.container)

    var nowPlayingOpen by rememberSaveable { mutableStateOf(false) }
    if (isTop) {
        TakeNowPlayingRequests(app.container.experienceSessionStore) { nowPlayingOpen = true }
    }

    val miniPlayerState by rememberDetailMiniPlayerState(app.container)
    val miniPlayerProgress by rememberDetailMiniPlayerProgress(app.container)
    val nowPlayingFrame = rememberNowPlayingFrame()

    val songMenu = rememberBlendSongMenu(
        container = app.container,
        covers = viewModel.coverResolver,
        onMessage = nowPlayingViewModel::postMessage,
        onAddToPlaylist = nowPlayingViewModel::requestAddTracksToPlaylist,
        onGoToAlbum = { id ->
            app.container.repository.prefetchAlbumDetail(id)
            onPushAlbum(id)
        },
        onGoToArtist = { id ->
            app.container.repository.prefetchArtistDetail(id)
            onPushArtist(id)
        },
    )

    CompositionLocalProvider(LocalDetailHostMode provides DetailHostMode.Nav3) {
        Box(modifier = Modifier.fillMaxSize().nav3SlideEdgeShadow()) {
            DetailNowPlayingWindow(nowPlayingFrame, nowPlayingOpen) { nowPlayingMorph ->
                BlendDetailRoute(
                    viewModel = viewModel,
                    profileManager = app.container.profileManager,
                    currentTrackId = currentTrackId,
                    isPlaying = isPlaying,
                    songMenu = songMenu,
                    onBackClick = onBack,
                    onMessage = nowPlayingViewModel::postMessage,
                    miniPlayerState = miniPlayerState,
                    playbackProgress = miniPlayerProgress,
                    nowPlayingOpen = nowPlayingOpen,
                    onOpenNowPlaying = { nowPlayingOpen = true },
                    modifier = Modifier
                        .fillMaxSize(),
                )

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
                            nowPlayingOpen = false
                        } else {
                            nowPlayingOpen = false
                            onPushBlend(targetBlendId)
                        }
                    },
                    sharedTransitionScope = nowPlayingMorph,
                )
            }
        }
    }
}
