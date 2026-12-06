package com.gpo.yoin.ui.nowplaying

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import com.gpo.yoin.player.PlaybackManager
import com.gpo.yoin.ui.component.BarPlayhead
import com.gpo.yoin.ui.component.BarTransport
import com.gpo.yoin.ui.component.LocalBarTransport
import kotlinx.coroutines.flow.map

/**
 * The bar's playback keys for a window that owns [viewModel]: the same toggle and skips as Now
 * Playing's controls (the skip direction drives the cover's reveal the same way), and the playhead
 * from [playbackManager] for the times beside them.
 */
@Composable
fun rememberBarTransport(viewModel: NowPlayingViewModel, playbackManager: PlaybackManager): BarTransport =
    remember(viewModel, playbackManager) {
        BarTransport(
            onTogglePlayPause = viewModel::togglePlayPause,
            onSkipNext = viewModel::skipNext,
            onSkipPrevious = viewModel::skipPrevious,
            playhead = playbackManager.playbackState.map { BarPlayhead(it.position, it.duration) },
            initialPlayhead = {
                playbackManager.playbackState.value.let { BarPlayhead(it.position, it.duration) }
            },
        )
    }

/** Hands [content] the window's bar keys ([rememberBarTransport]) through [LocalBarTransport]. */
@Composable
fun ProvideBarTransport(
    viewModel: NowPlayingViewModel,
    playbackManager: PlaybackManager,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalBarTransport provides rememberBarTransport(viewModel, playbackManager), content = content)
}
