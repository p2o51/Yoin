@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.navigation.pane

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.ui.blend.BlendDetailRoute
import com.gpo.yoin.ui.blend.BlendViewModel

/** Detail-column entry for [DetailPaneRoute.Blend] on Wide / Desktop windows. */
@Composable
internal fun BlendPaneEntry(
    route: DetailPaneRoute.Blend,
    app: YoinApplication,
    playback: PanePlaybackFacts,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val viewModel: BlendViewModel = viewModel(
        factory = BlendViewModel.Factory(route.blendId, app.container),
    )
    BlendDetailRoute(
        viewModel = viewModel,
        profileManager = app.container.profileManager,
        currentTrackId = playback.currentTrackId,
        onBackClick = onBack,
        onMessage = onMessage,
        modifier = Modifier.fillMaxSize(),
    )
}
