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
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.platform.LocalFocusManager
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
    val drop: (Any) -> Unit = remember {
        { gone ->
            held.drop(gone)
            dropped += 1
        }
    }
    return items to drop
}

/** [value], or the last one it had before [leaving]: what a leaving piece was doing when it was sent off. */
@Composable
internal fun <T> heldOnceLeaving(leaving: Boolean, value: T): T {
    val last = remember { arrayOf<Any?>(value) }
    if (!leaving) last[0] = value
    @Suppress("UNCHECKED_CAST")
    return last[0] as T
}

/** How much of a piece is there: [fraction] of its height (read while laying out) and its fade. */
@Stable
internal class FoldPresence private constructor(share: Float, alpha: Float, internal val speed: Float) {
    constructor(shown: Boolean) : this(if (shown) FoldWhole else 0f, if (shown) 1f else 0f, 0f)

    /** Goes on from where [from] is, at its speed. */
    constructor(from: FoldPresence) : this(from.share.value, from.alpha.value, from.share.velocity)

    // In tenths: a spring stops within a hundredth of its unit. A hundredth of a tall piece is a visible step at the
    // end; a thousandth is not, and finer only keeps frames coming that show nothing.
    internal val share = Animatable(share)
    internal val alpha = Animatable(alpha)
    internal var leaving by mutableStateOf(false)

    /** Something in the piece has the focus (a field being typed in). */
    internal var focused = false
    val fraction: Float get() = (share.value / FoldWhole).coerceIn(0f, 1f)

    /** All there and staying: nothing left to play. */
    internal val open: Boolean get() = !leaving && share.value >= FoldWhole && alpha.value >= 1f

    /** The piece's height unfolded, px, once it has been measured. */
    var fullHeight = 0
        internal set
}

private const val FoldWhole = 10f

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
    // A field on its way out gives up the keyboard at once, as it did when it was simply dropped.
    val focus = LocalFocusManager.current
    LaunchedEffect(leaving) { if (leaving && presence.focused) focus.clearFocus() }
    FoldDrive(presence, leaving, overlaid, onGone)
    return presence
}

/** The springs of [rememberFoldPresence]. */
@Composable
private fun FoldDrive(presence: FoldPresence, leaving: Boolean, overlaid: Boolean = false, onGone: () -> Unit) {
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
                val speed = presence.share.velocity.takeIf { it != 0f } ?: presence.speed
                presence.share.animateTo(target * FoldWhole, spatial, initialVelocity = speed)
            }
        }
        if (leaving) gone()
    }
}

/** Room around a piece for what hangs over its edges (stickers, a leaning corner), so neither fade nor fold cuts it. */
private val FoldBleed = 24.dp

/** How far the folding edge is feathered: a card is not cut off with a ruler half-way. */
private val FoldFeather = 28.dp

private fun foldFade(feather: Float) =
    Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = 0f, endY = feather)

/** Where a fold [height] tall is cut, from the top of its bleed; the bleed under it closes with it, so the end is no pop. */
private fun foldEdge(height: Float, fraction: Float, bleed: Float) = bleed + (height + bleed) * fraction

/** The feather over that edge: it grows from nothing with what is hidden, and goes with what is left. */
private fun foldSoft(height: Float, fraction: Float, bleed: Float, feather: Float) =
    minOf(feather, (height + bleed) * (1f - fraction), foldEdge(height, fraction, bleed))

private fun ContentDrawScope.drawFolding(edge: Float, soft: Float, feather: Float, fade: Brush) {
    clipRect(bottom = minOf(edge, size.height)) { this@drawFolding.drawContent() }
    if (soft <= 0f || edge - soft >= size.height) return
    translate(top = edge - soft) {
        scale(scaleX = 1f, scaleY = soft / feather, pivot = Offset.Zero) {
            drawRect(fade, size = Size(size.width, feather), blendMode = BlendMode.DstIn)
        }
    }
}

/**
 * Folds and fades by [presence]. A leaving piece takes no taps. [bare]: one coming in only makes its room, what is
 * in it comes in by itself.
 */
internal fun Modifier.foldPresence(presence: FoldPresence, bare: Boolean = false): Modifier = this
    .bleedOut { full ->
        presence.fullHeight = full
        (full * presence.fraction).roundToInt()
    }
    .foldLayer(presence, bare)
    .drawWithCache {
        val feather = FoldFeather.toPx()
        val fade = foldFade(feather)
        onDrawWithContent {
            val f = presence.fraction
            if (f >= 1f || (bare && !presence.leaving)) {
                drawContent()
            } else {
                val bleed = FoldBleed.toPx()
                val height = size.height - bleed * 2
                drawFolding(foldEdge(height, f, bleed), foldSoft(height, f, bleed, feather), feather, fade)
            }
        }
    }
    .padding(FoldBleed)

