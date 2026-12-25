package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The song at the top of the share panel turning into its search field and back; how it looks is in MotionRendersInbox (source-edit). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp")
class SourceReferenceMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private val subject = ShareElsewhereFixtures { null }.state(ShareElsewhereFixtures.Scenario.Track).subject
    private val searched = mutableListOf<String>()

    private fun show(editing: Boolean = false) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    SourceReference(subject, query = "first words", onSearch = { searched += it }, initiallyEditing = editing)
                }
            }
        }
        frames(2)
    }

    private fun frames(count: Int) = repeat(count) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun field() = rule.onNode(hasSetTextAction())

    @Test
    fun the_field_has_the_keyboard_at_once_and_a_leaving_one_takes_no_taps() {
        show()
        rule.onNodeWithText(subject.title, useUnmergedTree = true).performTouchInput { click() }
        frames(2)
        field().assertIsFocused()
        frames(30)
        rule.onAllNodesWithText(subject.title, useUnmergedTree = true).assertCountEquals(0)

        val at = field().getBoundsInRoot()
        field().performImeAction()
        frames(2)
        assertEquals(listOf("first words"), searched)
        rule.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        // Where the field still is, fading.
        rule.onRoot().performTouchInput { click(Offset((at.left + 20.dp).toPx(), ((at.top + at.bottom) / 2).toPx())) }
        frames(30)
        rule.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        rule.onNodeWithText(subject.title, useUnmergedTree = true).assertExists()
    }

    @Test
    fun opened_on_its_field_it_is_simply_there() {
        show(editing = true)
        field().assertIsFocused()
        rule.onAllNodesWithText(subject.title, useUnmergedTree = true).assertCountEquals(0)
    }
}
