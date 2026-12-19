package com.gpo.yoin.ui.newname

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.settings.monogramOf
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlin.math.abs

/**
 * The cover a new playlist / Blend would wear, made from its [name] as it is typed (YOI-146 prototypes). Yoin
 * has no name-made cover yet: a playlist without one is Library's Ghostish backdrop with the playlist glyph
 * (WidgetBackdropArtwork), a Blend without one the Waves glyph on a rounded square (BlendCoverCollage). This
 * keeps those shapes and the theme's own containers and only adds the name: its first letter or digit
 * ([monogramOf], the account avatars' rule) on the face, and which of the three container pairs it takes,
 * picked by that letter. Empty = exactly today's empty cover.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NewNameCover(
    name: String,
    kind: NewNameKind,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val trimmed = name.trim()
    val letter = remember(trimmed) { monogramOf(trimmed) }
    // By the letter, not the whole name: the cover settles once the first letter is in, and stays put while
    // the rest is typed.
    val tone = remember(letter) { newNameTone(letter) }
    val (face, ink, backdrop) = when (tone) {
        0 -> Triple(scheme.secondaryContainer, scheme.onSecondaryContainer, scheme.secondaryContainer)
        1 -> Triple(scheme.primaryContainer, scheme.onPrimaryContainer, scheme.tertiaryContainer)
        2 -> Triple(scheme.tertiaryContainer, scheme.onTertiaryContainer, scheme.secondaryContainer)
        else -> Triple(scheme.secondaryContainer, scheme.onSecondaryContainer, scheme.primaryContainer)
    }
    val faceColor by animateColorAsState(face, YoinMotion.defaultEffectsSpec(), label = "newNameFace")
    val inkColor by animateColorAsState(ink, YoinMotion.defaultEffectsSpec(), label = "newNameInk")
    val backdropColor by animateColorAsState(backdrop, YoinMotion.defaultEffectsSpec(), label = "newNameBackdrop")
    when (kind) {
        NewNameKind.Playlist -> Box(modifier) {
            // Library's playlist tile: the Ghostish behind, the cover's face at the bottom end.
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(MaterialShapes.Ghostish.toShape())
                    .background(backdropColor),
            )
            CoverFace(
                letter = letter,
                kind = kind,
                faceColor = faceColor,
                inkColor = inkColor,
                modifier = Modifier.fillMaxSize(NewNameFaceFraction).align(Alignment.BottomEnd),
            )
        }
        NewNameKind.Blend -> CoverFace(
            letter = letter,
            kind = kind,
            faceColor = faceColor,
            inkColor = inkColor,
            modifier = modifier,
        )
    }
}

@Composable
private fun CoverFace(letter: String, kind: NewNameKind, faceColor: Color, inkColor: Color, modifier: Modifier) {
    BoxWithConstraints(
        modifier = modifier
            .clip(YoinArtworkShapes.Cover)
            .background(faceColor),
        contentAlignment = Alignment.Center,
    ) {
        val glyph = maxWidth * 0.42f
        val fontSize = with(LocalDensity.current) { (maxWidth * 0.5f).toSp() }
        AnimatedContent(
            targetState = letter,
            transitionSpec = { YoinMotion.fadeIn(YoinMotionRole.Standard) togetherWith YoinMotion.fadeOut(YoinMotionRole.Standard) },
            label = "newNameLetter",
        ) { shown ->
            if (shown.isEmpty()) {
                Icon(
                    imageVector = if (kind == NewNameKind.Blend) YoinSymbols.Waves else YoinSymbols.Playlist,
                    contentDescription = null,
                    tint = inkColor,
                    modifier = Modifier.size(glyph),
                )
            } else {
                Text(
                    text = shown,
                    color = inkColor,
                    style = MaterialTheme.typography.displayLarge.copy(fontSize = fontSize, lineHeight = fontSize),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Which container pair a name's [letter] takes: 0 for none (today's empty cover), else 1–3 by the letter. */
internal fun newNameTone(letter: String): Int = if (letter.isEmpty()) 0 else 1 + abs(letter.lowercase().hashCode() % 3)

/** The face's share of the tile, as on Library's tiles (WidgetBackdropArtwork). */
private const val NewNameFaceFraction = 0.72f