/** Measures what follows [FoldBleed] larger all round, out of its place; [height] says what of its own height it takes. */
private fun Modifier.bleedOut(height: (full: Int) -> Int): Modifier = layout { measurable, constraints ->
    val bleed = FoldBleed.roundToPx()
    val placeable = measurable.measure(constraints.offset(bleed * 2, bleed * 2))
    layout(placeable.width - bleed * 2, height(placeable.height - bleed * 2)) { placeable.place(-bleed, -bleed) }
}

private fun Modifier.foldLayer(presence: FoldPresence, bare: Boolean, shade: (Float) -> Float = { it }): Modifier = this
    .graphicsLayer {
        if (!bare || presence.leaving) {
            alpha = shade(presence.alpha.value.coerceIn(0f, 1f))
            // The feathered edge is taken out of the piece alone, so it is drawn apart while it folds.
            if (presence.fraction < 1f) compositingStrategy = CompositingStrategy.Offscreen
        }
    }
    .onFocusChanged { presence.focused = it.hasFocus }
    .then(
        if (presence.leaving) TakesNoTaps else Modifier,
    )

private val TakesNoTaps = Modifier.pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}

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

/** A row of a [FoldColumn] and the fold it is part of. */
private class FoldRow(presence: FoldPresence, var leaving: Boolean) {
    var presence by mutableStateOf(presence)

    /** Where the fold's edge crosses the row and how much of it is feathered, px. Set as the row is placed. */
    var edge = 0f
    var soft = 0f
    var focused = false
}

/**
 * What joins together folds as one, and so does what leaves together: one pair of springs, however many rows. Rows
 * sent back half-way go on from where they are, on a fold of their own.
 */
private class FoldBatches {
    private val rest = FoldPresence(shown = true)
    private var rows = emptyMap<Any, FoldRow>()

    fun step(held: List<HeldItem<*>>): List<FoldRow> = Snapshot.withoutReadObservation {
        val joining = FoldPresence(shown = false)
        val turned = HashMap<FoldPresence, FoldPresence>()
        val next = HashMap<Any, FoldRow>()
        val shown = held.map { item ->
            val row = rows[item.key]
            val was = row?.presence?.let { if (it.open) rest else it }
            val presence = when {
                was == null -> if (item.arriving) joining else rest
                row.leaving == item.leaving -> was
                else -> turned.getOrPut(was) { FoldPresence(was) }
            }
            (row ?: FoldRow(presence, item.leaving)).also {
                if (it.presence !== presence) it.presence = presence
                it.leaving = item.leaving
                next[item.key] = it
            }
        }
        rows = next
        shown
    }

    fun moving(rows: List<FoldRow>): List<FoldRow> = rows.filter { it.presence !== rest }.distinctBy { it.presence }
}

/** Cut where the fold's edge crosses the row: rows below it are not drawn at all, those above are whole. */
private fun Modifier.foldRowCut(row: FoldRow): Modifier = drawWithCache {
    val feather = FoldFeather.toPx()
    val fade = foldFade(feather)
    onDrawWithContent {
        if (row.presence.fraction >= 1f) drawContent() else drawFolding(row.edge, row.soft, feather, fade)
    }
}

/**
 * A column whose [items] fold in and out, [gap] apart. [content]'s `leaving` ones are shown as they last were. Rows
 * next to each other that come or go together open and close as one block, like a page unrolling: each is measured
 * once, and the frames in between only place them.
 */
