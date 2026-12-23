@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * Pieces of a page or a sheet coming and going, on one spring each.
 *
 * A piece's height folds to nothing on the spatial spring while it fades, and everything around it (what sits
 * below, the gap beside it, the sheet's edge) is laid out from that height as it is on the frame. So nothing
 * needs a size spring of its own around the list: an animateContentSize outside would chase the moving height
 * and settle a second time.
 *
 * Nothing plays when a list first comes up: only what joins or leaves it later moves.
 */

/** One entry of [HeldItems]: [leaving] ones are gone from the source and shown as they last were. */
@Immutable
internal class HeldItem<T>(val key: Any, val value: T, val leaving: Boolean, val arriving: Boolean)

/**
 * A list that keeps what left it, at its place, until [drop]. [step] runs once per new source list; with
 * `animate` false (the list is out of sight) what left is gone at once and what came is simply there.
 */
internal class HeldItems<T>(private val itemKey: (T) -> Any) {
    private var started = false
    private var last: List<HeldItem<T>> = emptyList()

    fun step(source: List<T>, animate: Boolean = true): List<HeldItem<T>> {
        val known = last.associateBy { it.key }
        val shown = source.mapTo(mutableListOf()) { value ->
            val k = itemKey(value)
            HeldItem(k, value, leaving = false, arriving = known[k]?.arriving ?: (started && animate))
        }
        val present = shown.mapTo(HashSet()) { it.key }
        // Each one gone goes right after whoever stood before it.
        var before: Any? = null
        for (item in last) {
            if (item.key !in present) {
                if (!animate && !item.leaving) continue
                val gone = HeldItem(item.key, item.value, leaving = true, arriving = item.arriving)
                shown.add(shown.indexOfFirst { it.key == before } + 1, gone)
            }
            before = item.key
        }
        started = true
        last = shown
        return shown
    }

    fun drop(key: Any) {
        last = last.filterNot { it.leaving && it.key == key }
    }
}

/** [HeldItems] in composition: the entries to draw, and what to call once a leaving one has folded. */
@Composable
internal fun <T> rememberHeldItems(
    source: List<T>,
    itemKey: (T) -> Any,
    animate: Boolean = true,
): Pair<List<HeldItem<T>>, (Any) -> Unit> {
    val held = remember { HeldItems(itemKey) }
    var dropped by remember { mutableIntStateOf(0) }
    val items = remember(source, dropped) { held.step(source, animate) }
    val drop = remember {
        { gone: Any ->
            held.drop(gone)
            dropped++
        }
    }
    return items to drop
}

/** [value], or the last one it had before [leaving]: what a leaving piece was doing when it was sent off. */
@Composable
internal fun <T> heldWhile(leaving: Boolean, value: T): T {
    val last = remember { arrayOf<Any?>(value) }
    if (!leaving) last[0] = value
    @Suppress("UNCHECKED_CAST")
    return last[0] as T
}

/** How much of a piece is there: [fraction] of its height (read while laying out) and its fade. */
@Stable
internal class FoldPresence(shown: Boolean) {
    // In thousandths: a spring stops within a hundredth of its unit, and a hundredth of a tall piece is a visible
    // step at the end.
    internal val share = Animatable(if (shown) FoldWhole else 0f)
    internal val alpha = Animatable(if (shown) 1f else 0f)
    internal var leaving by mutableStateOf(false)
    val fraction: Float get() = (share.value / FoldWhole).coerceIn(0f, 1f)

    /** The piece's height unfolded, px, once it has been measured. */
    var fullHeight = 0
        internal set
}

private const val FoldWhole = 1000f

/**
 * [leaving] folds the piece away and then calls [onGone]; asked for again half-way, it opens from where it is.
 * With [arriving] it opens when it first shows. Reduced motion: it takes or gives up its room at once and only
 * fades ([overlaid]: the room goes to another piece in the same spot, so it is given up before the fade).
 */
@Composable
internal fun rememberFoldPresence(
    leaving: Boolean,
    arriving: Boolean,
    overlaid: Boolean = false,
    onGone: () -> Unit = {},
): FoldPresence {
    val presence = remember { FoldPresence(shown = !arriving) }
    presence.leaving = leaving
    val reduced = rememberAboutReducedMotion()
    val spatial = YoinMotion.defaultSpatialSpec<Float>(YoinMotionRole.Standard)
    val effects = YoinMotion.defaultEffectsSpec<Float>(YoinMotionRole.Standard)
    val gone by rememberUpdatedState(onGone)
    LaunchedEffect(leaving, reduced) {
        val target = if (leaving) 0f else 1f
        if (reduced) {
            if (!leaving || overlaid) presence.share.snapTo(target * FoldWhole)
            presence.alpha.animateTo(target, effects)
            presence.share.snapTo(target * FoldWhole)
        } else {
            coroutineScope {
                launch { presence.alpha.animateTo(target, effects) }
                presence.share.animateTo(target * FoldWhole, spatial)
            }
        }
        if (leaving) gone()
    }
    return presence
}

/** Room around a piece for what hangs over its edges (stickers, a leaning corner), so neither fade nor fold cuts it. */
private val FoldBleed = 24.dp

