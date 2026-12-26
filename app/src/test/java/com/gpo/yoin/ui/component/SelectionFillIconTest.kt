package com.gpo.yoin.ui.component

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.CompositionLocalProvider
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
import com.gpo.yoin.ui.assertAtRest
import com.gpo.yoin.ui.desktop.DesktopTitleRow
import com.gpo.yoin.ui.desktop.DesktopTitleRowState
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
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

    private var reduced by mutableStateOf(false)
    private val pairs = listOf(
        YoinSymbols.Home to YoinSymbols.HomeFilled,
        YoinSymbols.Library to YoinSymbols.LibraryFilled,
    )
    private val sizes = listOf(24.dp, 22.dp)

    private fun open() = rule.setContent {
        val motion = if (reduced) MotionProfile.AdaptiveReduced else MotionProfile.Full
        CompositionLocalProvider(LocalMotionProfile provides motion) {
            Row(Modifier.background(Color.White)) {
                sizes.forEachIndexed { s, size ->
                    pairs.forEachIndexed { i, (outline, filled) ->
                        Box(Modifier.testTag("$s$i")) {
                            when (shown) {
                                Shown.Outline -> Icon(outline, null, Modifier.size(size), Ink)
                                Shown.Filled -> Icon(filled, null, Modifier.size(size), Ink)
                                Shown.Both ->
                                    SelectionFillIcon(outline, filled, { progress }, null, Modifier.size(size), Ink)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun shots(what: Shown, p: Float = 0f): List<List<List<Int>>> {
        rule.runOnIdle {
            shown = what
            progress = p
        }
        rule.waitForIdle()
        return sizes.indices.flatMap { s -> pairs.indices.map { i -> rows("$s$i") } }
    }

    @Test
    fun every_frame_is_the_outline_above_the_filled_one() {
        open()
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

    /** Reduced motion: each pixel goes straight from the one to the other, so a line both have never pales. */
    @Test
    fun with_reduced_motion_the_two_add_up() {
        reduced = true
        open()
        val outlines = shots(Shown.Outline).map { it.flatten() }
        val filleds = shots(Shown.Filled).map { it.flatten() }
        listOf(0f, 0.2f, 0.5f, 0.77f, 1f).forEach { p ->
            val slack = if (p == 0f || p == 1f) 0 else 3
            shots(Shown.Both, p).forEachIndexed { n, both ->
                val now = both.flatten()
                val off = now.indices.maxOf { i ->
                    val a = AndroidColor.green(outlines[n][i])
                    val b = AndroidColor.green(filleds[n][i])
                    abs(AndroidColor.green(now[i]) - (a + (b - a) * p).roundToInt())
                }
                assertTrue("icon $n at $p is off by $off", off <= slack)
            }
        }
    }

    /** The one place where the fill has a spring of its own. */
    @Test
    fun the_title_row_comes_to_rest() {
        var home by mutableStateOf(true)
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 400, heightDp = 200) {
                    Box(Modifier.testTag("row")) {
                        DesktopTitleRow(
                            state = DesktopTitleRowState(
                                canGoBack = false,
                                canGoForward = false,
                                homeSelected = home,
                                librarySelected = !home,
                                greeting = null,
                            ),
                            onBack = {},
                            onForward = {},
                            onHome = {},
                            onLibrary = {},
                            onSearch = {},
                            onShortcuts = {},
                            onSettings = {},
                            account = {},
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { home = false }
        val path = List(24) {
            rule.mainClock.advanceTimeByFrame()
            rows("row").flatten().sumOf { 255L - AndroidColor.green(it) }
        }
        assertTrue("the icons did change: $path", path.distinct().size > 3)
        rule.assertAtRest()
    }

    private companion object {
        val Ink = Color(0xFF4A3A6E)
    }
}
