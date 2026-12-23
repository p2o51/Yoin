@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.detail

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.util.lerp
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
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
 * A track has one ticket on the paper, on a sheet with others or at the head of its own cluster. When a score or a
 * note gives it another place, that ticket goes there from where it is, on one spring; the paper it left no longer
 * draws it. [on] is false with reduced motion: tickets then only fade.
 */
internal class TicketTravels(private val scope: CoroutineScope, private val paper: () -> LayoutCoordinates?) {
    internal inner class Flight {
        var at: LayoutCoordinates? = null
        var share by mutableFloatStateOf(0f)
        var from = Offset.Zero
        var fromWidth = 0
        private var start: Offset? = null
        private var velocity = 0f
        private var job: Job? = null

        fun leave(): Boolean {
            val here = paper()?.takeIf { it.isAttached } ?: return false
            val ticket = at?.takeIf { it.isAttached } ?: return false
            velocityPx = from * (velocity / WholeWay)
            start = here.localPositionOf(ticket, Offset.Zero)
            fromWidth = ticket.size.width
            share = WholeWay
            return true
        }

        private var velocityPx = Offset.Zero

        /** The first time it is placed in its new spot, [self]: from there it knows how far it has come. */
        fun land(self: LayoutCoordinates?) {
            val was = start ?: return
            val here = paper()?.takeIf { it.isAttached }
            if (self == null || here == null) return
            start = null
            from = was - here.localPositionOf(self, Offset.Zero)
            velocity = carriedVelocity(velocityPx, from)
        }

        fun fly(spec: FiniteAnimationSpec<Float>) {
            job?.cancel()
            job = scope.launch {
                animate(share, 0f, velocity, spec) { value, speed ->
                    share = value
                    velocity = speed
                }
                velocity = 0f
                fromWidth = 0
            }
        }
    }

    var on = true
    private var started = false
    private var slots = emptyMap<String, String>()
    private var fresh = emptySet<String>()
    private var leaving = emptyList<Flight>()
    private val flights = HashMap<String, Flight>()

    fun flight(track: String) = flights.getOrPut(track) { Flight() }

    /** On the page now, wherever: a paper on its way out leaves the ticket to the one that has it. */
    fun has(track: String) = on && track in slots

    fun isFresh(track: String) = on && track in fresh

    /** The page's new pieces, before they are composed: the old tickets still stand where they were. */
    fun hand(pieces: List<Pair<String, ScrapPiece>>, animate: Boolean) {
        val next = HashMap<String, String>()
        pieces.forEach { (key, piece) ->
            when (piece) {
                is ScrapPiece.ContactSheet ->
                    piece.tracks.forEachIndexed { i, track -> next[track.key] = "$key#$i/${piece.tracks.size}" }
                is ScrapPiece.TrackCluster -> next[piece.track.key] = key
                else -> Unit
            }
        }
        val move = on && animate && started
        fresh = if (move) next.keys - slots.keys else emptySet()
        leaving = if (move) {
            next.keys.filter { slots[it] != null && slots[it] != next[it] }.map(::flight).filter { it.leave() }
        } else {
            emptyList()
        }
        flights.keys.retainAll(next.keys)
        slots = next
        started = true
    }

    /** After the new pieces are laid out. */
    fun fly(spec: FiniteAnimationSpec<Float>) {
        leaving.forEach { it.fly(spec) }
        leaving = emptyList()
    }
}

/**
 * Carries the ticket of [track] over from where it was ([TicketTravels]); one new to the page fades in. Not
 * [current]: the paper it is on is leaving, or was given other tickets. Goes last, right on the ticket.
 */
@Composable
internal fun Modifier.ticketTravel(travels: TicketTravels, track: String, current: Boolean): Modifier {
    if (!current) {
        return if (travels.has(track)) this.drawWithContent {}.clearAndSetSemantics {} else this
    }
    val fade = remember(track) { Animatable(if (travels.isFresh(track)) 0f else 1f) }
    val effects = YoinMotion.defaultEffectsSpec<Float>(YoinMotionRole.Standard)
    LaunchedEffect(fade) { if (fade.value < 1f) fade.animateTo(1f, effects) }
    val flight = travels.flight(track)
    return this
        .layout { measurable, constraints ->
            val full = constraints.maxWidth
            // Its width goes with it (a ticket alone is a little wider than one of two), measured anew on the way.
            val width = if (flight.fromWidth == 0 || flight.fromWidth == full) {
                full
            } else {
                lerp(full, flight.fromWidth, flight.share / WholeWay)
            }
            val placeable = measurable.measure(Constraints(minWidth = width, maxWidth = width))
            layout(full, placeable.height) {
                flight.land(coordinates)
                placeable.placeWithLayer(0, 0) {
                    translationX = flight.from.x * flight.share / WholeWay
                    translationY = flight.from.y * flight.share / WholeWay
                    alpha = fade.value.coerceIn(0f, 1f)
                }
            }
        }
        .onPlaced { flight.at = it }
}
