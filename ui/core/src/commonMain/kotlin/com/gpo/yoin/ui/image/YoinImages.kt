package com.gpo.yoin.ui.image

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale

/**
 * How a picture gets from its url to the screen: the only way shared UI shows one. Android answers with Coil
 * (`CoilImages`), the desktop with its `CoverImages`; each keeps its own caches.
 */
interface YoinImages {
    /**
     * [url]'s picture in [modifier]'s bounds, and nothing until it is there: placeholders and reveals are the caller's.
     * Decoded at [sizePx] square when set (for a size that is being animated), else at the size it is laid out at.
     */
    @Composable
    fun Picture(
        url: String,
        contentDescription: String?,
        modifier: Modifier = Modifier,
        contentScale: ContentScale = ContentScale.Crop,
        filterQuality: FilterQuality = FilterQuality.Low,
        sizePx: Int? = null,
        onLoaded: ((LoadedPicture) -> Unit)? = null,
        onError: ((Throwable) -> Unit)? = null,
    )
}

/** A picture that is on screen. [fromMemory]: it was already decoded, so it needs no reveal. */
@Immutable
class LoadedPicture(val painter: Painter, val fromMemory: Boolean)

/** Nothing to load with: previews, and tests of components that don't look at the picture. */
private object NoImages : YoinImages {
    @Composable
    override fun Picture(
        url: String,
        contentDescription: String?,
        modifier: Modifier,
        contentScale: ContentScale,
        filterQuality: FilterQuality,
        sizePx: Int?,
        onLoaded: ((LoadedPicture) -> Unit)?,
        onError: ((Throwable) -> Unit)?,
    ) = Unit
}

/** The app's picture loader, provided by its theme. */
val LocalYoinImages = staticCompositionLocalOf<YoinImages> { NoImages }
