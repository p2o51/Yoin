package com.gpo.yoin.ui.inbox

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import com.gpo.yoin.ui.component.SwipePillState
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.component.PagePieceSpot
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The wall's springs, all of them the app's own: [place] a piece going to its place, [quick] what a finger does to
 * it, [slow] a piece flying off, [close] what follows the finger or gets out of the way, [fade] a wash. Reduced
 * motion: everything goes straight there, without a bounce.
 */
@Immutable
internal class InboxSprings(
    val place: FiniteAnimationSpec<Float>,
    val quick: FiniteAnimationSpec<Float>,
    val slow: FiniteAnimationSpec<Float>,
    val close: FiniteAnimationSpec<Float>,
    val fade: FiniteAnimationSpec<Float>,
    val reduced: Boolean,
)

@Composable
internal fun rememberInboxSprings(): InboxSprings {
    val place = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Expressive)
    val quick = YoinMotion.fastSpatialSpec<Float>(role = YoinMotionRole.Expressive)
    val slow = YoinMotion.slowSpatialSpec<Float>(role = YoinMotionRole.Expressive)
    val close = YoinMotion.fastSpatialSpec<Float>(role = YoinMotionRole.Standard)
    val fade = YoinMotion.slowEffectsSpec<Float>(role = YoinMotionRole.Standard)
    val calm = YoinMotion.defaultEffectsSpec<Float>(role = YoinMotionRole.Standard)
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    return remember(reduced, place, quick, slow, close, fade, calm) {
        if (reduced) InboxSprings(calm, calm, calm, calm, fade, true) else InboxSprings(place, quick, slow, close, fade, false)
    }
}

/** Where a picture is seen now, in the stage's space: its middle, its width, its corner and its lean. */
internal data class InboxSeen(val center: Offset, val width: Float, val corner: Float = 0f, val lean: Float = 0f)

/**
 * A piece's picture on its way through the air, over everything: how far it still is from its place ([dx], [dy]), how
 * much larger than there ([zoom], the logarithm of the scale) and its extra lean. It is always drawn against the
 * place as it is now, so a wall still closing up never makes it miss.
 */
@Stable
internal class InboxFlight(from: InboxSeen, to: InboxSeen) {
    val dx = Animatable(from.center.x - to.center.x)
    val dy = Animatable(from.center.y - to.center.y)
    val zoom = Animatable(ln((from.width / to.width).coerceAtLeast(0.01f)))
    val lean = Animatable(from.lean - to.lean)
    private val corner = from.corner
    private val zoomAt = zoom.value
    val far: Float = hypot(dx.value, dy.value).coerceAtLeast(1f)

    /** 1 where it set out, 0 at its place. */
    val left: Float get() = hypot(dx.value, dy.value) / far

    val scale: Float get() = exp(zoom.value)

    /** Within a few px of its place. */
    val close: Boolean get() = hypot(dx.value, dy.value) < 8f && abs(zoom.value) < 0.03f

    /** At its place and at rest to the eye, well before its springs are done. */
    val settled: Boolean
        get() = hypot(dx.value, dy.value) < 0.75f && hypot(dx.velocity, dy.velocity) < 40f &&
            abs(zoom.value) < 0.003f && abs(zoom.velocity) < 0.1f && abs(lean.value) < 0.1f

    /** The corner on the way: the one it set out with, turning into the place's own ([own]). */
    fun cornerPx(own: Float): Float {
        val t = if (abs(zoomAt) < 0.001f) left else zoom.value / zoomAt
        return own + (corner - own) * t.coerceIn(0f, 1f)
    }
}

/** A piece leaving through the air: to a shelf of the Library ([shelf]) or away to the side. */
@Stable
internal class InboxDeparture(
    val shelf: String?,
    val from: InboxSeen,
    val turn: Float,
    /** How wide its picture is where it goes (px). */
    val small: Float,
    /** Its lean by then ([turn]: its lean now). */
    val end: Float = 0f,
    /** Where it goes, as that is now; null while it can't be said. */
    val target: (InboxStage) -> Offset?,
) {
    /** 0 where it was, 1 at the shelf (across, and down: the two springs make the arc). */
    val across = Animatable(0f)
    val down = Animatable(0f)
    val zoom = Animatable(0f)
    val swallowed = Animatable(0f)
    val shape = Animatable(1f)
    val straight = Animatable(0f)
}

