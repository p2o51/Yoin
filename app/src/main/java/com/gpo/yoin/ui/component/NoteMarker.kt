@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.component

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/** The rows come up first, the noted set right after them. */
private const val MarkerLoadMs = 500L

/** The marker shows once this much of its room is open: before that it would stand against what follows. */
private const val MarkerRoom = 0.6f

private class MarkerState(visible: Boolean) {
    private val since = SystemClock.uptimeMillis()
    private var shown = MutableTransitionState(visible)

    fun goTo(visible: Boolean): MutableTransitionState<Boolean> {
        if (shown.targetState != visible && SystemClock.uptimeMillis() - since < MarkerLoadMs) {
            shown = MutableTransitionState(visible)
        }
        shown.targetState = visible
        return shown
    }
}

/**
 * A song row's note marker (12dp [YoinSymbols.Note] in [tint], 6dp after the
 * title). The noted set is read once the rows are up, so a note can land on a
 * row already on screen: the marker then unfolds from the title's end and
 * fades in with the last of its room, whole (never cut at its side), and the title's ellipsis eases over
 * rather than jumping; a note deleted folds it away the same way. A row that has
 * never had a note composes nothing here, and one that starts with a note
 * simply shows it, as does one that has only just come up: its page is still
 * loading, and every noted row unfolding then would be a show. Reduced motion: it only fades.
 */
@Composable
internal fun NoteMarker(visible: Boolean, description: String, tint: () -> Color) {
    val marker = remember { MarkerState(visible) }
    val shown = marker.goTo(visible)
    if (!shown.currentState && !shown.targetState) return
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    AnimatedVisibility(
        visibleState = shown,
        enter = if (reduced) {
            YoinMotion.fadeIn(role = YoinMotionRole.Standard)
        } else {
            YoinMotion.expandHorizontally(role = YoinMotionRole.Standard, expandFrom = Alignment.Start, clip = false)
        },
        exit = if (reduced) {
            YoinMotion.fadeOut(role = YoinMotionRole.Standard)
        } else {
            YoinMotion.shrinkHorizontally(role = YoinMotionRole.Standard, shrinkTowards = Alignment.Start, clip = false)
        },
        label = "noteMarker",
    ) {
        val symbol = rememberVectorPainter(YoinSymbols.Note)
        // How much of its room is open, on the same spring as the room itself.
        val room by transition.animateFloat(
            transitionSpec = { YoinMotion.defaultSpatialSpec(YoinMotionRole.Standard) },
            label = "noteMarkerRoom",
        ) { if (it == EnterExitState.Visible) 1f else 0f }
        Box(
            modifier = Modifier
                .padding(start = 6.dp)
                .size(12.dp)
                .semantics {
                    contentDescription = description
                    role = Role.Image
                }
                .drawBehind {
                    val shown = if (reduced) 1f else ((room - MarkerRoom) / (1f - MarkerRoom)).coerceIn(0f, 1f)
                    with(symbol) { draw(size, alpha = shown, colorFilter = ColorFilter.tint(tint())) }
                },
        )
    }
}
