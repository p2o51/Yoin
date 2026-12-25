package com.gpo.yoin.ui.memories.decks

import androidx.activity.ComponentActivity
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** With the system's animations off, All Memories' decks open and fold at once: the page's clock follows it. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "zh-rCN-w411dp-h891dp-notnight-xhdpi")
class MemoryDecksReducedMotionTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>(
        effectContext = object : MotionDurationScale {
            override val scaleFactor = 0f
        },
    )

    @Test
    fun a_deck_opens_and_folds_at_once() {
        val deck = MemoryCardSamples.deck(null, null)
        rule.setContent { YoinTheme { MemoryDecksPage(deck, onBack = {}, onOpenCard = {}) } }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val december = hasContentDescription("12 月", substring = true)
        rule.onNode(december).performClick()
        repeat(4) { rule.mainClock.advanceTimeByFrame() }
        rule.onNode(hasStateDescription("第 1 张，共 5 张")).assertExists()

        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        repeat(6) { rule.mainClock.advanceTimeByFrame() }
        rule.onNode(hasStateDescription("第 1 张，共 5 张")).assertDoesNotExist()
        rule.onNode(december).assertExists()
    }
}
