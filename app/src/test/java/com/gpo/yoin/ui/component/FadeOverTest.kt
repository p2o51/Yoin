package com.gpo.yoin.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The old one stays whole under the new one: the (blue) page never shows through the (red or green) card. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w100dp-h100dp-mdpi")
class FadeOverTest {

    @get:Rule
    val rule = createComposeRule()

    private var card by mutableStateOf(Color.Red)
    private var composed = 0

    private fun open(profile: MotionProfile = MotionProfile.Full) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides profile) {
                Box(Modifier.fillMaxSize().background(Color.Blue), contentAlignment = Alignment.Center) {
                    FadeOver(target = card) { shown ->
                        DisposableEffect(Unit) {
                            composed++
                            onDispose { composed-- }
                        }
                        Box(Modifier.size(40.dp).background(shown))
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
    }

    private fun pixel(): Color = rule.onRoot().captureToImage().toPixelMap()[50, 50]

    private fun frames(count: Int): List<Color> = List(count) {
        rule.mainClock.advanceTimeByFrame()
        pixel()
    }

    private fun assertNoPageAndNoCut(seen: List<Color>) {
        assertTrue("the page never shows through: $seen", seen.all { it.blue < 0.02f && it.alpha == 1f })
        seen.zipWithNext { a, b ->
            assertTrue("no cut: $seen", abs(a.red - b.red) < 0.35f && abs(a.green - b.green) < 0.35f)
        }
    }

    @Test
    fun the_old_card_stays_whole_until_it_is_covered() {
        open()
        val rest = pixel()
        card = Color.Green
        val seen = frames(30)
        assertEquals("at rest first", Color.Red, rest)
        assertNoPageAndNoCut(listOf(rest) + seen)
        assertEquals("it only goes one way", seen.map { it.green }.sorted(), seen.map { it.green })
        assertEquals(Color.Green, seen.last())
        assertEquals("only the new one is left", 1, composed)
    }

    @Test
    fun back_and_forth_quickly_it_never_cuts() {
        open()
        val seen = mutableListOf(pixel())
        listOf(Color.Green, Color.Red, Color.Green, Color.Red).forEach {
            card = it
            seen += frames(3)
        }
        seen += frames(40)
        assertNoPageAndNoCut(seen)
        assertEquals(Color.Red, seen.last())
        assertEquals(1, composed)
    }

    @Test
    fun reduced_motion_swaps_at_once() {
        open(MotionProfile.AdaptiveReduced)
        card = Color.Green
        val seen = frames(4)
        assertTrue("no in-between: $seen", seen.all { it == Color.Red || it == Color.Green })
        assertEquals(Color.Green, seen.last())
    }
}
