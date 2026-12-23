package com.gpo.yoin.ui.newname

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.res.stringResource
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.CoverBandBadges
import com.gpo.yoin.ui.component.LetterCoverFace
import com.gpo.yoin.ui.component.letterCoverColors
import com.gpo.yoin.ui.settings.monogramOf
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/**
 * The cover a new playlist / Blend will wear, made from its [name] as it is typed (YOI-146 A): the letter cover
 * every playlist without artwork wears (LetterCover.kt), on Library's Ghostish backdrop (WidgetBackdropArtwork),
 * so what the sheet shows is what Library then shows; a Blend's also says 拼配 on the band, as its cell does
 * (YOI-162). The face and backdrop ease to the letter's colours and the letter cross-fades as it changes, as the
 * glyph and the tag do with the [kind]; by the letter, not the whole name, so the cover settles once the first
 * letter is in.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NewNameCover(
    name: String,
    kind: NewNameKind,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val letter = remember(name) { monogramOf(name.trim()) }
    val colors = remember(letter, scheme) { letterCoverColors(letter, scheme) }
    val faceColor by animateColorAsState(colors.face, YoinMotion.defaultEffectsSpec(), label = "newNameFace")
    val inkColor by animateColorAsState(colors.ink, YoinMotion.defaultEffectsSpec(), label = "newNameInk")
    val backdropColor by animateColorAsState(colors.backdrop, YoinMotion.defaultEffectsSpec(), label = "newNameBackdrop")
    Box(modifier) {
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
        AnimatedVisibility(
            visible = kind == NewNameKind.Blend,
            enter = YoinMotion.fadeIn(YoinMotionRole.Standard),
            exit = YoinMotion.fadeOut(YoinMotionRole.Standard),
            modifier = Modifier.matchParentSize(),
        ) {
            CoverBandBadges(
                version = null,
                explicit = false,
                coverFraction = NewNameFaceFraction,
                bandColor = backdropColor,
                kind = stringResource(R.string.blend_tab),
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun CoverFace(letter: String, kind: NewNameKind, faceColor: Color, inkColor: Color, modifier: Modifier) {
    Box(modifier = modifier.clip(YoinArtworkShapes.Cover).background(faceColor)) {
        AnimatedContent(
            // The kind only shows as the glyph: with a letter up, the face stays put as the kind changes.
            targetState = letter to kind.takeIf { letter.isEmpty() },
            transitionSpec = { YoinMotion.fadeIn(YoinMotionRole.Standard) togetherWith YoinMotion.fadeOut(YoinMotionRole.Standard) },
            label = "newNameLetter",
        ) { (shown, shownKind) ->
            LetterCoverFace(
                letter = shown,
                face = faceColor,
                ink = inkColor,
                glyph = if (shownKind == NewNameKind.Blend) YoinSymbols.Waves else YoinSymbols.Playlist,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** The face's share of the tile, as on Library's tiles (WidgetBackdropArtwork). */
private const val NewNameFaceFraction = 0.72f
