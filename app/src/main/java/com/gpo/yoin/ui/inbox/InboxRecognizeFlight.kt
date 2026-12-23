@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase
@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.gpo.yoin.ui.inbox

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.shared.tokens.YoinTokens
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.addpanel.AddSprings
import com.gpo.yoin.ui.addpanel.mix
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.rememberExpressiveBackdropColors
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.isActive

/**
 * Where what was just added lands: its new piece's square on the wall, on screen. The piece reports it while
 * [InboxLanding] names it; the panel's flight reads it. One per Inbox (the Library slot keeps it).
 */
@Stable
internal class InboxLandingTarget {
    var bounds by mutableStateOf<Rect?>(null)

    /** How the piece leans there, degrees (a print does, a cover doesn't). */
    var lean by mutableStateOf(0f)
}

/**
 * What leaves the panel for the wall: a cover ([shape] 1: with its shape already out behind it, as a recognized song has
 * it) or a picture, which becomes a print on the way. [start]: the cover's or the picture's own rectangle on screen.
 */
@Immutable
internal class InboxFlight(
    val key: String,
    val kind: InboxKind,
    val model: Any?,
    val start: Rect,
    val shape: Float = 0f,
    val corner: Float = 8f,
) {
    val print: Boolean get() = kind == InboxKind.Image
}

/** The cover's share of its square on the wall, at the square's lower end; a print's share of its own, and its inset. */
private const val CoverShare = .76f
private const val PaperShare = .94f

/**
 * [flight] drawn over everything, in the window's own coordinates: from its place in the panel to [target], which may
 * still be moving as the pieces make room. A picture still being copied has no place yet: it hovers as a small print
 * until it does ([known]: its entry is there, so its place can only be a moment away; past that it goes in without one).
 * [gone]: it couldn't be kept.
 */
@Composable
internal fun BoxScope.InboxAddFlight(flight: InboxFlight, target: () -> Rect?, lean: () -> Float, known: Boolean, gone: Boolean, onLanded: () -> Unit) {
    val landed by rememberUpdatedState(onLanded)
    val targetNow by rememberUpdatedState(target)
    val knownNow by rememberUpdatedState(known)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var root by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var rect by remember(flight) { mutableStateOf(flight.start) }
    val shape = remember(flight) { Animatable(flight.shape) }
    val whole = remember(flight) { Animatable(1f) }
    LaunchedEffect(flight) { shape.animateTo(1f, AddSprings.move()) }
    LaunchedEffect(gone) { if (gone) whole.animateTo(0f, AddSprings.fade()) }
    LaunchedEffect(flight) {
        val spec = YoinTokens.Motion.recognitionSettle
        val k = spec.stiffness.toFloat()
        val zeta = spec.damping.toFloat()
        val x = SpringFollower(flight.start.center.x, k, zeta)
        val y = SpringFollower(flight.start.center.y, k, zeta)
        val w = SpringFollower(flight.start.width, k, zeta)
        val h = SpringFollower(flight.start.height, k, zeta)
        var last = withFrameNanos { it }
        var waited = 0f
        // The piece's place can still change after it first appears: the flight follows it, never jumping, and lands once
        // that place has held still for a moment.
        var settled: Rect? = null
        var stillFor = 0f
        while (isActive) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceIn(0f, .05f)
            last = now
            val square = targetNow()
            val to = square?.inside(flight, rtl) ?: hover(flight, root) ?: rect
            x.step(to.center.x, dt)
            y.step(to.center.y, dt)
            w.step(to.width, dt)
            h.step(to.height, dt)
            rect = Rect(
                Offset(x.value - w.value.coerceAtLeast(1f) / 2, y.value - h.value.coerceAtLeast(1f) / 2),
                Size(w.value.coerceAtLeast(1f), h.value.coerceAtLeast(1f)),
            )
            if (square != null) {
                val held = settled
                stillFor = if (held != null && abs(held.left - to.left) < 1f && abs(held.top - to.top) < 1f) stillFor + dt else 0f
                settled = to
                waited = 0f
                if (stillFor >= TargetStillSeconds && x.near(to.center.x) && y.near(to.center.y) && w.near(to.width) && h.near(to.height)) {
                    landed()
                    break
                }
            } else if (knownNow) {
                waited += dt
                if (waited > GiveUpSeconds) {
                    // Its place never came (the wall is somewhere else): it goes in where it is.
                    whole.animateTo(0f, AddSprings.fade())
                    landed()
                    break
                }
            }
        }
    }
    val scheme = MaterialTheme.colorScheme
    val colors = rememberExpressiveBackdropColors(
        model = (flight.model as? String).takeUnless { flight.print },
        fallbackBaseColor = scheme.secondaryContainer,
        fallbackAccentColor = scheme.tertiaryContainer,
    )
    Box(Modifier.matchParentSize().clearAndSetSemantics {}.onGloballyPositioned { root = it }, contentAlignment = AbsoluteAlignment.TopLeft) {
        /** Laid over [part] of the window (px on screen). */
        fun Modifier.over(part: () -> Rect): Modifier = layout { measurable, _ ->
            val at = part()
            val origin = root?.takeIf { it.isAttached }?.positionOnScreen() ?: return@layout layout(0, 0) {}
            val width = at.width.roundToInt().coerceAtLeast(1)
            val height = at.height.roundToInt().coerceAtLeast(1)
            val placeable = measurable.measure(Constraints.fixed(width, height))
            layout(width, height) { placeable.place((at.left - origin.x).roundToInt(), (at.top - origin.y).roundToInt()) }
        }
        if (flight.print) {
            Box(
                Modifier
                    .over { rect }
                    .graphicsLayer {
                        this.shape = RoundedCornerShape(mix(flight.corner, 4f, shape.value.coerceIn(0f, 1f)).dp)
                        clip = true
                        rotationZ = lean() * shape.value
                        alpha = whole.value.coerceIn(0f, 1f)
                    }
                    .background(Color.White),
            ) { PrintedPhoto(flight.model, border = { PrintEdge * shape.value.coerceIn(0f, 1f) }) }
        } else {
            val outline = when (flight.kind) {
                InboxKind.Album -> MaterialShapes.Bun
                InboxKind.Playlist -> MaterialShapes.Ghostish
                else -> MaterialShapes.Circle
            }.toShape()
            val round = flight.kind == InboxKind.Artist
            if (!round) {
                Box(
                    Modifier
                        .over { rect.square(rtl) }
                        .graphicsLayer {
                            // Out from behind the cover's middle.
                            val s = shape.value.coerceAtLeast(0f)
                            scaleX = s
                            scaleY = s
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(
                                if (rtl) CoverShare / 2 else 1f - CoverShare / 2,
                                1f - CoverShare / 2,
                            )
                            alpha = whole.value.coerceIn(0f, 1f)
                            this.shape = outline
                            clip = true
                        }
                        .background(colors.baseColor),
                )
            }
            ExpressiveMediaArtwork(
                model = flight.model as? String,
                contentDescription = null,
                shape = if (round) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(flight.corner.dp),
                fallbackIcon = YoinSymbols.MusicNote,
                tonalElevation = 0.dp,
                requestSizePx = 512,
                modifier = Modifier.over { rect }.graphicsLayer { alpha = whole.value.coerceIn(0f, 1f) },
            )
        }
    }
}

