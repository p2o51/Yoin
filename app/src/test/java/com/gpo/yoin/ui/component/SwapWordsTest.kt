package com.gpo.yoin.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Words two sides share are drawn once on every frame, and go over in place and colour. Told from the pixels. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w240dp-h200dp-mdpi")
class SwapWordsTest {

    @get:Rule
    val rule = createComposeRule()

    private var there by mutableStateOf(false)

    /** All the ink on a frame, how red it is (else blue), and how far down it stands. */
    private class Ink(val amount: Float, val red: Float, val top: Int)

    private fun ink(): Ink {
        val map = rule.onRoot().captureToImage().toPixelMap()
        var amount = 0f
        var red = 0f
        var top = -1
        for (y in 0 until map.height) {
            for (x in 0 until map.width) {
                val pixel = map[x, y]
                val inked = 1f - pixel.green
                if (inked < 0.05f) continue
                if (top < 0) top = y
                amount += inked
                red += inked - (1f - pixel.red)
            }
        }
        return Ink(amount, red / amount, top)
    }

    private fun show(reduced: Boolean = false, other: Color = Color.Red) {
        rule.setContent {
            YoinTheme(darkTheme = false) {
                val profile = if (reduced) MotionProfile.AdaptiveReduced else LocalMotionProfile.current
                CompositionLocalProvider(LocalMotionProfile provides profile) {
                    Box(Modifier.fillMaxSize().background(Color.White)) {
                        FoldSwap(target = there, shared = 0.dp) { over ->
                            Box(Modifier.fillMaxWidth().height(160.dp)) {
                                val ink = if (over) other else Color.Red
                                SwapWords("words", Modifier.offset(y = if (over) 90.dp else 10.dp), ink) { laidOut ->
                                    Text("The same words", color = ink, fontSize = 24.sp, onTextLayout = laidOut)
                                }
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    private fun frames(count: Int) = List(count) {
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle() // the clock stands still: this only hands changes over
        ink()
    }

    private fun assertOnce(before: Ink, frames: List<Ink>) = frames.forEachIndexed { i, now ->
        assertEquals("one copy on frame $i", before.amount, now.amount, before.amount * 0.2f)
    }

    @Test
    fun the_words_are_there_once_on_every_frame() {
        show()
        val before = ink()
        there = true
        val over = frames(50)
        assertOnce(before, over)
        assertTrue("on their way: ${over.map { it.top }}", over.count { it.top in before.top + 5..before.top + 75 } > 3)
        assertEquals(before.top + 80, over.last().top)
        // Back, and turned round half-way.
        there = false
        assertOnce(before, frames(4))
        there = true
        assertOnce(before, frames(50))
    }

    @Test
    fun they_take_the_other_colour_on_the_way() {
        show(other = Color.Blue)
        there = true
        val reds = frames(50).map { it.red }
        assertEquals("as they were at first: $reds", 1f, reds[1], 0.1f)
        assertTrue("through the colours between: $reds", reds.any { it in 0.2f..0.8f })
        assertTrue("no frame takes the most of it: $reds", reds.zipWithNext { a, b -> a - b }.max() < 0.6f)
        assertEquals(0f, reds.last(), 0.05f)
    }

    @Test
    fun with_reduced_motion_they_are_in_their_place_at_once() {
        show(reduced = true)
        val before = ink()
        there = true
        val over = frames(40)
        assertOnce(before, over)
        assertTrue("never between: ${over.map { it.top }}", over.all { it.top == before.top || it.top == before.top + 80 })
    }
}
