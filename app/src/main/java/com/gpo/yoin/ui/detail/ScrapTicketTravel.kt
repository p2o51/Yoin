@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.detail

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateTo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.isUnspecified
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import com.gpo.yoin.ui.component.EasedHeight
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlin.math.ceil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The way still to go, in tenths: a spring stops within a hundredth of its unit, here a thousandth of the way. */
internal const val WholeWay = 10f

/** [velocity] (px/s) along [from] (what is left to go), in [WholeWay] units: a move sent elsewhere keeps its speed. */
internal fun carriedVelocity(velocity: Offset, from: Offset): Float {
    val length = from.getDistanceSquared()
    return if (length < 1f) 0f else (velocity.x * from.x + velocity.y * from.y) / length * WholeWay
}

/**
 * A ticket that fades from one place to another changes places half-way. It is gone by then, or by up to [GoneBy] of
 * the way left where another comes over its old place; and it comes from then on, or from down to [BackFrom] where
 * another still stands on its new one ([fadeWindow]).
 */
private const val GoneBy = 0.8f
private const val BackFrom = 0.1f
private const val ChangesPlace = 0.5f

/** It is all there by this share of what is left when it starts to come. */
private const val BackBy = 0.2f

/** The end of a ticket its score is on: a ticket that leaves may still lie on the rest of one that comes under it. */
private const val ScoreShare = 0.45f

/** On a paper still narrow, the words of a ticket are clear of its score by this share of the way left. */
private const val ClearBy = 0.6f

/** The frames of a move looked at for two tickets meeting. */
private const val MeetSteps = 16

/** The ink turns at once, with the paper half-way: any slower, the two met in one grey and the words were gone. */
private val InkTurns = 0.495f..0.505f

/** What stands on a ticket, and the point it is held by when a ticket changes its form (shares of its own size). */
internal enum class TicketPart(val hold: TransformOrigin) {
    Number(TransformOrigin.Center),
    Title(TransformOrigin(0f, 0f)),
    Meta(TransformOrigin(0f, 0f)),
    Score(TransformOrigin(1f, 0.5f)),
}

/** A ticket's place on the page: [index] of the [of] on [piece], or at the head of a [cluster]; and how it leans. */
private data class TicketSlot(val piece: String, val index: Int, val of: Int, val cluster: Boolean, val tilt: Float)

/**
 * A track has one ticket on the paper, on a sheet with others or at the head of its own cluster. When a score or a
 * note gives it another place, that ticket goes there from where it is, on one spring, and takes the form it has there
 * on the way; the paper it left no longer draws it. One whose way would run through another ticket fades there instead
 * ([Flight.wraps]): it is gone before another comes over it, and comes in under those that leave its place. [on] is false with reduced motion,
 * and from right to left (the paper changes its width at its right end only): tickets then only fade.
 */
