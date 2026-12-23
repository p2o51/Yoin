/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/home/HomeWidgetGrid.kt (WidgetBackdropArtwork,
 * WidgetShapeKind) and app/src/main/java/com/gpo/yoin/ui/component/ExpressiveBackdropPalette.kt
 * (toneBackdropBase / toneBackdropAccent).
 * Changes: Coil + Android Bitmap palette → CoverImages' seed (same Palette pass); the morph to Triangle on hover
 * as well as press, plus a small hover lift of the cover; no version / explicit band badges, no seam dissolve.
 */
package com.gpo.yoin.desktop.ported.component

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.image.rememberCoverSeed
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.shared.palette.Palette
import com.gpo.yoin.symbols.YoinSymbols
import kotlin.math.abs

private const val ArtworkFraction = 0.72f

/** Backdrop colours for a cover (Android ExpressiveBackdropColors). */
data class BackdropColors(val base: Color, val accent: Color)

/** The cover's backdrop colours, the theme's containers until the cover's colour is known. */
@Composable
fun rememberBackdropColors(coverUrl: String?): BackdropColors {
    val seed = rememberCoverSeed(coverUrl)
    val fallback = BackdropColors(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.tertiaryContainer)
    val target = remember(seed, fallback) { seed?.let { backdropColorsFrom(it) } ?: fallback }
    val base by animateColorAsState(target.base, YoinMotion.defaultEffectsSpec())
    val accent by animateColorAsState(target.accent, YoinMotion.defaultEffectsSpec())
    return BackdropColors(base, accent)
}

fun backdropColorsFrom(seedArgb: Int): BackdropColors {
    val base = toneBackdropBase(seedArgb)
    return BackdropColors(Color(base), Color(toneBackdropAccent(lighten(base, 0.18f))))
}

fun toneBackdropBase(argb: Int): Int {
    val hsl = Palette.rgbToHsl(argb)
    hsl[1] = (hsl[1] * 0.82f).coerceIn(0.18f, 0.78f)
    hsl[2] = (hsl[2] * 0.72f + 0.12f).coerceIn(0.24f, 0.62f)
    return hslToArgb(hsl)
}

private fun toneBackdropAccent(argb: Int): Int {
    val hsl = Palette.rgbToHsl(argb)
    hsl[1] = (hsl[1] * 1.08f).coerceIn(0.24f, 0.92f)
    hsl[2] = (hsl[2] + 0.14f).coerceIn(0.36f, 0.82f)
    return hslToArgb(hsl)
}

private fun lighten(argb: Int, amount: Float): Int {
    val hsl = Palette.rgbToHsl(argb)
    hsl[2] = (hsl[2] + amount).coerceIn(0f, 1f)
    return hslToArgb(hsl)
}

/** HSL (h 0–360, s, l 0–1) → opaque ARGB (androidx ColorUtils.HSLToColor). */
fun hslToArgb(hsl: FloatArray): Int {
    val h = hsl[0]
    val s = hsl[1]
    val l = hsl[2]
    val c = (1f - abs(2 * l - 1f)) * s
    val m = l - 0.5f * c
    val x = c * (1f - abs((h / 60f % 2f) - 1f))
    val (r, g, b) = when ((h.toInt() / 60).coerceIn(0, 5)) {
        0 -> Triple(c + m, x + m, m)
        1 -> Triple(x + m, c + m, m)
        2 -> Triple(m, c + m, x + m)
        3 -> Triple(m, x + m, c + m)
        4 -> Triple(x + m, m, c + m)
        else -> Triple(c + m, m, x + m)
    }
    return Color(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f)).toArgb()
}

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
    val base = if (letterName != null && coverUrl.isNullOrBlank()) rememberLetterCoverColors(letterName).backdrop else colors.base
    val polygon = when (kind) {
        ItemKind.ALBUM -> MaterialShapes.Bun
        ItemKind.SONG -> MaterialShapes.Circle
        else -> MaterialShapes.Ghostish
    }
    // With an interaction source the shape morphs to the Triangle token while hovered or pressed (Android's press
    // morph, rememberPressMorphShape); without one it stays put.
    val shape = if (interactionSource != null) rememberPressMorphShape(polygon, interactionSource) else polygon.toShape()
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
fun MemoryMarkSticker(mark: MemoryMark, colors: BackdropColors, modifier: Modifier = Modifier, size: Dp = 14.dp) {
    val surface = MaterialTheme.colorScheme.surface
    val m = modifier.size(size.coerceAtLeast(10.dp))
    when (mark) {
        MemoryMark.SOLID -> Box(m.clip(CircleShape).background(colors.base).border(2.dp, surface, CircleShape))
        MemoryMark.RING -> Box(m.clip(CircleShape).background(surface).border(2.5.dp, colors.base, CircleShape))
        MemoryMark.DASH -> Box(
            m.clip(CircleShape).background(surface.copy(alpha = 0.9f))
                .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape),
        )
    }
}
