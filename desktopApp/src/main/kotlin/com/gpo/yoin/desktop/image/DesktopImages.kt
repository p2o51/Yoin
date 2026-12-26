package com.gpo.yoin.desktop.image

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.ui.component.ExpressiveBackdropColors
import com.gpo.yoin.ui.component.YoinCoverColors
import com.gpo.yoin.ui.image.LoadedPicture
import com.gpo.yoin.ui.image.YoinImages
import java.io.IOException

/** The desktop's pictures for shared UI: [CoverImages]' caches and decoder. */
internal object DesktopImages : YoinImages {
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
    ) {
        BoxWithConstraints(modifier) {
            val laidOut = maxOf(
                if (constraints.hasBoundedWidth) constraints.maxWidth else 0,
                if (constraints.hasBoundedHeight) constraints.maxHeight else 0,
            )
            val bucket = CoverImages.bucketPx(sizePx ?: laidOut)
            val filled = remember(url, bucket) { ArtworkUrls.fill(url, bucket) }
            val known = remember(filled, bucket) { CoverImages.cachedOrBest(filled, bucket) }
            var bitmap by remember(filled, bucket) { mutableStateOf(known?.first) }
            val painter = remember(bitmap, filterQuality) { bitmap?.let { BitmapPainter(it, filterQuality = filterQuality) } }
            val loaded by rememberUpdatedState(onLoaded)
            val failed by rememberUpdatedState(onError)
            LaunchedEffect(painter) { painter?.let { loaded?.invoke(LoadedPicture(it, fromMemory = known != null)) } }
            LaunchedEffect(filled, bucket) {
                if (known?.second == true) return@LaunchedEffect
                val sharp = CoverImages.load(filled, bucket)
                if (sharp != null) bitmap = sharp else if (bitmap == null) failed?.invoke(IOException("The cover can't be read"))
            }
            painter?.let {
                Image(it, contentDescription, Modifier.matchParentSize(), contentScale = contentScale)
            }
        }
    }
}

/** The desktop's cover colours for shared UI, read once per cover by [CoverImages]. */
internal object DesktopCoverColors : YoinCoverColors {
    @Composable
    override fun backdrop(url: String?, fallbackBase: Color, fallbackAccent: Color, enabled: Boolean): ExpressiveBackdropColors {
        var read by remember(url) { mutableStateOf(url?.let(CoverImages::cachedBackdrop)) }
        LaunchedEffect(url, enabled) {
            if (url != null && enabled && read == null) read = CoverImages.backdrop(url)
        }
        val base by animateColorAsState(read?.baseColor ?: fallbackBase, YoinMotion.defaultEffectsSpec())
        val accent by animateColorAsState(read?.accentColor ?: fallbackAccent, YoinMotion.defaultEffectsSpec())
        return ExpressiveBackdropColors(base, accent, isResolvedFromPalette = read != null)
    }
}