internal class TicketTravels(private val scope: CoroutineScope, private val paper: () -> LayoutCoordinates?) {
    internal inner class Flight {
        /** The composition that draws it. */
        internal var holder: Any? = null
        var at: LayoutCoordinates? = null

        /** The ticket's own paper, before it leans. */
        var body: LayoutCoordinates? = null
        var share by mutableFloatStateOf(0f)
        var moving by mutableStateOf(false)
        var wraps by mutableStateOf(false)
        var goneBy = GoneBy
        var backFrom = BackFrom
        var from = Offset.Zero
        var fromWidth = 0f

        /** How wide its place is, px. What is on it is set for that from the start: the paper alone changes its width. */
        var full = 0
        var rank = 0
        val height = EasedHeight(scope) { spec.takeIf { on } }
        private val parts = TicketPart.entries.map(::Part)
        private var tilt = 0f
        private var fromTilt = 0f
        private var fromAlpha = 1f
        private var start: Rect? = null
        private var begin = Rect.Zero
        private var end = Rect.Zero
        private var velocity = 0f
        private var velocityPx = Offset.Zero
        private var job: Job? = null

        /** How much of the old place and form is left. */
        val way: Float
            get() {
                val left = share / WholeWay
                return if (!wraps) left else if (left > ChangesPlace) 1f else 0f
            }

        /** How wide the paper is, from its left edge; and how far that is past its place's end. */
        val paperWidth: Float get() = if (moving && fromWidth > 0f) lerp(full.toFloat(), fromWidth, way) else full.toFloat()
        val tail: Float get() = paperWidth - full

        /** The colours of the paper, of what is written on it and of its score. */
        val paper = Tone()
        val ink = Tone(InkTurns)
        val scoreInk = Tone(InkTurns)

        val lean: Float get() = (fromTilt - tilt) * way

        val alpha: Float
            get() {
                val left = share / WholeWay
                val by = if (wraps) goneBy else GoneBy
                val out = ((left - by) / (1f - by)).coerceIn(0f, 1f)
                return when {
                    !wraps -> lerp(1f, fromAlpha, out)
                    left > by -> fromAlpha * out
                    else -> ((backFrom - left) / (backFrom * (1f - BackBy))).coerceIn(0f, 1f)
                }
            }

        /** The middle of the paper on a node [width] px wide: what it leans about. */
        fun middle(width: Float): TransformOrigin =
            if (moving && width > 0f) TransformOrigin(paperWidth / 2f / width, 0.5f) else TransformOrigin.Center

        fun part(part: TicketPart) = parts[part.ordinal]

        /** Holds what is seen of it now: it is about to be given another place. */
        fun leave(): Boolean {
            val here = paper()?.takeIf { it.isAttached } ?: return false
            val ticket = at?.takeIf { it.isAttached } ?: return false
            job?.cancel()
            // A move that was only begun is not a move to go on from.
            velocityPx = if (wraps) Offset.Zero else from * (velocity / WholeWay)
            val width = paperWidth
            start = Rect(here.localPositionOf(ticket, Offset.Zero), Size(width, ticket.size.height.toFloat()))
            listOf(paper, ink, scoreInk).forEach { it.leave() }
            fromWidth = width
            fromAlpha = alpha
            fromTilt = tilt + lean
            parts.forEach { it.leave() }
            wraps = false
            moving = true
            share = WholeWay
            return true
        }

        /** [leaning] in its place from now on; at once unless it is on the way there. */
        fun lean(leaning: Float) {
            tilt = leaning
            if (!moving) fromTilt = leaning
        }

        /** The first time it is placed in its new spot, [self]: from there it knows how far it has come. */
        fun land(self: LayoutCoordinates?) {
            val was = start ?: return
            val here = paper()?.takeIf { it.isAttached }
            if (self == null || here == null) return
            val place = here.localPositionOf(self, Offset.Zero)
            start = null
            from = was.topLeft - place
            velocity = carriedVelocity(velocityPx, from)
            begin = was
            end = Rect(place, self.size.toSize())
        }

        /** From where to where it goes, [ahead] being what its place itself still moves. */
        fun path(ahead: Offset): Pair<Rect, Rect>? {
            if (moving && start == null) {
                return begin to Rect(end.topLeft + ahead, Size(end.width, height.natural.toFloat()))
            }
            val here = paper()?.takeIf { it.isAttached } ?: return null
            val ticket = at?.takeIf { it.isAttached } ?: return null
            val now = Rect(here.localPositionOf(ticket, Offset.Zero), ticket.size.toSize())
            return now to now.translate(ahead)
        }

        fun fly(startNanos: Long, spec: FiniteAnimationSpec<Float>) {
            job?.cancel()
            job = scope.launch {
                AnimationState(share, if (wraps) 0f else velocity, lastFrameTimeNanos = startNanos)
                    .animateTo(0f, spec, sequentialAnimation = true) {
                        this@Flight.share = value
                        this@Flight.velocity = velocity
                    }
                share = 0f
                velocity = 0f
                fromWidth = 0f
                fromTilt = tilt
                wraps = false
                moving = false
            }
        }

        /** A colour that goes along: from the one last drawn before the ticket left to its own in the new place. */
        inner class Tone(private val over: ClosedFloatingPointRange<Float> = 0f..1f) {
            private var seen = Color.Unspecified
            private var from = Color.Unspecified

            fun leave() {
                from = seen
            }

            /** What to draw now, [own] being the new place's. Read while drawing. */
            fun now(own: Color): Color {
                seen = if (!moving || from.isUnspecified) own else lerp(own, from, part(way))
                return seen
            }

            private fun part(way: Float) = ((way - over.start) / (over.endInclusive - over.start)).coerceIn(0f, 1f)
        }

        /** [kind] as it goes from its place and size in the old form to those in the new one. */
        inner class Part(private val kind: TicketPart) {
            private var at: LayoutCoordinates? = null
            private var size = 0f
            private var centred = false
            private var start: Offset? = null
            private var startSize = 0f
            private var from = Offset.Zero
            private var fromScale = 1f

            /** Where it stands on the paper, px from the left. */
            private var left = 0f

            /** Laid out anew on the same ticket (the title took a line or gave one up): how far that moved it. */
            private var last = Float.NaN
            private var step = 0f

            /** Where it is held on the paper, a score from the paper's end ([tail] goes on top). */
            private fun held(part: LayoutCoordinates): Offset? {
                val body = body?.takeIf { it.isAttached } ?: return null
                val hold = Offset(part.size.width * kind.hold.pivotFractionX, part.size.height * kind.hold.pivotFractionY)
                val here = body.localPositionOf(part, hold)
                return if (kind == TicketPart.Score) here.copy(x = here.x - full) else here
            }

            /** What is centred on the ticket is centred on it as tall as it is now. */
            private val sag: Float get() = if (centred) height.left / 2f else step * height.way
            private val moved: Offset get() = from * way + Offset(0f, sag)
            val shift: Offset get() = if (kind == TicketPart.Score) moved + Offset(tail, 0f) else moved

            /**
             * Where the paper still ends before the [room] px this has: its words fade out there. At first that is the
             * paper's own end (a small ticket's title goes over the score), then clear of the score beside it.
             */
            fun cut(room: Int): Float {
                if ((kind != TicketPart.Title && kind != TicketPart.Meta) || tail >= 0f) return Float.MAX_VALUE
                val past = (full - left - room).coerceAtLeast(0f) * ((way - ClearBy) / (1f - ClearBy)).coerceIn(0f, 1f)
                return (room + past + tail - moved.x) / scale
            }

            /**
             * How far before the [cut] they fade, [most] at most: it closes with the way, so the last letters come back
             * bit by bit and are whole when the paper stands.
             */
            fun feather(most: Float): Float = (-tail / scale).coerceIn(0f, most)
            val scale: Float get() = lerp(1f, fromScale, way)

            fun leave() {
                start = at?.takeIf { it.isAttached }?.let(::held)?.plus(moved)
                startSize = size * scale
                from = Offset.Zero
                fromScale = 1f
            }

            fun place(self: LayoutCoordinates?, size: Float, centred: Boolean) {
                at = self
                this.size = size
                this.centred = centred
                val now = self?.let(::held)
                val was = start
                start = null
                if (now != null) left = now.x
                if (now == null) {
                    last = Float.NaN
                    return
                }
                if (now.y != last) {
                    val before = last + step * height.wayBefore
                    step = if (was != null || last.isNaN()) 0f else before - now.y
                    last = now.y
                }
                // Missing in the old form, or it came later than the ticket: it is simply there.
                if (was == null || share < WholeWay) return
                from = was - now - Offset(0f, sag)
                fromScale = startSize / size
            }
        }
    }

