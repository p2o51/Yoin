package com.gpo.yoin.ui.tips

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.gpo.yoin.ui.home.HomeBubbleTip
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Open in Yoin tip's demo played through: the shared link lands on Yoin's sheet, and its Open in Yoin button is
 * there to press. The sheet and its words are the app's.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp")
class TipOpenInYoinSceneTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_offerOpenInYoinOnTheSheet_when_theLinkIsSharedToYoin() {
        rule.mainClock.autoAdvance = false
        rule.setContent { YoinTheme { TipIllustration(HomeBubbleTip.OpenInYoin, playing = true) } }
        openButton().assertDoesNotExist()

        rule.mainClock.advanceTimeBy(4_000L)
        openButton().assertExists()

        openButton().performClick()
        rule.mainClock.advanceTimeBy(1_500L)
        openButton().assertDoesNotExist()
    }

    private fun openButton() = rule.onNodeWithText("Open in Yoin", useUnmergedTree = true)
}
