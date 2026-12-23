package com.gpo.yoin.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The button's three signs take turns: one is gone before the next one comes. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w200dp-h100dp-notnight-xhdpi")
class TrackLibraryButtonTest {

    @get:Rule
    val rule = createComposeRule()

    private var working by mutableStateOf(false)
    private var membership by mutableStateOf(LibraryMembership.NotAdded)

    private fun open() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                Box(Modifier.background(Color.White).testTag("button")) {
                    TrackLibraryButton(membership, onClick = {}, isWorking = working)
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
    }

    private fun set(change: () -> Unit) = rule.runOnIdle(change)

    /** How much is drawn: the sum of every pixel's distance from white. */
    private fun ink(): Int {
        val shot = rule.onNodeWithTag("button").captureToImage().asAndroidBitmap()
        assertEquals("the button never changes size", shot.width, shot.height)
        var sum = 0
        for (y in 0 until shot.height) {
            for (x in 0 until shot.width) sum += 255 - android.graphics.Color.green(shot.getPixel(x, y))
        }
        return sum
    }

    private fun frames(count: Int): List<Int> = List(count) {
        rule.mainClock.advanceTimeByFrame()
        ink()
    }

    @Test
    fun the_plus_is_gone_before_the_ring_and_the_ring_before_the_tick() {
        open()
        val plus = ink()
        set { working = true }
        val toRing = frames(24)
        assertTrue("an empty moment between plus and ring: $plus $toRing", toRing.min() < plus / 20)
        set {
            working = false
            membership = LibraryMembership.Added
        }
        val toTick = frames(24)
        assertTrue("and between ring and tick: $toTick", toTick.min() < plus / 20)
        assertEquals("settled: $toTick", 1, toTick.takeLast(3).distinct().size)
        assertTrue(toTick.last() > plus / 2)
    }

    @Test
    fun an_answer_within_the_swap_ends_on_the_tick() {
        open()
        set { working = true }
        val before = frames(4)
        set {
            working = false
            membership = LibraryMembership.Added
        }
        val after = frames(24)
        val settled = ink()
        val path = before + after
        assertTrue("the plus goes on fading, it isn't cut off: $path", path.zipWithNext().all { (a, b) -> a - b < path[0] / 2 })
        // The same as one that has always been added.
        set { membership = LibraryMembership.NotAdded }
        frames(24)
        set { membership = LibraryMembership.Added }
        frames(24)
        assertEquals(ink(), settled)
    }

    @Test
    fun an_added_song_opens_with_its_tick_and_nothing_plays() {
        membership = LibraryMembership.Added
        open()
        val first = ink()
        assertEquals(List(12) { first }, frames(12))
        // Not looked up yet and not added look the same: no swap between them.
        set { membership = LibraryMembership.Unknown }
        frames(24)
        val plus = ink()
        set { membership = LibraryMembership.NotAdded }
        assertEquals(List(12) { plus }, frames(12))
    }
}
