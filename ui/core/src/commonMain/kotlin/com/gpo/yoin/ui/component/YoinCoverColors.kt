package com.gpo.yoin.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * A cover's colours, for the surface behind it. The rules are [readBackdropColors]'s on every platform; reading,
 * caching and retrying the cover is the app's (Android `ExpressiveBackdropPalette.kt`, the desktop's `CoverImages`).
 */
interface YoinCoverColors {
    /**
     * The colours of [url]'s cover, sprung to when they arrive; the fallbacks until then, and for no cover.
     * [enabled] false puts the read off (a list being flung); colours already known show either way.
     */
    @Composable
    fun backdrop(url: String?, fallbackBase: Color, fallbackAccent: Color, enabled: Boolean): ExpressiveBackdropColors
}

/** No covers to read: the fallbacks. */
private object NoCoverColors : YoinCoverColors {
    @Composable
    override fun backdrop(url: String?, fallbackBase: Color, fallbackAccent: Color, enabled: Boolean) =
        remember(fallbackBase, fallbackAccent) { ExpressiveBackdropColors(fallbackBase, fallbackAccent) }
}

/** The app's cover colours, provided by its theme. */
val LocalYoinCoverColors = staticCompositionLocalOf<YoinCoverColors> { NoCoverColors }
