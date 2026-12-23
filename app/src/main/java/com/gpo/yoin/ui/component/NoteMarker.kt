@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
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

/**
 * A song row's note marker (12dp [YoinSymbols.Note] in [tint], 6dp after the
 * title). The noted set is read once the rows are up, so a note can land on a
 * row already on screen: the marker then unfolds from the title's end and
 * fades in on the motion springs, and the title's ellipsis eases over rather
 * than jumping; a note deleted folds it away the same way. A row that has
 * never had a note composes nothing here, and one that starts with a note
 * simply shows it. Reduced motion: it only fades.
 */
@Composable
internal fun NoteMarker(visible: Boolean, description: String, tint: () -> Color) {
    val shown = remember { MutableTransitionState(visible) }
    shown.targetState = visible
    if (!shown.currentState && !shown.targetState) return
    val fadeIn = YoinMotion.fadeIn(role = YoinMotionRole.Standard)
    val fadeOut = YoinMotion.fadeOut(role = YoinMotionRole.Standard)
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    AnimatedVisibility(
        visibleState = shown,
        enter = if (reduced) {
            fadeIn
        } else {
            YoinMotion.expandHorizontally(role = YoinMotionRole.Standard, expandFrom = Alignment.Start) + fadeIn
        },
        exit = if (reduced) {
            fadeOut
        } else {
            YoinMotion.shrinkHorizontally(role = YoinMotionRole.Standard, shrinkTowards = Alignment.Start) + fadeOut
        },
        label = "noteMarker",
    ) {
        val symbol = rememberVectorPainter(YoinSymbols.Note)
        Box(
            modifier = Modifier
                .padding(start = 6.dp)
                .size(12.dp)
                .semantics {
                    contentDescription = description
                    role = Role.Image
                }
                .drawBehind {
                    with(symbol) { draw(size, colorFilter = ColorFilter.tint(tint())) }
                },
        )
    }
}
