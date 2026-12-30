package com.gpo.yoin.ui.inbox.image

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable

/** Back while something is open over the picture's songs (the menu, 选词, the playlists): that goes, the page stays. */
@Composable
internal fun ImageModeBack(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack)