/** Folds and fades by [presence]. A leaving piece takes no taps. */
internal fun Modifier.foldPresence(presence: FoldPresence): Modifier = this
    .bleedOut { full ->
        presence.fullHeight = full
        (full * presence.fraction).roundToInt()
    }
    .foldLayer(presence)
    .drawWithContent {
        val f = presence.fraction
        if (f >= 1f) {
            drawContent()
        } else {
            // Cut at the folding edge only; the room under it closes with the fold, so the end is no pop.
            val bleed = FoldBleed.toPx()
            clipRect(bottom = bleed + (size.height - bleed * 2) * f + bleed * f) { this@drawWithContent.drawContent() }
        }
    }
    .padding(FoldBleed)

/** Measures what follows [FoldBleed] larger all round, out of its place; [height] says what of its own height it takes. */
private fun Modifier.bleedOut(height: (full: Int) -> Int): Modifier = layout { measurable, constraints ->
    val bleed = FoldBleed.roundToPx()
    val placeable = measurable.measure(constraints.offset(bleed * 2, bleed * 2))
    layout(placeable.width - bleed * 2, height(placeable.height - bleed * 2)) { placeable.place(-bleed, -bleed) }
}

private fun Modifier.foldLayer(presence: FoldPresence): Modifier = this
    .graphicsLayer { alpha = presence.alpha.value.coerceIn(0f, 1f) }
    .then(
        if (presence.leaving) {
            Modifier.pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            }
        } else {
            Modifier
        },
    )

/**
 * The share of a gap a piece brings with it, under a stack already holding [above] pieces' worth: none for the
 * first, all of it for one fully there, and in between while either folds. The gap then closes with the piece
 * instead of dropping out after it.
 */
internal fun foldGap(above: Float, fraction: Float): Float =
    max(0f, above + fraction - 1f) - max(0f, above - 1f)

private data class FoldSlotElement(val presence: FoldPresence) : ModifierNodeElement<FoldSlotNode>() {
    override fun create() = FoldSlotNode(presence)

    override fun update(node: FoldSlotNode) {
        node.presence = presence
    }
}

private class FoldSlotNode(var presence: FoldPresence) : Modifier.Node(), ParentDataModifierNode {
    override fun Density.modifyParentData(parentData: Any?): Any = presence
}

private val Measurable.fold: FoldPresence get() = parentData as FoldPresence

/** A column whose [items] fold in and out, [gap] apart. [content]'s `leaving` ones are shown as they last were. */
@Composable
internal fun <T> FoldColumn(
    items: List<T>,
    itemKey: (T) -> Any,
    modifier: Modifier = Modifier,
    gap: Dp = 0.dp,
    content: @Composable (item: T, leaving: Boolean) -> Unit,
) {
    val (held, drop) = rememberHeldItems(items, itemKey)
    Layout(
        content = {
            held.forEach { item ->
                key(item.key) {
                    val presence = rememberFoldPresence(item.leaving, item.arriving) { drop(item.key) }
                    Box(modifier = Modifier.then(FoldSlotElement(presence)).foldPresence(presence)) {
                        content(item.value, item.leaving)
                    }
                }
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        var above = 0f
        var gaps = 0f
        var heights = 0
        val tops = IntArray(placeables.size)
        placeables.forEachIndexed { i, placeable ->
            val fraction = measurables[i].fold.fraction
            gaps += foldGap(above, fraction) * gap.toPx()
            above += fraction
            tops[i] = heights + gaps.roundToInt()
            heights += placeable.height
        }
        val width = constraints.constrainWidth(placeables.maxOfOrNull { it.width } ?: 0)
        layout(width, constraints.constrainHeight(heights + gaps.roundToInt())) {
            placeables.forEachIndexed { i, placeable -> placeable.placeRelative(0, tops[i]) }
        }
    }
}

/**
 * [target]'s content, cross-faded in one spot when it changes, the height going from the old one's to the new
 * one's on the spatial spring. Between changes the height is exactly the content's own (AnimatedContent's would
 * chase it), so something folding inside moves everything by itself.
 */
@Composable
internal fun <S> FoldSwap(
    target: S,
    modifier: Modifier = Modifier,
    contentKey: (S) -> Any = { it as Any },
    contentAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable (S) -> Unit,
) {
    val (held, drop) = rememberHeldItems(listOf(target), contentKey)
    var cut by remember { mutableStateOf(false) }
    Layout(
        content = {
            held.forEach { item ->
                key(item.key) {
                    val presence = rememberFoldPresence(item.leaving, item.arriving, overlaid = true) { drop(item.key) }
                    Box(
                        modifier = Modifier
                            .then(FoldSlotElement(presence))
                            .bleedOut { it }
                            .foldLayer(presence)
                            .padding(FoldBleed),
                    ) { content(item.value) }
                }
            }
        },
        modifier = modifier.drawWithContent {
            if (cut) {
                val bleed = FoldBleed.toPx()
                clipRect(left = -bleed, top = -bleed, right = size.width + bleed) { this@drawWithContent.drawContent() }
            } else {
                drawContent()
            }
        },
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        var height = 0f
        placeables.forEachIndexed { i, placeable -> height += placeable.height * measurables[i].fold.fraction }
        cut = placeables.size > 1
        val width = constraints.constrainWidth(placeables.maxOfOrNull { it.width } ?: 0)
        layout(width, constraints.constrainHeight(height.roundToInt())) {
            placeables.forEach { it.place(contentAlignment.align(it.width, width, layoutDirection), 0) }
        }
    }
}
