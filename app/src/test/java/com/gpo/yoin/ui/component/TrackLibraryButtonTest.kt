package com.gpo.yoin.ui.component

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.ui.assertAtRest
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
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

    private fun shot(): Bitmap = rule.onNodeWithTag("button").captureToImage().asAndroidBitmap()

    /** How much is drawn: the sum of every pixel's distance from white. */
    private fun ink(): Int {
        val shot = shot()
        assertEquals("the button never changes size", shot.width, shot.height)
        var sum = 0
        for (y in 0 until shot.height) {
            for (x in 0 until shot.width) sum += 255 - AndroidColor.green(shot.getPixel(x, y))
        }
        return sum
    }

    /** How strong the sign is, whichever it is: its darkest pixel. The ring starts as a short piece of itself. */
    private fun strength(): Int {
        val shot = shot()
        return (0 until shot.height).maxOf { y ->
            (0 until shot.width).maxOf { x -> 255 - AndroidColor.green(shot.getPixel(x, y)) }
        }
    }

    private fun ringThere(): Boolean = rule.onAllNodes(
        SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate),
        useUnmergedTree = true,
    ).fetchSemanticsNodes().isNotEmpty()

    private fun <T> frames(count: Int, read: () -> T): List<T> = List(count) {
        rule.mainClock.advanceTimeByFrame()
        read()
    }

    /** Down to a trace, never to nothing, and up again with the next sign, all in about ten frames. */
    private fun assertOneSwap(path: List<Int>, what: String) {
        val low = path.indexOf(path.min())
        assertTrue("$what: the old sign is out of sight: $path", path[low] < path[0] / 6)
        assertTrue("$what: never an empty spot: $path", path[low] > path[0] / 20)
        val down = path.take(low + 1).zipWithNext()
        val up = path.drop(low).zipWithNext()
        assertTrue("$what: out once, in once: $path", down.all { (a, b) -> b <= a } && up.all { (a, b) -> b >= a - 4 })
        val begins = path.indexOfFirst { it < path[0] * .95f }
        val there = path.withIndex().first { (i, now) -> i > low && now > path.last() * .9f }.index
        assertTrue("$what: about 160 ms: $path", there - begins <= 10)
    }

    @Test
    fun the_plus_is_gone_before_the_ring_and_the_ring_before_the_tick() {
        open()
        val plus = strength()
        set { working = true }
        val toRing = frames(24) { strength() to ringThere() }
        assertOneSwap(listOf(plus) + toRing.map { it.first }, "plus to ring")
        assertTrue("the ring comes when the plus is gone: $toRing", toRing.first { it.second }.first < plus / 6)
        val ring = strength()
        set {
            working = false
            membership = LibraryMembership.Added
        }
        val toTick = frames(24) { strength() to ringThere() }
        assertOneSwap(listOf(ring) + toTick.map { it.first }, "ring to tick")
        assertTrue("the tick comes when the ring is gone: $toTick", toTick.last { it.second }.first < ring / 6)
        rule.assertAtRest()
    }

    @Test
    fun an_answer_within_the_swap_goes_straight_to_the_tick() {
        open()
        val plus = strength()
        set { working = true }
        val before = frames(6) { strength() to ringThere() }
        assertTrue("the plus is on its way out: $before", before.last().first in plus / 5..plus * 4 / 5)
        set {
            working = false
            membership = LibraryMembership.Added
        }
        val path = before + frames(24) { strength() to ringThere() }
        assertOneSwap(listOf(plus) + path.map { it.first }, "plus to tick")
        assertTrue("the ring is never there: $path", path.none { it.second })
        rule.assertAtRest()
        val settled = ink()
        // The same as one that has always been added.
        set { membership = LibraryMembership.NotAdded }
        frames(24) { ink() }
        set { membership = LibraryMembership.Added }
        frames(24) { ink() }
        assertEquals(ink(), settled)
    }

    @Test
    fun an_answer_while_the_ring_comes_in_turns_it_round() {
        open()
        val plus = strength()
        set { working = true }
        var ring = 0
        repeat(24) {
            if (!ringThere() || ring < plus / 3) {
                rule.mainClock.advanceTimeByFrame()
                ring = strength()
            }
        }
        assertTrue("half there: $ring", ringThere() && ring < plus)
        set {
            working = false
            membership = LibraryMembership.Added
        }
        val path = listOf(ring) + frames(24) { strength() }
        assertTrue("no jump: $path", path.zipWithNext().all { (a, b) -> abs(a - b) < plus / 2 })
        assertTrue("ends on the tick: $path", !ringThere() && path.last() > plus / 2)
        rule.assertAtRest()
    }

    @Test
    fun an_added_song_opens_with_its_tick_and_nothing_plays() {
        membership = LibraryMembership.Added
        open()
        val first = ink()
        assertEquals(List(12) { first }, frames(12) { ink() })
        // Not looked up yet and not added look the same: no swap between them.
        set { membership = LibraryMembership.Unknown }
        frames(24) { ink() }
        val plus = ink()
        set { membership = LibraryMembership.NotAdded }
        assertEquals(List(12) { plus }, frames(12) { ink() })
    }
}
