package com.gpo.yoin.ui.component

import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.times
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import kotlin.math.roundToInt

/**
 * A destination's icon as it is chosen: [filled] rises inside the lines of [outline] from its foot, and sinks again
 * when another is chosen. The two have the same outer edge and never share a pixel, so what the filled one leaves
 * open (the record's hole) never shows the other. [progress] (0 outline, 1 filled) is read in draw alone; a spring's
 * overshoot is cut off. Reduced motion: no moving edge, one fades into the other.
 *
 * The [modifier] gives the size, as every caller's Icon had one.
 */
@Composable
internal fun SelectionFillIcon(
    outline: ImageVector,
    filled: ImageVector,
    progress: () -> Float,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    val outlinePainter = rememberVectorPainter(outline)
    val filledPainter = rememberVectorPainter(filled)
    val ink = remember(tint) { ColorFilter.tint(tint) }
    val plain = remember { Paint() }
    val adding = remember { Paint().apply { blendMode = BlendMode.Plus } }
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val described = if (contentDescription == null) {
        Modifier
    } else {
        Modifier.semantics {
            this.contentDescription = contentDescription
            role = Role.Image
        }
    }
    Spacer(
        modifier
            .then(described)
            .drawBehind {
                val p = progress().coerceIn(0f, 1f)
                // As Icon works its size out, float for float: at rest the pixels are the same ones.
                val area = outlinePainter.intrinsicSize.let { it * ContentScale.Fit.computeScaleFactor(it, size) }
                if (reduced && p > 0f && p < 1f) {
                    // Added up in a layer of their own: a line both have keeps its full colour all the way.
                    val canvas = drawContext.canvas
                    canvas.saveLayer(size.toRect(), plain)
                    with(outlinePainter) { draw(area, alpha = 1f - p, colorFilter = ink) }
                    adding.alpha = p
                    canvas.saveLayer(size.toRect(), adding)
                    with(filledPainter) { draw(area, colorFilter = ink) }
                    canvas.restore()
                    canvas.restore()
                    return@drawBehind
                }
                // A whole pixel, so the two meet without a gap and without a line drawn twice.
                val edge = (size.height * (1f - p)).roundToInt().toFloat()
                when {
                    edge >= size.height -> with(outlinePainter) { draw(area, colorFilter = ink) }
                    edge <= 0f -> with(filledPainter) { draw(area, colorFilter = ink) }
                    else -> {
                        clipRect(bottom = edge) { with(outlinePainter) { draw(area, colorFilter = ink) } }
                        clipRect(top = edge) { with(filledPainter) { draw(area, colorFilter = ink) } }
                    }
                }
            },
    )
}
