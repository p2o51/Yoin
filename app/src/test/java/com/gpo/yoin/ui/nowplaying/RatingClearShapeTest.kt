package com.gpo.yoin.ui.nowplaying

import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2

/** The clear button's outline is one path through circle, square and cookie, whichever spring is ahead. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RatingClearShapeTest {

    private val armed = mutableFloatStateOf(0f)
    private val over = mutableFloatStateOf(0f)
    private val shape = RatingClearShape(armed, over, morphs = true)

    /** How far the outline is from the middle toward a corner (45 degrees). */
    private fun corner(armedAt: Float, overAt: Float): Float {
        armed.floatValue = armedAt
        over.floatValue = overAt
        val outline = shape.createOutline(Size(SIDE, SIDE), LayoutDirection.Ltr, Density(1f)) as Outline.Generic
        val measure = PathMeasure().apply { setPath(outline.path, true) }
        val middle = Offset(SIDE / 2, SIDE / 2)
        return (0 until SAMPLES).map { measure.getPosition(measure.length * it / SAMPLES) - middle }
            .minBy { abs(atan2(it.y, it.x) - PI.toFloat() / 4) }
            .getDistance()
    }

    @Test
    fun should_notJump_when_bothSpringsLetGoTogether() {
        val scheme = MotionScheme.expressive()
        fun release(spec: androidx.compose.animation.core.FiniteAnimationSpec<Float>) =
            TargetBasedAnimation(spec, Float.VectorConverter, initialValue = 1f, targetValue = 0f)
        val armedBack = release(YoinMotion.defaultSpatialSpec(YoinMotionRole.Expressive, scheme))
        val overBack = release(YoinMotion.fastSpatialSpec(YoinMotionRole.Expressive, scheme))
        // The steepest the path itself gets, per unit along it.
        val path = (0..200).map { i -> corner(minOf(i / 100f, 1f), (i / 100f - 1f).coerceAtLeast(0f)) }
        val steepest = path.zipWithNext { a, b -> abs(b - a) }.max() * 100f

        var last = 2f to corner(1f, 1f)
        for (frame in 1..60) {
            val at = frame * 16_666_667L
            val a = armedBack.getValueFromNanos(at)
            val o = overBack.getValueFromNanos(at)
            val along = a.coerceIn(0f, 1f) + o.coerceIn(0f, 1f)
            val now = corner(a, o)
            val step = abs(now - last.second)
            assertTrue("frame $frame steps $step", step <= steepest * abs(along - last.first) + 0.2f)
            last = along to now
        }
        assertEquals(corner(0f, 0f), last.second, 0.05f)
    }

    private companion object {
        const val SIDE = 440f
        const val SAMPLES = 2_880
    }
}