@Composable
internal fun <T> FoldColumn(
    items: List<T>,
    itemKey: (T) -> Any,
    modifier: Modifier = Modifier,
    gap: Dp = 0.dp,
    content: @Composable (item: T, leaving: Boolean) -> Unit,
) {
    val (held, drop) = rememberHeldItems(items, itemKey)
    val batches = remember { FoldBatches() }
    val rows = remember(held) { batches.step(held) }
    batches.moving(rows).forEach { row ->
        key(row.presence) {
            FoldDrive(row.presence, row.leaving) {
                held.forEachIndexed { i, item -> if (rows[i].presence === row.presence) drop(item.key) }
            }
        }
    }
    val focus = LocalFocusManager.current
    Layout(
        content = {
            held.forEachIndexed { i, item ->
                key(item.key) {
                    val row = rows[i]
                    LaunchedEffect(item.leaving) { if (item.leaving && row.focused) focus.clearFocus() }
                    Box(
                        modifier = Modifier
                            .foldRowCut(row)
                            .padding(FoldBleed)
                            .onFocusChanged { row.focused = it.hasFocus }
                            .then(if (item.leaving) TakesNoTaps else Modifier),
                    ) { content(item.value, item.leaving) }
                }
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val bleed = FoldBleed.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0).offset(bleed * 2, bleed * 2)
        val placeables = measurables.map { it.measure(loose) }
        val tops = IntArray(placeables.size)
        val gapPx = gap.toPx()
        var y = 0f
        var above = 0f
        var first = 0
        while (first < placeables.size) {
            val presence = rows[first].presence
            var end = first
            var full = 0f
            while (end < placeables.size && rows[end].presence === presence) {
                if (end > first) full += gapPx
                tops[end] = full.roundToInt()
                full += placeables[end].height - bleed * 2
                end++
            }
            val fraction = presence.fraction
            val top = y + foldGap(above, fraction) * gapPx
            val edge = foldEdge(full, fraction, bleed.toFloat())
            val soft = foldSoft(full, fraction, bleed.toFloat(), FoldFeather.toPx())
            for (i in first until end) {
                rows[i].edge = edge - tops[i]
                rows[i].soft = soft
                tops[i] += top.roundToInt()
            }
            y = top + full * fraction
            above += fraction
            first = end
        }
        val width = constraints.constrainWidth(placeables.maxOfOrNull { it.width - bleed * 2 } ?: 0)
        layout(width, constraints.constrainHeight(y.roundToInt())) {
            placeables.forEachIndexed { i, placeable ->
                val row = rows[i]
                val presence = row.presence
                val at = tops[i] - bleed
                when {
                    presence.open -> placeable.placeRelative(-bleed, at)
                    presence.fraction >= 1f || row.edge > bleed -> placeable.placeRelativeWithLayer(-bleed, at) {
                        alpha = presence.alpha.value.coerceIn(0f, 1f)
                        // The feathered edge is taken out of the row alone, so that one is drawn apart.
                        if (presence.fraction < 1f && row.edge - row.soft < placeable.height) {
                            compositingStrategy = CompositingStrategy.Offscreen
                        }
                    }
                }
            }
        }
    }
}

/** One after the other: the old one is gone by half-way, when the new one starts. Two texts are never read at once. */
private fun outThenIn(leaving: Boolean): (Float) -> Float = { a ->
    if (leaving) ((a - 0.5f) * 2f).coerceAtLeast(0f) else ((a - 0.4f) / 0.6f).coerceAtLeast(0f)
}

/**
 * [target]'s content, the old one fading out and then the new one in, in one spot, the height going from the old
 * one's to the new one's on the spatial spring. [bare]: what is new in the content comes in by itself. Between
 * changes the height is exactly the content's own (AnimatedContent's would chase it), so something folding inside
 * moves everything by itself.
 */
@Composable
internal fun <S> FoldSwap(
    target: S,
    modifier: Modifier = Modifier,
    contentKey: (S) -> Any = { it as Any },
    contentAlignment: Alignment.Horizontal = Alignment.Start,
    bare: Boolean = false,
    content: @Composable (S) -> Unit,
) {
    val (held, drop) = rememberHeldItems(listOf(target), contentKey)
    // How tall the spot is on this frame, px: the taller of the two is cut there, feathered as a fold is.
    val spot = remember { floatArrayOf(Float.MAX_VALUE) }
    Layout(
        content = {
            held.forEach { item ->
                key(item.key) {
                    val presence = rememberFoldPresence(item.leaving, item.arriving, overlaid = true) { drop(item.key) }
                    Box(
                        modifier = Modifier
                            .then(FoldSlotElement(presence))
                            .bleedOut { it }
                            .foldLayer(presence, bare, shade = outThenIn(item.leaving))
                            .drawWithCache {
                                val feather = FoldFeather.toPx()
                                val fade = foldFade(feather)
                                onDrawWithContent {
                                    val bleed = FoldBleed.toPx()
                                    val hidden = if (presence.fraction < 1f && !bare) size.height - bleed * 2 - spot[0] else 0f
                                    if (hidden <= 0f) {
                                        drawContent()
                                    } else {
                                        drawFolding(bleed + spot[0], minOf(feather, hidden, spot[0]), feather, fade)
                                    }
                                }
                            }
                            .padding(FoldBleed),
                    ) { content(item.value) }
                }
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        var height = 0f
        placeables.forEachIndexed { i, placeable -> height += placeable.height * measurables[i].fold.fraction }
        spot[0] = height
        val width = constraints.constrainWidth(placeables.maxOfOrNull { it.width } ?: 0)
        layout(width, constraints.constrainHeight(height.roundToInt())) {
            placeables.forEach { it.place(contentAlignment.align(it.width, width, layoutDirection), 0) }
        }
    }
}
