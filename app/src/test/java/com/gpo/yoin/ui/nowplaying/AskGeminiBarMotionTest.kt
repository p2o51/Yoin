package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Ask bar opening and closing: its row and its card stay at the top while the bar's height moves. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp")
class AskGeminiBarMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private var state by mutableStateOf<AskBarState>(AskBarState.Idle)

    private var opened = 0

    private fun show(first: AskBarState) {
        state = first
        rule.setContent {
            YoinTheme {
                AskGeminiBar(
                    askState = state,
                    onSubmit = { _, _ -> },
                    onFocus = { opened++ },
                    onCollapseRequest = {},
                    onDismissError = {},
                    attachable = AskAttachment.entries.toSet(),
                )
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    @Test
    fun the_row_waits_at_the_top_while_the_card_closes() {
        show(AskBarState.Focused)
        rule.onNode(hasSetTextAction()).performTextInput("Who wrote this?")
        state = AskBarState.Loading("Asked")
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        val tops = List(40) {
            rule.mainClock.advanceTimeByFrame()
            rule.onNodeWithText("Asked").getUnclippedBoundsInRoot().top
        }
        assertEquals("it never moves: $tops", 1, tops.distinct().size)
    }

    @Test
    fun the_question_fades_out_with_its_card() {
        show(AskBarState.Focused)
        rule.onNode(hasSetTextAction()).performTextInput("Who wrote this?")
        rule.mainClock.advanceTimeByFrame()
        state = AskBarState.Idle
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        rule.onNodeWithText("Who wrote this?").assertExists()

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithText("Who wrote this?").fetchSemanticsNodes().isEmpty())

        // Opened again it is empty.
        state = AskBarState.Focused
        rule.waitForIdle()
        rule.onNodeWithText("Who wrote this?").assertDoesNotExist()
    }

    @Test
    fun one_mark_stays_through_open_send_and_answer() {
        show(AskBarState.Idle)
        fun tops() = List(40) {
            rule.mainClock.advanceTimeByFrame()
            rule.onNodeWithTag(AskMarkTag).getUnclippedBoundsInRoot().top - rule.onRoot().getUnclippedBoundsInRoot().top
        }
        val rest = rule.onNodeWithTag(AskMarkTag).getUnclippedBoundsInRoot().top
        state = AskBarState.Focused
        val opening = tops()
        assertEquals("it only goes down: $opening", opening.sorted(), opening)
        assertTrue("by 2dp: $opening", opening.all { it - rest <= 2.5.dp })
        state = AskBarState.Loading("Asked")
        val sending = tops()
        assertEquals("it only comes up: $sending", sending.sortedDescending(), sending)
        assertEquals(rest, sending.last())
        state = AskBarState.Idle
        assertTrue(tops().all { it == rest })
    }

    /** Opening and closing with nothing typed: the bar's words are the field's placeholder, one text on its way. */
    @Test
    fun the_words_move_between_the_row_and_the_field() {
        show(AskBarState.Idle)
        fun words() = rule.onAllNodesWithTag(AskMovingWordsTag, useUnmergedTree = true).fetchSemanticsNodes()
            .singleOrNull()?.boundsInRoot?.topLeft
        fun way() = List(60) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            words()
        }.dropWhile { it == null }

        state = AskBarState.Focused
        val down = way()
        assertTrue("under way: $down", down.filterNotNull().size > 5)
        assertEquals("the field has its own at rest", null, down.last())
        assertTrue("down: $down", down.filterNotNull().zipWithNext().all { (a, b) -> b.y >= a.y && b.x <= a.x })

        state = AskBarState.Idle
        val up = way()
        assertTrue("under way: $up", up.filterNotNull().size > 5)
        assertEquals("the row has its own at rest", null, up.last())
        assertEquals("ends where it set out", down.filterNotNull().first().y, up.filterNotNull().last().y, 1f)
        assertEquals("ends where it set out", down.filterNotNull().first().x, up.filterNotNull().last().x, 1f)
    }

    @Test
    fun a_question_being_sent_takes_no_words_along() {
        show(AskBarState.Focused)
        rule.onNode(hasSetTextAction()).performTextInput("Who wrote this?")
        state = AskBarState.Loading("Who wrote this?")
        repeat(20) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            assertTrue(rule.onAllNodesWithTag(AskMovingWordsTag, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        }
    }

    @Test
    fun a_tap_on_the_mark_opens_the_bar() {
        show(AskBarState.Idle)
        val mark = rule.onNodeWithTag(AskMarkTag).getUnclippedBoundsInRoot()
        rule.onRoot().performTouchInput { click(Offset((mark.left + 10.dp).toPx(), (mark.top + 10.dp).toPx())) }
        rule.mainClock.advanceTimeBy(500)
        assertEquals(1, opened)
    }

    @Test
    fun the_question_gives_way_to_the_label_when_the_answer_lands() {
        show(AskBarState.Loading("Asked"))
        state = AskBarState.Idle
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        rule.onNodeWithText("Asked", useUnmergedTree = true).assertExists()
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText("Asked", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun the_menu_does_not_come_back_with_the_card() {
        show(AskBarState.Focused)
        rule.onNodeWithTag(AskAttachButtonTag).performClick()
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithTag(askAttachOptionTag(AskAttachment.Lyrics)).assertExists()
        state = AskBarState.Idle
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeBy(1_500)
        state = AskBarState.Focused
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeBy(1_500)
        rule.onNodeWithTag(AskAttachButtonTag).assertExists()
        rule.onNodeWithTag(askAttachOptionTag(AskAttachment.Lyrics)).assertDoesNotExist()
    }

    @Test
    fun closing_leaves_the_keyboard_to_a_note_being_written() {
        state = AskBarState.Focused
        rule.setContent {
            YoinTheme {
                Column {
                    BasicTextField(value = "A note", onValueChange = {}, modifier = Modifier.testTag("note"))
                    AskGeminiBar(
                        askState = state,
                        onSubmit = { _, _ -> },
                        onFocus = {},
                        onCollapseRequest = {},
                        onDismissError = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("note").requestFocus()
        rule.onNodeWithTag("note").assertIsFocused()
        // The song ends: the bar is reset under the open note.
        state = AskBarState.Idle
        rule.waitForIdle()
        rule.onNodeWithTag("note").assertIsFocused()
    }
}
