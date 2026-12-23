package com.gpo.yoin.ui.nowplaying

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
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

    private fun show(first: AskBarState) {
        state = first
        rule.setContent {
            YoinTheme {
                AskGeminiBar(
                    askState = state,
                    onSubmit = { _, _ -> },
                    onFocus = {},
                    onCollapseRequest = {},
                    onDismissError = {},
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
}
