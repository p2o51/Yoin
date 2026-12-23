package com.gpo.yoin.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateTo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.LocalSymbolMotion
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The pop of a heart or a follow star under the finger: up on a spring, over the top and back to rest in one
 * movement. A second tap on the way carries on from where it is. Reduced motion: the button stays put, and its
 * colour and icon alone say it changed.
 */
@Stable
class TogglePop internal constructor(private val scope: CoroutineScope) {
    private val anim = AnimationState(1f)
    private var run: Job? = null

    internal var still = false
    internal lateinit var rise: FiniteAnimationSpec<Float>
    internal lateinit var settle: FiniteAnimationSpec<Float>

    /** Read it in a graphicsLayer. */
    val scale: Float get() = anim.value

    /** [filling]: the tap turns it on, which pops higher, so it reads as a heart filling rather than any tap. */
    fun pop(filling: Boolean) {
        if (still) return
        val peak = if (filling) FillPeak else EmptyPeak
        run?.cancel()
        run = scope.launch {
            // The turn starts just short of the peak and keeps the speed: no stop at the top.
            anim.animateTo(peak, rise) { if (value >= 1f + (peak - 1f) * TurnAt) cancelAnimation() }
            anim.animateTo(1f, settle, sequentialAnimation = true)
        }
    }

    private companion object {
        const val FillPeak = 1.25f
        const val EmptyPeak = 1.15f
        const val TurnAt = 0.9f
    }
}

/** A [TogglePop] on the tool controls' springs, whatever the page around it plays. */
@Composable
fun rememberTogglePop(): TogglePop {
    val scope = rememberCoroutineScope()
    val still = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val rise = YoinMotion.fastSpatialSpec<Float>(role = YoinMotionRole.Standard)
    val settle = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard)
    val pop = remember(scope) { TogglePop(scope) }
    SideEffect {
        pop.still = still
        pop.rise = rise
        pop.settle = settle
    }
    return pop
}

/**
 * The follow star, moving as the favourite heart does (rememberFavoriteSymbolPainter): filling, the outline
 * beats once and the fill grows from the centre; emptying, the fill shrinks away. [quiet] (nobody tapped: the
 * page just learned it) and reduced motion fade the fill instead.
 */
@Composable
internal fun StarGlyphIcon(
    filled: Boolean,
    quiet: Boolean,
    contentDescription: String,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val motion = LocalSymbolMotion.current
    val still = quiet || motion.reduced
    val fill = remember { Animatable(if (filled) 1f else 0f) }
    val beat = remember { Animatable(1f) }
    var fades by remember { mutableStateOf(still) }
    LaunchedEffect(filled) {
        val target = if (filled) 1f else 0f
        if (fill.targetValue == target) return@LaunchedEffect
        fades = still
        launch {
            if (filled && !still) beat.snapTo(0.8f)
            // Turned off again mid-beat, the outline still goes back to its full size.
            if (beat.value != 1f) beat.animateTo(1f, motion.fastSpatial)
        }
        fill.animateTo(target, if (still) motion.effects else if (filled) motion.fastSpatial else motion.control)
    }
    Box(
        modifier = modifier
            .size(24.dp)
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Image
            }
            .graphicsLayer {
                scaleX = beat.value
                scaleY = beat.value
            },
    ) {
        Icon(
            imageVector = YoinSymbols.Star,
            contentDescription = null,
            tint = tint,
            // Full, the filled star has the same outline: drawn twice, its edge would read heavier.
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (fill.value == 1f) 0f else 1f },
        )
        Icon(
            imageVector = YoinSymbols.StarFilled,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                transformOrigin = StarCentre
                val grown = if (fades) 1f else fill.value
                scaleX = grown
                scaleY = grown
                alpha = if (fades) fill.value.coerceIn(0f, 1f) else if (fill.value > 0f) 1f else 0f
            },
        )
    }
}

/** The star's own centre, a little under its box's. */
private val StarCentre = TransformOrigin(0.5f, 0.51f)

@Preview(showBackground = true)
@Composable
private fun StarGlyphIconPreview() {
    YoinTheme {
        Row {
            StarGlyphIcon(filled = false, quiet = true, contentDescription = "", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            StarGlyphIcon(filled = true, quiet = true, contentDescription = "", tint = MaterialTheme.colorScheme.primary)
        }
    }
}
