/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/home/HomeWidgetGrid.kt (WidgetBackdropArtwork,
 * WidgetShapeKind).
 * Changes: the morph to Triangle on hover as well as press, plus a small hover lift of the cover; no version /
 * explicit band badges, no seam dissolve.
 */
package com.gpo.yoin.desktop.ported.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveBackdropColors
import com.gpo.yoin.ui.component.LocalYoinCoverColors
import com.gpo.yoin.ui.component.rememberLetterCoverColors
import com.gpo.yoin.ui.component.rememberPressMorphShape

private const val ArtworkFraction = 0.72f

/** The cover's backdrop colours, the theme's containers until the cover's colours are known. */
@Composable
fun rememberBackdropColors(coverUrl: String?): ExpressiveBackdropColors = LocalYoinCoverColors.current.backdrop(
    coverUrl, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.tertiaryContainer, enabled = true,
)

/** Which mark an album wears on its cover's corner (Android HomeAlbumMemoryMark): rated, averaged, none yet. */
enum class MemoryMark { SOLID, RING, DASH }

/**
 * A cover on its entity's backdrop shape (Android WidgetBackdropArtwork): album → Bun, song → Circle,
 * playlist → Ghostish, the cover nested at 72 % in the bottom-end corner so the shape peeks out; an
 * artist is a clean circle. Given an [interactionSource], hover (or a press) morphs the shape into the Triangle
 * token, as Android's press does, and lifts the cover a little. [letterName] (LibraryItem.letterName): with no artwork
 * a playlist's cover is its letter cover, and the shape behind it takes that cover's backdrop.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackdropArtwork(
    coverUrl: String?,
    kind: ItemKind,
    modifier: Modifier = Modifier,
    size: Dp = 100.dp,
    mark: MemoryMark? = null,
    interactionSource: MutableInteractionSource? = null,
    letterName: String? = null,
) {
    if (kind == ItemKind.ARTIST) {
        CoverImage(coverUrl, modifier.size(size), CircleShape, requestSize = size, fallbackIcon = YoinSymbols.Artist)
        return
    }
    val colors = rememberBackdropColors(coverUrl)
    // No artwork at all: the backdrop is the letter cover's own, not the palette fallback.
    val base = if (letterName != null && coverUrl.isNullOrBlank()) rememberLetterCoverColors(letterName).backdrop else colors.baseColor
    val polygon = when (kind) {
        ItemKind.ALBUM -> MaterialShapes.Bun
        ItemKind.SONG -> MaterialShapes.Circle
        else -> MaterialShapes.Ghostish
    }
    // With an interaction source the shape morphs to the Triangle token while hovered or pressed (Android's press
    // morph, rememberPressMorphShape); without one it stays put.
    val shape = if (interactionSource != null) rememberPressMorphShape(polygon, interactionSource, hoverMorphs = true) else polygon.toShape()
    val hovered = interactionSource?.collectIsHoveredAsState()?.value == true
    val lift by animateFloatAsState(if (hovered) 1f else 0f, YoinMotion.morphSpec())
    Box(modifier.size(size)) {
        Box(Modifier.fillMaxSize().clip(shape).background(base))
        Box(
            Modifier.fillMaxSize(ArtworkFraction).align(Alignment.BottomEnd)
                .graphicsLayer {
                    translationX = -lift * 3.dp.toPx()
                    translationY = -lift * 3.dp.toPx()
                },
        ) {
            CoverImage(
                coverUrl, Modifier.fillMaxSize(), YoinArtworkShapes.Thumb, requestSize = size,
                fallbackIcon = if (kind == ItemKind.PLAYLIST) YoinSymbols.Playlist else YoinSymbols.Album,
                letterName = letterName,
            )
            if (mark != null) MemoryMarkSticker(mark, colors, Modifier.align(Alignment.TopEnd).offset(6.dp, (-6).dp), size * 0.14f)
        }
    }
}

/** The cover's corner disc: filled for a rated album, a ring for an averaged one, dashed for none. */
@Composable
fun MemoryMarkSticker(mark: MemoryMark, colors: ExpressiveBackdropColors, modifier: Modifier = Modifier, size: Dp = 14.dp) {
    val surface = MaterialTheme.colorScheme.surface
    val m = modifier.size(size.coerceAtLeast(10.dp))
    when (mark) {
        MemoryMark.SOLID -> Box(m.clip(CircleShape).background(colors.baseColor).border(2.dp, surface, CircleShape))
        MemoryMark.RING -> Box(m.clip(CircleShape).background(surface).border(2.5.dp, colors.baseColor, CircleShape))
        MemoryMark.DASH -> Box(
            m.clip(CircleShape).background(surface.copy(alpha = 0.9f))
                .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape),
        )
    }
}