/** One piece of the wall and everything that moves on it. */
@Stable
internal class InboxWallNode(row: InboxRowUi, slot: InboxSlot, arriving: Boolean) {
    val id: String = row.id
    var row by mutableStateOf(row)
    var slot by mutableStateOf(slot)

    val x = Animatable(slot.x)
    val y = Animatable(slot.y)
    val k = Animatable(slot.k)
    val big = Animatable(if (slot.hero) 1f else 0f)

    /** 0 → 1: the piece growing in ([grown]), its colour's shape ([shape]) and its words ([words]). */
    val grown = Animatable(if (arriving) 0f else 1f)
    val shape = Animatable(if (arriving) 0f else 1f)
    val words = Animatable(1f)

    /** Pushed aside by a neighbour's pull (px, physical), and lifted by its own. */
    val push = Animatable(0f)
    val lift = Animatable(0f)

    /** Its own pull: the app's one swipe model. Counts toward the end; [drag] is where that is on the screen. */
    val swipe = SwipePillState()
    val drag: Float get() = if (rtl) -swipe.offset.value else swipe.offset.value
    var rtl by mutableStateOf(false)

    var flight by mutableStateOf<InboxFlight?>(null)

    /** At its place, or a [flight] about to land there. */
    var near by mutableStateOf(true)
    var departure by mutableStateOf<InboxDeparture?>(null)

    /** The piece as it was pulled when it was let go: its picture leaves from there, its place stays for the pill. */
    var leaving by mutableStateOf(false)

    /** How far it was pulled (px, on the screen) as it was let go. */
    var let by mutableFloatStateOf(0f)

    /** On its way here from the add panel: its place is kept free for it. */
    var awaited by mutableStateOf(false)

    /** Here now: whole at once where the panel's flight brought it ([met]), growing in where nothing did. */
    suspend fun arrive(met: Boolean, springs: InboxSprings) = coroutineScope {
        if (!met) {
            awaited = false
            launch { grown.animateTo(1f, springs.place) }
            shape.animateTo(1f, springs.quick)
            return@coroutineScope
        }
        snap(slot)
        grown.snapTo(1f)
        shape.snapTo(1f)
        words.snapTo(0f)
        awaited = false
        words.animateTo(1f, springs.place)
    }

    /** On its way to its place. */
    val moving: Boolean get() = x.isRunning || y.isRunning || k.isRunning

    suspend fun snap(slot: InboxSlot) {
        x.snapTo(slot.x)
        y.snapTo(slot.y)
        k.snapTo(slot.k)
        big.snapTo(if (slot.hero) 1f else 0f)
    }

    /** Its cover or print, for the page it opens to grow out of. */
    val spot = PagePieceSpot()

    /** Its picture is somewhere else now (the opened card has it). */
    var away by mutableStateOf(false)
}

/**
 * The Inbox's wall: the pieces, where they are and what moves them. Pieces follow the plan ([follow]) on the place
 * spring; a pull ([pull]) pushes the row's others aside; a piece let go past the line leaves ([InboxStage] flies it).
 */
@Stable
internal class InboxWallState {
    private val nodes = HashMap<String, InboxWallNode>()
    val shelves = InboxShelves()

    /** Pieces gone from the plan but still seen (shrinking away, or flying off). */
    val leaving = mutableStateListOf<InboxWallNode>()

    /**
     * Entries the listener just let go of: out of the plan at once, before the list says so. Taken back if the list
     * still has them a while later (what was asked for didn't happen), or as soon as it has dropped them.
     */
    val gone = mutableStateMapOf<String, Boolean>()

    /** Where the next arrival of an entry comes from (the undo's cover, the add panel's found cover). */
    private val origins = HashMap<String, InboxSeen>()

    /** The piece being pulled, and the pull ending on it (its pill stays a moment). */
    var pulled by mutableStateOf<InboxWallNode?>(null)

    var plan by mutableStateOf<InboxWallPlan?>(null)
        private set

    operator fun get(id: String): InboxWallNode? = nodes[id]

    val all: Collection<InboxWallNode> get() = nodes.values

    /** [id] next appears from [seen] (the stage's space) instead of growing in its place. */
    fun comesFrom(id: String, seen: InboxSeen) {
        origins[id] = seen
    }

