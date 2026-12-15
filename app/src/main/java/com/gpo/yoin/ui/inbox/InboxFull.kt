@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.elasticPress
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.sin

/*
 * A full Inbox, without words (owner 12-04): the oldest entry — the one the next add pushes out — breaks up into
 * dots from its start edge, and a red mark sits by the Inbox chip's label. The mark (and the list's footnote
 * link) opens the capacity page. No counter up top: counting pushes; the Inbox only invites. The one count is
 * the list's small "7/10" footnote at its very end.
 */

// ── The oldest entry's dissolve ──────────────────────────────────────────────────────────────────────────

/**
 * A dot-matrix edge dissolve: the content is masked by a grid of dots ([DissolveCell] apart) that shrink to
 * nothing toward the start edge (and the bottom-start corner), with a little loose dust past the front.
 * It is Now Playing's `dotDissolve` (same dots, same DstIn mask) given a direction and a ragged front,
 * so the content reads as leaving from one side rather than fading as a whole.
 *
 * [amount] (0 → 1) brings the front in; [phase] (radians) breathes it and twinkles the dots. Both are read in
 * the layer and draw phases only. At 0 nothing is masked and the layer is not offscreen.
 */
internal fun Modifier.inboxEdgeDissolve(amount: () -> Float, phase: () -> Float): Modifier = this
    .graphicsLayer {
        compositingStrategy = if (amount() > 0.001f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }
    .drawWithCache {
        val cell = DissolveCell.toPx()
        val columns = ceil(size.width / cell).toInt().coerceAtLeast(1)
        val rows = ceil(size.height / cell).toInt().coerceAtLeast(1)
        val cellWidth = size.width / columns
        val cellHeight = size.height / rows
        val fullRadius = hypot(cellWidth, cellHeight) * 0.5f
        // A fixed scatter per cell, so the front is ragged but doesn't shimmer at random.
        val seeds = FloatArray(columns * rows) { i -> cellSeed(i % columns, i / columns) }
        val mask = Paint().apply { blendMode = BlendMode.DstIn }
        onDrawWithContent {
            drawContent()
            val a = amount()
            if (a <= 0.001f) return@onDrawWithContent
            val t = phase()
            val rtl = layoutDirection == LayoutDirection.Rtl
            val front = a * (DissolveReach + DissolveBreath * sin(t))
            drawIntoCanvas { it.saveLayer(size.toRect(), mask) }
            for (row in 0 until rows) {
                val y = (row + 0.5f) * cellHeight
                val v = y / size.height
                for (column in 0 until columns) {
                    val x = (column + 0.5f) * cellWidth
                    val u = if (rtl) 1f - x / size.width else x / size.width
                    val seed = seeds[row * columns + column]
                    val order = 0.8f * u + 0.2f * (1f - v) +
                        (seed - 0.5f) * DissolveScatter +
                        DissolveTwinkle * sin(t * 2f + seed * TAU)
                    // < 0: gone; 0 → 1: a dot growing back to a full cell; ≥ 1: untouched.
                    val local = (order - front) / DissolveBand
                    when {
                        local >= 1f -> drawRect(
                            Color.Black,
                            topLeft = Offset(column * cellWidth, row * cellHeight),
                            size = Size(cellWidth + 0.5f, cellHeight + 0.5f),
                        )
                        local > 0f -> drawCircle(Color.Black, radius = fullRadius * smoothstep(local), center = Offset(x, y))
                        // Dust: a few small dots left behind past the front.
                        local > -DustBand && seed > 0.64f -> drawCircle(
                            Color.Black,
                            radius = fullRadius * 0.4f * (1f + local / DustBand),
                            center = Offset(x, y),
                        )
                    }
                }
            }
            drawIntoCanvas { it.restore() }
        }
    }

/** The dissolve's slow breath (radians, one loop every few seconds); held still under reduced motion. */
@Composable
internal fun rememberInboxDissolvePhase(): () -> Float {
    if (LocalMotionProfile.current == MotionProfile.AdaptiveReduced || InboxInspection.still) return { StillPhase }
    val transition = rememberInfiniteTransition(label = "inboxDissolve")
    // A loop, not a settle: the one place the dissolve keeps a linear repeat (a spring can't loop).
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = TAU,
        animationSpec = infiniteRepeatable(tween(DissolveLoopMs, easing = LinearEasing), RepeatMode.Restart),
        label = "inboxDissolvePhase",
    )
    return { phase }
}

