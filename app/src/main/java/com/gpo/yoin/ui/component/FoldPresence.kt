@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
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

/**
 * Words just saved, by what they belong to: shown from the moment they are, so the old ones are not back on screen
 * until the page has the new ones.
 */
internal class SavedWords<T> {
    private class Saved<T>(val was: T, val now: T) {
        var over = false
    }

    private val saved = mutableStateMapOf<Any, Saved<T>>()

    fun save(key: Any, was: T, now: T) {
        saved[key] = Saved(was, now)
    }

    /** What to show for [key], [current] being what the page has. */
    fun read(key: Any, current: T): T {
        val words = saved[key]?.takeIf { !it.over } ?: return current
        if (words.was == current) return words.now
        words.over = true
        return current
    }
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
internal class FoldPresence private constructor(share: Float, alpha: Float, speed: Float) {
    constructor(shown: Boolean) : this(if (shown) FoldWhole else 0f, if (shown) 1f else 0f, 0f)

    /** Goes on from where [from] is, at its speed. */
    constructor(from: FoldPresence) : this(from.share.value, from.alpha.value, from.speed)

    /** Goes on as a part of [from] that is there by [fraction], at [speed]. */
    constructor(from: FoldPresence, fraction: Float, speed: Float) : this(fraction * FoldWhole, from.alpha.value, speed)

    // In tenths: a spring stops within a hundredth of its unit. A hundredth of a tall piece is a visible step at the
    // end; a thousandth is not, and finer only keeps frames coming that show nothing.
    internal val share = Animatable(share)
    internal val alpha = Animatable(alpha)
    internal var leaving by mutableStateOf(false)

