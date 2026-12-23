/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/component/LetterCover.kt.
 * Changes: monogramOf is :shared's YoinMonogram, which Android's calls too.
 */
package com.gpo.yoin.desktop.ported.component

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import com.gpo.yoin.shared.library.YoinMonogram
import com.gpo.yoin.shared.tokens.YoinTokens

/**
 * The cover of a playlist with no artwork: the first letter or digit of its name ([YoinMonogram]) on a face in one of
 * the theme's containers, picked by that letter ([YoinTokens.LetterCover.tone]), so a name always wears the same
 * cover. [backdrop] is the container a playlist's Ghostish shape behind it takes (BackdropArtwork).
 */
@Immutable
internal data class LetterCoverColors(val face: Color, val ink: Color, val backdrop: Color)

/** The colours of the cover whose letter is [letter] ("" = no letter: the empty name's cover). */
internal fun letterCoverColors(letter: String, scheme: ColorScheme): LetterCoverColors =
    when (YoinTokens.LetterCover.tone(letter)) {
        0 -> LetterCoverColors(scheme.secondaryContainer, scheme.onSecondaryContainer, scheme.secondaryContainer)
        1 -> LetterCoverColors(scheme.primaryContainer, scheme.onPrimaryContainer, scheme.tertiaryContainer)
        2 -> LetterCoverColors(scheme.tertiaryContainer, scheme.onTertiaryContainer, scheme.secondaryContainer)
        else -> LetterCoverColors(scheme.secondaryContainer, scheme.onSecondaryContainer, scheme.primaryContainer)
    }

/** [letterCoverColors] of [name]'s letter, in the current theme. */
@Composable
internal fun rememberLetterCoverColors(name: String): LetterCoverColors {
    val scheme = MaterialTheme.colorScheme
    return remember(name, scheme) { letterCoverColors(YoinMonogram.of(name), scheme) }
}

/**
 * The letter cover's face, filling its bounds (the caller clips it to the cover's shape): [letter] centred at
 * [YoinTokens.LetterCover.LETTER_FRACTION] of the side, or [glyph] when there is no letter. Drawn, not laid out, so
 * a grid of them adds no text layout passes.
 */
@Composable
internal fun LetterCoverFace(
    letter: String,
    face: Color,
    ink: Color,
    glyph: ImageVector,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer(cacheSize = 1)
    val painter = rememberVectorPainter(glyph)
    val style = MaterialTheme.typography.displayLarge
    Box(
        modifier = modifier.drawWithCache {
            val side = size.minDimension
            if (letter.isEmpty()) {
                val glyphSide = side * YoinTokens.LetterCover.GLYPH_FRACTION.toFloat()
                val at = Offset((size.width - glyphSide) / 2f, (size.height - glyphSide) / 2f)
                val filter = ColorFilter.tint(ink)
                onDrawBehind {
                    drawRect(face)
                    translate(at.x, at.y) {
                        with(painter) { draw(Size(glyphSide, glyphSide), colorFilter = filter) }
                    }
                }
            } else {
                val fontSize = (side * YoinTokens.LetterCover.LETTER_FRACTION.toFloat()).toSp()
                val laid = measurer.measure(
                    text = letter,
                    style = style.copy(fontSize = fontSize, lineHeight = fontSize, fontWeight = FontWeight.Medium, color = ink),
                    maxLines = 1,
                    softWrap = false,
                )
                val at = Offset((size.width - laid.size.width) / 2f, (size.height - laid.size.height) / 2f)
                onDrawBehind {
                    drawRect(face)
                    drawText(laid, topLeft = at)
                }
            }
        },
    )
}