    var on = true
    var spec: FiniteAnimationSpec<Float>? = null

    /** How far each piece of the page still goes on its own, by its key (what folds above it takes it along). */
    val ahead = HashMap<String, () -> Offset>()
    private var started = false
    private var slots = emptyMap<String, TicketSlot>()
    private var fresh = emptySet<String>()
    private var leaving = emptySet<Flight>()
    private val flights = HashMap<String, Flight>()

    /** On the page now, wherever: a paper on its way out leaves the ticket to the one that has it. */
    fun has(track: String) = on && track in slots

    fun isFresh(track: String) = on && track in fresh

    /**
     * The flight of [track] for the one ticket of it that is drawn; null for any other. [current]: the paper it is
     * on is neither leaving nor was given other tickets.
     */
    @Composable
    fun flight(track: String, current: Boolean): Flight? {
        // Off the page it goes on where it was drawn last, while it fades.
        val mine = remember(track) { arrayOfNulls<Flight>(1) }
        if (!current) return mine[0]?.takeIf { it.holder === mine && track !in slots }
        // It leans from the start: its first move goes on from there.
        val flight = flights.getOrPut(track) { Flight().also { new -> slots[track]?.let { new.lean(it.tilt) } } }
        flight.holder = mine
        mine[0] = flight
        return flight
    }

