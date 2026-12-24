package com.gpo.yoin.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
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

/** Rows folding in and out: what is under them moves frame by frame, once, and ends where it should. */
@RunWith(RobolectricTestRunner::class)
class FoldPresenceTest {

    @get:Rule
    val rule = createComposeRule()

    private var rows by mutableStateOf(listOf("one", "two", "three"))
    private var tall by mutableStateOf(false)
    private var taps = 0
    private var composed = 0
    private var measured = 0

    private fun column(reduced: Boolean = false) = rule.setContent {
        YoinTheme {
            val profile = if (reduced) MotionProfile.AdaptiveReduced else LocalMotionProfile.current
            CompositionLocalProvider(LocalMotionProfile provides profile) {
                Column {
                    FoldColumn(items = rows, itemKey = { it }, gap = 10.dp) { row, _ ->
                        SideEffect { composed++ }
                        val counted = Modifier.layout { measurable, constraints ->
                            measured++
                            measurable.measure(constraints).let { layout(it.width, it.height) { it.place(0, 0) } }
                        }
                        Text(row, counted.fillMaxWidth().height(40.dp).clickable { taps++ })
                    }
                    Text("end")
                }
            }
        }
    }

    private fun end() = rule.onNodeWithText("end").getUnclippedBoundsInRoot().top.value

    private fun frames(count: Int) = List(count) {
        rule.mainClock.advanceTimeByFrame()
        end()
    }

    @Test
    fun nothing_plays_when_the_list_first_shows() {
        rule.mainClock.autoAdvance = false
        column()
        assertEquals(List(4) { 140f }, frames(4))
    }

    @Test
    fun a_row_folds_away_with_its_gap_in_one_go() {
        column()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rows = listOf("two", "three")
        val ends = listOf(end()) + frames(80)

        assertEquals(140f, ends.first(), 0.5f)
        assertEquals(90f, ends.last(), 0.5f)
        assertEquals("it only closes: $ends", ends.sortedDescending(), ends)
        assertTrue("no frame drops it: $ends", ends.zipWithNext { a, b -> a - b }.max() < 15f)
        rule.onAllNodesWithText("one").assertCountEquals(0)
    }

    @Test
    fun the_frames_of_a_fold_recompose_nothing_and_come_to_an_end() {
        column()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rows = listOf("two", "three")
        frames(3)
        val before = composed to measured
        val ends = frames(12)
        assertTrue("it is moving: $ends", ends.first() > ends.last() + 5f)
        assertEquals("nothing composed or measured again", before, composed to measured)
        frames(33)
        rule.onAllNodesWithText("one").assertCountEquals(0)
    }

    @Test
    fun many_rows_that_join_open_as_one_block() {
        rows = listOf("one", "last")
        column()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rows = listOf("one") + List(60) { "row $it" } + "last"
        fun last() = rule.onNodeWithText("last").getUnclippedBoundsInRoot().top.value
        val tops = List(80) {
            rule.mainClock.advanceTimeByFrame()
            rule.onAllNodesWithText("row 0").fetchSemanticsNodes().firstOrNull { it.layoutInfo.isPlaced }?.let {
                assertEquals("there from the start: only its gap opens", 45f, it.boundsInRoot.top / rule.density.density, 5.5f)
            }
            last()
        }
        assertEquals("it only opens: $tops", tops.sorted(), tops)
        assertEquals(50f + 60 * 50f, tops.last(), 0.5f)
    }

    @Test
    fun a_row_on_its_way_out_takes_no_taps() {
        column()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val one = rule.onNodeWithText("one").getUnclippedBoundsInRoot()
        rows = listOf("two", "three")
        rule.waitForIdle() // the clock stands still: this only hands the change over
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        // A screen reader doesn't find it any more; a finger where it still shows does nothing.
        rule.onAllNodesWithText("one").assertCountEquals(0)
        rule.onRoot().performTouchInput { click(Offset(one.left.toPx() + 20f, one.top.toPx() + 10f)) }
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        assertEquals(0, taps)
    }

    @Test
    fun one_asked_back_half_way_opens_from_where_it_was() {
        column()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rows = listOf("one", "three")
        val low = frames(8).last()
        assertTrue("half-way: $low", low in 91f..139f)
        rows = listOf("one", "two", "three")
        val ends = frames(80)
        assertEquals("no jump on turning round", low, ends.first(), 12f)
        assertEquals(140f, ends.last(), 0.5f)
    }