    fun originOf(id: String): InboxSeen? = origins.remove(id)

    /** What changed with a plan: the nodes that are new, and those no longer in it. */
    class Change(val fresh: List<InboxWallNode>, val left: List<InboxWallNode>)

    /**
     * Takes [next] over in composition: nodes for what is new, already at their places (nothing is drawn a frame at a
     * wrong one). [still]: the first plan and a window that changed its width, where nothing should move.
     */
    fun take(next: InboxWallPlan, rows: Map<String, InboxRowUi>, still: Boolean): Change {
        val fresh = ArrayList<InboxWallNode>()
        for (slot in next.slots) {
            val row = rows[slot.id] ?: continue
            val node = nodes[slot.id]
            if (node == null) {
                fresh += InboxWallNode(row, slot, arriving = !still).also {
                    it.rtl = next.metrics.rtl
                    nodes[slot.id] = it
                }
            } else {
                if (node.row != row) node.row = row
            }
        }
        val left = nodes.keys.filterNot(next.byId::containsKey).mapNotNull(nodes::remove)
        return Change(fresh, left)
    }

    fun settle(next: InboxWallPlan) {
        plan = next
    }

    /**
     * Sends the kept pieces to their places in [next]. [delayMs] before the wall closes up; the pieces further down
     * follow a beat later. Pieces that are neither seen now nor there go at once. [still] sets all of them there, but
     * for those [regrouped] into other columns while a pane slides in beside the wall: they go there, and it goes on
     * under them.
     */
    fun follow(
        scope: CoroutineScope,
        next: InboxWallPlan,
        springs: InboxSprings,
        still: Boolean,
        delayMs: Long,
        seen: ClosedFloatingPointRange<Float>,
        regrouped: Boolean = false,
        sliding: Boolean = false,
    ) {
        for (slot in next.slots) {
            val node = nodes[slot.id] ?: continue
            val was = node.slot
            node.slot = slot
            node.rtl = next.metrics.rtl
            if (was == slot && node.x.targetValue == slot.x && node.y.targetValue == slot.y && node.k.targetValue == slot.k) continue
            val span = slot.k + next.metrics.words
            val visible = slot.y + span > seen.start && slot.y < seen.endInclusive ||
                node.y.value + span > seen.start && node.y.value < seen.endInclusive
            val big = if (slot.hero) 1f else 0f
            if (!visible || still && !regrouped && !(sliding && node.moving)) {
                scope.launch { node.snap(slot) }
                continue
            }
            val wait = delayMs + if (!still && slot.y < was.y && !springs.reduced) slot.row.coerceAtMost(MaxStagger) * StaggerMs else 0L
            scope.launch {
                if (wait > 0) delay(wait)
                // A newer plan took over while this one waited.
                if (node.slot != slot) return@launch
                launch { node.x.animateTo(slot.x, springs.place) }
                launch { node.y.animateTo(slot.y, springs.place) }
                launch { node.k.animateTo(slot.k, springs.place) }
                launch { node.big.animateTo(big, springs.place) }
            }
        }
    }

    /**
     * [node] pulled by [d] px on the screen: the pieces beside it in its row, on the side it is pulled to, make way by
     * as much, so the pull squeezes them instead of passing over them. 0 lets them back.
     */
    fun push(scope: CoroutineScope, node: InboxWallNode, d: Float, spec: FiniteAnimationSpec<Float>) {
        for (other in nodes.values) {
            if (other === node || other.slot.day != node.slot.day) continue
            val same = other.slot.y < node.slot.y + node.slot.k && other.slot.y + other.slot.k > node.slot.y &&
                if (d > 0) other.slot.x > node.slot.x else other.slot.x < node.slot.x
            val to = if (same && abs(d) > 1f) d else 0f
            if (other.push.targetValue != to) scope.launch { other.push.animateTo(to, spec) }
        }
    }

    companion object {
        private const val MaxStagger = 5
        private const val StaggerMs = 22L
    }
}

internal suspend fun Animatable<Float, AnimationVector1D>.to(value: Float, spec: FiniteAnimationSpec<Float>, velocity: Float = this.velocity) {
    if (this.value != value || targetValue != value) animateTo(value, spec, velocity)
}