    /** Kept here on every frame: an [Animatable] stopped half-way forgets its own. */
    internal var speed = speed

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
            presence.speed = 0f
            if (!leaving || overlaid) presence.share.snapTo(target * FoldWhole)
            presence.alpha.animateTo(target, effects)
            presence.share.snapTo(target * FoldWhole)
        } else {
            coroutineScope {
                launch { presence.alpha.animateTo(target, effects) }
                presence.share.animateTo(target * FoldWhole, spatial, initialVelocity = presence.speed) {
                    presence.speed = velocity
                }
                presence.speed = 0f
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
    // On a whole pixel: across one, neither the cut nor the feather quite clears it, and a faint line is left.
    val cut = floor(edge)
    clipRect(bottom = minOf(cut, size.height)) { this@drawFolding.drawContent() }
    if (soft <= 0f || cut - soft >= size.height) return
    translate(top = cut - soft) {
        scale(scaleX = 1f, scaleY = soft / feather, pivot = Offset.Zero) {
            drawRect(fade, size = Size(size.width, feather), blendMode = BlendMode.DstIn)
        }
    }
}

/** Between the last words of a [FoldSwap] and what follows it. */
private val FoldFoot = 8.dp

/**
 * Content whose foot is still [hidden] px below its spot, cut at [edge]. Words fade out clear of the edge, so no line
 * is sliced along what comes under it; the last one comes in with the last few px.
 */
private fun ContentDrawScope.drawSpot(edge: Float, hidden: Float, feather: Float, fade: Brush) {
    val foot = FoldFoot.toPx()
    val short = minOf(1f, hidden / foot)
    val end = edge - foot * short + feather * (1f - short)
    clipRect(bottom = minOf(edge, end)) { this@drawSpot.drawContent() }
    translate(top = end - feather) {
        drawRect(fade, size = Size(size.width, feather), blendMode = BlendMode.DstIn)
    }
}

/**
 * Folds and fades by [presence]. A leaving piece takes no taps. [bare]: it only makes or gives up its room, what is
 * in it comes and goes by itself.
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
            if (f >= 1f || bare) {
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
        if (!bare) {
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

/**
 * A paper that opens out of its top edge as far down as [foot] says (px from its top; its height is given) and closes
 * back into it. It is opaque all the way: what lies under it is covered, never read through it.
 */
internal fun Modifier.unroll(corner: Dp, foot: Density.(height: Float) -> Float): Modifier = drawWithCache {
    val path = Path()
    val radius = corner.toPx()
    // What hangs over its edges is not cut, only its foot is.
    val over = FoldBleed.toPx()
    val lean = UnrollLean.toPx()
    onDrawWithContent {
        val end = foot(size.height)
        if (end >= size.height) {
            drawContent()
        } else if (end > 0f) {
            val flat = end + lean * end / size.height
            path.rewind()
            path.addRect(Rect(-over, -over, size.width + over, max(-over, flat - radius)))
            path.addRoundRect(
                RoundRect(-lean, -over - radius, size.width + lean, flat, CornerRadius(radius)),
            )
            clipPath(path) { this@onDrawWithContent.drawContent() }
        }
    }
}

/** What a leaning paper's foot has under its own height. */
private val UnrollLean = 4.dp

/**
 * A height that follows what is measured on the spatial spring: [left] px still to go. For words that take another
 * line or give one up: they are set anew in one step, what is under them glides.
 */
internal class EasedHeight(private val scope: CoroutineScope, private val spec: () -> FiniteAnimationSpec<Float>?) {
    private var width = -1
    private var speed = 0f
    private var from = 0f
    private var job: Job? = null

    /** How much of the last change is still to go, 1 to 0; and how much was when that change came. */
    val way: Float get() = if (from == 0f) 0f else left / from
    var wayBefore = 0f
        private set

    /** The height measured last, px. */
    var natural = -1
        private set
    var left by mutableFloatStateOf(0f)
        private set
    var moving by mutableStateOf(false)
        private set

    /** The height to take. Another [width] is another layout and is simply there, unless it is itself [underWay]. */
    fun follow(width: Int, height: Int, underWay: Boolean = false): Int {
        val before = natural
        val sameLayout = width == this.width || underWay
        this.width = width
        natural = height
        if (before >= 0 && height != before) {
            job?.cancel()
            wayBefore = way
            val from = left + before - height
            val spec = spec()
            if (!sameLayout || spec == null || abs(from) < 0.5f) {
                this.from = 0f
                left = 0f
                speed = 0f
                moving = false
            } else {
                this.from = from
                left = from
                moving = true
                job = scope.launch {
                    animate(FoldWhole, 0f, speed / from * FoldWhole, spec) { share, velocity ->
                        left = from * share / FoldWhole
                        speed = from * velocity / FoldWhole
                    }
                    speed = 0f
                    left = 0f
                    moving = false
                }
            }
        }
        return max(0, (height + left).roundToInt())
    }
}

/** [EasedHeight] for words by themselves; a line opening under them comes in as in a [FoldSwap]. */
@Composable
internal fun Modifier.easedHeight(): Modifier {
    val scope = rememberCoroutineScope()
    val reduced = rememberAboutReducedMotion()
    val spring = YoinMotion.defaultSpatialSpec<Float>(YoinMotionRole.Standard)
    val spec by rememberUpdatedState(spring.takeUnless { reduced })
    val eased = remember { EasedHeight(scope) { spec } }
    return this
        .graphicsLayer { if (eased.left < 0f) compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
            val feather = FoldFeather.toPx()
            val fade = foldFade(feather)
            onDrawWithContent {
                val hidden = -eased.left
                if (hidden <= 0f) drawContent() else drawSpot(size.height, hidden, feather, fade)
            }
        }
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, eased.follow(constraints.maxWidth, placeable.height)) { placeable.place(0, 0) }
        }
}

/** Rows next to each other on one fold: laid out as one block, cut by one edge. */
private class FoldBlock(val presence: FoldPresence) {
    var rows = 0

    /** Unfolded, with the gap above it, px, as last laid out. */
    var length = 0f
}

/** A row of a [FoldColumn] and the block it is part of. */
private class FoldRow(block: FoldBlock, var leaving: Boolean) {
    var block by mutableStateOf(block)
    val presence: FoldPresence get() = block.presence

