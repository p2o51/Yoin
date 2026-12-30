@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.navigation.pane

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.blend.BlendDetailRoute
import com.gpo.yoin.ui.blend.BlendDetailUiState
import com.gpo.yoin.ui.blend.BlendMenuRows
import com.gpo.yoin.ui.blend.BlendViewModel
import com.gpo.yoin.ui.blend.blendBarActions
import com.gpo.yoin.ui.blend.rememberBlendPageCover
import com.gpo.yoin.ui.blend.rememberBlendPageMenuState
import com.gpo.yoin.ui.blend.rememberBlendSongMenu
import com.gpo.yoin.ui.theme.rememberCoverColorScheme

/** Detail-column entry for [DetailPaneRoute.Blend]: its Play split and ▾ rows ride on the shell's one bar, as a playlist's. */
@Composable
internal fun BlendPaneEntry(
    route: DetailPaneRoute.Blend,
    app: YoinApplication,
    playback: PanePlaybackFacts,
    registry: PaneBarRegistry,
    onBack: () -> Unit,
    onOpenAlbum: (albumId: String) -> Unit,
    onOpenArtist: (artistId: String) -> Unit,
    onMessage: (String) -> Unit,
    onAddToPlaylist: (List<MediaId>) -> Unit,
) {
    val viewModel: BlendViewModel = viewModel(
        factory = BlendViewModel.Factory(route.blendId, app.container),
    )
    val uiState by viewModel.uiState.collectAsState()
    val content = uiState as? BlendDetailUiState.Content
    val menu = rememberBlendPageMenuState()
    val scheme = rememberCoverColorScheme(rememberBlendPageCover(content, viewModel.coverResolver)) ?: MaterialTheme.colorScheme
    PublishPaneBarActions(
        registry = registry,
        key = route,
        actions = rememberPaneBarActions(
            playContainer = scheme.primary,
            playContent = scheme.onPrimary,
            onPlay = { viewModel.playAll(shuffled = false) },
            onShuffle = { viewModel.playAll(shuffled = true) },
            promotable = blendBarActions(content, menu),
            menuItems = { dismissMenu ->
                BlendMenuRows(
                    content = content,
                    state = menu,
                    onToggleReorderMode = viewModel::toggleReorderMode,
                    onRefresh = viewModel::refresh,
                    dismissMenu = dismissMenu,
                )
            },
        ),
    )
    BlendDetailRoute(
        viewModel = viewModel,
        profileManager = app.container.profileManager,
        currentTrackId = playback.currentTrackId,
        isPlaying = playback.isPlaying,
        onBackClick = onBack,
        onMessage = onMessage,
        menu = menu,
        songMenu = rememberBlendSongMenu(
            container = app.container,
            covers = viewModel.coverResolver,
            onMessage = onMessage,
            onAddToPlaylist = onAddToPlaylist,
            onGoToAlbum = onOpenAlbum,
            onGoToArtist = onOpenArtist,
        ),
        modifier = Modifier.fillMaxSize(),
    )
}
