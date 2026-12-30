package com.gpo.yoin.ui.tips

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The AI features tip: the real page in the demo phone, and the dot's choices stay in the phone. */
@RunWith(RobolectricTestRunner::class)
class TipAiSceneTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_pickDeepSeekThenBest_when_theDemoPlays() {
        rule.mainClock.autoAdvance = false
        rule.setContent { YoinTheme { AiServicesDemo(playing = true) } }
        rule.mainClock.advanceTimeByFrame()

        rule.onNode(hasText("Gemini") and hasText("Change")).assertExists()
        rule.onNode(hasText("Good") and isSelectable()).assertIsSelected()

        // Past the three taps, before the script starts over.
        rule.mainClock.advanceTimeBy(8_500)

        rule.onNode(hasText("DeepSeek") and hasText("Change")).assertExists()
        rule.onNode(hasText("Best") and isSelectable()).assertIsSelected()
    }

    @Test
    fun should_standStill_when_theTipIsNotTheSettledPage() {
        rule.setContent { YoinTheme { AiServicesDemo(playing = false) } }

        rule.onNode(hasText("Gemini") and hasText("Change")).assertExists()
        rule.onNode(hasText("Good") and isSelectable()).assertIsSelected()
    }
}