/** Where the flying piece itself lies in the wall's square. */
private fun Rect.inside(flight: InboxFlight, rtl: Boolean): Rect = when {
    flight.print -> (width * PaperShare).let { side -> Rect(Offset(left + (width - side) / 2, top), Size(side, side)) }
    flight.kind == InboxKind.Artist -> this
    else -> (width * CoverShare).let { side -> Rect(Offset(if (rtl) left else right - side, bottom - side), Size(side, side)) }
}

/** The square a cover at this place belongs in. */
private fun Rect.square(rtl: Boolean): Rect {
    val side = width / CoverShare
    return Rect(Offset(if (rtl) left else right - side, bottom - side), Size(side, side))
}

/** A picture waiting for its place: a print in the middle of the window, a little above its half. */
private fun hover(flight: InboxFlight, root: LayoutCoordinates?): Rect? {
    val at = root?.takeIf { it.isAttached } ?: return null
    if (!flight.print) return flight.start
    val side = min(at.size.width, at.size.height) * .44f
    val origin = at.positionOnScreen()
    return Rect(Offset(origin.x + (at.size.width - side) / 2, origin.y + at.size.height * .44f - side / 2), Size(side, side))
}

/** How long the piece may take to show up once its entry is there; past this it simply lands. */
private const val GiveUpSeconds = 1.4f

/** How long the piece's place must hold before the flight counts as landed. */
private const val TargetStillSeconds = .06f

/** A value following a (possibly moving) target on an analytical spring of stiffness [k] and damping ratio [zeta]. */
private class SpringFollower(var value: Float, k: Float, private val zeta: Float) {
    private val omega = sqrt(k)
    private var velocity = 0f

    fun step(target: Float, dt: Float) {
        val x0 = value - target
        if (zeta < .999f) {
            val wd = omega * sqrt(1f - zeta * zeta)
            val a = x0
            val b = (velocity + zeta * omega * x0) / wd
            val decay = exp(-zeta * omega * dt)
            val c = cos(wd * dt)
            val s = sin(wd * dt)
            value = target + (a * c + b * s) * decay
            velocity = ((b * wd - a * zeta * omega) * c - (a * wd + b * zeta * omega) * s) * decay
        } else {
            val decay = exp(-omega * dt)
            val next = (x0 + (velocity + omega * x0) * dt) * decay
            velocity = (velocity - omega * (velocity + omega * x0) * dt) * decay
            value = target + next
        }
    }

    fun near(target: Float): Boolean = abs(value - target) < 1.5f && abs(velocity) < 18f
}
