package com.gpo.yoin.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Android's cover colours for shared UI: the caches, retries and scroll gate of [rememberExpressiveBackdropColors]. */
internal object AndroidCoverColors : YoinCoverColors {
    @Composable
    override fun backdrop(url: String?, fallbackBase: Color, fallbackAccent: Color, enabled: Boolean) =
        rememberExpressiveBackdropColors(url, fallbackBase, fallbackAccent, enabled)
}
