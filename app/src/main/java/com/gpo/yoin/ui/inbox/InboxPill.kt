@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** So much of the pill lies hidden under the piece that is pulled off it. */
private val PillUnder = 44.dp

/**
 * The words come in as soon as what is uncovered holds the mark and all of them: with this much air at the outer edge,
 * and next to none on the piece's side (the pill goes on under it), but for its lean.
 */
private val PillAir = 8.dp
private val PillLean = 4.dp

/** Pulled this far, the pill is as tall as the piece. */
private val PillRound = 64.dp

/** Between the mark and the words: 6 dp to the eye, with the air the mark has of its own. */
private val PillGap = 4.dp

/** What a pull to one side means: its mark and colours before the line and past it, its words before and after letting go. */
@Immutable
private class InboxPillLook(
    val icon: ImageVector,
    val label: String,
    val doneLabel: String,
    val container: Color,
    val onContainer: Color,
    val armedContainer: Color,
    val onArmedContainer: Color,
    val armedIcon: @Composable (ink: Color, ground: () -> Color) -> Unit,
)

/**
 * What a pull uncovers. The pill lies under the piece, in the piece's own square: pulled away, the piece slides off
 * it, its near edge still hidden underneath. Pale until the line, past it the accent and the done mark; let go, it
 * fills the square, says what was done, and folds. The pull itself is the queue's
 * ([com.gpo.yoin.ui.component.SwipePillState]): the same line, the same fold.
 */
@Composable
internal fun InboxPill(node: InboxWallNode) {
    val scheme = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // The hand's side, not the offset's: home on a spring swings past its place, and that is no pull the other way.
    val toStart = node.side < 0
    val look = if (toStart && node.row.playlistAdd == InboxPlaylistAdd.Review) {
        val label = stringResource(R.string.inbox_playlist_check)
        InboxPillLook(
            icon = YoinSymbols.Playlist,
            label = label,
            doneLabel = label,
            container = scheme.secondaryContainer,
            onContainer = scheme.onSecondaryContainer,
            armedContainer = scheme.primary,
            onArmedContainer = scheme.onPrimary,
            armedIcon = { ink, _ -> Icon(YoinSymbols.Playlist, contentDescription = null, tint = ink, modifier = Modifier.size(PillIcon)) },
        )
    } else if (toStart) {
        InboxPillLook(
            icon = YoinSymbols.LibraryAdd,
            label = stringResource(R.string.inbox_add_to_library),
            doneLabel = stringResource(R.string.inbox_added_to_library),
            container = scheme.secondaryContainer,
            onContainer = scheme.onSecondaryContainer,
            armedContainer = scheme.primary,
            onArmedContainer = scheme.onPrimary,
            armedIcon = { ink, ground -> LibraryAddedSolid(ink, ground) },
        )
    } else {
        InboxPillLook(
            icon = YoinSymbols.Folder,
            label = stringResource(R.string.inbox_archive),
            doneLabel = stringResource(R.string.inbox_archived),
            container = scheme.tertiaryContainer,
            onContainer = scheme.onTertiaryContainer,
            armedContainer = scheme.tertiary,
            onArmedContainer = scheme.onTertiary,
            armedIcon = { ink, _ -> Icon(YoinSymbols.Check, contentDescription = null, tint = ink, modifier = Modifier.size(PillIcon)) },
        )
    }
    // The room is on the side the piece leaves: a pull to the left opens the right.
    val opensRight = toStart != rtl
    val swipe = node.swipe
    val density = LocalDensity.current
    val under = with(density) { PillUnder.toPx() }

    val round = with(density) { PillRound.toPx() }

    fun pulled() = node.pulled

    /** What of the pill is still under the piece: nothing once it fills the square. */
    fun hidden() = min(under, min(pulled(), (node.k.value - pulled()).coerceAtLeast(0f)))

    /** A drop that grows into the pill: as tall as it is wide where it starts, never a line as tall as the piece. */
    fun tall(): Float {
        val open = (pulled() / round).coerceIn(0f, 1f)
        return min(node.k.value, pulled() + (node.k.value - pulled()) * open * open * (3f - 2f * open))
    }

    Box(
        contentAlignment = AbsoluteAlignment.TopLeft,
        modifier = Modifier
            .clearAndSetSemantics { }
            .layout { measurable, _ ->
                val side = node.k.value
                swipe.widthPx = side.coerceAtLeast(1f)
                val wide = pulled() + hidden()
                val high = tall()
                val placeable = measurable.measure(Constraints.fixed(wide.roundToInt().coerceAtLeast(0), high.roundToInt().coerceAtLeast(0)))
                layout(0, 0) {
                    placeable.place((node.x.value + if (opensRight) side - wide else 0f).roundToInt(), (node.y.value + (side - high) / 2).roundToInt())
                }
            }
            .graphicsLayer {
                val c = swipe.collapse.value
                alpha = (pulled() / 2.dp.toPx()).coerceAtMost(1f) * (1f - c)
                scaleX = 1f - 0.3f * c
                scaleY = 1f - 0.3f * c
            },
    ) {
        key(toStart) {
            PillBody(node, look, opensRight, hidden = ::hidden)
        }
    }
}

