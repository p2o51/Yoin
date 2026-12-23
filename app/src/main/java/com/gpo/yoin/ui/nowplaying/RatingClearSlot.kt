@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.nowplaying

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.toPath
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.RatingClearTarget
import com.gpo.yoin.ui.component.ratingClearDropZone
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/**
 * The heart's place under the rating bar, with its third form (owner 2026-11-28, sketch "按住评分条，
 * ♡ 变成清除按钮（morph 过渡）；滑到清除按钮可删除评分"): heart, Sing's microphone-off
 * ([SingAwareFavoriteSlot], the [content]) and the clear button.
 *
 * While [target] is armed (a finger holds the rating bar) the [content] withdraws into a 44dp button
 * that morphs from the heart's circle into a rounded square in errorContainer, a trash can growing in
 * it. With the finger over it ([RatingClearTarget.over]) it swells a little, fills with error and
 * morphs on into a 9-sided cookie — release clears. Lifting anywhere the button springs back to the
 * heart. The shapes are MaterialShapes morphed on the Expressive spatial spring, colours on the
 * effects spring; reduced motion crossfades the two faces (no morph, no swell).
 *
 * The drop zone ([ratingClearDropZone]) sits at the heart's place even when nothing shows, so the
 * bar's hit test has it the moment a press arms; it never adds to the slot's size. Progress is read
 * in draw and layer blocks: the morph doesn't recompose the column.
 *
 * @param starred the heart's own state, so the button starts from the heart's own colour.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RatingClearSlot(
    target: RatingClearTarget?,
    starred: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (target == null) {
        Box(modifier = modifier, contentAlignment = Alignment.TopCenter) { content() }
        return
    }
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val armed = animateFloatAsState(
        targetValue = if (target.armed) 1f else 0f,
        animationSpec = if (reduced) {
            YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Standard)
        } else {
            YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive)
        },
        label = "ratingClearArmed",
    )
    val over = animateFloatAsState(
        targetValue = if (target.over) 1f else 0f,
        animationSpec = if (reduced) {
            YoinMotion.fastEffectsSpec(role = YoinMotionRole.Standard)
        } else {
            YoinMotion.fastSpatialSpec(role = YoinMotionRole.Expressive)
        },
        label = "ratingClearOver",
    )
    // Composed only while it shows: crossing the threshold recomposes, the spring in between doesn't.
    val showing by remember { derivedStateOf { armed.value > 0.002f } }
    val colors = MaterialTheme.colorScheme
    val faces = RatingClearFaces(
        heart = if (starred) colors.tertiary else colors.tertiaryContainer,
        armed = colors.surfaceContainerHighest,
        over = colors.error,
    )
    val shape = remember(armed, over, reduced) { RatingClearShape(armed, over, morphs = !reduced) }
    val dropLabel = stringResource(R.string.np_cd_rating_clear_drop)

    Box(modifier = modifier, contentAlignment = Alignment.TopCenter) {
        // Behind: the button's body, at the heart's place. It reports the drop zone always.
        Box(
            modifier = Modifier
                .matchParentSize()
                .wrapContentSize(Alignment.TopCenter, unbounded = true)
                .size(RatingClearButtonSize)
                .ratingClearDropZone(target)
                .graphicsLayer {
                    val o = if (reduced) 0f else over.value
                    scaleX = 1f + RatingClearOverSwell * o
                    scaleY = 1f + RatingClearOverSwell * o
                    alpha = if (reduced) armed.value else 1f
                }
                .drawBehind {
                    val a = armed.value
                    if (a <= 0.002f) return@drawBehind
                    val fill = lerpOklab(lerpOklab(faces.heart, faces.armed, a.coerceIn(0f, 1f)), faces.over, over.value.coerceIn(0f, 1f))
                    drawOutline(shape.createOutline(size, layoutDirection, this), fill)
                },
        )
        // The heart (or Sing's key) withdraws into it.
        Box(
            modifier = Modifier.graphicsLayer {
                val a = armed.value.coerceIn(0f, 1f)
                alpha = (1f - a * if (reduced) 1f else 2.2f).coerceIn(0f, 1f)
                if (!reduced) {
                    val s = 1f - 0.4f * a
                    scaleX = s
                    scaleY = s
                }
            },
        ) { content() }
        // In front: the trash can grows in; over the button it turns onError.
        if (showing) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .matchParentSize()
                    .wrapContentSize(Alignment.TopCenter, unbounded = true)
                    .size(RatingClearButtonSize)
                    .semantics { if (target.armed) contentDescription = dropLabel }
                    .graphicsLayer {
                        val a = armed.value.coerceIn(0f, 1f)
                        val o = if (reduced) 0f else over.value
                        alpha = if (reduced) a else ((a - 0.4f) / 0.6f).coerceIn(0f, 1f)
                        val s = if (reduced) 1f else (0.5f + 0.5f * a) * (1f + RatingClearOverSwell * o)
                        scaleX = s
                        scaleY = s
                        rotationZ = if (reduced) 0f else -24f * (1f - a)
                    },
            ) {
                Icon(
                    imageVector = YoinSymbols.Delete,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(24.dp).clearAndSetSemantics {},
                )
                Icon(
                    imageVector = YoinSymbols.Delete,
                    contentDescription = null,
                    tint = colors.onError,
                    modifier = Modifier
                        .size(24.dp)
                        .clearAndSetSemantics {}
                        .graphicsLayer { alpha = over.value.coerceIn(0f, 1f) },
                )
            }
        }
    }
}

/** Perceptual (Oklab) blend: green heart → red clear has no muddy olive midpoint in sRGB's place. */
private fun lerpOklab(start: Color, stop: Color, fraction: Float): Color =
    lerp(start.convert(ColorSpaces.Oklab), stop.convert(ColorSpaces.Oklab), fraction).convert(ColorSpaces.Srgb)

/** The clear button's three colours: where it starts (the heart's), armed, and under the finger. */
private data class RatingClearFaces(val heart: Color, val armed: Color, val over: Color)

/**
 * Circle (the heart) → rounded square (armed) → 9-sided cookie (finger over it), read from the two
 * springs when the outline resolves. The two are added into one path: on release the cookie's spring is home
 * before the circle's, and taking them in turn would jump. [morphs] false (reduced motion): the rounded square throughout.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal class RatingClearShape(
    private val armed: State<Float>,
    private val over: State<Float>,
    private val morphs: Boolean,
) : Shape {
    private val toSquare = Morph(MaterialShapes.Circle, MaterialShapes.Square)
    private val toCookie = Morph(MaterialShapes.Square, MaterialShapes.Cookie9Sided)

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val along = if (morphs) armed.value.coerceIn(0f, 1f) + over.value.coerceIn(0f, 1f) else 1f
        val path = (if (along <= 1f) toSquare.toPath(along) else toCookie.toPath(along - 1f)).asComposePath()
        path.transform(Matrix().apply { scale(size.width, size.height, 1f) })
        return Outline.Generic(path)
    }
}

/** The clear button is the heart's size. */
private val RatingClearButtonSize = 44.dp

/** How much the button swells under the finger. */
private const val RatingClearOverSwell = 0.14f
