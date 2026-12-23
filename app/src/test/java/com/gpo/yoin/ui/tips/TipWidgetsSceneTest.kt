package com.gpo.yoin.ui.tips

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The home-screen widgets tip's demo: a home screen that answers a long-press with the widget list, Yoin's
 * three widgets in it under the names the system's own list reads from the app, and a pick sends the list away.
 * Native graphics, so the widgets' own art code really draws.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp")
class TipWidgetsSceneTest {

    @get:Rule
    val rule = createComposeRule()

    private fun show() {
        rule.setContent { YoinTheme { HomeScreenWidgetsDemo(playing = false) } }
        rule.waitForIdle()
    }

    /** Holds the home screen, on its one icon's label (the long-press is the screen's, wherever it lands), then Widgets. */
    private fun holdHomeScreen(widgets: String = "Widgets") {
        rule.onNodeWithText("Yoin").performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithText(widgets).performClick()
        rule.waitForIdle()
    }

    @Test
    fun should_showTheHomeScreenWithoutTheList_when_atRest() {
        show()

        rule.onNodeWithText("Yoin").assertExists()
        rule.onNodeWithText("Play on from where you stopped; pause and skip while it plays").assertDoesNotExist()
        rule.onNodeWithText("One of your album Memories a day; shuffle for another").assertDoesNotExist()
    }

    @Test
    fun should_listContinuePlayingMemoriesAndInbox_when_theHomeScreenIsHeld() {
        show()

        holdHomeScreen()

        rule.onNodeWithText("Continue playing").assertExists()
        rule.onNodeWithText("Play on from where you stopped; pause and skip while it plays").assertExists()
        rule.onNodeWithText("Memories").assertExists()
        rule.onNodeWithText("One of your album Memories a day; shuffle for another").assertExists()
        rule.onNodeWithText("Inbox").assertExists()
        rule.onNodeWithText("Pictures, songs playing nearby, links and text into your Inbox").assertExists()
    }

    @Test
    fun should_sendTheListAway_when_aWidgetIsPicked() {
        show()
        holdHomeScreen()

        rule.onNodeWithText("Memories").performClick()
        rule.waitForIdle()

        rule.onNodeWithText("Play on from where you stopped; pause and skip while it plays").assertDoesNotExist()
        rule.onNodeWithText("One of your album Memories a day; shuffle for another").assertDoesNotExist()
    }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp")
    @Test
    fun should_nameTheWidgetsAsTheChineseListDoes_when_theAppUsesSimplifiedChinese() {
        show()

        holdHomeScreen(widgets = "微件")

        rule.onNodeWithText("继续播放").assertExists()
        rule.onNodeWithText("Memories").assertExists()
        rule.onNodeWithText("收件箱").assertExists()
    }
}
