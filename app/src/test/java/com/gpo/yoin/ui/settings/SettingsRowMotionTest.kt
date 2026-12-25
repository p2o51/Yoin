package com.gpo.yoin.ui.settings

import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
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
import kotlin.math.absoluteValue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings rows come, go and change height in one move, and a page that is still loading just shows them. */
@OptIn(ExperimentalCoroutinesApi::class)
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
    fun the_only_row_giving_way_to_another_is_one_card_all_the_way() {
        keys = listOf("a")
        rows()
        keys = listOf("x")
        Snapshot.sendApplyNotifications()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        val heights = frames(5) {
            // The leaving row is out of the merged tree by now.
            val leaving = rule.onNodeWithTag("a", useUnmergedTree = true).getUnclippedBoundsInRoot().top
            assertEquals("both on the one card", leaving, top("x"))
            groupHeight()
        }
        // Two rows of a height: the card between them keeps it, with no gap opening in it.
        assertTrue("one height: $heights", heights.all { it in 99.dp..101.dp })
        finish()
        rule.onAllNodesWithText("a").assertCountEquals(0)
        assertEquals(100.dp, groupHeight())
    }

    /** The coming row [on] the leaving one, the group's height never leaping. */
    private fun assertSharesTheCard(coming: String, on: String) {
        Snapshot.sendApplyNotifications()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        val heights = frames(5) {
            val leaving = rule.onNodeWithTag(on, useUnmergedTree = true).getUnclippedBoundsInRoot().top
            assertEquals("both on the one card", leaving, top(coming))
            groupHeight()
        }
        assertEquals("only down: $heights", heights.sortedDescending(), heights)
        assertTrue("never under the one card: $heights", heights.all { it >= 99.dp })
    }

    @Test
    fun the_last_row_gives_way_on_one_card_while_the_one_before_it_still_closes() {
        for ((first, second) in listOf("a" to "b", "b" to "a")) {
            if (first == "a") {
                keys = listOf("a", "b")
                rows()
            } else {
                keys = listOf("a", "b")
                finish()
                rule.mainClock.advanceTimeBy(SettingsRowsSettleMs)
                rule.mainClock.autoAdvance = false
            }
            keys = listOf(second)
            val before = frames(5) { groupHeight() }.last()
            assertTrue("still closing: $before", before > 102.dp && before < 202.dp)
            keys = listOf("x")
            assertSharesTheCard("x", on = second)
            finish()
            assertEquals(100.dp, groupHeight())
            rule.onAllNodesWithText(second).assertCountEquals(0)
        }
    }

    @Test
    fun all_rows_giving_way_at_once_leave_one_card() {
        rows()
        keys = listOf("x")
        assertSharesTheCard("x", on = "a")
        finish()
        assertEquals(100.dp, groupHeight())
        listOf("a", "b", "c").forEach { rule.onAllNodesWithText(it).assertCountEquals(0) }
    }

    /** What takes a row away is often work of its own: its late frame moves the row on by one frame's worth. */
    @Test
    fun a_late_frame_does_not_swallow_a_rows_way() = runTest {
        suspend fun way(late: Boolean): List<Float> {
            val clock = BroadcastFrameClock()
            val unfold = Unfold(shown = true)
            unfold.turn(toShown = false, animate = true)
            val job = launch(clock) { unfold.run(spring(dampingRatio = 1f, stiffness = 700f)) }
            var now = 0L
            val seen = List(8) {
                runCurrent()
                now += if (late && it == 3) 200_000_000L else 16_000_000L
                clock.sendFrame(now)
                unfold.fraction
            }
            job.cancel()
            return seen
        }
        val steps = way(late = true).zipWithNext { a, b -> a - b }
        val onTime = way(late = false).zipWithNext { a, b -> a - b }
        assertTrue("no leap: $steps, on time $onTime", steps.max() <= onTime.max() * 1.1f)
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
        val away = frames(6) { top("b") }
        keys = listOf("a", "b", "c")
        val back = frames(2) { top("b") }
        val step = away[4] - away[5]
        assertTrue("no faster than it was going: $away $back", (away.last() - back.first()).value.absoluteValue <= step.value + 1f)
        assertTrue("$back", (back[0] - back[1]).value.absoluteValue <= step.value + 1f)
        finish()
        assertEquals(102.dp, top("b"))
        assertEquals(304.dp, top("below"))
    }

    @Test
    fun rows_go_on_closing_while_more_are_taken_away() {
        keys = List(20) { "row $it" }
        rows()
        val tops = mutableListOf(top("below"))
        repeat(9) {
            keys = keys.drop(2)
            tops += frames(1) { top("below") }
        }
        tops += frames(30) { top("below") }
        val steps = tops.zipWithNext { a, b -> (a - b).value }
        assertTrue("only up: $steps", steps.all { it >= 0f })
        // Rows closing side by side add up to at most what goes per frame; a row dropped half-way is far more.
        assertTrue("no jump: $steps", steps.all { it <= 2 * 102f + 1f })
        finish()
        assertEquals(202.dp, top("below"))
    }

    @Test
    fun of_two_rows_with_one_key_the_second_can_go() {
        keys = listOf("a", "b", "b")
        rows()
        keys = listOf("a", "b")
        val heights = frames(6) { groupHeight() }
        assertTrue("on its way: $heights", heights.last() < 304.dp && heights.last() > 202.dp)
        finish()
        assertEquals(202.dp, groupHeight())
        rule.onAllNodesWithText("b").assertCountEquals(1)
    }

    /** A label's words are out of sight before the closing edge is at them. */
    @Test
    fun a_fold_is_out_of_sight_with_so_much_of_it_still_open() {
        var visible by mutableStateOf(true)
        rule.setContent {
            YoinTheme {
                Box(Modifier.fillMaxWidth().height(200.dp).background(Color.White)) {
                    SettingsFold(visible = visible, modifier = Modifier.testTag("fold"), goneAt = 0.7f) {
                        Box(Modifier.fillMaxWidth().height(100.dp).background(Color.Black))
                    }
                }
            }
        }
        ready(settle = true)
        visible = false
        var gone = 0
        repeat(12) {
            rule.mainClock.advanceTimeByFrame()
            val fold = rule.onAllNodesWithTag("fold").fetchSemanticsNodes().firstOrNull()?.size?.height ?: 0
            val ink = 1f - rule.onRoot().captureToImage().toPixelMap()[10, 2].red
            if (fold in 1..70) {
                gone++
                assertEquals("ink with $fold open", 0f, ink, 0.02f)
            } else if (fold in 80..99) {
                assertTrue("still seen with $fold open", ink > 0.2f)
            }
        }
        assertTrue("frames under it: $gone", gone >= 3)
    }

    @Test
    fun talkback_does_not_find_a_row_on_its_way_out() {
        rows()
        keys = listOf("b", "c")
        frames(3) { groupHeight() }
        assertTrue(groupHeight() > 202.dp)
        rule.onAllNodesWithText("a").assertCountEquals(0)
        rule.onAllNodesWithText("b").assertCountEquals(1)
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
    fun rows_in_a_new_order_are_simply_there() {
        rows()
        keys = listOf("c", "a", "b")
        val places = frames(3) { top("c") }.drop(1) + listOf(top("a"), top("b"))
        assertEquals(listOf(0.dp, 0.dp, 102.dp, 204.dp), places)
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
    fun a_row_asked_for_again_in_the_last_of_its_way_keeps_its_fade() {
        fun items() = SettingsGroupScope().apply { keys.forEach { item(key = it) { } } }.items
        // Nothing here is laid out, so no read of a node lets a change through.
        fun step(count: Int) = repeat(count) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }
        val state = SettingsRowsState()
        var shown = emptyList<SettingsRowState>()
        rule.setContent {
            YoinTheme {
                val now = items()
                shown = remember(now.map { it.key }) { Snapshot.withoutReadObservation { state.update(now, animate = true) } }
                shown.forEach { row -> key(row.key) { UnfoldEffect(row.unfold) } }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val b = shown.single { it.key == "b" }
        assertEquals("between two others", false, b.atEnd)
        keys = listOf("c")
        step(2)
        assertEquals("nothing above it stays", true, b.atEnd)
        repeat(40) { if (b.unfold.fraction > 0.15f) step(1) }
        assertTrue("in the last of its way: ${b.unfold.fraction}", b.unfold.fraction > 0f && b.unfold.fraction <= 0.15f)
        keys = listOf("a", "b", "c")
        step(2)
        assertEquals("turned round", true, b.unfold.shown)
        assertEquals("no jump to opaque", true, b.atEnd)
        finish()
        keys = listOf("a", "b", "c", "d")
        rule.waitForIdle()
        assertEquals(false, b.atEnd)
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

    @Test
    fun a_row_that_ends_at_its_least_height_stands_still_with_its_text() {
        summary = List(30) { "summary" }.joinToString(" ")
        row()
        val title = { rule.onNodeWithText("Title").getUnclippedBoundsInRoot().top }
        val before = title()
        summary = null
        val seen = List(40) {
            rule.mainClock.advanceTimeByFrame()
            groupHeight() to title()
        }
        val heights = seen.map { it.first.value }
        val titles = seen.map { it.second.value }
        val rowStops = heights.indexOfFirst { it == heights.last() }
        val titleStops = titles.indexOfFirst { it == titles.last() }
        assertEquals(SettingsRowMinHeight.value, heights.last())
        assertTrue("the title goes to the middle: $before $titles", titles.last() > before.value)
        assertTrue("not after the row: $rowStops $titleStops $heights $titles", titleStops <= rowStops)
        val steps = heights.zipWithNext { a, b -> a - b }
        val slowing = steps.drop(steps.indexOf(steps.max()))
        assertTrue("slows down to its end: $steps", slowing.zipWithNext().all { (a, b) -> b <= a + 1f })
        assertTrue("no dead stop: $steps", steps[rowStops - 1] <= 3f)
    }

    @Test
    fun a_text_turned_round_uses_up_its_speed_first() {
        summary = "short"
        row()
        val short = groupHeight()
        summary = List(20) { "summary" }.joinToString(" ")
        val opening = frames(5) { groupHeight() }
        summary = "short"
        val after = frames(4) { groupHeight() }
        assertTrue("runs on: $opening $after", after.max() > opening.last())
        finish()
        assertEquals(short, groupHeight())
    }

    @Test
    fun a_tap_on_a_summary_on_its_way_out_is_still_the_rows() {
        summary = List(20) { "summary" }.joinToString(" ")
        rule.setContent {
            YoinTheme {
                SettingsSegments(modifier = Modifier.testTag("group")) {
                    item {
                        SettingsItem(icon = YoinSymbols.Download, title = "Title", summary = summary, onClick = { taps += "row" })
                    }
                }
            }
        }
        ready(settle = true)
        summary = null
        frames(3) { groupHeight() }
        rule.onNodeWithTag("group").performTouchInput { click(Offset(120f, 50f)) }
        finish()
        assertEquals(listOf("row"), taps)
    }

    @Test
    fun a_gap_folds_with_the_rows_it_belongs_to() {
        rule.setContent {
            YoinTheme {
                Column {
                    SettingsFold(visible = "a" in keys) { Box(Modifier.height(50.dp)) }
                    SettingsSegments { if ("a" in keys) item(key = "a") { Box(Modifier.fillMaxWidth().height(100.dp)) } }
                    Box(Modifier.testTag("below").height(1.dp).fillMaxWidth())
                }
            }
        }
        ready(settle = true)
        assertEquals(150.dp, top("below"))
        keys = emptyList()
        val tops = frames(12) { top("below") }
        assertTrue("on its way: $tops", tops.last() < 150.dp && tops.last() > 0.dp)
        assertEquals("only up: $tops", tops.sortedDescending(), tops)
        finish()
        assertEquals(0.dp, top("below"))
    }
}
