@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

/**
 * Home's Memories as a hand of cards (owner 2026-12-03, desktop shell): the
 * covers of the latest memories fanned from one corner, the newest on top.
 * While the pointer is away, every [MemoryDeckCycleMs] the top card lifts,
 * swings over and slides to the back, and the next one comes up — a quiet
 * call to look. Hovering holds the hand still; a click opens Memories on
 * the top card. Reduced motion keeps the hand still.
 */
@Composable
internal fun HomeMemoryDeck(
    cards: List<MemoryDeckCard>,
    onOpenMemoryFocus: (sessionId: Long) -> Unit,
    onNavigateToMemories: () -> Unit,
    modifier: Modifier = Modifier,
    cardSize: Dp = 40.dp,
) {
    if (cards.isEmpty()) return
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val still = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    var top by remember(cards) { mutableIntStateOf(0) }
    val cycle = remember(cards) { Animatable(0f) }
    val cycleSpec = YoinMotion.slowSpatialSpec<Float>(role = YoinMotionRole.Expressive)
    LaunchedEffect(cards, hovered, still) {
        if (hovered || still || cards.size < 2) return@LaunchedEffect
        while (true) {
            delay(MemoryDeckCycleMs)
            cycle.animateTo(1f, cycleSpec)
            top = (top + 1) % cards.size
            cycle.snapTo(0f)
        }
    }
    val label = stringResource(R.string.home_cd_memories)
    Box(
        modifier = modifier
            .size(cardSize * 1.9f, cardSize * 1.35f)
            .hoverable(interaction)
            .handPointer()
            .clickable(interactionSource = interaction, indication = null) {
                val card = cards[top % cards.size]
                card.sessionId?.let(onOpenMemoryFocus) ?: onNavigateToMemories()
            }
            .semantics {
                role = Role.Button
                contentDescription = label
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        val count = cards.size
        for (depth in (count - 1) downTo 0) {
            val card = cards[(top + depth) % count]
            Box(
                modifier = Modifier
                    .zIndex(
                        when {
                            depth == 0 && cycle.value >= 0.5f -> -1f
                            else -> (count - depth).toFloat()
                        },
                    )
                    .size(cardSize)
                    .graphicsLayer {
                        val p = cycle.value
                        // The top card lifts and swings to the back's angle; the rest move up one place.
                        val from = memoryDeckAngle(depth)
                        val to = if (depth == 0) memoryDeckAngle(count - 1) else memoryDeckAngle(depth - 1)
                        rotationZ = from + (to - from) * p
                        transformOrigin = TransformOrigin(0.5f, 1.15f)
                        if (depth == 0) translationY = -cardSize.toPx() * 0.45f * sin(PI.toFloat() * p)
                        val lift = if (depth == 0) 1f + 0.06f * sin(PI.toFloat() * p) else 1f
                        scaleX = lift
                        scaleY = lift
                    },
            ) {
                ExpressiveMediaArtwork(
                    model = card.coverUrl,
                    contentDescription = null,
                    shape = YoinArtworkShapes.Thumb,
                    fallbackIcon = YoinSymbols.Album,
                    tonalElevation = 0.dp,
                    shadowElevation = 2.dp,
                    requestSizePx = 120,
                    modifier = Modifier.size(cardSize),
                )
            }
        }
    }
}

/** One card in the hand: the memory it opens on, and its cover. */
internal data class MemoryDeckCard(val sessionId: Long?, val coverUrl: String?)

/**
 * The hand's cards: the latest memory, then the ones the reminder brings back; where the pill has none
 * yet (a cold start, a snapshot), Jump Back In's memory cards. A hand of fewer than three is filled
 * out with Jump Back In's other covers (they open Memories). Five at most.
 */
internal fun memoryDeckCards(pill: HomeMemoryPill?, jumpBackIn: List<HomeWidgetCard> = emptyList()): List<MemoryDeckCard> {
    val memories = pill?.let { listOfNotNull(it.latest) + it.recall }.orEmpty()
        .distinctBy { it.sessionId }
        .map { MemoryDeckCard(it.sessionId, it.coverArtUrl) }
    val signals = jumpBackIn.mapNotNull { card ->
        val focus = card.target as? HomeWidgetTarget.MemoryFocus ?: return@mapNotNull null
        MemoryDeckCard(focus.sessionId, card.coverArtUrl)
    }
    val covers = jumpBackIn.filter { it.target !is HomeWidgetTarget.MemoryFocus && it.coverArtUrl != null }
        .map { MemoryDeckCard(null, it.coverArtUrl) }
    val hand = memories.ifEmpty { signals }
    return (hand + covers.take((MemoryDeckMinCards - hand.size).coerceAtLeast(0))).take(MemoryDeckMaxCards)
}

/** A card's angle at [depth] (0 = on top): upright on top, then alternately fanned left and right, wider each pair. */
internal fun memoryDeckAngle(depth: Int): Float {
    if (depth <= 0) return 0f
    val step = (depth + 1) / 2
    val side = if (depth % 2 == 1) -1f else 1f
    return side * step * MemoryDeckFanDegrees
}

private const val MemoryDeckMaxCards = 5
private const val MemoryDeckMinCards = 3
private const val MemoryDeckFanDegrees = 9f

/** How long the hand rests between two cards. */
internal const val MemoryDeckCycleMs = 3_600L
