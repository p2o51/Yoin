package com.gpo.yoin.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gpo.yoin.symbols.YoinSymbols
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

/** Settings rows come, go and change height in one move, and a page that is still loading just shows them. */
@RunWith(RobolectricTestRunner::class)
// Native: the summaries have to wrap as real text does.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h800dp-mdpi")
class SettingsRowMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private var keys by mutableStateOf(listOf("a", "b", "c"))
    private var summary by mutableStateOf<String?>(null)
    private var width by mutableStateOf(400.dp)
    private val taps = mutableListOf<String>()

    private fun rows(profile: MotionProfile = MotionProfile.Full, settle: Boolean = true) {
        rule.setContent {
            YoinTheme {
                CompositionLocalProvider(LocalMotionProfile provides profile) {
                    Column {
                        SettingsSegments(modifier = Modifier.testTag("group")) {
                            keys.forEach { name ->
                                item(key = name) {
                                    Box(
                                        Modifier.testTag(name).fillMaxWidth().height(100.dp).clickable { taps += name },
                                    ) { Text(name) }
                                }
                            }
                        }
                        Box(Modifier.testTag("below").height(1.dp).fillMaxWidth())
                    }
                }
            }
        }
        ready(settle)
    }

    private fun row() {
        rule.setContent {
            YoinTheme {
                Column(Modifier.width(width)) {
                    SettingsSegments(modifier = Modifier.testTag("group")) {
                        item { SettingsItem(icon = YoinSymbols.Download, title = "Title", summary = summary) }
                    }
                }
            }
        }
        ready(settle = true)
    }

    private fun ready(settle: Boolean) {
        rule.waitForIdle()
        if (settle) rule.mainClock.advanceTimeBy(SettingsRowsSettleMs + 32)
        rule.mainClock.autoAdvance = false
    }

    private fun frames(count: Int, read: () -> Dp): List<Dp> = List(count) {
        rule.mainClock.advanceTimeByFrame()
        read()
    }

    private fun finish() {
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    private fun top(tag: String) = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot().top

    private fun groupHeight() = rule.onNodeWithTag("group").getUnclippedBoundsInRoot().run { bottom - top }

    @Test
    fun at_rest_rows_stand_two_dp_apart() {
        rows()
        assertEquals(listOf(0.dp, 102.dp, 204.dp, 304.dp), listOf(top("a"), top("b"), top("c"), top("below")))
    }

    @Test
    fun a_row_that_goes_closes_and_the_rest_moves_up_once() {
        rows()
        keys = listOf("b", "c")
        val tops = frames(12) { top("b") }
        assertTrue("on its way: $tops", tops.last() < 102.dp && tops.last() > 0.dp)
        assertEquals("only up: $tops", tops.sortedDescending(), tops)
        finish()
        assertEquals(listOf(0.dp, 102.dp, 202.dp), listOf(top("b"), top("c"), top("below")))
        rule.onAllNodesWithText("a").assertCountEquals(0)
    }

    @Test
    fun the_last_row_leaving_ends_at_nothing() {
        rows()
        keys = emptyList()
        val heights = frames(12) { groupHeight() }
        assertEquals("only down: $heights", heights.sortedDescending(), heights)
        finish()
        assertEquals(0.dp, groupHeight())
    }

    @Test
    fun a_row_that_comes_opens_in_place() {
        rows()
        keys = listOf("a", "x", "b", "c")
        val tops = frames(12) { top("b") }
        assertTrue("on its way: $tops", tops.last() > 102.dp && tops.first() < 204.dp)
        assertEquals("only down: $tops", tops.sorted(), tops)
        finish()
        assertEquals(listOf(102.dp, 204.dp, 406.dp), listOf(top("x"), top("b"), top("below")))
    }

    @Test
    fun a_row_asked_for_again_half_way_turns_round() {
        rows()
        keys = listOf("b", "c")
        val away = frames(6) { top("b") }.last()
        keys = listOf("a", "b", "c")
        val next = frames(1) { top("b") }.last()
        assertTrue("no jump: $away $next", (away - next).value < 30f && (next - away).value < 30f)
        finish()
        assertEquals(102.dp, top("b"))
        assertEquals(304.dp, top("below"))
    }

    @Test
    fun a_row_on_its_way_out_takes_no_taps() {
        rows()
        keys = listOf("b", "c")
        frames(3) { top("b") }
        rule.onNodeWithTag("group").performTouchInput { click(Offset(200f, 10f)) }
        finish()
        assertEquals(emptyList<String>(), taps)
    }

    @Test
    fun rows_in_a_new_order_travel_from_where_they_were() {
        rows()
        keys = listOf("c", "a", "b")
        val tops = frames(12) { top("c") }
        assertTrue("from its old place: $tops", tops.first() > 150.dp)
        assertEquals("only up: $tops", tops.sortedDescending(), tops)
        finish()
        assertEquals(listOf(0.dp, 102.dp, 204.dp), listOf(top("c"), top("a"), top("b")))
    }

    @Test
    fun what_loads_as_the_page_opens_is_simply_there() {
        rows(settle = false)
        keys = listOf("x", "a", "b", "c")
        assertEquals(listOf(406.dp), frames(2) { top("below") }.takeLast(1))
    }

    @Test
    fun what_changed_out_of_sight_is_simply_there_on_the_way_back() {
        val page = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this)
        }
        page.lifecycle.currentState = Lifecycle.State.RESUMED
        rule.setContent {
            YoinTheme {
                CompositionLocalProvider(LocalLifecycleOwner provides page) {
                    Column {
                        SettingsSegments {
                            keys.forEach { item(key = it) { Box(Modifier.testTag(it).fillMaxWidth().height(100.dp)) } }
                        }
                    }
                }
            }
        }
        ready(settle = true)
        page.lifecycle.currentState = Lifecycle.State.CREATED
        keys = listOf("b", "c")
        page.lifecycle.currentState = Lifecycle.State.RESUMED
        assertEquals(listOf(0.dp), frames(2) { top("b") }.takeLast(1))
        // In sight again for a while, it moves as ever.
        rule.mainClock.advanceTimeBy(SettingsRowsSettleMs + 32)
        keys = listOf("c")
        val tops = frames(6) { top("c") }
        assertTrue("on its way: $tops", tops.last() < 102.dp && tops.last() > 0.dp)
    }

    @Test
    fun a_row_that_goes_costs_the_others_one_recomposition_and_leaves_no_tail() {
        var composed = 0
        rule.setContent {
            YoinTheme {
                Column {
                    SettingsSegments(modifier = Modifier.testTag("group")) {
                        keys.forEach {
                            item(key = it) {
                                if (it == "b") SideEffect { composed++ }
                                Box(Modifier.testTag(it).fillMaxWidth().height(100.dp)) { Text(it) }
                            }
                        }
                    }
                }
            }
        }
        ready(settle = true)
        composed = 0
        keys = listOf("b", "c")
        frames(4) { top("b") }
        val asItStarts = composed
        assertTrue("$asItStarts", asItStarts <= 1)
        frames(6) { top("b") }
        assertEquals("the move and the corners recompose nothing", asItStarts, composed)
        // Half a second and it is over: the row is gone, and with it what ran.
        rule.mainClock.advanceTimeBy(340L)
        assertEquals(202.dp, groupHeight())
        rule.onAllNodesWithText("a").assertCountEquals(0)
    }

    @Test
    fun a_whole_long_list_going_at_once_is_swapped() {
        keys = List(SettingsRowsMoved + 2) { "row $it" }
        rows()
        keys = listOf("row 0")
        assertEquals(listOf(100.dp), frames(2) { top("below") }.takeLast(1))
        rule.onAllNodesWithText("row 1").assertCountEquals(0)
    }

    @Test
    fun a_searched_list_just_shows_what_matches() {
        rule.setContent {
            YoinTheme {
                Column {
                    SettingsSegments(rowsMove = false) {
                        keys.forEach { item(key = it) { Box(Modifier.testTag(it).fillMaxWidth().height(100.dp)) } }
                    }
                }
            }
        }
        ready(settle = true)
        keys = listOf("c")
        assertEquals(listOf(0.dp), frames(2) { top("c") }.takeLast(1))
    }

    @Test
    fun reduced_motion_swaps_the_rows() {
        rows(MotionProfile.AdaptiveReduced)
        keys = listOf("c")
        assertEquals(listOf(100.dp), frames(2) { top("below") }.takeLast(1))
    }

    @Test
    fun a_summary_takes_the_height_with_it() {
        summary = List(20) { "summary" }.joinToString(" ")
        row()
        val tall = groupHeight()
        summary = null
        val heights = frames(8) { groupHeight() }
        assertTrue("on its way: $tall $heights", heights.first() > 80.dp && heights.last() < tall)
        assertEquals("only down: $heights", heights.sortedDescending(), heights)
        finish()
        assertEquals(SettingsRowMinHeight, groupHeight())
        rule.onAllNodesWithText("summary", substring = true).assertCountEquals(0)
    }

    @Test
    fun a_longer_summary_opens_and_a_narrower_window_does_not_animate() {
        summary = "short"
        row()
        val short = groupHeight()
        summary = List(20) { "summary" }.joinToString(" ")
        val first = frames(2) { groupHeight() }.last()
        finish()
        val tall = groupHeight()
        assertTrue("grows: $short $first $tall", first < tall && tall > short)
        rule.mainClock.autoAdvance = false
        width = 250.dp
        val narrow = frames(2) { groupHeight() }.last()
        finish()
        assertTrue(narrow > tall)
        assertEquals(groupHeight(), narrow)
    }
}