    /** What it takes of its block's length, its gap with it, px. */
    var start = 0f
    var end = 0f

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
        val shown = held.map { rows[it.key] ?: FoldRow(FoldBlock(if (it.arriving) joining else rest), it.leaving) }
        val presences = ArrayList<FoldPresence>(shown.size)
        var first = 0
        while (first < shown.size) {
            val block = shown[first].block
            val leaving = held[first].leaving
            var end = first + 1
            while (end < shown.size && shown[end].block === block && held[end].leaving == leaving) end++
            val was = block.presence.let { if (it.open) rest else it }
            val presence = when {
                was !== rest && end - first < block.rows -> partOf(block, shown[first], shown[end - 1])
                shown[first].leaving != leaving -> turned.getOrPut(was) { FoldPresence(was) }
                else -> was
            }
            while (presences.size < end) presences += presence
            first = end
        }
        shown.forEachIndexed { i, row ->
            val block = if (i > 0 && presences[i] === presences[i - 1]) shown[i - 1].block else FoldBlock(presences[i])
            block.rows++
            row.block = block
            row.leaving = held[i].leaving
        }
        rows = held.indices.associate { held[it].key to shown[it] }
        shown
    }

    /**
     * [block] comes apart half-way (some of it asked back, or something new in the middle of it): each part goes on
     * with what is seen of it on this frame. Only the one the edge is crossing is on the move.
     */
    private fun partOf(block: FoldBlock, first: FoldRow, last: FoldRow): FoldPresence {
        val whole = block.presence
        val length = last.end - first.start
        if (length <= 0f) return FoldPresence(whole)
        val fraction = ((block.length * whole.fraction - first.start) / length).coerceIn(0f, 1f)
        val crossed = fraction > 0f && fraction < 1f
        return FoldPresence(whole, fraction, if (crossed) whole.speed * block.length / length else 0f)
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
            val block = rows[first].block
            var end = first
            // The gap over it is part of what it unrolls.
            var full = minOf(1f, above) * gapPx
            while (end < placeables.size && rows[end].block === block) {
                rows[end].start = if (end > first) full else 0f
                if (end > first) full += gapPx
                tops[end] = full.roundToInt()
                full += placeables[end].height - bleed * 2
                rows[end].end = full
                end++
            }
            block.length = full
            val fraction = block.presence.fraction
            val edge = foldEdge(full, fraction, bleed.toFloat())
            val soft = foldSoft(full, fraction, bleed.toFloat(), FoldFeather.toPx())
            for (i in first until end) {
                rows[i].edge = edge - tops[i]
                rows[i].soft = soft
                tops[i] += y.roundToInt()
            }
            y += full * fraction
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
 * one's to the new one's on the spatial spring; with [wide] its width goes along. [bare]: what is new in the content
 * comes in by itself. Between changes the height is exactly the content's own (AnimatedContent's would chase it), so
 * something folding inside moves everything by itself.
 *
 * [shared]: the two have words in common, which move from one place to the other ([SwapWords]) while the rest fades
 * piece by piece ([swapFade]); the spot is then a card with corners of this size.
 */
@Composable
internal fun <S> FoldSwap(
    target: S,
    modifier: Modifier = Modifier,
    contentKey: (S) -> Any = { it as Any },
    contentAlignment: Alignment.Horizontal = Alignment.Start,
    bare: Boolean = false,
    wide: Boolean = false,
    shared: Dp? = null,
    content: @Composable (S) -> Unit,
) {
    val (held, drop) = rememberHeldItems(listOf(target), contentKey)
    val words = remember { SwapTexts() }
    // How tall the spot is on this frame, px: the taller of the two is cut there, feathered as a fold is.
    val spot = remember { floatArrayOf(Float.MAX_VALUE) }
    Layout(
        content = {
            held.forEach { item ->
                key(item.key) {
                    val presence = rememberFoldPresence(item.leaving, item.arriving, overlaid = true) { drop(item.key) }
                    val byItself = shared != null || (bare && !item.leaving)
                    Box(
                        modifier = Modifier
                            .then(FoldSlotElement(presence))
                            .bleedOut { it }
                            .foldLayer(presence, byItself, shade = outThenIn(item.leaving))
                            .drawWithCache {
                                val feather = FoldFeather.toPx()
                                val fade = foldFade(feather)
                                onDrawWithContent {
                                    val bleed = FoldBleed.toPx()
                                    val short = presence.fraction < 1f && !byItself
                                    val hidden = if (short) size.height - bleed * 2 - spot[0] else 0f
                                    if (hidden <= 0f) drawContent() else drawSpot(bleed + spot[0], hidden, feather, fade)
                                }
                            }
                            .padding(FoldBleed),
                    ) {
                        if (shared == null) {
                            content(item.value)
                        } else {
                            val side = remember { SwapSide(words, item.key, presence) }
                            CompositionLocalProvider(LocalSwapSide provides side) { content(item.value) }
                        }
                    }
                }
            }
        },
        modifier = if (shared == null) modifier else modifier.cutToSpot(shared) { if (held.size > 1) spot[0] else null },
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        var height = 0f
        var across = 0f
        placeables.forEachIndexed { i, placeable ->
            height += placeable.height * measurables[i].fold.fraction
            across += placeable.width * measurables[i].fold.fraction
        }
        spot[0] = height
        val widest = placeables.maxOfOrNull { it.width } ?: 0
        val width = constraints.constrainWidth(if (wide) across.roundToInt() else widest)
        layout(width, constraints.constrainHeight(height.roundToInt())) {
            placeables.forEach { it.place(contentAlignment.align(it.width, width, layoutDirection), 0) }
        }
    }
}

