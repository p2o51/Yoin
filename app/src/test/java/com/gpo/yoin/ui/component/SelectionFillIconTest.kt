package com.gpo.yoin.ui.component

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** At rest it is the plain icon, pixel for pixel; on the way each pixel is one of the two, never both. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h200dp-xhdpi")
class SelectionFillIconTest {

    @get:Rule
    val rule = createComposeRule()

    private var progress by mutableFloatStateOf(0f)

    private fun rows(tag: String): List<List<Int>> {
        val shot = rule.onNodeWithTag(tag).captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
        return List(shot.height) { y -> List(shot.width) { x -> shot.getPixel(x, y) } }
    }

    private fun distance(a: Int, b: Int): Int =
        maxOf(abs(AndroidColor.red(a) - AndroidColor.red(b)), abs(AndroidColor.green(a) - AndroidColor.green(b)))

    /** What is drawn in the one spot: the same place each time, so only the drawing can differ. */
    private enum class Shown { Outline, Filled, Both }

    private var shown by mutableStateOf(Shown.Outline)

    @Test
    fun every_frame_is_the_outline_above_the_filled_one() {
        val pairs = listOf(
            YoinSymbols.Home to YoinSymbols.HomeFilled,
            YoinSymbols.Library to YoinSymbols.LibraryFilled,
        )
        val ink = Color(0xFF4A3A6E)
        val sizes = listOf(24.dp, 22.dp)
        rule.setContent {
            Row(Modifier.background(Color.White)) {
                sizes.forEachIndexed { s, size ->
                    pairs.forEachIndexed { i, (outline, filled) ->
                        Box(Modifier.testTag("$s$i")) {
                            when (shown) {
                                Shown.Outline -> Icon(outline, null, Modifier.size(size), ink)
                                Shown.Filled -> Icon(filled, null, Modifier.size(size), ink)
                                Shown.Both -> SelectionFillIcon(outline, filled, { progress }, null, Modifier.size(size), ink)
                            }
                        }
                    }
                }
            }
        }
        fun shots(what: Shown, p: Float = 0f): List<List<List<Int>>> {
            rule.runOnIdle {
                shown = what
                progress = p
            }
            rule.waitForIdle()
            return sizes.indices.flatMap { s -> pairs.indices.map { i -> rows("$s$i") } }
        }
        val outlines = shots(Shown.Outline)
        val filleds = shots(Shown.Filled)
        val wrong = mutableListOf<String>()
        // Past both ends too: a spring's overshoot.
        listOf(-0.05f, 0f, 0.2f, 0.5f, 0.77f, 1f, 1.05f).forEach { p ->
            shots(Shown.Both, p).forEachIndexed { n, both ->
                assertTrue(outlines[n] != filleds[n])
                val edge = (both.size * (1f - p.coerceIn(0f, 1f))).roundToInt()
                val expected = (outlines[n].take(edge) + filleds[n].drop(edge)).flatten()
                val off = expected.zip(both.flatten()) { a, b -> distance(a, b) }
                if (off.max() > 0) wrong += "icon $n at $p: by ${off.max()} in ${off.count { it > 0 }}"
            }
        }
        assertEquals(emptyList<String>(), wrong)
    }
}