@Composable
private fun PillBody(node: InboxWallNode, look: InboxPillLook, opensRight: Boolean, hidden: () -> Float) {
    val swipe = node.swipe
    val springs = rememberInboxSprings()
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val armed by remember(node) { derivedStateOf { swipe.armed } }
    val ground = animateColorAsState(if (armed) look.armedContainer else look.container, YoinMotion.effectsSpring(), label = "inboxPill")
    val ink by animateColorAsState(if (armed) look.onArmedContainer else look.onContainer, YoinMotion.effectsSpring(), label = "inboxPillInk")
    var wordsWide by remember { mutableIntStateOf(0) }
    val around = with(density) { (PillIcon + PillAir + PillLean).toPx() }
    val speaks by remember(node, around) { derivedStateOf { swipe.armed && wordsWide > 0 && abs(swipe.offset.value) >= wordsWide + around } }
    val words = remember { Animatable(0f) }
    LaunchedEffect(speaks) { words.to(if (speaks) 1f else 0f, springs.quick) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(YoinShapeTokens.Full)
            .drawBehind { drawRect(ground.value) }
            .layout { measurable, constraints ->
                // Centred on what is seen of the pill, not on all of it.
                val covered = hidden().roundToInt()
                val placeable = measurable.measure(Constraints(maxHeight = constraints.maxHeight))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val room = constraints.maxWidth - covered
                    // Only just room for the words: the air is all at the outer edge.
                    val centred = (room - placeable.width) / 2
                    val tight = min(centred, (room - placeable.width - PillAir.roundToPx()).coerceAtLeast(0))
                    val near = centred + ((tight - centred) * words.value).roundToInt()
                    val left = if (opensRight) covered + near else room - near - placeable.width
                    placeable.place(left, (constraints.maxHeight - placeable.height) / 2)
                }
            },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(
                targetState = armed,
                transitionSpec = {
                    YoinMotion.scaleIn(role = YoinMotionRole.Expressive, initialScale = 0.4f) +
                        YoinMotion.fadeIn(role = YoinMotionRole.Expressive) togetherWith
                        YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                },
                label = "inboxPillIcon",
                modifier = Modifier.graphicsLayer {
                    // Its own size again beside the words.
                    val s = (0.6f + 0.4f * swipe.pull).coerceAtMost(1.15f - 0.15f * words.value.coerceIn(0f, 1f)) *
                        // Whole in a drop still smaller than it is.
                        (node.pulled / (PillIcon + PillAir).toPx()).coerceAtMost(1f)
                    scaleX = s
                    scaleY = s
                },
            ) { past ->
                if (past) {
                    look.armedIcon(ink) { ground.value }
                } else {
                    Icon(look.icon, contentDescription = null, tint = ink, modifier = Modifier.size(PillIcon))
                }
            }
            val sizeSpring = YoinMotion.fastSpatialSpec<IntSize>(role = YoinMotionRole.Standard)
            AnimatedContent(
                targetState = swipe.committed != 0,
                transitionSpec = {
                    (YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith YoinMotion.fadeOut(role = YoinMotionRole.Standard))
                        .using(SizeTransform(clip = false) { _, _ -> sizeSpring })
                },
                label = "inboxPillWords",
                modifier = Modifier
                    // The mark moves over for the words as they grow out from beside it; never cut.
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints.copy(minWidth = 0))
                        wordsWide = placeable.width
                        layout((placeable.width * words.value.coerceAtLeast(0f)).roundToInt(), placeable.height) { placeable.placeRelative(0, 0) }
                    }
                    .graphicsLayer {
                        val w = words.value
                        alpha = ((w - 0.3f) / 0.6f).coerceIn(0f, 1f)
                        scaleX = 0.6f + 0.4f * w
                        scaleY = 0.6f + 0.4f * w
                        transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 0.5f)
                    },
            ) { done ->
                Text(
                    if (done) look.doneLabel else look.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = ink,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.padding(start = PillGap),
                )
            }
        }
    }
}

private val PillIcon = 24.dp

/**
 * [YoinSymbols.LibraryAdded] with its front plate filled and the tick in the pill's own colour. The family has no
 * filled one yet: this lays the plate and the tick over the outline, on the symbol's own 24 by 24 grid.
 */
@Composable
internal fun LibraryAddedSolid(ink: Color, ground: () -> Color, modifier: Modifier = Modifier, side: Dp = PillIcon) {
    val tick = remember { Path() }
    Icon(
        YoinSymbols.LibraryAdded,
        contentDescription = null,
        tint = ink,
        modifier = modifier
            .size(side)
            .drawWithContent {
                drawContent()
                val unit = size.width / 24f
                drawRoundRect(
                    color = ink,
                    topLeft = Offset(PlateLeft * unit, PlateTop * unit),
                    size = Size(PlateSide * unit, PlateSide * unit),
                    cornerRadius = CornerRadius(PlateCorner * unit),
                )
                tick.rewind()
                tick.moveTo(10.95f * unit, 10.1f * unit)
                tick.lineTo(13.15f * unit, 12.3f * unit)
                tick.lineTo(17.2f * unit, 8.25f * unit)
                drawPath(tick, ground(), style = Stroke(1.8f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round))
            },
    )
}

private const val PlateLeft = 7.75f
private const val PlateTop = 3.75f
private const val PlateSide = 12.5f
private const val PlateCorner = 3.9f