/** Cuts to a card as tall as [spot] says while that is anything. */
private fun Modifier.cutToSpot(corner: Dp, spot: () -> Float?): Modifier = drawWithCache {
    val path = Path()
    val radius = CornerRadius(corner.toPx())
    onDrawWithContent {
        val height = spot()
        if (height == null) {
            drawContent()
        } else {
            path.rewind()
            path.addRoundRect(RoundRect(0f, 0f, size.width, height, radius))
            clipPath(path) { this@onDrawWithContent.drawContent() }
        }
    }
}

/** Where the words both sides of a [FoldSwap] have stand on each side, by name. */
private class SwapTexts {
    val sides = HashMap<Any, HashMap<String, SwapWord>>()
}

private class SwapWord {
    var at: LayoutCoordinates? = null

    /** What is read there and where each of its lines ends; null until it is laid out. */
    var read: Pair<String, List<Int>>? = null

    fun laidOut(text: TextLayoutResult) {
        read = text.layoutInput.text.text to List(text.lineCount) { text.getLineEnd(it) }
    }
}

/** One of the two contents of a [FoldSwap] that share words. */
private class SwapSide(private val words: SwapTexts, private val key: Any, val presence: FoldPresence) {
    /** The one composed last has the name: a text on its way out inside this side gives it up. */
    fun word(name: String): SwapWord =
        SwapWord().also { words.sides.getOrPut(key) { HashMap() }[name] = it }

    fun forget(name: String, word: SwapWord) {
        words.sides[key]?.remove(name, word)
    }

    /** The same words on the other side, if they are read there now, line by line as here. */
    fun twin(name: String, word: SwapWord): LayoutCoordinates? {
        val other = words.sides.entries.firstOrNull { it.key != key && name in it.value }?.value?.get(name) ?: return null
        return other.at?.takeIf { it.isAttached && word.read != null && other.read == word.read }
    }

    val shade: Float get() = outThenIn(presence.leaving)(presence.alpha.value.coerceIn(0f, 1f))
}

private val LocalSwapSide = compositionLocalOf<SwapSide?> { null }

/** Something only one side of a [FoldSwap] with shared words has: it goes before the other side's comes. */
@Composable
internal fun Modifier.swapFade(): Modifier {
    val side = LocalSwapSide.current ?: return this
    return graphicsLayer { alpha = side.shade }
}

/** Clips to [shape], but for the time a [FoldSwap] moves shared words in or out over its edges. */
@Composable
internal fun Modifier.swapClip(shape: Shape): Modifier {
    val side = LocalSwapSide.current
    return graphicsLayer {
        this.shape = shape
        clip = side == null || (!side.presence.leaving && side.presence.fraction >= 1f)
    }
}

/**
 * Words that both sides of a [FoldSwap] have, under one [name]: they go from their place on the one to their place
 * on the other. Set in other lines there, or changed, they fade like the rest. [content] reports its text layout.
 */
@Composable
internal fun SwapWords(
    name: String,
    modifier: Modifier = Modifier,
    content: @Composable (laidOut: (TextLayoutResult) -> Unit) -> Unit,
) {
    val side = LocalSwapSide.current
    if (side == null) {
        Box(modifier, propagateMinConstraints = true) { content {} }
        return
    }
    val word = remember(side, name) { side.word(name) }
    DisposableEffect(side, name) { onDispose { side.forget(name, word) } }
    Box(
        modifier = modifier
            .onPlaced { word.at = it }
            .graphicsLayer {
                val left = 1f - side.presence.fraction
                val here = word.at?.takeIf { it.isAttached }
                val there = if (left > 0f || side.presence.leaving) side.twin(name, word) else null
                if (here == null || there == null) {
                    alpha = side.shade
                } else if (side.presence.leaving) {
                    alpha = 0f
                } else {
                    val way = here.localPositionOf(there, Offset.Zero)
                    translationX = way.x * left
                    translationY = way.y * left
                }
            },
        propagateMinConstraints = true,
    ) { content(word::laidOut) }
}