    @Test
    fun turning_round_half_way_keeps_the_speed() {
        column()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rows = listOf("one", "three")
        val down = frames(5)
        rows = listOf("one", "two", "three")
        val ends = frames(80)
        assertTrue("it goes on a little before it turns: $down $ends", ends.min() < down.last() - 1f)
        val steps = (down + ends).zipWithNext { a, b -> b - a }
        // The new spring stands still on its first frame.
        assertTrue("no knock: $steps", steps.zipWithNext { a, b -> kotlin.math.abs(b - a) }.max() < 10f)
        assertEquals(140f, ends.last(), 0.5f)
    }

    @Test
    @Config(qualifiers = "w400dp-h1500dp")
    fun half_of_a_block_asked_back_goes_on_from_where_it_is() {
        val many = List(20) { "row $it" }
        rows = listOf("one") + many + "last"
        column()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rows = listOf("one", "last")
        val before = frames(5)
        rows = listOf("one") + many.drop(10) + "last"
        val after = frames(90)
        val whole = before.zipWithNext { a, b -> kotlin.math.abs(b - a) }.max()
        val steps = (before.takeLast(1) + after).zipWithNext { a, b -> kotlin.math.abs(b - a) }
        assertTrue("no step where it comes apart: $whole $steps", steps.max() < whole * 1.5f)
        assertEquals(12 * 50f - 10f, after.last(), 1f)
    }

    @Test
    @Config(qualifiers = "w400dp-h1500dp")
    fun half_of_a_block_sent_back_goes_on_from_where_it_is() {
        val many = List(20) { "row $it" }
        rows = listOf("one", "last")
        column()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rows = listOf("one") + many + "last"
        val before = frames(5)
        rows = listOf("one") + many.take(10) + "last"
        val after = frames(90)
        val whole = before.zipWithNext { a, b -> kotlin.math.abs(b - a) }.max()
        val steps = (before.takeLast(1) + after).zipWithNext { a, b -> kotlin.math.abs(b - a) }
        assertTrue("no step where it comes apart: $whole $steps", steps.max() < whole * 1.5f)
        assertEquals(12 * 50f - 10f, after.last(), 1f)
    }

    @Test
    fun a_swap_can_take_its_width_along() {
        rule.setContent {
            YoinTheme {
                androidx.compose.foundation.layout.Row {
                    FoldSwap(target = tall, wide = true) { big -> Text("", Modifier.height(40.dp).width(if (big) 200.dp else 50.dp)) }
                    Text("end")
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        fun left() = rule.onNodeWithText("end").getUnclippedBoundsInRoot().left.value
        assertEquals(50f, left(), 0.5f)
        tall = true
        val lefts = List(80) {
            rule.mainClock.advanceTimeByFrame()
            left()
        }
        assertTrue("through the widths between: $lefts", lefts.count { it in 60f..190f } > 3)
        assertEquals(200f, lefts.last(), 0.5f)
    }

    @Test
    fun saved_words_show_until_the_page_has_them_and_then_are_forgotten() {
        val saved = SavedWords<String>()
        saved.save("a", was = "old", now = "new")
        assertEquals("new", saved.read("a", "old"))
        assertEquals("new", saved.read("a", "new"))
        assertEquals("undone", "old", saved.read("a", "old"))
    }

    @Test
    fun reduced_motion_only_fades() {
        column(reduced = true)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rows = listOf("one", "two", "three", "four")
        val ends = frames(40)
        assertEquals("the room is there at once: $ends", setOf(190f), ends.drop(3).toSet())
    }

    @Test
    fun a_swap_goes_from_one_height_to_the_other() {
        rule.setContent {
            YoinTheme {
                Column {
                    FoldSwap(target = tall) { big -> Text(if (big) "big" else "small", Modifier.height(if (big) 200.dp else 50.dp)) }
                    Text("end")
                }
            }
        }
        rule.waitForIdle()
        assertEquals(50f, end(), 0.5f)
        rule.mainClock.autoAdvance = false
        tall = true
        val ends = frames(80)
        assertEquals("it only grows: $ends", ends.sorted(), ends)
        assertTrue("through the heights between: $ends", ends.any { it in 80f..170f })
        assertEquals(200f, ends.last(), 0.5f)
        rule.onAllNodesWithText("small").assertCountEquals(0)
    }
}