/** Set by render tests: the dissolve holds still so a frame can be compared. */
internal object InboxInspection {
    @Volatile var still: Boolean = false
}

private fun cellSeed(x: Int, y: Int): Float {
    var h = x * 374_761_393 + y * 668_265_263
    h = (h xor (h ushr 13)) * 1_274_126_177
    return ((h xor (h ushr 16)) and 0xFFFF) / 65_535f
}

private fun smoothstep(x: Float): Float = x * x * (3f - 2f * x)

private const val TAU = (2 * PI).toFloat()
private val DissolveCell = 4.dp
private const val DissolveReach = 0.13f
private const val DissolveBreath = 0.035f
private const val DissolveBand = 0.42f
private const val DissolveScatter = 0.16f
private const val DissolveTwinkle = 0.03f
private const val DustBand = 0.45f
private const val DissolveLoopMs = 4_200
private const val StillPhase = 0.9f

/** The capacity page shows the dissolve a little further along than the list does. */
internal const val InboxPageDissolve = 1.9f

// ── The Inbox chip with its "full" mark ─────────────────────────────────────────────────────────────────

/**
 * Library's Inbox chip (ExpressiveSegmentChip's dress: same tonal colours, shape, padding, press) with room for
 * the full mark after the label: a small filled error glyph in the scheme's error colour, its own button
 * ("Inbox is full"), popping in on the expressive spring when the Inbox fills and out when it doesn't.
 */
@Composable
internal fun InboxChip(
    selected: Boolean,
    full: Boolean,
    onClick: () -> Unit,
    onFullClick: () -> Unit,
    modifier: Modifier = Modifier,
    selectedContainerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    selectedContentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    val interaction = remember { MutableInteractionSource() }
    val container by animateColorAsState(
        targetValue = if (selected) selectedContainerColor else MaterialTheme.colorScheme.surfaceContainerHigh,
        animationSpec = YoinMotion.effectsSpring(),
        label = "inboxChipContainer",
    )
    val content by animateColorAsState(
        targetValue = if (selected) selectedContentColor else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = YoinMotion.effectsSpring(),
        label = "inboxChipContent",
    )
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier
            .semantics {
                role = Role.Tab
                this.selected = selected
            }
            .heightIn(min = 44.dp)
            .elasticPress(interaction)
            .handPointer(),
        interactionSource = interaction,
        shape = RoundedCornerShape(18.dp),
        contentPadding = PaddingValues(start = 16.dp, end = if (full) 8.dp else 16.dp, top = 10.dp, bottom = 10.dp),
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = container, contentColor = content),
        elevation = null,
    ) {
        Text(
            stringResource(R.string.inbox_tab),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        InboxFullMark(full, onFullClick)
    }
}

@Composable
private fun RowScope.InboxFullMark(full: Boolean, onClick: () -> Unit) {
    val description = stringResource(R.string.inbox_full_badge_cd)
    AnimatedVisibility(
        visible = full,
        enter = YoinMotion.expandHorizontally(role = YoinMotionRole.Expressive) +
            YoinMotion.scaleIn(role = YoinMotionRole.Expressive, initialScale = 0.2f) +
            YoinMotion.fadeIn(role = YoinMotionRole.Standard),
        exit = YoinMotion.shrinkHorizontally(role = YoinMotionRole.Standard) +
            YoinMotion.scaleOut(role = YoinMotionRole.Standard, targetScale = 0.2f) +
            YoinMotion.fadeOut(role = YoinMotionRole.Standard),
    ) {
        Box(
            modifier = Modifier
                .padding(start = 4.dp)
                .size(28.dp)
                .clip(RoundedCornerShape(50))
                .clickable(role = Role.Button, onClickLabel = description, onClick = onClick)
                .handPointer(),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                YoinSymbols.ErrorFilled,
                contentDescription = description,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun InboxChipPreview() {
    YoinTheme {
        InboxChip(selected = true, full = true, onClick = {}, onFullClick = {})
    }
}
