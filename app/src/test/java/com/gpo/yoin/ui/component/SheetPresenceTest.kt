package com.gpo.yoin.ui.component

import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A sheet closed from anywhere but its own scrim, swipe or back still slides down before it is gone. */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
class SheetPresenceTest {

    @get:Rule
    val rule = createComposeRule()

    private var picked by mutableStateOf<String?>("Lantern")
    private var taps = 0

    private fun open() {
        rule.setContent {
            YoinTheme {
                SheetPresence(picked) { name ->
                    YoinModalBottomSheet(onDismissRequest = { picked = null }) {
                        Text(
                            text = name,
                            modifier = Modifier.fillMaxWidth().height(200.dp).clickable {
                                taps++
                                picked = null
                            },
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun top() = rule.onNodeWithText("Lantern").getUnclippedBoundsInRoot().top

    @Test
    fun a_row_tap_slides_the_sheet_down_before_it_goes() {
        open()
        val rest = top()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Lantern").performClick()
        val tops = List(8) {
            rule.mainClock.advanceTimeByFrame()
            top()
        }
        assertTrue("it still shows what it was about, on its way down: $rest $tops", tops.last() > rest)
        assertEquals("it only goes down: $tops", tops.sorted(), tops)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onAllNodesWithText("Lantern").assertCountEquals(0)
    }

    /** What a tap starts behind the sheet waits for it to be down, and runs once; the page going first lets it run too. */
    @Test
    fun what_a_tap_starts_waits_until_the_sheet_is_down() {
        var ran = 0
        var page by mutableStateOf(true)
        val after = SheetAfter()
        rule.setContent {
            YoinTheme {
                if (page) {
                    SheetPresence(picked, whenGone = after) { name ->
                        YoinModalBottomSheet(onDismissRequest = { picked = null }) {
                            Text(
                                text = name,
                                modifier = Modifier.fillMaxWidth().height(200.dp).clickable {
                                    picked = null
                                    after.put { ran++ }
                                },
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Lantern").performClick()
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        assertEquals("the sheet is still on its way", 0, ran)
        var frames = 0
        while (ran == 0 && frames++ < 120) rule.mainClock.advanceTimeByFrame()
        rule.onAllNodesWithText("Lantern").assertCountEquals(1)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onAllNodesWithText("Lantern").assertCountEquals(0)
        assertEquals(1, ran)

        picked = "Lantern"
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Lantern").performClick()
        rule.mainClock.advanceTimeByFrame()
        page = false
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(2, ran)
    }

    @Test
    fun a_second_tap_on_the_way_down_does_nothing() {
        open()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Lantern").performClick()
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        rule.onNodeWithText("Lantern").performClick()
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(1, taps)
    }

    @Test
    fun asked_for_again_on_the_way_down_it_comes_back_up() {
        open()
        val rest = top()
        rule.mainClock.autoAdvance = false
        picked = null
        repeat(6) { rule.mainClock.advanceTimeByFrame() }
        picked = "Lantern"
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(rest, top())
    }

    /** Whichever frame it is asked for again in, the last of its way down too. */
    @Test
    fun asked_for_again_in_any_frame_of_the_way_down_it_comes_back_up() {
        open()
        val rest = top()
        for (frames in 1..90) {
            rule.mainClock.autoAdvance = false
            picked = null
            repeat(frames) {
                rule.mainClock.advanceTimeByFrame()
                rule.waitForIdle()
            }
            val gone = rule.onAllNodesWithText("Lantern").fetchSemanticsNodes().isEmpty()
            picked = "Lantern"
            rule.mainClock.autoAdvance = true
            rule.waitForIdle()
            assertEquals("asked for again after $frames frames", rest, top())
            if (gone) return
        }
        error("it never left")
    }

    /** Sheets are Standard: up to where it rests and no further. */
    @Test
    fun it_rises_to_its_place_and_stops_there() {
        picked = null
        open()
        rule.mainClock.autoAdvance = false
        picked = "Lantern"
        rule.waitForIdle()
        val tops = List(60) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            rule.onAllNodesWithText("Lantern").fetchSemanticsNodes().firstOrNull()?.let { top().value }
        }.filterNotNull()
        assertTrue("it rose: $tops", tops.first() - tops.last() > 100f)
        assertTrue("past its place: $tops", tops.min() >= tops.last() - 1f)
    }

    /** Only the sheet itself: what is on it moves as in the rest of the app. */
    @Test
    fun its_content_keeps_the_apps_motion_and_text_style() {
        var page: Pair<MotionScheme, TextStyle>? = null
        var sheet: Pair<MotionScheme, TextStyle>? = null
        rule.setContent {
            YoinTheme {
                page = MaterialTheme.motionScheme to LocalTextStyle.current
                YoinModalBottomSheet(onDismissRequest = {}) {
                    sheet = MaterialTheme.motionScheme to LocalTextStyle.current
                    Text("Lantern")
                }
            }
        }
        rule.waitForIdle()
        assertEquals(page, sheet)
    }
}
