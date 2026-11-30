package com.gpo.yoin.wear.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.gpo.yoin.shared.wear.WearRatingSteps
import com.gpo.yoin.symbols.YoinSymbols

/** The screen's ground: the cover's colour glowing from the middle into the watch's black edge. */
@Composable
fun CoverGlow(tint: Color, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val glow by animateColorAsState(
        lerp(Color.Black, tint, GLOW_STRENGTH),
        spring(stiffness = Spring.StiffnessLow),
        label = "glow",
    )
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(
                    Brush.radialGradient(listOf(glow, Color.Black), center = center, radius = size.minDimension * 0.62f)
                )
            },
        content = content,
    )
}

private const val GLOW_STRENGTH = 0.38f

/**
 * The playback page's ground, as Spotify's watch app does it: the cover full-bleed under the round glass,
 * softened (blur where the platform has it, Android 12+) and darkened toward the edge so white controls read on
 * any cover; the cover's colour glow while there's no cover yet.
 */
@Composable
fun CoverBackdrop(image: ImageBitmap?, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.fillMaxSize()) {
        Crossfade(image, label = "backdrop") { bitmap ->
            if (bitmap == null) {
                CoverGlow(tint = MaterialTheme.colorScheme.primaryDim) {}
            } else {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(BACKDROP_BLUR),
                )
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(Color.Black.copy(alpha = BACKDROP_DIM))
                    drawRect(
                        Brush.radialGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)),
                            center = center,
                            radius = size.minDimension * 0.6f,
                        ),
                    )
                },
        )
        content()
    }
}

private val BACKDROP_BLUR = 6.dp
private const val BACKDROP_DIM = 0.38f

private val CoverShape = RoundedCornerShape(16.dp)

/** A cover at [size]; the scheme's container colour with a note while there is none. */
@Composable
fun Cover(image: ImageBitmap?, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CoverShape)
            .background(MaterialTheme.colorScheme.surfaceContainer),
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(image, label = "cover") { bitmap ->
            if (bitmap != null) {
                Image(
                    bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        YoinSymbols.Album,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(size * 0.36f),
                    )
                }
            }
        }
    }
}

/**
 * The score emblem: the phone's 12-sided cookie (MaterialShapes, as the widgets' badge) holding the score.
 * Tertiary like the phone's rating; an outline-quiet cookie with "–" when not rated. [turn] rotates only the
 * cookie (rating mode turns it with the score), never the number.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ScoreEmblem(tenths: Int, size: Dp, fontSize: TextUnit, modifier: Modifier = Modifier, turn: Float = 0f,) {
    val rated = tenths >= 0
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(
        if (rated) colors.tertiary else colors.surfaceContainerHigh,
        spring(stiffness = Spring.StiffnessMediumLow),
        label = "emblem",
    )
    val ink by animateColorAsState(
        if (rated) colors.onTertiary else colors.onSurfaceVariant,
        spring(stiffness = Spring.StiffnessMediumLow),
        label = "emblemInk",
    )
    val rotation by animateFloatAsState(
        turn,
        spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "turn"
    )
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = rotation }
                .clip(MaterialShapes.Cookie12Sided.toShape())
                .background(container),
        )
        Text(
            text = WearRatingSteps.label(tenths),
            color = ink,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}