    /** The page's new pieces, before they are composed: the old tickets still stand where they were. */
    fun hand(pieces: List<Pair<String, ScrapPiece>>, animate: Boolean) {
        val next = LinkedHashMap<String, TicketSlot>()
        pieces.forEach { (key, piece) ->
            when (piece) {
                is ScrapPiece.ContactSheet -> piece.tracks.forEachIndexed { i, track ->
                    next[track.key] = TicketSlot(key, i, piece.tracks.size, cluster = false, piece.tilts[i])
                }
                is ScrapPiece.TrackCluster -> next[piece.track.key] = TicketSlot(key, 0, 1, cluster = true, piece.ticketTilt)
                else -> Unit
            }
        }
        val move = on && animate && started
        fresh = if (move) next.keys - slots.keys else emptySet()
        if (move) {
            next.forEach { (track, slot) ->
                val was = slots[track] ?: return@forEach
                val flight = flights[track] ?: return@forEach
                if (was == slot || !flight.leave()) return@forEach
                flight.rank = when {
                    was.cluster != slot.cluster -> 1
                    was.piece == slot.piece -> 2
                    else -> 3
                }
                leaving += flight
            }
        }
        flights.keys.retainAll(next.keys)
        ahead.keys.retainAll(pieces.mapTo(HashSet()) { it.first })
        fresh.forEach(flights::remove)
        next.forEach { (track, slot) -> flights[track]?.lean(slot.tilt) }
        slots = next
        started = true
    }

    /** Once the new pieces are laid out, off they go. */
    suspend fun fly() {
        if (leaving.isEmpty()) return
        val now = withFrameNanos { it }
        val spec = spec ?: return
        choose()
        val off = leaving
        leaving = emptySet()
        off.forEach { it.fly(now, spec) }
    }

    /**
     * Who travels and who fades. First come those that only go along with the page, then a ticket to or from its
     * cluster, then those that stay on their sheet.
     */
    private fun choose() {
        val moves = slots.entries
            .mapNotNull { (track, slot) ->
                val flight = flights[track] ?: return@mapNotNull null
                flight.path(ahead[slot.piece]?.invoke() ?: Offset.Zero)?.let { Triple(flight, it, slot.piece) }
            }
            .sortedBy { (flight) -> if (flight in leaving) flight.rank else 0 }
        val meets = meeting(moves.map { it.second })
        moves.forEachIndexed { i, (flight) -> flight.wraps = meets[i] && flight in leaving }
        val (fading, going) = moves.partition { (flight) -> flight.wraps }
        fading.forEach { (flight, path, piece) ->
            // Only those on its own sheet are drawn over it.
            val (over, beside) = going.partition { it.third == piece }
            val (goneBy, backFrom) = fadeWindow(path, over.map { it.second }, beside.map { it.second })
            flight.goneBy = goneBy
            flight.backFrom = backFrom
        }
    }
}

/**
 * Which of [paths] (from where to where, most important first) would run into one before it that goes its way. All
 * run on the same spring, so they can be held against each other step by step.
 */
internal fun meeting(paths: List<Pair<Rect, Rect>>): List<Boolean> {
    val clear = ArrayList<Pair<Rect, Rect>>()
    return paths.map { path ->
        val meets = clear.any { other ->
            (0..MeetSteps).any { step ->
                val share = step / MeetSteps.toFloat()
                lerp(path.first, path.second, share).overlaps(lerp(other.first, other.second, share))
            }
        }
        if (!meets) clear += path
        meets
    }
}

/**
 * How much of the way is left when a ticket that fades along [path] is gone, and when it starts to come: before any
 * other is over its old place, and once none is on its new one. Those drawn [over] it may still be there, clear of its
 * score.
 */
internal fun fadeWindow(
    path: Pair<Rect, Rect>,
    over: List<Pair<Rect, Rect>>,
    beside: List<Pair<Rect, Rect>>,
): Pair<Float, Float> {
    fun List<Pair<Rect, Rect>>.on(place: Rect, step: Int) =
        any { lerp(it.first, it.second, step / MeetSteps.toFloat()).overlaps(place) }
    val (old, new) = path
    val end = new.copy(left = new.right - new.width * ScoreShare)
    val covered = (0..MeetSteps).firstOrNull { over.on(old, it) || beside.on(old, it) } ?: MeetSteps
    val taken = (0..MeetSteps).lastOrNull { over.on(end, it) || beside.on(new, it) } ?: -1
    return (1f - (covered - 1) / MeetSteps.toFloat()).coerceIn(ChangesPlace, GoneBy) to
        (1f - (taken + 1) / MeetSteps.toFloat()).coerceIn(BackFrom, ChangesPlace)
}

/**
 * Carries the ticket of [track] over from where it was ([TicketTravels]); one new to the page fades in. Without a
 * [flight] another paper has the ticket, and this one does not draw it. Goes last, right on the ticket.
 */
