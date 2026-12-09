@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.shared.tokens.YoinTokens
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.home.WidgetShapeKind
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.isActive

/**
 * Where a recognized song lands: its new row's cover, on screen. The row reports it while [InboxLanding] names it;
 * the sheet's flight reads it. One per Inbox (the Library slot keeps it).
 */
@Stable
internal class InboxLandingTarget {
    var bounds by mutableStateOf<Rect?>(null)
}

/**
 * 加入收件箱: the found song (circle + cover, the row's own WidgetBackdropArtwork) flies from [start] to the row's cover
 * ([target], which may still be moving as the rows make room) on the snappy recognition settle spring.
 * The sheet is its own window and sinks underneath, so this flies in a popup above it. [onLanded] once it is there
 * (or, if the row never shows up, after [GiveUpSeconds]).
 */
@Composable
internal fun RecognizeFlight(coverUrl: String?, title: String, kind: InboxKind, start: Rect, target: () -> Rect?, onLanded: () -> Unit) {
    val landed by rememberUpdatedState(onLanded)
    val targetNow by rememberUpdatedState(target)
    var origin by remember { mutableStateOf<Offset?>(null) }
    var rect by remember { mutableStateOf(start) }
    LaunchedEffect(Unit) {
        val spec = YoinTokens.Motion.recognitionSettle
        val k = spec.stiffness.toFloat()
        val zeta = spec.damping.toFloat()
        val x = SpringFollower(start.left, k, zeta)
        val y = SpringFollower(start.top, k, zeta)
        val s = SpringFollower(start.width, k, zeta)
        var last = withFrameNanos { it }
        var elapsed = 0f
        // The row's place can still change after it first appears (a two-column grid reflows as the new entry
        // takes the first cell): the flight follows the target continuously, never jumping, and lands once
        // that place has held still briefly.
        var settled: Rect? = null
        var stillFor = 0f
        while (isActive) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceIn(0f, .05f)
            last = now
            elapsed += dt
            val to = targetNow()
            if (to != null) {
                x.step(to.left, dt)
                y.step(to.top, dt)
                s.step(to.width, dt)
                val held = settled
                stillFor = if (held != null && abs(held.left - to.left) < 1f && abs(held.top - to.top) < 1f) stillFor + dt else 0f
                settled = to
            }
            rect = Rect(Offset(x.value, y.value), Size(s.value.coerceAtLeast(1f), s.value.coerceAtLeast(1f)))
            val there = to != null && stillFor >= TargetStillSeconds && x.near(to.left) && y.near(to.top) && s.near(to.width)
            if (there || elapsed > GiveUpSeconds) {
                landed()
                break
            }
        }
    }
    Popup(
        popupPositionProvider = WindowOrigin,
        properties = PopupProperties(focusable = false, dismissOnBackPress = false, dismissOnClickOutside = false, clippingEnabled = false),
    ) {
        Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionOnScreen() }) {
            val o = origin ?: return@Box
            val side = with(LocalDensity.current) { rect.width.toDp() }
            WidgetBackdropArtwork(
                model = coverUrl,
                kind = if (kind == InboxKind.Album) WidgetShapeKind.Album else WidgetShapeKind.Song,
                contentDescription = title,
                extractBackdropColors = true,
                requestSizePx = 512,
                pressMorph = false,
                modifier = Modifier
                    .offset { IntOffset((rect.left - o.x).roundToInt(), (rect.top - o.y).roundToInt()) }
                    .size(side),
            )
        }
    }
}

/** The flight needs a few frames' grace when the row is slow to appear; past this it simply lands. */
private const val GiveUpSeconds = 1.4f

/** How long the row's place must hold before the song is counted as landed. */
private const val TargetStillSeconds = .06f

/** The popup sits at its window's origin, whatever its anchor (the sheet) does underneath. */
private object WindowOrigin : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
        IntOffset.Zero
}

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
