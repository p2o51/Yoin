package com.gpo.yoin.ui.tips

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Yoin Labs tip opens the real Labs page from its own row in the real Settings, on the little phone's screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h900dp")
class TipLabsSceneTest {
    @get:Rule
    val rule = createComposeRule()

    private val resources = ApplicationProvider.getApplicationContext<android.content.Context>().resources

    @Test
    fun should_showTheLabsRowInSettings_when_theDemoIsAtRest() {
        rule.setContent { YoinTheme { LabsDemo(playing = false) } }
        rule.waitForIdle()

        rule.onNodeWithText(resources.getString(R.string.settings_labs_summary), useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun should_openLabsWithBlendAndSing_when_theRowIsTapped() {
        rule.setContent { YoinTheme { LabsDemo(playing = false) } }
        rule.waitForIdle()

        rule.onNodeWithText(resources.getString(R.string.settings_labs_summary), useUnmergedTree = true).performClick()
        rule.waitForIdle()

        rule.onAllNodesWithText(resources.getString(R.string.labs_blend_title), useUnmergedTree = true).onFirst().assertIsDisplayed()
        rule.onNodeWithText(resources.getString(R.string.labs_sing_model_name), useUnmergedTree = true).assertExists()
    }
}