@Composable
internal fun Modifier.ticketTravel(travels: TicketTravels, track: String, flight: TicketTravels.Flight?): Modifier {
    if (flight == null) return if (travels.on) this.drawWithContent {}.clearAndSetSemantics {} else this
    val fade = remember(track) { Animatable(if (travels.isFresh(track)) 0f else 1f) }
    val effects = YoinMotion.defaultEffectsSpec<Float>(YoinMotionRole.Standard)
    LaunchedEffect(fade) { if (fade.value < 1f) fade.animateTo(1f, effects) }
    return this
        .layout { measurable, constraints ->
            val full = constraints.maxWidth
            flight.full = full
            // The paper's width goes with it (a ticket alone is wider than one of two): there is room for both, and
            // what is on it is laid out once ([ticketBody]). Following the paper, a title took a second line on the way.
            val width = if (flight.moving) maxOf(full, ceil(flight.fromWidth).toInt()) else full
            val placeable = measurable.measure(Constraints(minWidth = width, maxWidth = width))
            layout(full, placeable.height) {
                flight.land(coordinates)
                // Under those that travel: they are paper, and it is half there.
                placeable.placeWithLayer(0, 0, zIndex = if (flight.wraps) -1f else 0f) {
                    transformOrigin = flight.middle(size.width)
                    translationX = flight.from.x * flight.way
                    translationY = flight.from.y * flight.way
                    rotationZ = flight.lean
                    alpha = fade.value.coerceIn(0f, 1f) * flight.alpha
                }
            }
        }
        .onPlaced { flight.at = it }
}

/** The ticket's paper: as tall as what is on it, and on the spring there when that changes. */
internal fun Modifier.ticketBody(flight: TicketTravels.Flight?): Modifier = if (flight == null) {
    this
} else {
    layout { measurable, constraints ->
        val own = flight.full.takeIf { it in 1..constraints.maxWidth } ?: constraints.maxWidth
        val placeable = measurable.measure(constraints.copy(minWidth = own, maxWidth = own))
        val height = flight.height.follow(placeable.width, placeable.height, underWay = flight.moving)
        layout(constraints.maxWidth, height) {
            flight.body = coordinates
            placeable.place(0, 0)
        }
    }
}

/** Room around a part for ink that hangs out of its box. */
private val PartBleed = 4.dp

/** How far words are feathered where the paper still ends before them. */
private val PartFeather = 16.dp

/**
 * [part] of the ticket, [size] sp large; [centred]: in the middle of the ticket's height. With [tone] it is drawn in
 * that colour while it is not yet [own].
 */
internal fun Modifier.ticketPart(
    flight: TicketTravels.Flight?,
    part: TicketPart,
    size: Float,
    centred: Boolean = false,
    tone: TicketTravels.Flight.Tone? = null,
    own: Color = Color.Unspecified,
): Modifier = if (flight == null) {
    this
} else {
    // Read while drawing only.
    val room = IntArray(1)
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        room[0] = constraints.maxWidth
        layout(placeable.width, placeable.height) {
            val moved = flight.part(part)
            moved.place(coordinates, size, centred)
            if (!flight.moving && !flight.height.moving) {
                placeable.place(0, 0)
            } else {
                placeable.placeWithLayer(0, 0) {
                    transformOrigin = part.hold
                    scaleX = moved.scale
                    scaleY = moved.scale
                    translationX = moved.shift.x
                    translationY = moved.shift.y
                }
            }
        }
    }.drawWithCache {
        val layer = Paint()
        val over = this.size.toRect().inflate(PartBleed.toPx())
        val feather = PartFeather.toPx()
        val fade = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = 0f, endX = feather)
        onDrawWithContent {
            val ink = tone?.now(own) ?: own
            val moved = flight.part(part)
            val cut = if (flight.moving) moved.cut(room[0]) else Float.MAX_VALUE
            val soft = moved.feather(feather)
            if (ink == own && cut - soft >= this.size.width) {
                drawContent()
            } else {
                layer.colorFilter = if (ink == own) null else ColorFilter.tint(ink)
                drawIntoCanvas { canvas ->
                    canvas.saveLayer(over, layer)
                    clipRect(over.left, over.top, minOf(cut, over.right), over.bottom) { this@onDrawWithContent.drawContent() }
                    if (soft > 0f && cut - soft < over.right) {
                        withTransform({
                            translate(left = cut - soft)
                            scale(soft / feather, 1f, Offset.Zero)
                        }) {
                            drawRect(fade, Offset(0f, over.top), Size(feather, over.height), blendMode = BlendMode.DstIn)
                        }
                    }
                    canvas.restore()
                }
            }
        }
    }
}
